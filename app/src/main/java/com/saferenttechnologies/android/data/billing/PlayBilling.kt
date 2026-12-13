package com.saferenttechnologies.android.data.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.saferenttechnologies.android.core.log.AppLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** What happened after Google's purchase sheet / choice screen. */
sealed interface PlayEvent {
    /** Paid with Google Play (or pending: bank / UPI approval still running). */
    data class Purchased(val purchaseToken: String, val productId: String, val pending: Boolean) : PlayEvent
    /** User picked our billing (Razorpay) on Google's choice screen (India user choice billing). */
    data class AlternativeChosen(val externalTransactionToken: String) : PlayEvent
    data object Cancelled : PlayEvent
    data class Failed(val code: Int) : PlayEvent
}

/**
 * Google Play Billing for landlord plans: subscription products with prepaid base plans (one per period),
 * plus user choice billing (Google shows Play or our Razorpay). The server verifies and acknowledges every
 * purchase. Never logs tokens, order ids, product ids or prices.
 */
@Singleton
class PlayBilling @Inject constructor(
    @ApplicationContext private val context: Context,
    private val logger: AppLogger,
) {
    private val _events = MutableSharedFlow<PlayEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val events: SharedFlow<PlayEvent> = _events.asSharedFlow()

    private val details = mutableMapOf<String, ProductDetails>()
    private val connectLock = Mutex()

    private val client: BillingClient = BillingClient.newBuilder(context)
        .setListener { result, purchases -> onPurchases(result, purchases) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().enablePrepaidPlans().build())
        .enableUserChoiceBilling { choice ->
            val token = choice.externalTransactionToken
            if (token.isNotBlank()) _events.tryEmit(PlayEvent.AlternativeChosen(token)) else _events.tryEmit(PlayEvent.Failed(BillingClient.BillingResponseCode.ERROR))
        }
        .build()

    private suspend fun connected(): Boolean = connectLock.withLock {
        if (client.isReady) return@withLock true
        val done = CompletableDeferred<Boolean>()
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                done.complete(result.responseCode == BillingClient.BillingResponseCode.OK)
            }
            override fun onBillingServiceDisconnected() {
                if (!done.isCompleted) done.complete(false)
            }
        })
        val ok = withTimeoutOrNull(CONNECT_TIMEOUT_MS) { done.await() } ?: false
        if (!ok) logger.w(TAG, "play billing not available")
        ok
    }

    /** Loads the Play products (cached). Returns "productId|basePlanId" → Play's price text ("₹199.00"). */
    suspend fun prices(productIds: Collection<String>): Map<String, String> {
        val missing = productIds.toSet() - details.keys
        if (missing.isNotEmpty() && connected()) {
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(missing.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.SUBS).build() })
                .build()
            val list = suspendCancellableCoroutine { cont ->
                client.queryProductDetailsAsync(params) { result, found ->
                    cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) found.productDetailsList else emptyList())
                }
            }
            list.forEach { details[it.productId] = it }
            if (list.size < missing.size) logger.d(TAG, "play products missing=${missing.size - list.size}")
        }
        return buildMap {
            details.values.forEach { pd ->
                pd.subscriptionOfferDetails.orEmpty().filter { it.offerId == null }.forEach { o ->
                    o.pricingPhases.pricingPhaseList.firstOrNull()?.formattedPrice?.let { put(key(pd.productId, o.basePlanId), it) }
                }
            }
        }
    }

    /** Opens Google's sheet (with the choice screen when user choice billing applies). false = couldn't start. */
    suspend fun launch(activity: Activity, productId: String, basePlanId: String, obfuscatedAccountId: String): Boolean {
        if (!connected()) return false
        if (details[productId] == null) prices(listOf(productId))
        val pd = details[productId] ?: return false
        val offer = pd.subscriptionOfferDetails.orEmpty().firstOrNull { it.basePlanId == basePlanId && it.offerId == null } ?: return false
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(pd).setOfferToken(offer.offerToken).build()))
            .setObfuscatedAccountId(obfuscatedAccountId)
            .build()
        val r = client.launchBillingFlow(activity, params)
        if (r.responseCode != BillingClient.BillingResponseCode.OK) {
            logger.w(TAG, "play launch failed code=${r.responseCode}")
            return false
        }
        return true
    }

    /** Purchases the server hasn't confirmed yet (not acknowledged): e.g. the app closed during payment. */
    suspend fun unfinished(): List<PlayEvent.Purchased> {
        if (!connected()) return emptyList()
        val list = suspendCancellableCoroutine { cont ->
            client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build()) { result, purchases ->
                cont.resume(if (result.responseCode == BillingClient.BillingResponseCode.OK) purchases else emptyList())
            }
        }
        return list.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isAcknowledged }
            .mapNotNull { p -> p.products.firstOrNull()?.let { PlayEvent.Purchased(p.purchaseToken, it, pending = false) } }
    }

    private fun onPurchases(result: BillingResult, purchases: List<Purchase>?) {
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases.orEmpty().forEach { p ->
                val product = p.products.firstOrNull() ?: return@forEach
                _events.tryEmit(PlayEvent.Purchased(p.purchaseToken, product, pending = p.purchaseState == Purchase.PurchaseState.PENDING))
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> _events.tryEmit(PlayEvent.Cancelled)
            else -> {
                logger.w(TAG, "play purchase failed code=${result.responseCode}")
                _events.tryEmit(PlayEvent.Failed(result.responseCode))
            }
        }
    }

    companion object {
        private const val TAG = "SafeRent-Billing"
        private const val CONNECT_TIMEOUT_MS = 10_000L
        fun key(productId: String, basePlanId: String) = "$productId|$basePlanId"
    }
}
