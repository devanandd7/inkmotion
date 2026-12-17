package com.primadex.drawingandstory.billing

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import com.primadex.drawingandstory.BuildConfig
import com.primadex.drawingandstory.auth.SupabaseAuthManager
import com.revenuecat.purchases.LogLevel
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.ProductType
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.getOfferingsWith
import com.revenuecat.purchases.getProductsWith
import com.revenuecat.purchases.logInWith
import com.revenuecat.purchases.logOutWith
import com.revenuecat.purchases.models.StoreProduct
import com.revenuecat.purchases.purchaseWith
import com.revenuecat.purchases.restorePurchasesWith
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BillingUiState(
    val sdkConfigured: Boolean = false,
    val loadingCatalog: Boolean = false,
    val purchasingPlanId: String? = null,
    val restoring: Boolean = false,
    val livePrices: Map<String, String> = emptyMap(),
    val loadedProductIds: Set<String> = emptySet(),
    val statusMessage: String? = null,
    val isError: Boolean = false
)

sealed class BillingCatalogEntry {
    abstract val productId: String
    abstract val formattedPrice: String

    data class OfferingPackage(
        override val productId: String,
        override val formattedPrice: String,
        val rcPackage: Package
    ) : BillingCatalogEntry()

    data class DirectProduct(
        override val productId: String,
        override val formattedPrice: String,
        val storeProduct: StoreProduct
    ) : BillingCatalogEntry()
}

/**
 * Manages RevenueCat + Google Play Billing lifecycle and purchase execution.
 *
 * Step 1 safety:
 * - If `REVENUECAT_ANDROID_API_KEY` is blank (before Play Console + RevenueCat setup in Step 2),
 *   all methods fail gracefully without crashing while still declaring `com.android.vending.BILLING`
 *   in the APK/AAB manifest for Play Console Internal Testing upload.
 */
object BillingManager {

    private const val TAG = "InkMotionBilling"

    val PLAN_PRODUCT_IDS = listOf(
        "inkmotion_pack_15m",
        "inkmotion_pack_35m",
        "inkmotion_pack_60m"
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(BillingUiState())
    val state: StateFlow<BillingUiState> = _state.asStateFlow()

    private val catalog = mutableMapOf<String, BillingCatalogEntry>()
    private var appContext: Context? = null
    private var lastSyncedUserId: String? = null
    private var walletSyncJob: Job? = null

    fun init(context: Context, initialAppUserId: String? = null) {
        val ctx = context.applicationContext
        appContext = ctx

        val apiKey = BuildConfig.REVENUECAT_ANDROID_API_KEY.trim()
        if (apiKey.isBlank()) {
            _state.update {
                it.copy(
                    sdkConfigured = false,
                    statusMessage = "Play Store billing awaits REVENUECAT_ANDROID_API_KEY (Step 2 setup)."
                )
            }
            return
        }

        if (Purchases.isConfigured) {
            _state.update { it.copy(sdkConfigured = true) }
            if (!initialAppUserId.isNullOrBlank()) {
                onUserSignedIn(initialAppUserId)
            }
            return
        }

        try {
            Purchases.logLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.WARN
            val builder = PurchasesConfiguration.Builder(ctx, apiKey)
            if (!initialAppUserId.isNullOrBlank()) {
                builder.appUserID(initialAppUserId)
                lastSyncedUserId = initialAppUserId
            }
            Purchases.configure(builder.build())
            _state.update { it.copy(sdkConfigured = true, statusMessage = null, isError = false) }
            refreshCatalog()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to configure RevenueCat", t)
            _state.update {
                it.copy(
                    sdkConfigured = false,
                    isError = true,
                    statusMessage = "Billing init failed: ${t.message ?: "unknown error"}"
                )
            }
        }
    }

    fun onUserSignedIn(supabaseUserId: String) {
        if (supabaseUserId.isBlank()) return
        if (!Purchases.isConfigured) {
            appContext?.let { init(it, initialAppUserId = supabaseUserId) }
            return
        }
        if (lastSyncedUserId == supabaseUserId) return

        Purchases.sharedInstance.logInWith(
            appUserID = supabaseUserId,
            onError = { error ->
                Log.w(TAG, "RevenueCat logIn failed: ${error.message}")
            },
            onSuccess = { _, _ ->
                lastSyncedUserId = supabaseUserId
                refreshCatalog()
            }
        )
    }

    fun onUserSignedOut() {
        lastSyncedUserId = null
        if (!Purchases.isConfigured) return
        Purchases.sharedInstance.logOutWith(
            onError = { error ->
                Log.w(TAG, "RevenueCat logOut failed: ${error.message}")
            },
            onSuccess = {
                Log.d(TAG, "RevenueCat reset to anonymous user")
            }
        )
    }

    fun refreshCatalog() {
        if (!Purchases.isConfigured) return
        _state.update { it.copy(loadingCatalog = true) }

        Purchases.sharedInstance.getOfferingsWith(
            onError = { error ->
                Log.w(TAG, "getOfferings failed (${error.message}), falling back to direct SKU query")
                fetchDirectStoreProducts()
            },
            onSuccess = { offerings ->
                val packages = offerings.current?.availablePackages.orEmpty()
                if (packages.isNotEmpty()) {
                    synchronized(catalog) {
                        packages.forEach { pkg ->
                            val baseId = normalizeProductId(pkg.product.id)
                            val price = pkg.product.price.formatted
                            catalog[baseId] = BillingCatalogEntry.OfferingPackage(
                                productId = baseId,
                                formattedPrice = price,
                                rcPackage = pkg
                            )
                        }
                    }
                    publishCatalogSnapshot()
                }
                // Also query missing SKUs directly (e.g. consumable credit packs not in default Offering).
                fetchDirectStoreProducts()
            }
        )
    }

    private fun fetchDirectStoreProducts() {
        if (!Purchases.isConfigured) {
            _state.update { it.copy(loadingCatalog = false) }
            return
        }
        Purchases.sharedInstance.getProductsWith(
            productIds = PLAN_PRODUCT_IDS,
            type = ProductType.INAPP,
            onError = { error ->
                Log.w(TAG, "INAPP getProducts failed: ${error.message}")
                fetchSubscriptionFallbackProducts()
            },
            onGetStoreProducts = { inAppProducts ->
                synchronized(catalog) {
                    inAppProducts.forEach { product ->
                        val baseId = normalizeProductId(product.id)
                        if (catalog[baseId] !is BillingCatalogEntry.OfferingPackage) {
                            catalog[baseId] = BillingCatalogEntry.DirectProduct(
                                productId = baseId,
                                formattedPrice = product.price.formatted,
                                storeProduct = product
                            )
                        }
                    }
                }
                fetchSubscriptionFallbackProducts()
            }
        )
    }

    private fun fetchSubscriptionFallbackProducts() {
        val missingIds = synchronized(catalog) {
            PLAN_PRODUCT_IDS.filter { !catalog.containsKey(it) }
        }
        if (missingIds.isEmpty() || !Purchases.isConfigured) {
            publishCatalogSnapshot()
            _state.update { it.copy(loadingCatalog = false) }
            return
        }

        Purchases.sharedInstance.getProductsWith(
            productIds = missingIds,
            type = ProductType.SUBS,
            onError = { error ->
                Log.w(TAG, "SUBS getProducts fallback failed: ${error.message}")
                publishCatalogSnapshot()
                _state.update { it.copy(loadingCatalog = false) }
            },
            onGetStoreProducts = { subsProducts ->
                synchronized(catalog) {
                    subsProducts.forEach { product ->
                        val baseId = normalizeProductId(product.id)
                        if (!catalog.containsKey(baseId)) {
                            catalog[baseId] = BillingCatalogEntry.DirectProduct(
                                productId = baseId,
                                formattedPrice = product.price.formatted,
                                storeProduct = product
                            )
                        }
                    }
                }
                publishCatalogSnapshot()
                _state.update { it.copy(loadingCatalog = false) }
            }
        )
    }

    private fun publishCatalogSnapshot() {
        val (prices, ids) = synchronized(catalog) {
            catalog.mapValues { it.value.formattedPrice } to catalog.keys.toSet()
        }
        _state.update {
            it.copy(
                livePrices = prices,
                loadedProductIds = ids
            )
        }
    }

    fun purchasePlan(
        context: Context,
        planId: String,
        displayDuration: String,
        fallbackPriceInr: Int
    ) {
        // Single active billing operation at a time — prevents double checkout conflicts.
        if (_state.value.purchasingPlanId != null || _state.value.restoring) return
        val apiKey = BuildConfig.REVENUECAT_ANDROID_API_KEY.trim()
        if (apiKey.isBlank() || !Purchases.isConfigured) {
            _state.update {
                it.copy(
                    isError = false,
                    statusMessage = "$displayDuration Pack (₹$fallbackPriceInr) SDK ready — upload .aab to Play Console & set REVENUECAT_ANDROID_API_KEY to enable live UPI checkout."
                )
            }
            return
        }

        val activity = context.findActivity()
        if (activity == null) {
            _state.update {
                it.copy(
                    isError = true,
                    statusMessage = "Unable to attach Play Store billing sheet to current screen."
                )
            }
            return
        }

        val currentUserId = SupabaseAuthManager.state.value.user?.id
        if (currentUserId.isNullOrBlank()) {
            _state.update {
                it.copy(
                    isError = true,
                    statusMessage = "Please sign in first so your subscription links to your account."
                )
            }
            return
        }

        // Guarantee RevenueCat is bound to this Supabase UUID before opening Google Play checkout.
        val currentRcUser = runCatching { Purchases.sharedInstance.appUserID }.getOrNull()
        if (lastSyncedUserId != currentUserId || currentRcUser != currentUserId) {
            _state.update {
                it.copy(
                    purchasingPlanId = planId,
                    isError = false,
                    statusMessage = "Verifying account session..."
                )
            }
            Purchases.sharedInstance.logInWith(
                appUserID = currentUserId,
                onError = { err ->
                    _state.update {
                        it.copy(
                            purchasingPlanId = null,
                            isError = true,
                            statusMessage = "Account billing sync failed (${err.message}). Check internet and retry."
                        )
                    }
                },
                onSuccess = { _, _ ->
                    lastSyncedUserId = currentUserId
                    proceedPurchaseWithCatalog(activity, context.applicationContext, planId, displayDuration)
                }
            )
            return
        }

        proceedPurchaseWithCatalog(activity, context.applicationContext, planId, displayDuration)
    }

    private fun proceedPurchaseWithCatalog(
        activity: Activity,
        appCtx: Context,
        planId: String,
        displayDuration: String
    ) {
        val entry = synchronized(catalog) { catalog[planId] }
        if (entry != null) {
            launchPurchase(activity, appCtx, planId, displayDuration, entry)
            return
        }

        // Catalog entry not cached yet — query Play Store specifically for this SKU right now.
        _state.update {
            it.copy(
                purchasingPlanId = planId,
                isError = false,
                statusMessage = "Connecting to Google Play..."
            )
        }
        Purchases.sharedInstance.getProductsWith(
            productIds = listOf(planId),
            type = ProductType.INAPP,
            onError = { error ->
                _state.update {
                    it.copy(
                        purchasingPlanId = null,
                        isError = true,
                        statusMessage = "Play Store product '$planId' unavailable (${error.message}). Upload build to Play Console Internal Testing first."
                    )
                }
            },
            onGetStoreProducts = { products ->
                val product = products.firstOrNull { normalizeProductId(it.id) == planId }
                if (product == null) {
                    // Try subscription lookup once before reporting not configured in Play Console.
                    Purchases.sharedInstance.getProductsWith(
                        productIds = listOf(planId),
                        type = ProductType.SUBS,
                        onError = { subErr ->
                            _state.update {
                                it.copy(
                                    purchasingPlanId = null,
                                    isError = true,
                                    statusMessage = "Play product '$planId' not published yet (${subErr.message})."
                                )
                            }
                        },
                        onGetStoreProducts = { subProducts ->
                            val subProduct = subProducts.firstOrNull { normalizeProductId(it.id) == planId }
                            if (subProduct == null) {
                                _state.update {
                                    it.copy(
                                        purchasingPlanId = null,
                                        isError = true,
                                        statusMessage = "Play Console product '$planId' not found. Add it under Monetize > Products in Play Console."
                                    )
                                }
                            } else {
                                val direct = BillingCatalogEntry.DirectProduct(
                                    productId = planId,
                                    formattedPrice = subProduct.price.formatted,
                                    storeProduct = subProduct
                                )
                                synchronized(catalog) { catalog[planId] = direct }
                                publishCatalogSnapshot()
                                launchPurchase(activity, appCtx, planId, displayDuration, direct)
                            }
                        }
                    )
                } else {
                    val direct = BillingCatalogEntry.DirectProduct(
                        productId = planId,
                        formattedPrice = product.price.formatted,
                        storeProduct = product
                    )
                    synchronized(catalog) { catalog[planId] = direct }
                    publishCatalogSnapshot()
                    launchPurchase(activity, appCtx, planId, displayDuration, direct)
                }
            }
        )
    }

    private fun launchPurchase(
        activity: Activity,
        appCtx: Context,
        planId: String,
        displayDuration: String,
        entry: BillingCatalogEntry
    ) {
        val params = when (entry) {
            is BillingCatalogEntry.OfferingPackage -> PurchaseParams.Builder(activity, entry.rcPackage).build()
            is BillingCatalogEntry.DirectProduct -> PurchaseParams.Builder(activity, entry.storeProduct).build()
        }

        _state.update {
            it.copy(
                purchasingPlanId = planId,
                isError = false,
                statusMessage = "Opening Google Play checkout for $displayDuration..."
            )
        }

        Purchases.sharedInstance.purchaseWith(
            purchaseParams = params,
            onError = { error, userCancelled ->
                _state.update {
                    it.copy(
                        purchasingPlanId = null,
                        isError = !userCancelled,
                        statusMessage = if (userCancelled) {
                            "Purchase cancelled."
                        } else {
                            "Play purchase failed: ${error.message}"
                        }
                    )
                }
            },
            onSuccess = { _, _ ->
                _state.update {
                    it.copy(
                        purchasingPlanId = null,
                        isError = false,
                        statusMessage = "Payment confirmed! Adding $displayDuration to your InkMotion wallet..."
                    )
                }
                syncWalletAfterPurchase(appCtx, displayDuration)
            }
        )
    }

    fun restorePurchases(context: Context) {
        if (_state.value.restoring || _state.value.purchasingPlanId != null) return
        if (BuildConfig.REVENUECAT_ANDROID_API_KEY.trim().isBlank() || !Purchases.isConfigured) {
            _state.update {
                it.copy(
                    isError = false,
                    statusMessage = "Play Store restore becomes active once REVENUECAT_ANDROID_API_KEY is configured."
                )
            }
            return
        }
        _state.update { it.copy(restoring = true, isError = false, statusMessage = null) }
        Purchases.sharedInstance.restorePurchasesWith(
            onError = { error ->
                _state.update {
                    it.copy(
                        restoring = false,
                        isError = true,
                        statusMessage = "Restore failed: ${error.message}"
                    )
                }
            },
            onSuccess = {
                _state.update {
                    it.copy(
                        restoring = false,
                        isError = false,
                        statusMessage = "Play Store purchases synced. Refreshing InkMotion wallet..."
                    )
                }
                syncWalletAfterPurchase(context.applicationContext, "restored quota")
            }
        )
    }

    fun clearStatus() {
        _state.update { it.copy(statusMessage = null, isError = false) }
    }

    private fun syncWalletAfterPurchase(appCtx: Context, label: String) {
        val walletBefore = SupabaseAuthManager.state.value.wallet
        val beforeLifetime = walletBefore?.lifetimeSecondsGranted ?: 0L
        val beforeSeconds = walletBefore?.secondsBalance ?: 0L
        // Cancel any previous polling loop so only one wallet-sync state machine runs.
        walletSyncJob?.cancel()
        walletSyncJob = scope.launch {
            val maxAttempts = 18
            repeat(maxAttempts) { attempt ->
                if (attempt > 0) delay(1000L)
                val outcome = SupabaseAuthManager.syncBillingAndRefreshWallet(appCtx)
                if (outcome == null) return@repeat
                val lifetimeIncreased = walletBefore != null && outcome.lifetimeSecondsGranted > beforeLifetime
                val balanceIncreased = outcome.secondsBalance > beforeSeconds
                val credited = outcome.grantedCount > 0 || lifetimeIncreased || balanceIncreased
                if (credited) {
                    val addedSeconds = when {
                        lifetimeIncreased -> outcome.lifetimeSecondsGranted - beforeLifetime
                        balanceIncreased -> outcome.secondsBalance - beforeSeconds
                        else -> 0L
                    }
                    val addedLabel = if (addedSeconds > 0L) "+${addedSeconds}s" else "Seconds"
                    _state.update {
                        it.copy(
                            isError = false,
                            statusMessage = "✅ Payment verified! $addedLabel added to your wallet — Cloud DeepSeek ab turant use kar sakte ho."
                        )
                    }
                    return@launch
                }
            }
            _state.update {
                it.copy(
                    isError = false,
                    statusMessage = "Payment received by Google Play. Wallet credit ho raha hai — 5-10 seconds baad 'Refresh' tap karo."
                )
            }
        }
    }

    private fun normalizeProductId(rawId: String): String = rawId.substringBefore(":")

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
