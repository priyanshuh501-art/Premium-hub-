package com.example.data

import android.content.Context
import com.example.R
import com.example.model.CartItem
import com.example.model.Order
import com.example.model.OrderStatus
import com.example.model.Product
import com.example.model.StoreConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    fun isCurrentUserAdmin(user: FirebaseUser? = auth.currentUser): Boolean {
        return user != null &&
            user.isEmailVerified &&
            user.email.equals(ADMIN_EMAIL, ignoreCase = true)
    }

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun observeListedProducts(): Flow<List<Product>> = flow {
        val uid = requireUserId()
        val path = "products"
        emitAll(
            db.collection(path)
                .whereEqualTo("status", "Listed")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Product::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAllProductsForAdmin(): Flow<List<Product>> = flow {
        val uid = requireUserId()
        val path = "products"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Product::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeWishlist(userId: String): Flow<Set<String>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed." }
        val path = "users/$userId/wishlist"
        emitAll(
            db.collection("users").document(userId).collection("wishlist")
                .snapshots()
                .map { snapshot -> snapshot.documents.map { it.id }.toSet() }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeCart(userId: String): Flow<List<CartItem>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed." }
        val path = "users/$userId/cart"
        emitAll(
            db.collection("users").document(userId).collection("cart")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CartItem::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeUserOrders(userId: String): Flow<List<Order>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Signed-in user changed." }
        val path = "orders"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Order::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeAllOrdersForAdmin(): Flow<List<Order>> = flow {
        val uid = requireUserId()
        val path = "orders"
        emitAll(
            db.collection(path)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Order::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.LIST, path, uid)
                    throw error
                }
        )
    }

    fun observeStoreConfig(): Flow<StoreConfig> = flow {
        val uid = requireUserId()
        val path = "store_config/main"
        emitAll(
            db.collection("store_config").document("main")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            StoreConfig::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: StoreConfig()
                    } else {
                        StoreConfig()
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, OperationType.GET, path, uid)
                    throw error
                }
        )
    }

    suspend fun toggleWishlist(
        userId: String,
        productId: String,
        currentlyWishlisted: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/wishlist/$productId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(isValidDocId(productId)) { "Invalid product ID." }
            val ref = db.collection("users").document(userId)
                .collection("wishlist").document(productId)
            if (currentlyWishlisted) {
                ref.delete().await()
            } else {
                ref.set(
                    mapOf(
                        "productId" to productId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (currentlyWishlisted) OperationType.DELETE else OperationType.CREATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun addToCart(
        userId: String,
        product: Product,
        variant: String,
        qtyDelta: Int = 1
    ): Result<Unit> {
        val safeVariant = variant.trim().ifEmpty { "Standard" }.take(60)
        val cartItemId = buildCartItemId(product.id, safeVariant)
        val docPath = "users/$userId/cart/$cartItemId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(isValidDocId(product.id)) { "Invalid product ID." }
            require(product.price >= 1L) { "Invalid product price." }
            val ref = db.collection("users").document(userId)
                .collection("cart").document(cartItemId)
            val existing = ref.get().await()
            if (existing.exists()) {
                val currentQty = existing.getLong("quantity") ?: 1L
                val updatedQty = (currentQty + qtyDelta).coerceIn(1L, 50L)
                ref.update(
                    mapOf(
                        "quantity" to updatedQty,
                        "unitPrice" to product.price,
                        "variant" to safeVariant,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "productId" to product.id,
                    "productName" to product.name.trim().take(120),
                    "brand" to product.brand.trim().ifEmpty { "PREMIUM" }.take(60),
                    "variant" to safeVariant,
                    "unitPrice" to product.price,
                    "imageKey" to product.imageKey.take(120),
                    "photoUri" to product.photoUri?.take(500)?.takeIf { it.isNotBlank() },
                    "quantity" to qtyDelta.toLong().coerceIn(1L, 50L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateCartQuantity(
        userId: String,
        cartItemId: String,
        newQuantity: Int
    ): Result<Unit> {
        val docPath = "users/$userId/cart/$cartItemId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(isValidDocId(cartItemId)) { "Invalid cart item ID." }
            val ref = db.collection("users").document(userId)
                .collection("cart").document(cartItemId)
            if (newQuantity <= 0) {
                ref.delete().await()
            } else {
                ref.update(
                    mapOf(
                        "quantity" to newQuantity.toLong().coerceIn(1L, 50L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun placeOrder(
        userId: String,
        customerName: String,
        phone: String,
        address: String,
        paymentMethod: String,
        upiRef: String?,
        couponCode: String?,
        subtotal: Long,
        discount: Long,
        deliveryFee: Long,
        total: Long,
        cartItems: List<CartItem>
    ): Result<String> {
        val orderRef = db.collection("orders").document()
        val docPath = orderRef.path
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(cartItems.isNotEmpty()) { "Your cart is empty." }
            val cleanName = customerName.trim().take(80)
            val cleanPhone = phone.trim().take(20)
            val cleanAddress = address.trim().take(300)
            require(cleanName.isNotEmpty()) { "Please enter recipient name." }
            require(cleanPhone.length >= 6) { "Please enter a valid phone number." }
            require(cleanAddress.length >= 5) { "Please enter a complete delivery address." }

            val itemCount = cartItems.sumOf { it.quantity }.coerceIn(1L, 100L)
            val summary = cartItems.joinToString(", ") {
                "${it.productName} (${it.variant}) ×${it.quantity}"
            }.take(500).ifEmpty { "Curated Order" }

            val orderPayload = mapOf(
                "userId" to uid,
                "customerName" to cleanName,
                "phone" to cleanPhone,
                "address" to cleanAddress,
                "paymentMethod" to if (paymentMethod == "UPI") "UPI" else "COD",
                "upiRef" to upiRef?.trim()?.take(100)?.takeIf { it.isNotEmpty() },
                "couponCode" to couponCode?.trim()?.take(30)?.takeIf { it.isNotEmpty() },
                "subtotal" to subtotal.coerceAtLeast(0L),
                "discount" to discount.coerceAtLeast(0L),
                "deliveryFee" to deliveryFee.coerceAtLeast(0L),
                "total" to total.coerceAtLeast(0L),
                "status" to OrderStatus.PENDING.label,
                "itemCount" to itemCount,
                "itemsSummary" to summary,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val batch = db.batch()
            batch.set(orderRef, orderPayload)
            cartItems.forEachIndexed { index, item ->
                val itemRef = orderRef.collection("items").document("item_$index")
                batch.set(
                    itemRef,
                    mapOf(
                        "userId" to uid,
                        "productId" to item.productId,
                        "productName" to item.productName.take(120),
                        "variant" to item.variant.take(60),
                        "unitPrice" to item.unitPrice.coerceAtLeast(1L),
                        "quantity" to item.quantity.coerceIn(1L, 50L),
                        "imageKey" to item.imageKey.take(120),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                if (isValidDocId(item.id)) {
                    val cartRef = db.collection("users").document(uid)
                        .collection("cart").document(item.id)
                    batch.delete(cartRef)
                }
            }
            batch.commit().await()
            Result.success(orderRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cancelPendingOrder(userId: String, orderId: String): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch." }
            require(isValidDocId(orderId)) { "Invalid order ID." }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to OrderStatus.CANCELLED.label,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveProduct(product: Product): Result<Unit> {
        val isNew = product.id.isBlank()
        val docRef = if (isNew) db.collection("products").document() else db.collection("products").document(product.id)
        val docPath = docRef.path
        return try {
            val uid = requireUserId()
            val cleanName = product.name.trim().take(120)
            val cleanBrand = product.brand.trim().take(60)
            val cleanCat = product.category.trim().take(40)
            require(cleanName.isNotEmpty()) { "Product name is required." }
            require(cleanBrand.isNotEmpty()) { "Brand name is required." }
            require(cleanCat.isNotEmpty()) { "Category is required." }
            require(product.price >= 1L) { "Price must be at least ₹1." }

            val cleanVariants = product.variants
                .map { it.trim().take(40) }
                .filter { it.isNotEmpty() }
                .take(10)
                .ifEmpty { listOf("Standard") }

            if (isNew) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "name" to cleanName,
                    "brand" to cleanBrand,
                    "category" to cleanCat,
                    "description" to product.description.trim().take(1000),
                    "price" to product.price.coerceIn(1L, 10000000L),
                    "oldPrice" to product.oldPrice.coerceIn(0L, 10000000L),
                    "rating" to product.rating.coerceIn(0.0, 5.0),
                    "reviewCount" to product.reviewCount.coerceIn(0L, 1000000L),
                    "etaText" to product.etaText.trim().ifEmpty { "Free delivery in 2 days" }.take(60),
                    "status" to if (product.status == "Hidden") "Hidden" else "Listed",
                    "imageKey" to product.imageKey.take(120),
                    "photoUri" to product.photoUri?.take(500)?.takeIf { it.isNotBlank() },
                    "variants" to cleanVariants,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(payload).await()
            } else {
                val updates = mutableMapOf<String, Any>(
                    "name" to cleanName,
                    "brand" to cleanBrand,
                    "category" to cleanCat,
                    "description" to product.description.trim().take(1000),
                    "price" to product.price.coerceIn(1L, 10000000L),
                    "oldPrice" to product.oldPrice.coerceIn(0L, 10000000L),
                    "rating" to product.rating.coerceIn(0.0, 5.0),
                    "reviewCount" to product.reviewCount.coerceIn(0L, 1000000L),
                    "etaText" to product.etaText.trim().ifEmpty { "Free delivery in 2 days" }.take(60),
                    "status" to if (product.status == "Hidden") "Hidden" else "Listed",
                    "imageKey" to product.imageKey.take(120),
                    "variants" to cleanVariants,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val cleanPhoto = product.photoUri?.take(500)?.takeIf { it.isNotBlank() }
                if (cleanPhoto != null) {
                    updates["photoUri"] = cleanPhoto
                }
                docRef.update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isNew) OperationType.CREATE else OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleProductStatus(productId: String, currentStatus: String): Result<Unit> {
        val docPath = "products/$productId"
        return try {
            requireUserId()
            require(isValidDocId(productId)) { "Invalid product ID." }
            val nextStatus = if (currentStatus == "Listed") "Hidden" else "Listed"
            db.collection("products").document(productId)
                .update(
                    mapOf(
                        "status" to nextStatus,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProduct(productId: String): Result<Unit> {
        val docPath = "products/$productId"
        return try {
            requireUserId()
            require(isValidDocId(productId)) { "Invalid product ID." }
            db.collection("products").document(productId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateOrderStatus(orderId: String, newStatus: OrderStatus): Result<Unit> {
        val docPath = "orders/$orderId"
        return try {
            requireUserId()
            require(isValidDocId(orderId)) { "Invalid order ID." }
            db.collection("orders").document(orderId)
                .update(
                    mapOf(
                        "status" to newStatus.label,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveStoreConfig(config: StoreConfig): Result<Unit> {
        val docPath = "store_config/main"
        return try {
            requireUserId()
            val payload = mapOf(
                "shopName" to config.shopName.trim().ifEmpty { "Premium Hub" }.take(60),
                "tagline" to config.tagline.trim().ifEmpty { "Curated Lifestyle & Tech • India" }.take(100),
                "tickerText" to config.tickerText.trim().ifEmpty { "Welcome to Premium Hub" }.take(160),
                "heroBadge" to config.heroBadge.trim().ifEmpty { "★ VERIFIED PREMIUM STORE" }.take(60),
                "heroTitle" to config.heroTitle.trim().ifEmpty { "Signature Collection 2026" }.take(100),
                "heroDesc" to config.heroDesc.trim().ifEmpty { "Curated lifestyle & tech delivered across India." }.take(250),
                "upiId" to config.upiId.trim().take(80),
                "couponCode" to config.couponCode.trim().uppercase().take(30),
                "couponDiscountPercent" to config.couponDiscountPercent.coerceIn(0L, 90L),
                "freeDeliveryThreshold" to config.freeDeliveryThreshold.coerceIn(0L, 100000L),
                "deliveryFee" to config.deliveryFee.coerceIn(0L, 5000L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("store_config").document("main").set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun seedInitialStoreIfEmpty(): Result<Unit> {
        if (!isCurrentUserAdmin()) return Result.success(Unit)
        return try {
            val uid = requireUserId()
            val configRef = db.collection("store_config").document("main")
            val configSnap = configRef.get().await()
            if (!configSnap.exists()) {
                saveStoreConfig(StoreConfig())
            }

            val existingProducts = db.collection("products").limit(1).get().await()
            if (existingProducts.isEmpty) {
                val batch = db.batch()
                defaultSeedProducts(uid).forEach { (docId, map) ->
                    batch.set(db.collection("products").document(docId), map)
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "products")
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        operationType: OperationType,
        path: String,
        uid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }

    private fun buildCartItemId(productId: String, variant: String): String {
        val sanitizedVariant = variant.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return "${productId}_$sanitizedVariant".take(120)
    }

    private fun isValidDocId(id: String): Boolean =
        id.isNotEmpty() && id.length <= 128 && id.matches(Regex("^[a-zA-Z0-9_\\-]+$"))

    private fun defaultSeedProducts(ownerId: String): List<Pair<String, Map<String, Any>>> {
        val ts = FieldValue.serverTimestamp()
        return listOf(
            "seed_anc_headphones" to mapOf(
                "ownerId" to ownerId,
                "name" to "Aeterna Studio ANC Headphones",
                "brand" to "AETERNA",
                "category" to "Audio",
                "description" to "45dB adaptive noise cancellation, 50-hour battery life, and memory-protein cushions tuned for studio clarity.",
                "price" to 4999L,
                "oldPrice" to 7999L,
                "rating" to 4.8,
                "reviewCount" to 342L,
                "etaText" to "Free delivery by Tomorrow",
                "status" to "Listed",
                "imageKey" to "prod_headphones",
                "variants" to listOf("Obsidian Gold", "Warm Silver", "Midnight Matte"),
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            "seed_titanium_watch" to mapOf(
                "ownerId" to ownerId,
                "name" to "Aether Titanium Smartwatch",
                "brand" to "AETHER",
                "category" to "Wearables",
                "description" to "Grade-5 brushed titanium chassis with 1.96\" sapphire AMOLED display, dual-band GPS, and 10-day battery endurance.",
                "price" to 6499L,
                "oldPrice" to 9999L,
                "rating" to 4.9,
                "reviewCount" to 218L,
                "etaText" to "Express delivery in 24h",
                "status" to "Listed",
                "imageKey" to "prod_watch",
                "variants" to listOf("Slate Strap", "Alpine Loop", "Obsidian Link"),
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            "seed_desk_bundle" to mapOf(
                "ownerId" to ownerId,
                "name" to "Atelier Tactile Desk Bundle",
                "brand" to "ATELIER",
                "category" to "Workspace",
                "description" to "CNC anodized aluminum LED task lamp paired with a hot-swappable 65% wireless mechanical keyboard with warm amber backlight.",
                "price" to 5799L,
                "oldPrice" to 8499L,
                "rating" to 4.7,
                "reviewCount" to 164L,
                "etaText" to "Free delivery in 2 days",
                "status" to "Listed",
                "imageKey" to "prod_desk_setup",
                "variants" to listOf("Tactile Brown", "Linear Red", "Silent Tactile"),
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            "seed_executive_kit" to mapOf(
                "ownerId" to ownerId,
                "name" to "Nomad Pro Executive Kit",
                "brand" to "NOMAD",
                "category" to "Lifestyle",
                "description" to "Curated everyday carry set featuring magnetic power bank, braided USB-C cable, anodized pen, and weatherproof leather folio.",
                "price" to 3299L,
                "oldPrice" to 4999L,
                "rating" to 4.7,
                "reviewCount" to 129L,
                "etaText" to "Free delivery by Tomorrow",
                "status" to "Listed",
                "imageKey" to "prod_hero_kit",
                "variants" to listOf("Charcoal Slate", "Espresso Brown"),
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            "seed_acoustic_speaker" to mapOf(
                "ownerId" to ownerId,
                "name" to "Sonosfera 360 Pocket Speaker",
                "brand" to "SONOSFERA",
                "category" to "Audio",
                "description" to "IP67 waterproof spatial sound capsule with dual passive radiators and 24-hour USB-C fast-charge playback.",
                "price" to 2499L,
                "oldPrice" to 3999L,
                "rating" to 4.6,
                "reviewCount" to 96L,
                "etaText" to "Free delivery in 2 days",
                "status" to "Listed",
                "imageKey" to "prod_headphones",
                "variants" to listOf("Graphite", "Sandstone"),
                "createdAt" to ts,
                "updatedAt" to ts
            ),
            "seed_chrono_band" to mapOf(
                "ownerId" to ownerId,
                "name" to "PulseFit Minimalist Band",
                "brand" to "AETHER",
                "category" to "Accessories",
                "description" to "Ultra-light fluoroelastomer magnetic sport loop engineered for all-day breathability and quick-release swap.",
                "price" to 899L,
                "oldPrice" to 1499L,
                "rating" to 4.5,
                "reviewCount" to 84L,
                "etaText" to "Delivery in 2–3 days",
                "status" to "Listed",
                "imageKey" to "prod_watch",
                "variants" to listOf("42mm Slate", "46mm Midnight"),
                "createdAt" to ts,
                "updatedAt" to ts
            )
        )
    }

    companion object {
        const val ADMIN_EMAIL = "priyanshuh501@gmail.com"
    }
}
