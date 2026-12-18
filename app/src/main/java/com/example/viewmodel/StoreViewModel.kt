package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.StoreRepository
import com.example.model.CartItem
import com.example.model.Order
import com.example.model.OrderStatus
import com.example.model.Product
import com.example.model.SortOption
import com.example.model.StoreConfig
import com.example.model.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StoreViewModel(
    private val repository: StoreRepository,
    val currentUserId: String,
    val isAdmin: Boolean,
    val userDisplayName: String,
    val userEmail: String
) : ViewModel() {

    private val _toastMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastMessages = _toastMessages.asSharedFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedCategory = MutableStateFlow("All")
    val selectedCategory: StateFlow<String> = _selectedCategory.asStateFlow()

    private val _sortOption = MutableStateFlow(SortOption.DEFAULT)
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _appliedCoupon = MutableStateFlow<String?>(null)
    val appliedCoupon: StateFlow<String?> = _appliedCoupon.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    val storeConfig: StateFlow<StoreConfig> = repository.observeStoreConfig()
        .catch { error ->
            unwrapFirestoreOrThrow(error, "Error observing store config")
            emit(StoreConfig())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = StoreConfig()
        )

    val productsState: StateFlow<UiState<List<Product>>> = repository.observeListedProducts()
        .map<List<Product>, UiState<List<Product>>> { UiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error, "Error observing products")
            emit(UiState.Error(root.message ?: "Failed to load catalog"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val adminProductsState: StateFlow<UiState<List<Product>>> =
        if (isAdmin) {
            repository.observeAllProductsForAdmin()
                .map<List<Product>, UiState<List<Product>>> { UiState.Success(it) }
                .catch { error ->
                    val root = unwrapFirestoreOrThrow(error, "Error observing admin products")
                    emit(UiState.Error(root.message ?: "Failed to load inventory"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            MutableStateFlow<UiState<List<Product>>>(UiState.Success(emptyList())).asStateFlow()
        }

    val wishlistIds: StateFlow<Set<String>> = repository.observeWishlist(currentUserId)
        .catch { error ->
            unwrapFirestoreOrThrow(error, "Error observing wishlist")
            emit(emptySet())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptySet()
        )

    val cartItems: StateFlow<List<CartItem>> = repository.observeCart(currentUserId)
        .catch { error ->
            unwrapFirestoreOrThrow(error, "Error observing cart")
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val userOrdersState: StateFlow<UiState<List<Order>>> = repository.observeUserOrders(currentUserId)
        .map<List<Order>, UiState<List<Order>>> { UiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error, "Error observing user orders")
            emit(UiState.Error(root.message ?: "Failed to load orders"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val adminOrdersState: StateFlow<UiState<List<Order>>> =
        if (isAdmin) {
            repository.observeAllOrdersForAdmin()
                .map<List<Order>, UiState<List<Order>>> { UiState.Success(it) }
                .catch { error ->
                    val root = unwrapFirestoreOrThrow(error, "Error observing admin orders")
                    emit(UiState.Error(root.message ?: "Failed to load store orders"))
                }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                    initialValue = UiState.Loading
                )
        } else {
            MutableStateFlow<UiState<List<Order>>>(UiState.Success(emptyList())).asStateFlow()
        }

    val filteredProducts: StateFlow<UiState<List<Product>>> = combine(
        productsState,
        _searchQuery,
        _selectedCategory,
        _sortOption
    ) { state, query, category, sort ->
        when (state) {
            is UiState.Loading -> UiState.Loading
            is UiState.Error -> state
            is UiState.Success -> {
                val q = query.trim().lowercase()
                val filtered = state.data.filter { prod ->
                    val catMatch = category == "All" || prod.category.equals(category, ignoreCase = true)
                    val queryMatch = q.isEmpty() ||
                        prod.name.lowercase().contains(q) ||
                        prod.brand.lowercase().contains(q) ||
                        prod.category.lowercase().contains(q)
                    catMatch && queryMatch
                }
                val sorted = when (sort) {
                    SortOption.DEFAULT -> filtered
                    SortOption.PRICE_LOW -> filtered.sortedBy { it.price }
                    SortOption.PRICE_HIGH -> filtered.sortedByDescending { it.price }
                }
                UiState.Success(sorted)
            }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = UiState.Loading
    )

    init {
        if (isAdmin) {
            viewModelScope.launch {
                repository.seedInitialStoreIfEmpty()
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectCategory(category: String) {
        _selectedCategory.value = category
    }

    fun selectSortOption(option: SortOption) {
        _sortOption.value = option
    }

    fun applyCoupon(codeInput: String) {
        val cleaned = codeInput.trim().uppercase()
        val cfg = storeConfig.value
        if (cleaned.isEmpty()) {
            _appliedCoupon.value = null
            emitToast("Coupon cleared")
            return
        }
        if (cfg.couponCode.isNotBlank() && cleaned == cfg.couponCode.uppercase()) {
            _appliedCoupon.value = cleaned
            emitToast("🎉 ${cfg.couponDiscountPercent}% discount applied with $cleaned")
        } else {
            _appliedCoupon.value = null
            emitToast("Invalid coupon code")
        }
    }

    fun clearCoupon() {
        _appliedCoupon.value = null
    }

    fun toggleWishlist(productId: String) {
        val currentlyWishlisted = wishlistIds.value.contains(productId)
        viewModelScope.launch {
            repository.toggleWishlist(currentUserId, productId, currentlyWishlisted)
                .onSuccess {
                    emitToast(if (currentlyWishlisted) "Removed from Wishlist" else "Saved to Wishlist ❤️")
                }
                .onFailure {
                    emitToast(it.localizedMessage ?: "Couldn't update wishlist")
                }
        }
    }

    fun addToCart(product: Product, variant: String, qty: Int = 1) {
        viewModelScope.launch {
            repository.addToCart(currentUserId, product, variant, qty)
                .onSuccess {
                    emitToast("Added ${product.name} to Cart 🛒")
                }
                .onFailure {
                    emitToast(it.localizedMessage ?: "Couldn't add to cart")
                }
        }
    }

    fun updateCartQuantity(cartItemId: String, newQty: Int) {
        viewModelScope.launch {
            repository.updateCartQuantity(currentUserId, cartItemId, newQty)
                .onFailure {
                    emitToast(it.localizedMessage ?: "Couldn't update quantity")
                }
        }
    }

    fun placeOrder(
        customerName: String,
        phone: String,
        address: String,
        paymentMethod: String,
        upiRef: String?,
        onOrderPlaced: (String) -> Unit
    ) {
        val items = cartItems.value
        if (items.isEmpty()) {
            emitToast("Your cart is empty")
            return
        }
        val cfg = storeConfig.value
        val subtotal = items.sumOf { it.unitPrice * it.quantity }
        val coupon = _appliedCoupon.value
        val discount = if (coupon != null && coupon == cfg.couponCode.uppercase()) {
            (subtotal * cfg.couponDiscountPercent) / 100L
        } else 0L
        val afterDiscount = (subtotal - discount).coerceAtLeast(0L)
        val delivery = if (afterDiscount >= cfg.freeDeliveryThreshold || afterDiscount == 0L) 0L else cfg.deliveryFee
        val total = afterDiscount + delivery

        viewModelScope.launch {
            _isBusy.value = true
            repository.placeOrder(
                userId = currentUserId,
                customerName = customerName,
                phone = phone,
                address = address,
                paymentMethod = paymentMethod,
                upiRef = upiRef,
                couponCode = coupon,
                subtotal = subtotal,
                discount = discount,
                deliveryFee = delivery,
                total = total,
                cartItems = items
            ).onSuccess { orderId ->
                _isBusy.value = false
                _appliedCoupon.value = null
                emitToast("✅ Order placed successfully!")
                onOrderPlaced(orderId)
            }.onFailure { err ->
                _isBusy.value = false
                emitToast(err.localizedMessage ?: "Order failed")
            }
        }
    }

    fun cancelPendingOrder(orderId: String) {
        viewModelScope.launch {
            repository.cancelPendingOrder(currentUserId, orderId)
                .onSuccess { emitToast("Order cancelled") }
                .onFailure { emitToast(it.localizedMessage ?: "Could not cancel order") }
        }
    }

    fun saveProduct(product: Product, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.saveProduct(product)
                .onSuccess {
                    _isBusy.value = false
                    emitToast(if (product.id.isBlank()) "Product added ✨" else "Product updated ✨")
                    onSuccess()
                }
                .onFailure {
                    _isBusy.value = false
                    emitToast(it.localizedMessage ?: "Failed to save product")
                }
        }
    }

    fun toggleProductStatus(product: Product) {
        viewModelScope.launch {
            repository.toggleProductStatus(product.id, product.status)
                .onSuccess {
                    val next = if (product.status == "Listed") "Hidden" else "Listed"
                    emitToast("${product.name} is now $next")
                }
                .onFailure {
                    emitToast(it.localizedMessage ?: "Failed to update status")
                }
        }
    }

    fun deleteProduct(productId: String) {
        viewModelScope.launch {
            repository.deleteProduct(productId)
                .onSuccess { emitToast("Product deleted") }
                .onFailure { emitToast(it.localizedMessage ?: "Failed to delete product") }
        }
    }

    fun updateOrderStatus(orderId: String, newStatus: OrderStatus) {
        viewModelScope.launch {
            repository.updateOrderStatus(orderId, newStatus)
                .onSuccess { emitToast("Order updated to ${newStatus.label}") }
                .onFailure { emitToast(it.localizedMessage ?: "Failed to update order") }
        }
    }

    fun saveStoreConfig(config: StoreConfig, onSuccess: () -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.saveStoreConfig(config)
                .onSuccess {
                    _isBusy.value = false
                    emitToast("Store settings saved ✨")
                    onSuccess()
                }
                .onFailure {
                    _isBusy.value = false
                    emitToast(it.localizedMessage ?: "Failed to save settings")
                }
        }
    }

    private fun emitToast(msg: String) {
        _toastMessages.tryEmit(msg)
    }

    private fun unwrapFirestoreOrThrow(error: Throwable, logMessage: String): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val rootError = firestoreError ?: error
        Log.w(TAG, logMessage, rootError)
        return rootError
    }

    private companion object {
        const val TAG = "StoreViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
