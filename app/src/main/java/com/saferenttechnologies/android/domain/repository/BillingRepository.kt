package com.saferenttechnologies.android.domain.repository

import com.saferenttechnologies.android.domain.model.AppResult
import com.saferenttechnologies.android.domain.model.BillingCatalog
import com.saferenttechnologies.android.domain.model.BillingCheckout
import com.saferenttechnologies.android.domain.model.BillingHistoryPage
import com.saferenttechnologies.android.domain.model.BillingMe
import com.saferenttechnologies.android.domain.model.BillingOrderStatus
import com.saferenttechnologies.android.domain.model.BillingQuote
import com.saferenttechnologies.android.domain.model.BillingRedeemResult
import com.saferenttechnologies.android.domain.model.BillingReferral
import com.saferenttechnologies.android.domain.model.BillingRequest

interface BillingRepository {
    suspend fun me(): AppResult<BillingMe>
    suspend fun plans(): AppResult<BillingCatalog>
    suspend fun quote(request: BillingRequest): AppResult<BillingQuote>
    /** [idempotencyKey]: one UUID per "Pay" tap, reused on retry. */
    suspend fun checkout(request: BillingRequest, idempotencyKey: String): AppResult<BillingCheckout>
    suspend fun verify(orderId: String, paymentId: String, gatewayOrderId: String, signature: String): AppResult<BillingOrderStatus>
    suspend fun order(orderId: String): AppResult<BillingOrderStatus>
    suspend fun history(page: Int): AppResult<BillingHistoryPage>
    suspend fun invoicePdf(invoiceId: String): AppResult<ByteArray>
    suspend fun redeem(code: String): AppResult<BillingRedeemResult>
    suspend fun referral(): AppResult<BillingReferral>
    suspend fun applyReferral(code: String): AppResult<Int>
    suspend fun cancel(family: String): AppResult<BillingMe>
    suspend fun resume(family: String): AppResult<BillingMe>
    suspend fun scheduleChange(family: String, planCode: String?): AppResult<BillingMe>
    suspend fun renewFreeListing(): AppResult<BillingMe>
    suspend fun saveGstin(gstin: String?): AppResult<BillingMe>

    // ---- Google Play ----
    suspend fun googleIntent(planCode: String, months: Int): AppResult<com.saferenttechnologies.android.domain.model.GooglePlayIntent>
    /** Success(true) = 202 pending (Google confirms later); Success(false) = plan on. */
    suspend fun googleVerify(purchaseToken: String, productId: String, orderId: String?): AppResult<Boolean>
    suspend fun googleAlternative(orderId: String, externalTransactionToken: String): AppResult<BillingCheckout>
}
