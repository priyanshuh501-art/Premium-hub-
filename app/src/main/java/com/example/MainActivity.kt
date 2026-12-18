package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthScreen
import com.example.auth.signOut
import com.example.data.StoreRepository
import com.example.model.Product
import com.example.model.UiState
import com.example.ui.components.ProductDetailSheet
import com.example.ui.screens.CartScreen
import com.example.ui.screens.OrdersScreen
import com.example.ui.screens.OwnerPanelScreen
import com.example.ui.screens.ShopScreen
import com.example.ui.screens.WishlistScreen
import com.example.ui.theme.DeepObsidian
import com.example.ui.theme.GoldGlow
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.PremiumHubTheme
import com.example.ui.theme.SlateInk
import com.example.viewmodel.StoreViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PremiumHubTheme {
                AppContent()
            }
        }
    }
}

@Composable
fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedStoreApp(user = user)
        }
    }
}

@Composable
private fun AuthenticatedStoreApp(user: FirebaseUser) {
    val uid = user.uid
    val isAdmin = remember(user.uid, user.email, user.isEmailVerified) {
        user.isEmailVerified && user.email.equals(StoreRepository.ADMIN_EMAIL, ignoreCase = true)
    }

    val viewModel: StoreViewModel = viewModel(
        key = uid,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val repo = StoreRepository(db)
                StoreViewModel(
                    repository = repo,
                    currentUserId = uid,
                    isAdmin = isAdmin,
                    userDisplayName = user.displayName ?: "Valued Customer",
                    userEmail = user.email ?: ""
                )
            }
        }
    )

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.toastMessages.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val storeConfig by viewModel.storeConfig.collectAsStateWithLifecycle()
    val productsState by viewModel.productsState.collectAsStateWithLifecycle()
    val filteredProductsState by viewModel.filteredProducts.collectAsStateWithLifecycle()
    val adminProductsState by viewModel.adminProductsState.collectAsStateWithLifecycle()
    val wishlistIds by viewModel.wishlistIds.collectAsStateWithLifecycle()
    val cartItems by viewModel.cartItems.collectAsStateWithLifecycle()
    val userOrdersState by viewModel.userOrdersState.collectAsStateWithLifecycle()
    val adminOrdersState by viewModel.adminOrdersState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val sortOption by viewModel.sortOption.collectAsStateWithLifecycle()
    val appliedCoupon by viewModel.appliedCoupon.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var selectedProduct by remember { mutableStateOf<Product?>(null) }
    var showOwnerPanel by rememberSaveable { mutableStateOf(false) }
    var isOwnerPinUnlocked by rememberSaveable { mutableStateOf(false) }
    var showAccountMenu by remember { mutableStateOf(false) }

    if (currentTab != 0 && !showOwnerPanel && selectedProduct == null) {
        BackHandler { currentTab = 0 }
    }

    val allListedProducts = (productsState as? UiState.Success)?.data ?: emptyList()
    val cartCount = remember(cartItems) { cartItems.sumOf { it.quantity }.toInt() }

    if (showOwnerPanel) {
        OwnerPanelScreen(
            isAdmin = viewModel.isAdmin,
            userEmail = viewModel.userEmail,
            isPinUnlocked = isOwnerPinUnlocked,
            onPinUnlocked = { isOwnerPinUnlocked = true },
            productsState = adminProductsState,
            ordersState = adminOrdersState,
            storeConfig = storeConfig,
            isBusy = isBusy,
            onSaveProduct = { prod, done -> viewModel.saveProduct(prod, done) },
            onToggleProductStatus = viewModel::toggleProductStatus,
            onDeleteProduct = viewModel::deleteProduct,
            onUpdateOrderStatus = viewModel::updateOrderStatus,
            onSaveStoreConfig = { cfg -> viewModel.saveStoreConfig(cfg) },
            onClose = { showOwnerPanel = false }
        )
        return
    }

    val navItems = listOf(
        Triple(stringResource(R.string.nav_shop), Icons.Filled.Storefront, Icons.Outlined.Storefront),
        Triple(stringResource(R.string.nav_wishlist), Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder),
        Triple(stringResource(R.string.nav_cart), Icons.Filled.ShoppingCart, Icons.Outlined.ShoppingCart),
        Triple(stringResource(R.string.nav_orders), Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong)
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .statusBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF111827))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = storeConfig.tickerText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFACC15),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clickable { currentTab = 0 }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(listOf(MidnightSlate, SlateInk)))
                                    .border(1.dp, GoldGlow.copy(alpha = 0.4f), RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stringResource(R.string.brand_initials),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = GoldGlow
                                )
                            }
                            Column {
                                Text(
                                    text = storeConfig.shopName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = storeConfig.tagline,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { showOwnerPanel = true }
                                    .testTag("owner_access_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.owner_button_label),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }

                            Box {
                                IconButton(
                                    onClick = { showAccountMenu = true },
                                    modifier = Modifier.testTag("account_menu_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = "Account menu"
                                    )
                                }
                                DropdownMenu(
                                    expanded = showAccountMenu,
                                    onDismissRequest = { showAccountMenu = false }
                                ) {
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = viewModel.userDisplayName,
                                                    style = MaterialTheme.typography.titleSmall
                                                )
                                                Text(
                                                    text = viewModel.userEmail,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = { showAccountMenu = false }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.sign_out)) },
                                        leadingIcon = {
                                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                                        },
                                        onClick = {
                                            showAccountMenu = false
                                            signOut(credentialManager, scope)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        navItems.forEachIndexed { idx, (label, filledIcon, outlinedIcon) ->
                            val selected = currentTab == idx
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = idx },
                                icon = {
                                    if (idx == 2 && cartCount > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text("$cartCount") } }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) filledIcon else outlinedIcon,
                                                contentDescription = label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) filledIcon else outlinedIcon,
                                            contentDescription = label
                                        )
                                    }
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_tab_$label")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(MaterialTheme.colorScheme.background)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        navItems.forEachIndexed { idx, (label, filledIcon, outlinedIcon) ->
                            val selected = currentTab == idx
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = idx },
                                icon = {
                                    if (idx == 2 && cartCount > 0) {
                                        BadgedBox(
                                            badge = { Badge { Text("$cartCount") } }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) filledIcon else outlinedIcon,
                                                contentDescription = label
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = if (selected) filledIcon else outlinedIcon,
                                            contentDescription = label
                                        )
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    when (currentTab) {
                        0 -> ShopScreen(
                            config = storeConfig,
                            productsState = filteredProductsState,
                            allListedProducts = allListedProducts,
                            wishlistIds = wishlistIds,
                            searchQuery = searchQuery,
                            selectedCategory = selectedCategory,
                            sortOption = sortOption,
                            onSearchQueryChange = viewModel::updateSearchQuery,
                            onSelectCategory = viewModel::selectCategory,
                            onSelectSortOption = viewModel::selectSortOption,
                            onToggleWishlist = viewModel::toggleWishlist,
                            onOpenProductDetail = { selectedProduct = it },
                            onQuickAdd = { prod ->
                                viewModel.addToCart(prod, prod.variants.firstOrNull() ?: "Standard")
                            }
                        )

                        1 -> WishlistScreen(
                            allProducts = allListedProducts,
                            wishlistIds = wishlistIds,
                            onToggleWishlist = viewModel::toggleWishlist,
                            onOpenProductDetail = { selectedProduct = it },
                            onQuickAdd = { prod ->
                                viewModel.addToCart(prod, prod.variants.firstOrNull() ?: "Standard")
                            },
                            onBrowseShop = { currentTab = 0 }
                        )

                        2 -> CartScreen(
                            cartItems = cartItems,
                            config = storeConfig,
                            appliedCoupon = appliedCoupon,
                            defaultName = viewModel.userDisplayName,
                            isBusy = isBusy,
                            onUpdateQty = viewModel::updateCartQuantity,
                            onApplyCoupon = viewModel::applyCoupon,
                            onClearCoupon = viewModel::clearCoupon,
                            onPlaceOrder = { name, phone, addr, method, upiRef ->
                                viewModel.placeOrder(
                                    customerName = name,
                                    phone = phone,
                                    address = addr,
                                    paymentMethod = method,
                                    upiRef = upiRef,
                                    onOrderPlaced = { currentTab = 3 }
                                )
                            },
                            onBrowseShop = { currentTab = 0 }
                        )

                        3 -> OrdersScreen(
                            ordersState = userOrdersState,
                            onCancelPendingOrder = viewModel::cancelPendingOrder,
                            onBrowseShop = { currentTab = 0 }
                        )
                    }
                }
            }
        }
    }

    val activeDetail = selectedProduct
    if (activeDetail != null) {
        ProductDetailSheet(
            product = activeDetail,
            isWishlisted = wishlistIds.contains(activeDetail.id),
            onToggleWishlist = { viewModel.toggleWishlist(activeDetail.id) },
            onAddToCart = { variant ->
                viewModel.addToCart(activeDetail, variant)
                selectedProduct = null
            },
            onBuyNow = { variant ->
                viewModel.addToCart(activeDetail, variant)
                selectedProduct = null
                currentTab = 2
            },
            onDismiss = { selectedProduct = null }
        )
    }
}
