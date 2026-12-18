package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class SortOption(val label: String) {
    DEFAULT("Sort"),
    PRICE_LOW("দাম: কম → বেশি"),
    PRICE_HIGH("দাম: বেশি → কম")
}

enum class OrderStatus(val label: String) {
    PENDING("Pending"),
    CONFIRMED("Confirmed"),
    PACKED("Packed"),
    SHIPPED("Shipped"),
    DELIVERED("Delivered"),
    CANCELLED("Cancelled");

    companion object {
        fun fromRaw(raw: String): OrderStatus =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
                ?: PENDING
    }
}

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val name: String = "",
    val brand: String = "",
    val category: String = "",
    val description: String = "",
    val price: Long = 0L,
    val oldPrice: Long = 0L,
    val rating: Double = 4.6,
    val reviewCount: Long = 0L,
    val etaText: String = "Free delivery by Tomorrow",
    val status: String = "Listed",
    val imageKey: String = "",
    val photoUri: String? = null,
    val variants: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val discountPercent: Int
        get() = if (oldPrice > price && oldPrice > 0L) {
            (((oldPrice - price).toDouble() / oldPrice.toDouble()) * 100.0).toInt()
        } else 0
}

@Keep
@IgnoreExtraProperties
data class WishlistEntry(
    @DocumentId val id: String = "",
    val productId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CartItem(
    @DocumentId val id: String = "",
    val productId: String = "",
    val productName: String = "",
    val brand: String = "",
    val variant: String = "",
    val unitPrice: Long = 0L,
    val imageKey: String = "",
    val photoUri: String? = null,
    val quantity: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Order(
    @DocumentId val id: String = "",
    val userId: String = "",
    val customerName: String = "",
    val phone: String = "",
    val address: String = "",
    val paymentMethod: String = "COD",
    val upiRef: String? = null,
    val couponCode: String? = null,
    val subtotal: Long = 0L,
    val discount: Long = 0L,
    val deliveryFee: Long = 0L,
    val total: Long = 0L,
    val status: String = "Pending",
    val itemCount: Long = 1L,
    val itemsSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OrderItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val productId: String = "",
    val productName: String = "",
    val variant: String = "",
    val unitPrice: Long = 0L,
    val quantity: Long = 1L,
    val imageKey: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StoreConfig(
    @DocumentId val id: String = "main",
    val shopName: String = "Premium Hub",
    val tagline: String = "Curated Lifestyle & Tech • India",
    val tickerText: String = "✨ Welcome to Premium Hub • Free Express Delivery above ₹499 | Code: PREMIUM10",
    val heroBadge: String = "★ VERIFIED PREMIUM STORE",
    val heroTitle: String = "Signature Collection 2026",
    val heroDesc: String = "প্রিমিয়াম কোয়ালিটি প্রোডাক্ট, আসল ব্র্যান্ড এবং দ্রুত হোম ডেলিভারি সারা ভারতে।",
    val upiId: String = "premiumhub@upi",
    val couponCode: String = "PREMIUM10",
    val couponDiscountPercent: Long = 10L,
    val freeDeliveryThreshold: Long = 499L,
    val deliveryFee: Long = 49L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
