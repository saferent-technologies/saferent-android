package com.saferenttechnologies.android.presentation.billing

import androidx.lifecycle.viewModelScope
import com.saferenttechnologies.android.core.mvi.MviViewModel
import com.saferenttechnologies.android.core.mvi.UiEffect
import com.saferenttechnologies.android.core.mvi.UiIntent
import com.saferenttechnologies.android.core.mvi.UiState
import com.saferenttechnologies.android.core.session.SessionEvent
import com.saferenttechnologies.android.core.session.SessionEvents
import com.saferenttechnologies.android.domain.model.AppError
import com.saferenttechnologies.android.domain.model.AppResult
import com.saferenttechnologies.android.domain.model.BillingCatalog
import com.saferenttechnologies.android.domain.model.BillingCheckout
import com.saferenttechnologies.android.domain.model.BillingHistoryItem
import com.saferenttechnologies.android.domain.model.BillingMe
import com.saferenttechnologies.android.domain.model.BillingPlan
import com.saferenttechnologies.android.domain.model.BillingQuote
import com.saferenttechnologies.android.domain.model.BillingReferral
import com.saferenttechnologies.android.domain.model.BillingRequest
import com.saferenttechnologies.android.domain.model.BillingText
import com.saferenttechnologies.android.domain.repository.BillingRepository
import com.saferenttechnologies.android.domain.repository.ReceiptFiles
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject

enum class BillingPage { HOME, PLANS, HISTORY, REFERRAL }

/** Shown after a payment / coupon: what changed. */
data class BillingSuccess(val title: String, val endsAt: String?)

data class BillingState(
    val isOpen: Boolean = false,
    /** Server config payments.inAppPlans.android (default on: Play policy). false: the app only shows plans. */
    val inAppPurchase: Boolean = true,
    /** Google Play prices: "productId|basePlanId" → "₹199.00" (from Play, what the user is charged there). */
    val storePrices: Map<String, String> = emptyMap(),
    val page: BillingPage = BillingPage.HOME,

    // ---- home (/billing/me) ----
    val me: BillingMe? = null,
    val meLoading: Boolean = false,
    val meError: String? = null,
    val actionBusy: Boolean = false,
    /** Family waiting for the "Cancel at end date" confirm dialog. */
    val askCancel: String? = null,

    // ---- plans ----
    val catalog: BillingCatalog? = null,
    val catalogError: String? = null,
    val family: String = FAMILY_RESIDENTIAL,
    val planCode: String? = null,
    /** From a 402 sheet: this plan gets the "Suggested" mark. */
    val highlightPlan: String? = null,
    val periodMonths: Int? = null,
    val couponInput: String = "",
    /** Coupon sent with quote / checkout (null = none). */
    val couponCode: String? = null,
    val couponError: String? = null,
    val quote: BillingQuote? = null,
    val quoting: Boolean = false,
    val quoteError: String? = null,
    /** details.code of a failed quote (DOWNGRADE_AT_RENEWAL → offer "Switch at renewal"; UNIT_LIMIT …). */
    val quoteErrorCode: String? = null,

    // ---- paying ----
    val paying: Boolean = false,
    val confirming: Boolean = false,
    val payError: String? = null,
    /** The open order (Razorpay can be retried while it is CREATED). */
    val checkout: BillingCheckout? = null,
    val success: BillingSuccess? = null,

    // ---- history ----
    val history: List<BillingHistoryItem> = emptyList(),
    val historyPage: Int = 0,
    val historyPages: Int = 1,
    val historyLoading: Boolean = false,
    val historyError: String? = null,
    val invoiceBusy: String? = null,

    // ---- referral ----
    val referral: BillingReferral? = null,
    val referralError: String? = null,
    val referralInput: String = "",
    val referralApplyError: String? = null,
    val referralBusy: Boolean = false,

    // ---- dialogs ----
    val redeemOpen: Boolean = false,
    val redeemInput: String = "",
    val redeemError: String? = null,
    val redeemBusy: Boolean = false,
    val gstinOpen: Boolean = false,
    val gstinInput: String = "",
    val gstinError: Boolean = false,
    val gstinBusy: Boolean = false,
) : UiState {
    val plansOfFamily: List<BillingPlan> get() = catalog?.plans?.filter { it.family == family }.orEmpty()
    val selectedPlan: BillingPlan? get() = catalog?.plans?.firstOrNull { it.code == planCode }
    /** Selected plan period when it is sold through Google Play. */
    /** Pay / prices shown: config switch on and the server sells on Android now. */
    val canBuy: Boolean get() = inAppPurchase && catalog?.sellable != false
    val playPeriod: com.saferenttechnologies.android.domain.model.BillingPeriod?
        get() = selectedPlan?.let { p -> p.period(periodMonths) ?: p.periods.firstOrNull() }?.takeIf { it.googleProductId != null && it.googleBasePlanId != null }
    /** Play price of the selected period (null until Play answers / not in Play). */
    val playPrice: String? get() = playPeriod?.let { storePrices[com.saferenttechnologies.android.data.billing.PlayBilling.key(it.googleProductId!!, it.googleBasePlanId!!)] }
    fun priceOf(p: com.saferenttechnologies.android.domain.model.BillingPeriod): String? =
        if (p.googleProductId != null && p.googleBasePlanId != null) storePrices[com.saferenttechnologies.android.data.billing.PlayBilling.key(p.googleProductId, p.googleBasePlanId)] else null
    /** Tabs: the groups present in /billing/plans, in the fixed order. */
    val groups: List<String> get() = com.saferenttechnologies.android.domain.model.BillingGroups.sorted(catalog?.plans?.map { it.family }.orEmpty())

    companion object {
        const val FAMILY_RESIDENTIAL = com.saferenttechnologies.android.domain.model.BillingGroups.RESIDENTIAL
        const val FAMILY_PG = com.saferenttechnologies.android.domain.model.BillingGroups.PG
        const val FAMILY_ALL = com.saferenttechnologies.android.domain.model.BillingGroups.ALL
    }
}

sealed interface BillingIntent : UiIntent {
    data object Open : BillingIntent
    /** Plans screen; [highlight] = suggested plan code (402 sheet), [family] tab. */
    data class OpenPlans(val highlight: String? = null, val family: String? = null) : BillingIntent
    /** EXPIRED → renew that plan (preselected, same period). */
    data class OpenRenew(val planCode: String?) : BillingIntent
    data object OpenHistory : BillingIntent
    data object OpenReferral : BillingIntent
    data object Back : BillingIntent
    data object Close : BillingIntent
    data object Refresh : BillingIntent

    data class Family(val family: String) : BillingIntent
    data class SelectPlan(val code: String) : BillingIntent
    data class Period(val months: Int) : BillingIntent
    data class CouponText(val text: String) : BillingIntent
    data object ApplyCoupon : BillingIntent
    data object RemoveCoupon : BillingIntent
    data object SwitchAtRenewal : BillingIntent

    data object Pay : BillingIntent
    /** Google's sheet couldn't open. */
    data object PlayLaunchFailed : BillingIntent
    data class RazorpaySuccess(val paymentId: String?, val gatewayOrderId: String?, val signature: String?) : BillingIntent
    data object RazorpayFailed : BillingIntent
    data object TryAgain : BillingIntent
    data object DismissSuccess : BillingIntent

    data class AskCancel(val family: String?) : BillingIntent
    data object ConfirmCancel : BillingIntent
    data class Resume(val family: String) : BillingIntent
    data class KeepPlan(val family: String) : BillingIntent
    data object RenewFreeListing : BillingIntent

    data object MoreHistory : BillingIntent
    data class Invoice(val item: BillingHistoryItem) : BillingIntent

    data class ReferralText(val text: String) : BillingIntent
    data object ApplyReferral : BillingIntent

    data class Redeem(val open: Boolean) : BillingIntent
    data class RedeemText(val text: String) : BillingIntent
    data object RedeemSubmit : BillingIntent

    data class Gstin(val open: Boolean) : BillingIntent
    data class GstinText(val text: String) : BillingIntent
    data class GstinSave(val clear: Boolean = false) : BillingIntent
}

sealed interface BillingEffect : UiEffect {
    /** Open Razorpay Checkout with this order (the Activity owns the SDK). */
    data class OpenRazorpay(val checkout: BillingCheckout) : BillingEffect
    /** Open Google Play's purchase sheet (the Activity launches it). */
    data class LaunchPlay(val intent: com.saferenttechnologies.android.domain.model.GooglePlayIntent) : BillingEffect
    data class Message(val text: String) : BillingEffect
    /** Fixed texts the screen turns into strings. */
    data class Notice(val kind: BillingNotice) : BillingEffect
    data class ViewPdf(val uri: String) : BillingEffect
    data class ReferralApplied(val rewardDays: Int) : BillingEffect
}

enum class BillingNotice { PAYMENT_PENDING, PAYMENT_NOT_THROUGH, PAYMENTS_OFF, STILL_CONFIRMING, INVOICE_SAVED, NO_PDF_APP, CANT_PAY }

@HiltViewModel
class BillingViewModel @Inject constructor(
    private val repository: BillingRepository,
    private val files: ReceiptFiles,
    sessionEvents: SessionEvents,
    config: com.saferenttechnologies.android.domain.repository.ConfigRepository,
    notifications: com.saferenttechnologies.android.domain.usecase.NotificationEvents,
    private val play: com.saferenttechnologies.android.data.billing.PlayBilling,
) : MviViewModel<BillingState, BillingIntent, BillingEffect>(BillingState()) {

    private var quoteJob: Job? = null
    /** Our order for the Play purchase that's on screen (null after it finished). */
    private var playOrderId: String? = null
    private var playRecovered = false
    private var pollJob: Job? = null
    /** One key per Pay tap; reused on retry; new when the selection changes. */
    private var idempotencyKey: String? = null

    init {
        viewModelScope.launch {
            config.observeConfig().collect { c -> setState { copy(inAppPurchase = c.payments.inAppPlans) } }
        }
        viewModelScope.launch { play.events.collect { onPlayEvent(it) } }
        // PAYMENT_SUCCESS / plan reminders while the app is open → fresh plan status (e.g. paid on the website).
        viewModelScope.launch {
            notifications.pushes.collect { p ->
                if (p.type.uppercase() in com.saferenttechnologies.android.data.push.PushPayload.BILLING_TYPES) refreshQuietly()
            }
        }
        viewModelScope.launch {
            sessionEvents.events.collect {
                if (it == SessionEvent.SignedOut || it == SessionEvent.Expired) {
                    quoteJob?.cancel(); pollJob?.cancel(); idempotencyKey = null; playOrderId = null; playRecovered = false
                    setState { BillingState(inAppPurchase = inAppPurchase) }
                }
            }
        }
    }

    override suspend fun handleIntent(intent: BillingIntent) {
        when (intent) {
            BillingIntent.Open -> { setState { copy(isOpen = true, page = BillingPage.HOME) }; loadMe() }
            is BillingIntent.OpenPlans -> openPlans(intent.highlight, intent.family, renew = false)
            is BillingIntent.OpenRenew -> openPlans(intent.planCode, null, renew = true)
            BillingIntent.OpenHistory -> { setState { copy(isOpen = true, page = BillingPage.HISTORY, history = emptyList(), historyPage = 0, historyPages = 1) }; loadHistory() }
            BillingIntent.OpenReferral -> { setState { copy(isOpen = true, page = BillingPage.REFERRAL, referralApplyError = null) }; loadReferral() }
            BillingIntent.Back -> back()
            BillingIntent.Close -> close()
            BillingIntent.Refresh -> loadMe()

            is BillingIntent.Family -> {
                if (intent.family == currentState.family) return
                setState { copy(family = intent.family) }
                pickDefaultPlan(null, renew = false)
                requote()
            }
            is BillingIntent.SelectPlan -> { selectPlan(intent.code); requote() }
            is BillingIntent.Period -> { setState { copy(periodMonths = intent.months) }; requote() }
            is BillingIntent.CouponText -> setState { copy(couponInput = intent.text.uppercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40), couponError = null) }
            BillingIntent.ApplyCoupon -> {
                val code = currentState.couponInput.trim().ifBlank { return }
                setState { copy(couponCode = code, couponError = null) }
                requote(now = true)
            }
            BillingIntent.RemoveCoupon -> { setState { copy(couponCode = null, couponInput = "", couponError = null) }; requote(now = true) }
            BillingIntent.SwitchAtRenewal -> switchAtRenewal()

            BillingIntent.Pay -> if (currentState.canBuy) { if (currentState.playPeriod != null) playPay() else pay() }
            BillingIntent.PlayLaunchFailed -> { playOrderId = null; setState { copy(paying = false) }; sendEffect(BillingEffect.Notice(BillingNotice.CANT_PAY)) }
            is BillingIntent.RazorpaySuccess -> verify(intent)
            BillingIntent.RazorpayFailed -> {
                setState { copy(paying = false, payError = null) }
                sendEffect(BillingEffect.Notice(BillingNotice.PAYMENT_NOT_THROUGH))
            }
            BillingIntent.TryAgain -> tryAgain()
            BillingIntent.DismissSuccess -> {
                setState { copy(success = null, page = BillingPage.HOME) }
                loadMe()
            }

            is BillingIntent.AskCancel -> setState { copy(askCancel = intent.family) }
            BillingIntent.ConfirmCancel -> {
                val f = currentState.askCancel ?: return
                setState { copy(askCancel = null) }
                meAction { repository.cancel(f) }
            }
            is BillingIntent.Resume -> meAction { repository.resume(intent.family) }
            is BillingIntent.KeepPlan -> meAction { repository.scheduleChange(intent.family, null) }
            BillingIntent.RenewFreeListing -> meAction { repository.renewFreeListing() }

            BillingIntent.MoreHistory -> loadHistory()
            is BillingIntent.Invoice -> invoice(intent.item)

            is BillingIntent.ReferralText -> setState { copy(referralInput = intent.text.uppercase().filter { it.isLetterOrDigit() }.take(20), referralApplyError = null) }
            BillingIntent.ApplyReferral -> applyReferral()

            is BillingIntent.Redeem -> setState { copy(redeemOpen = intent.open, redeemInput = "", redeemError = null) }
            is BillingIntent.RedeemText -> setState { copy(redeemInput = intent.text.uppercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(40), redeemError = null) }
            BillingIntent.RedeemSubmit -> if (currentState.inAppPurchase) redeem()

            is BillingIntent.Gstin -> setState { copy(gstinOpen = intent.open, gstinInput = if (intent.open) me?.billingGstin.orEmpty() else "", gstinError = false) }
            is BillingIntent.GstinText -> setState { copy(gstinInput = intent.text.uppercase().filter { it.isLetterOrDigit() }.take(15), gstinError = false) }
            is BillingIntent.GstinSave -> saveGstin(intent.clear)
        }
    }

    // ---------------- navigation ----------------

    private fun back() {
        val s = currentState
        when {
            s.success != null -> handleSuccessDismiss()
            s.page == BillingPage.HOME -> close()
            else -> {
                quoteJob?.cancel()
                idempotencyKey = null
                setState { copy(page = BillingPage.HOME, quote = null, quoteError = null, quoteErrorCode = null, payError = null, checkout = null, highlightPlan = null) }
            }
        }
    }

    private fun handleSuccessDismiss() {
        setState { copy(success = null, page = BillingPage.HOME) }
        refreshQuietly()
    }

    private fun close() {
        quoteJob?.cancel()
        idempotencyKey = null
        // Keep me / catalog (feature flags); drop the screen.
        setState { BillingState(me = me, catalog = catalog) }
    }

    // ---------------- /billing/me ----------------

    private suspend fun loadMe() {
        setState { copy(meLoading = me == null, meError = null) }
        when (val r = repository.me()) {
            is AppResult.Success -> setState { copy(me = r.data, meLoading = false) }
            is AppResult.Failure -> setState { copy(meLoading = false, meError = r.error.shown()) }
        }
    }

    /** Called by the host on app resume / after pushes so feature flags stay fresh. */
    fun refreshQuietly() {
        recoverPlayPurchases()
        viewModelScope.launch {
            (repository.me() as? AppResult.Success)?.let { r -> setState { copy(me = r.data) } }
        }
    }

    private suspend fun meAction(call: suspend () -> AppResult<BillingMe>) {
        if (currentState.actionBusy) return
        setState { copy(actionBusy = true) }
        when (val r = call()) {
            is AppResult.Success -> setState { copy(me = r.data, actionBusy = false) }
            is AppResult.Failure -> {
                setState { copy(actionBusy = false) }
                r.error.shown()?.let { sendEffect(BillingEffect.Message(it)) }
            }
        }
    }

    // ---------------- plans ----------------

    private suspend fun ensureCatalog(): Boolean {
        if (currentState.catalog != null) return true
        when (val r = repository.plans()) {
            is AppResult.Success -> {
                setState { copy(catalog = r.data, catalogError = null) }
                val ids = r.data.plans.flatMap { p -> p.periods.mapNotNull { it.googleProductId } }
                if (currentState.canBuy && ids.isNotEmpty()) viewModelScope.launch { val prices = play.prices(ids); setState { copy(storePrices = storePrices + prices) } }
            }
            is AppResult.Failure -> setState { copy(catalogError = r.error.shown().orEmpty()) }
        }
        return currentState.catalog != null
    }

    private suspend fun openPlans(planCode: String?, family: String?, renew: Boolean) {
        idempotencyKey = null
        setState {
            copy(
                isOpen = true, page = BillingPage.PLANS, highlightPlan = planCode?.uppercase(), quote = null, quoteError = null, quoteErrorCode = null,
                payError = null, checkout = null, couponCode = null, couponInput = "", couponError = null, success = null,
            )
        }
        if (currentState.me == null) loadMe()
        if (!ensureCatalog()) return
        val plan = planCode?.uppercase()?.let { c -> currentState.catalog?.plans?.firstOrNull { it.code == c } }
        val wantedGroup = family?.uppercase()
        setState {
            val tabs = groups
            copy(
                family = plan?.family
                    ?: wantedGroup?.takeIf { it in tabs }
                    ?: me?.plans?.firstOrNull { it.hasPlan && it.family in tabs }?.family
                    ?: tabs.firstOrNull()
                    ?: BillingState.FAMILY_RESIDENTIAL,
            )
        }
        pickDefaultPlan(plan?.code, renew)
        requote(now = true)
    }

    private fun pickDefaultPlan(preferred: String?, renew: Boolean) {
        val s = currentState
        val current = s.me?.family(s.family)
        val code = preferred
            ?: current?.plan?.code?.takeIf { c -> s.plansOfFamily.any { it.code == c } }
            ?: s.plansOfFamily.firstOrNull()?.code
        selectPlan(code, keepPeriod = renew)
    }

    private fun selectPlan(code: String?, keepPeriod: Boolean = false) {
        idempotencyKey = null
        val s = currentState
        val plan = s.catalog?.plans?.firstOrNull { it.code == code }
        val fam = s.me?.family(plan?.family ?: s.family)
        // Keep the chosen period when the new plan offers it; renew → the current plan's period.
        val wanted = if (keepPeriod) fam?.periodMonths else s.periodMonths
        val period = plan?.period(wanted)?.months ?: plan?.periods?.firstOrNull()?.months
        setState {
            copy(planCode = plan?.code, periodMonths = period, quote = null, quoteError = null, quoteErrorCode = null, payError = null, checkout = null)
        }
    }

    private fun request(): BillingRequest? {
        val s = currentState
        if (s.page != BillingPage.PLANS) return null
        val plan = s.selectedPlan ?: return null
        val months = s.periodMonths ?: return null
        return BillingRequest.Plan(plan.code, months, s.couponCode)
    }

    /** Every change → /quote after 400 ms (the server prices everything). */
    private fun requote(now: Boolean = false) {
        quoteJob?.cancel()
        idempotencyKey = null
        // No buying here → no /quote. (Play periods still get one: new end date / upgrade info; Play sets the price.)
        if (!currentState.canBuy) return setState { copy(quote = null, quoting = false) }
        val req = request() ?: return setState { copy(quote = null, quoting = false) }
        setState { copy(quoting = true, quoteError = null, quoteErrorCode = null, payError = null, checkout = null) }
        quoteJob = viewModelScope.launch {
            if (!now) delay(QUOTE_DEBOUNCE_MS)
            val r = repository.quote(req)
            if (request() != req) return@launch // changed meanwhile → a newer quote is coming
            when (r) {
                is AppResult.Success -> {
                    val q = r.data
                    setState {
                        copy(
                            quote = q, quoting = false,
                            // A bad coupon keeps the price; the message shows under the field.
                            couponError = q.couponError?.message?.ifBlank { null },
                            couponCode = if (q.couponError != null) null else couponCode,
                        )
                    }
                }
                is AppResult.Failure -> setState {
                    copy(quote = null, quoting = false, quoteError = r.error.shown(), quoteErrorCode = r.error.detailsCode())
                }
            }
        }
    }

    private suspend fun switchAtRenewal() {
        val s = currentState
        val plan = s.selectedPlan ?: return
        if (s.actionBusy) return
        setState { copy(actionBusy = true) }
        when (val r = repository.scheduleChange(plan.family, plan.code)) {
            is AppResult.Success -> setState { copy(me = r.data, actionBusy = false, page = BillingPage.HOME, quote = null, quoteError = null, quoteErrorCode = null) }
            is AppResult.Failure -> {
                setState { copy(actionBusy = false) }
                r.error.shown()?.let { sendEffect(BillingEffect.Message(it)) }
            }
        }
    }

    // ---------------- pay ----------------

    private suspend fun pay() {
        val s = currentState
        if (s.paying || s.confirming || s.quoting || s.quote == null) return
        val req = request() ?: return
        val key = idempotencyKey ?: UUID.randomUUID().toString().also { idempotencyKey = it }
        setState { copy(paying = true, payError = null) }
        when (val r = repository.checkout(req, key)) {
            is AppResult.Success -> {
                val c = r.data
                if (c.status == "PAID") return succeeded()
                if (c.keyId.isNullOrBlank() || c.gatewayOrderId.isNullOrBlank()) {
                    setState { copy(paying = false) }
                    return sendEffect(BillingEffect.Notice(BillingNotice.CANT_PAY))
                }
                setState { copy(checkout = c) }
                sendEffect(BillingEffect.OpenRazorpay(c))
            }
            is AppResult.Failure -> {
                val e = r.error
                setState { copy(paying = false) }
                when (e.errorCode()) {
                    "PAYMENTS_NOT_CONFIGURED" -> sendEffect(BillingEffect.Notice(BillingNotice.PAYMENTS_OFF))
                    "COUPON_INVALID" -> {
                        // Coupon went bad between quote and pay → show why, price again without it.
                        setState { copy(couponCode = null, couponError = e.shown()) }
                        requote(now = true)
                    }
                    else -> if (e !is AppError.PlanRequired) setState { copy(payError = e.shown()) }
                }
            }
        }
    }

    // ---------------- Google Play ----------------

    /** Our order first (ties the Play purchase to this account), then Google's sheet. */
    private suspend fun playPay() {
        val s = currentState
        if (s.paying || s.confirming) return
        val plan = s.selectedPlan ?: return
        val period = s.playPeriod ?: return
        if (s.playPrice == null) return sendEffect(BillingEffect.Notice(BillingNotice.CANT_PAY))
        setState { copy(paying = true, payError = null) }
        when (val r = repository.googleIntent(plan.code, period.months)) {
            is AppResult.Success -> { playOrderId = r.data.orderId; sendEffect(BillingEffect.LaunchPlay(r.data)) }
            is AppResult.Failure -> {
                setState { copy(paying = false) }
                if (r.error !is AppError.PlanRequired) setState { copy(payError = r.error.shown()) }
            }
        }
    }

    private suspend fun onPlayEvent(e: com.saferenttechnologies.android.data.billing.PlayEvent) {
        when (e) {
            is com.saferenttechnologies.android.data.billing.PlayEvent.Purchased -> {
                if (e.pending) {
                    // Bank / UPI approval still running: the plan turns on when Google confirms (we check again on the next start).
                    setState { copy(paying = false) }
                    return sendEffect(BillingEffect.Notice(BillingNotice.STILL_CONFIRMING))
                }
                setState { copy(paying = true, confirming = true, payError = null) }
                when (val r = repository.googleVerify(e.purchaseToken, e.productId, playOrderId)) {
                    is AppResult.Success -> {
                        playOrderId = null
                        if (r.data) {
                            // 202: Google confirms later (notification turns the plan on).
                            setState { copy(paying = false, confirming = false) }
                            sendEffect(BillingEffect.Notice(BillingNotice.PAYMENT_PENDING))
                        } else succeeded()
                    }
                    is AppResult.Failure -> setState { copy(paying = false, confirming = false, payError = r.error.shown()) }
                }
            }
            is com.saferenttechnologies.android.data.billing.PlayEvent.AlternativeChosen -> {
                // User picked Razorpay on Google's choice screen → Razorpay order for the same purchase.
                val order = playOrderId ?: return setState { copy(paying = false) }
                setState { copy(paying = true, payError = null) }
                when (val r = repository.googleAlternative(order, e.externalTransactionToken)) {
                    is AppResult.Success -> {
                        val c = r.data
                        if (c.keyId.isNullOrBlank() || c.gatewayOrderId.isNullOrBlank()) {
                            setState { copy(paying = false) }
                            return sendEffect(BillingEffect.Notice(BillingNotice.CANT_PAY))
                        }
                        setState { copy(checkout = c) }
                        sendEffect(BillingEffect.OpenRazorpay(c))
                    }
                    is AppResult.Failure -> setState { copy(paying = false, payError = r.error.shown()) }
                }
            }
            com.saferenttechnologies.android.data.billing.PlayEvent.Cancelled -> { playOrderId = null; setState { copy(paying = false) } }
            is com.saferenttechnologies.android.data.billing.PlayEvent.Failed -> {
                playOrderId = null
                setState { copy(paying = false) }
                sendEffect(BillingEffect.Notice(BillingNotice.PAYMENT_NOT_THROUGH))
            }
        }
    }

    /** Once per launch: Play purchases the server hasn't confirmed yet (app closed mid payment, pending approved later). */
    private fun recoverPlayPurchases() {
        if (playRecovered || !currentState.inAppPurchase) return
        playRecovered = true
        viewModelScope.launch {
            var any = false
            play.unfinished().forEach { p -> if ((repository.googleVerify(p.purchaseToken, p.productId, null) as? AppResult.Success)?.data == false) any = true }
            if (any) loadMe()
        }
    }

    private suspend fun verify(i: BillingIntent.RazorpaySuccess) {
        val c = currentState.checkout ?: return setState { copy(paying = false) }
        val paymentId = i.paymentId?.ifBlank { null }
        val signature = i.signature?.ifBlank { null }
        if (paymentId == null || signature == null) {
            // No signature (rare) → the webhook decides; wait for the order to turn PAID.
            return poll(c.orderId)
        }
        setState { copy(paying = true, confirming = false) }
        when (val r = repository.verify(c.orderId, paymentId, i.gatewayOrderId?.ifBlank { null } ?: c.gatewayOrderId.orEmpty(), signature)) {
            is AppResult.Success -> if (r.data.status == "PAID") succeeded() else poll(c.orderId)
            is AppResult.Failure -> {
                val e = r.error
                when (e.errorCode()) {
                    "PAYMENT_PENDING" -> poll(c.orderId)
                    else -> setState { copy(paying = false, payError = e.shown()) }
                }
            }
        }
    }

    /** 412 PAYMENT_PENDING → check the order every 3 s for up to 60 s. */
    private fun poll(orderId: String) {
        pollJob?.cancel()
        setState { copy(paying = true, confirming = true, payError = null) }
        pollJob = viewModelScope.launch {
            repeat(POLL_TRIES) {
                delay(POLL_EVERY_MS)
                val r = repository.order(orderId)
                if (r is AppResult.Success && r.data.status == "PAID") return@launch succeeded()
                if (r is AppResult.Success && r.data.status in setOf("FAILED", "EXPIRED")) {
                    setState { copy(paying = false, confirming = false, checkout = null) }
                    idempotencyKey = null
                    return@launch sendEffect(BillingEffect.Notice(BillingNotice.PAYMENT_NOT_THROUGH))
                }
            }
            setState { copy(paying = false, confirming = false) }
            sendEffect(BillingEffect.Notice(BillingNotice.STILL_CONFIRMING))
            loadMe()
        }
    }

    private suspend fun tryAgain() {
        val c = currentState.checkout ?: return pay()
        if (currentState.paying) return
        setState { copy(paying = true, payError = null) }
        when (val r = repository.order(c.orderId)) {
            is AppResult.Success -> when (r.data.status) {
                "PAID" -> succeeded()
                "CREATED" -> sendEffect(BillingEffect.OpenRazorpay(c))
                else -> {
                    // Order closed (30 minutes) → a fresh one on the next Pay.
                    idempotencyKey = null
                    setState { copy(paying = false, checkout = null) }
                    pay()
                }
            }
            is AppResult.Failure -> setState { copy(paying = false, payError = r.error.shown()) }
        }
    }

    private suspend fun succeeded() {
        pollJob?.cancel()
        idempotencyKey = null
        val q = currentState.quote
        val sel = currentState.selectedPlan
        setState { copy(paying = false, confirming = false, payError = null, checkout = null, success = BillingSuccess(q?.planName ?: sel?.name.orEmpty(), q?.endsAt)) }
        loadMe()
        // Success text uses the real end date from /me when we have it.
        val fam = (q?.family ?: sel?.family)?.let { currentState.me?.family(it) }
        fam?.endsAt?.let { e -> setState { copy(success = success?.copy(endsAt = e)) } }
    }

    // ---------------- history / invoices ----------------

    private suspend fun loadHistory() {
        val s = currentState
        if (s.historyLoading || (s.historyPage >= s.historyPages && s.historyPage > 0)) return
        setState { copy(historyLoading = true, historyError = null) }
        when (val r = repository.history(s.historyPage + 1)) {
            is AppResult.Success -> setState {
                copy(history = history + r.data.items.filter { n -> history.none { it.id == n.id } }, historyPage = r.data.page, historyPages = r.data.totalPages, historyLoading = false)
            }
            is AppResult.Failure -> setState { copy(historyLoading = false, historyError = r.error.shown()) }
        }
    }

    private suspend fun invoice(item: BillingHistoryItem) {
        val id = item.invoiceId ?: return
        if (currentState.invoiceBusy != null) return
        setState { copy(invoiceBusy = id) }
        when (val r = repository.invoicePdf(id)) {
            is AppResult.Success -> withContext(Dispatchers.IO) {
                val name = "SafeRent-invoice-" + (item.invoiceNumber ?: id).replace(Regex("[^A-Za-z0-9-]"), "-") + ".pdf"
                if (files.saveToDownloads(name, r.data)) sendEffect(BillingEffect.Notice(BillingNotice.INVOICE_SAVED))
                sendEffect(BillingEffect.ViewPdf(files.cache(name, r.data)))
            }
            is AppResult.Failure -> r.error.shown()?.let { sendEffect(BillingEffect.Message(it)) }
        }
        setState { copy(invoiceBusy = null) }
    }

    // ---------------- referral / redeem / GSTIN ----------------

    private suspend fun loadReferral() {
        when (val r = repository.referral()) {
            is AppResult.Success -> setState { copy(referral = r.data, referralError = null) }
            is AppResult.Failure -> setState { copy(referralError = r.error.shown()) }
        }
    }

    private suspend fun applyReferral() {
        val code = currentState.referralInput.trim().ifBlank { return }
        if (currentState.referralBusy) return
        setState { copy(referralBusy = true, referralApplyError = null) }
        when (val r = repository.applyReferral(code)) {
            is AppResult.Success -> {
                setState { copy(referralBusy = false, referralInput = "") }
                loadReferral()
                sendEffect(BillingEffect.ReferralApplied(r.data))
            }
            is AppResult.Failure -> setState { copy(referralBusy = false, referralApplyError = r.error.shown()) }
        }
    }

    private suspend fun redeem() {
        val code = currentState.redeemInput.trim().ifBlank { return }
        if (currentState.redeemBusy) return
        setState { copy(redeemBusy = true, redeemError = null) }
        when (val r = repository.redeem(code)) {
            is AppResult.Success -> {
                setState { copy(redeemBusy = false, redeemOpen = false, redeemInput = "", success = BillingSuccess(r.data.title, r.data.endsAt)) }
                loadMe()
            }
            is AppResult.Failure -> setState { copy(redeemBusy = false, redeemError = r.error.shown()) }
        }
    }

    private suspend fun saveGstin(clear: Boolean) {
        val text = if (clear) null else currentState.gstinInput.trim().ifBlank { null }
        if (text != null && !BillingText.gstinOk(text)) return setState { copy(gstinError = true) }
        setState { copy(gstinBusy = true) }
        when (val r = repository.saveGstin(text)) {
            is AppResult.Success -> setState { copy(me = r.data, gstinBusy = false, gstinOpen = false) }
            is AppResult.Failure -> {
                setState { copy(gstinBusy = false) }
                r.error.shown()?.let { sendEffect(BillingEffect.Message(it)) }
            }
        }
    }

    companion object {
        const val QUOTE_DEBOUNCE_MS = 400L
        const val POLL_EVERY_MS = 3_000L
        const val POLL_TRIES = 20
    }
}

/** Text for the user; a blocked account (own screen) and 402 (sheet) show nothing here. */
private fun AppError.shown(): String? = when (this) {
    is AppError.AccountBlocked, is AppError.PlanRequired -> null
    else -> message
}

private fun AppError.errorCode(): String? = (this as? AppError.Server)?.errorCode?.uppercase()
    ?: (this as? AppError.InvalidState)?.errorCode?.uppercase()

/** details.code of a billing error (QUOTE_INVALID → DOWNGRADE_AT_RENEWAL …). */
private fun AppError.detailsCode(): String? {
    val d = (this as? AppError.Server)?.details ?: return null
    return Regex("\"code\"\\s*:\\s*\"([A-Z_]+)\"").find(d)?.groupValues?.get(1)
}
