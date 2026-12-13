package com.saferenttechnologies.android.presentation.billing

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import com.saferenttechnologies.android.R
import com.saferenttechnologies.android.core.ui.sdp
import com.saferenttechnologies.android.core.ui.ssp
import com.saferenttechnologies.android.domain.model.BillingFamily
import com.saferenttechnologies.android.domain.model.BillingFree
import com.saferenttechnologies.android.domain.model.BillingHistoryItem
import com.saferenttechnologies.android.domain.model.BillingPlan
import com.saferenttechnologies.android.domain.model.BillingQuote
import com.saferenttechnologies.android.domain.model.BillingText
import com.saferenttechnologies.android.presentation.auth.AuthColors
import com.saferenttechnologies.android.presentation.auth.AuthPrimaryButton
import com.saferenttechnologies.android.presentation.explore.Amber
import com.saferenttechnologies.android.presentation.common.TOP_ICON
import com.saferenttechnologies.android.presentation.common.TOP_ICON_GLYPH
import com.saferenttechnologies.android.presentation.manage.StatusPill
import com.saferenttechnologies.android.presentation.property.OutlineAction
import com.saferenttechnologies.android.presentation.property.propertyFieldColors
import com.saferenttechnologies.android.presentation.rent.viewPdf
import com.saferenttechnologies.android.ui.theme.Inter
import com.saferenttechnologies.android.ui.theme.PlusJakartaSans
import kotlinx.coroutines.flow.Flow

/** Landlord billing: home, plans, history, referral (one screen, pages switch inside). */
@Composable
fun BillingScreen(
    state: BillingState,
    effects: Flow<BillingEffect>,
    onIntent: (BillingIntent) -> Unit,
    /** The Activity owns the Razorpay SDK (it gets the result callbacks). */
    onOpenRazorpay: (com.saferenttechnologies.android.domain.model.BillingCheckout) -> Unit,
    /** The Activity launches Google Play's purchase sheet. */
    onLaunchPlay: (com.saferenttechnologies.android.domain.model.GooglePlayIntent) -> Unit = {},
) {
    val context = LocalContext.current
    val notices = mapOf(
        BillingNotice.PAYMENT_PENDING to stringResource(R.string.billing_payment_pending),
        BillingNotice.PAYMENT_NOT_THROUGH to stringResource(R.string.billing_not_through),
        BillingNotice.PAYMENTS_OFF to stringResource(R.string.billing_payments_off),
        BillingNotice.STILL_CONFIRMING to stringResource(R.string.billing_still_confirming),
        BillingNotice.INVOICE_SAVED to stringResource(R.string.billing_invoice_saved),
        BillingNotice.NO_PDF_APP to stringResource(R.string.billing_no_pdf_app),
        BillingNotice.CANT_PAY to stringResource(R.string.billing_cant_pay),
    )
    LaunchedEffect(Unit) {
        effects.collect { e ->
            when (e) {
                is BillingEffect.Message -> Toast.makeText(context, e.text, Toast.LENGTH_LONG).show()
                is BillingEffect.Notice -> Toast.makeText(context, notices[e.kind].orEmpty(), Toast.LENGTH_LONG).show()
                is BillingEffect.ViewPdf -> if (!context.viewPdf(e.uri)) Toast.makeText(context, notices[BillingNotice.NO_PDF_APP].orEmpty(), Toast.LENGTH_LONG).show()
                is BillingEffect.ReferralApplied -> Toast.makeText(context, context.getString(R.string.billing_referral_applied, e.rewardDays), Toast.LENGTH_LONG).show()
                is BillingEffect.OpenRazorpay -> onOpenRazorpay(e.checkout)
                is BillingEffect.LaunchPlay -> onLaunchPlay(e.intent)
            }
        }
    }
    BackHandler { if (!state.confirming) onIntent(BillingIntent.Back) }

    Box(Modifier.fillMaxSize().background(AuthColors.Background)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            TopBar(
                when (state.page) {
                    BillingPage.HOME -> stringResource(R.string.billing_title)
                    BillingPage.PLANS -> stringResource(R.string.billing_see_plans)
                    BillingPage.HISTORY -> stringResource(R.string.billing_history)
                    BillingPage.REFERRAL -> stringResource(R.string.billing_refer)
                },
            ) { onIntent(BillingIntent.Back) }
            when (state.page) {
                BillingPage.HOME -> Home(state, onIntent)
                BillingPage.PLANS -> Plans(state, onIntent)
                BillingPage.HISTORY -> History(state, onIntent)
                BillingPage.REFERRAL -> Referral(state, onIntent) { text ->
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }
            }
        }
        if (state.confirming) Confirming()
        state.success?.let { Success(it) { onIntent(BillingIntent.DismissSuccess) } }
    }

    if (state.askCancel != null) {
        val end = BillingText.date(state.me?.family(state.askCancel)?.endsAt)
        AlertDialog(
            onDismissRequest = { onIntent(BillingIntent.AskCancel(null)) },
            title = { Text(stringResource(R.string.billing_cancel_title), fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.billing_cancel_body, end), fontFamily = Inter) },
            confirmButton = { TextButton(onClick = { onIntent(BillingIntent.ConfirmCancel) }) { Text(stringResource(R.string.billing_cancel_at_end), color = AuthColors.Error, fontFamily = Inter) } },
            dismissButton = { TextButton(onClick = { onIntent(BillingIntent.AskCancel(null)) }) { Text(stringResource(R.string.billing_keep), color = AuthColors.OrangeText, fontFamily = Inter) } },
            containerColor = AuthColors.Background,
        )
    }
    if (state.redeemOpen) CodeDialog(
        title = stringResource(R.string.billing_redeem),
        body = null,
        value = state.redeemInput,
        label = stringResource(R.string.billing_coupon),
        error = state.redeemError,
        busy = state.redeemBusy,
        confirm = stringResource(R.string.billing_redeem_go),
        onValue = { onIntent(BillingIntent.RedeemText(it)) },
        onConfirm = { onIntent(BillingIntent.RedeemSubmit) },
        onDismiss = { onIntent(BillingIntent.Redeem(false)) },
    )
    if (state.gstinOpen) CodeDialog(
        title = stringResource(R.string.billing_gstin),
        body = stringResource(R.string.billing_gstin_body),
        value = state.gstinInput,
        label = "GSTIN",
        error = if (state.gstinError) stringResource(R.string.billing_gstin_invalid) else null,
        busy = state.gstinBusy,
        confirm = stringResource(R.string.billing_save),
        onValue = { onIntent(BillingIntent.GstinText(it)) },
        onConfirm = { onIntent(BillingIntent.GstinSave()) },
        onDismiss = { onIntent(BillingIntent.Gstin(false)) },
        extra = if (state.me?.billingGstin != null) ({ TextButton(onClick = { onIntent(BillingIntent.GstinSave(clear = true)) }) { Text(stringResource(R.string.billing_remove), color = AuthColors.Error, fontFamily = Inter) } }) else null,
    )
}

// ======================= home =======================

@Composable
private fun Home(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    val me = state.me
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.sdp, vertical = 8.sdp)) {
        when {
            me == null && state.meLoading -> Loading()
            me == null -> ErrorRetry(state.meError.orEmpty()) { onIntent(BillingIntent.Refresh) }
            else -> {
                me.banner?.let { b ->
                    val color = when (b.type) {
                        "GRACE" -> AuthColors.Error
                        "EXPIRED" -> AuthColors.Body
                        else -> Amber
                    }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.sdp)).background(color.copy(alpha = 0.1f)).border(1.sdp, color.copy(alpha = 0.4f), RoundedCornerShape(14.sdp)).padding(12.sdp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(b.message, color = color, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.ssp, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.sdp))
                        if (state.inAppPurchase) {
                            OutlineAction(stringResource(R.string.billing_renew), compact = true) {
                                onIntent(BillingIntent.OpenRenew(me.family(b.family ?: "RESIDENTIAL")?.plan?.code))
                            }
                        }
                    }
                    Spacer(Modifier.height(12.sdp))
                }
                if (me.uncovered.isNotEmpty()) {
                    // Say what the current plans do cover, so "No plan covers: PG" isn't read as "my plan is missing".
                    val coveredBy = me.plans.filter { it.live }.joinToString(", ") { it.groupLabel.ifBlank { it.family } }.ifBlank { null }
                    UncoveredCard(me.uncovered.joinToString(", ") { u -> if (u.count > 0) "${u.label.ifBlank { u.typeKey }} (${u.count})" else u.label.ifBlank { u.typeKey } }, coveredBy) {
                        onIntent(BillingIntent.OpenPlans(family = me.uncovered.first().group.ifBlank { BillingState.FAMILY_ALL }))
                    }
                    Spacer(Modifier.height(12.sdp))
                }
                // Cancelled / expired plans that already ended aren't the landlord's plan any more: no card for them.
                val current = me.plans.filter { !((it.status == "CANCELLED" || it.status == "EXPIRED") && !it.live) }
                if (current.isEmpty()) {
                    Card {
                        Text(stringResource(if (state.inAppPurchase) R.string.billing_no_plan_body else R.string.billing_no_plan_info), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
                        OutlineAction(stringResource(R.string.billing_see_plans), modifier = Modifier.fillMaxWidth()) { onIntent(BillingIntent.OpenPlans()) }
                    }
                    Spacer(Modifier.height(12.sdp))
                }
                current.forEach { f ->
                    FamilyCard(f, state.actionBusy, state.inAppPurchase, onIntent)
                    Spacer(Modifier.height(12.sdp))
                }
                // Free card only while it matters: the free property is in use, or the landlord has no plan yet.
                me.free?.takeIf { it.status == "IN_USE" || current.isEmpty() }?.let { FreeCard(it, state.actionBusy, onIntent); Spacer(Modifier.height(12.sdp)) }
                val reports = me.balances.filter { it.addonCode == "TENANT_REPORT" }.sumOf { it.quantity }
                val boosts = me.balances.filter { it.addonCode.startsWith("LISTING_BOOST") }.sumOf { it.quantity }
                // Plan allowances only while a plan is running (the server should also send 0 after it ends).
                if ((reports > 0 || boosts > 0) && current.any { it.live }) {
                    SectionTitle(stringResource(R.string.billing_included))
                    Card {
                        if (reports > 0) Text(stringResource(R.string.billing_tenant_reports_left, reports), color = AuthColors.Ink, fontFamily = Inter, fontSize = 14.ssp)
                        if (boosts > 0) Text(stringResource(R.string.billing_boosts_left, boosts), color = AuthColors.Ink, fontFamily = Inter, fontSize = 14.ssp)
                    }
                    Spacer(Modifier.height(12.sdp))
                }
                LinkRow(R.drawable.ic_document, stringResource(R.string.billing_history), null) { onIntent(BillingIntent.OpenHistory) }
                if (state.inAppPurchase) LinkRow(R.drawable.ic_star, stringResource(R.string.billing_redeem), null) { onIntent(BillingIntent.Redeem(true)) }
                LinkRow(R.drawable.ic_share, stringResource(R.string.billing_refer), null) { onIntent(BillingIntent.OpenReferral) }
                LinkRow(R.drawable.ic_edit, stringResource(R.string.billing_gstin), me.billingGstin ?: stringResource(R.string.billing_gstin_none)) { onIntent(BillingIntent.Gstin(true)) }
                Spacer(Modifier.height(24.sdp))
            }
        }
    }
}

@Composable
private fun FamilyCard(f: BillingFamily, busy: Boolean, inAppPurchase: Boolean, onIntent: (BillingIntent) -> Unit) {
    val familyName = f.groupLabel.ifBlank { groupName(f.family) }
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(familyName, color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
                Text(f.plan?.name ?: stringResource(R.string.billing_status_none), color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 18.ssp)
            }
            if (f.hasPlan) StatusPill(statusLabel(f.status), statusColor(f.status))
        }
        if (!f.hasPlan) {
            Text(stringResource(if (inAppPurchase) R.string.billing_no_plan_body else R.string.billing_no_plan_info), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
            Spacer(Modifier.height(4.sdp))
            OutlineAction(stringResource(R.string.billing_see_plans), modifier = Modifier.fillMaxWidth()) { onIntent(BillingIntent.OpenPlans(family = f.family)) }
            return@Card
        }
        val end = BillingText.date(f.endsAt)
        val dateLine = when {
            f.status == "GRACE" -> stringResource(R.string.billing_grace_until, BillingText.date(f.graceEndsAt))
            f.status == "EXPIRED" || f.status == "CANCELLED" -> stringResource(R.string.billing_ended_on, end)
            f.cancelAtPeriodEnd -> stringResource(R.string.billing_cancels_on, end)
            else -> stringResource(R.string.billing_ends_on, end)
        }
        if (end.isNotBlank()) Text(dateLine, color = if (f.status == "GRACE") AuthColors.Error else AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
        Text(coversText(f.family, f.groupLabel, f.propertyTypes), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
        val word = stringResource(if (f.family == BillingState.FAMILY_PG) R.string.billing_word_beds else R.string.billing_word_units)
        if (f.unitLimit != null) Usage(stringResource(R.string.billing_units_of, f.unitsUsed, f.unitLimit, word), f.unitsUsed, f.unitLimit)
        else Text(stringResource(R.string.billing_units_count, f.unitsUsed, word), color = AuthColors.Ink, fontFamily = Inter, fontSize = 13.ssp)
        f.scheduledPlanCode?.let { code ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.billing_scheduled, humanCode(code)), color = Amber, fontFamily = Inter, fontSize = 12.ssp, modifier = Modifier.weight(1f))
                TextButton(onClick = { onIntent(BillingIntent.KeepPlan(f.family)) }, enabled = !busy) { Text(stringResource(R.string.billing_keep_plan), color = AuthColors.OrangeText, fontFamily = Inter, fontSize = 12.ssp) }
            }
        }
        Spacer(Modifier.height(4.sdp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.sdp)) {
            // Renew / Upgrade only where plans can be bought in the app; otherwise just the plan list.
            if (inAppPurchase) {
                OutlineAction(stringResource(R.string.billing_renew), compact = true, enabled = !busy) { onIntent(BillingIntent.OpenRenew(f.plan?.code)) }
            } else {
                OutlineAction(stringResource(R.string.billing_see_plans), compact = true, enabled = !busy) { onIntent(BillingIntent.OpenPlans(f.plan?.code, f.family)) }
            }
            // A plan with a unit limit can move up (the Plans screen lists what the admin offers).
            if (inAppPurchase && f.status != "EXPIRED" && f.unitLimit != null) {
                OutlineAction(stringResource(R.string.billing_upgrade), compact = true, enabled = !busy) { onIntent(BillingIntent.OpenPlans(family = f.family)) }
            }
            if (f.status == "ACTIVE" && f.cancelAtPeriodEnd) {
                OutlineAction(stringResource(R.string.billing_resume), compact = true, enabled = !busy) { onIntent(BillingIntent.Resume(f.family)) }
            } else if (f.status == "ACTIVE") {
                OutlineAction(stringResource(R.string.billing_cancel_at_end), compact = true, enabled = !busy) { onIntent(BillingIntent.AskCancel(f.family)) }
            }
        }
    }
}

@Composable
private fun FreeCard(free: BillingFree, busy: Boolean, onIntent: (BillingIntent) -> Unit) {
    val pg = free.kind == "PG_BEDS"
    Card(fill = AuthColors.Cream, stroke = AuthColors.CreamBorder) {
        Text(
            if (pg) stringResource(R.string.billing_free_title_pg, free.pgBedsLimit) else stringResource(R.string.billing_free_title_unit),
            color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 16.ssp,
        )
        when (free.status) {
            "AVAILABLE", "RESET" -> Text(stringResource(R.string.billing_free_available), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
            "USED_UP" -> {
                Text(stringResource(R.string.billing_free_used), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
                OutlineAction(stringResource(R.string.billing_see_plans), compact = true) { onIntent(BillingIntent.OpenPlans()) }
            }
            "USED_ON_ANOTHER_ACCOUNT" -> Text(stringResource(R.string.billing_free_other_account), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
            else -> {
                if (pg && free.pgFreeUntil != null) Text(stringResource(R.string.billing_free_pg_until, BillingText.date(free.pgFreeUntil)), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
                if (free.listingLive && free.listingEndsAt != null) {
                    Text(stringResource(R.string.billing_free_listing_live_until, BillingText.date(free.listingEndsAt)), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
                } else if (!free.listingLive) {
                    Text(stringResource(R.string.billing_free_listing_off), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp)
                    if (free.listingRenewalsLeft > 0) OutlineAction(stringResource(R.string.billing_free_renew), compact = true, enabled = !busy) { onIntent(BillingIntent.RenewFreeListing) }
                }
                if (!free.firstTenancyUsed) Text(stringResource(R.string.billing_free_tenancy), color = AuthColors.Muted, fontFamily = Inter, fontSize = 12.ssp)
            }
        }
    }
}

@Composable
private fun Usage(text: String, used: Int, total: Int) {
    Spacer(Modifier.height(6.sdp))
    Text(text, color = AuthColors.Ink, fontFamily = Inter, fontSize = 13.ssp)
    Spacer(Modifier.height(4.sdp))
    val frac = if (total <= 0) 0f else (used.toFloat() / total).coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(6.sdp).clip(RoundedCornerShape(50)).background(AuthColors.Border)) {
        Box(Modifier.fillMaxWidth(frac).height(6.sdp).clip(RoundedCornerShape(50)).background(if (frac >= 1f) AuthColors.Error else AuthColors.Orange))
    }
}

// ======================= plans =======================

@Composable
private fun Plans(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    val catalog = state.catalog
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.sdp, vertical = 8.sdp)) {
            when {
                catalog == null && state.catalogError != null -> ErrorRetry(state.catalogError) { onIntent(BillingIntent.OpenPlans(state.highlightPlan, state.family)) }
                catalog == null -> Loading()
                else -> {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.sdp)) {
                        state.groups.forEach { code ->
                            val label = catalog.plans.firstOrNull { it.family == code }?.groupLabel?.ifBlank { null } ?: groupName(code)
                            Chip(label, state.family == code) { onIntent(BillingIntent.Family(code)) }
                        }
                    }
                    Spacer(Modifier.height(12.sdp))
                    val current = state.me?.family(state.family)?.plan?.code
                    state.plansOfFamily.forEach { p ->
                        PlanCard(p, state.periodMonths, selected = p.code == state.planCode, suggested = p.code == state.highlightPlan, current = p.code == current, showPrice = state.canBuy, priceOf = state::priceOf) { onIntent(BillingIntent.SelectPlan(p.code)) }
                        Spacer(Modifier.height(10.sdp))
                    }
                    // Other tabs: a short pointer to the "everything" plan when the admin offers one.
                    if (state.family != BillingState.FAMILY_ALL && BillingState.FAMILY_ALL in state.groups) {
                        Text(
                            stringResource(R.string.plan_req_complete),
                            color = AuthColors.OrangeText, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.ssp,
                            modifier = Modifier.clip(RoundedCornerShape(8.sdp)).clickable(role = Role.Button) { onIntent(BillingIntent.Family(BillingState.FAMILY_ALL)) }.padding(vertical = 6.sdp),
                        )
                        Spacer(Modifier.height(10.sdp))
                    }
                    val plan = state.selectedPlan
                    if (plan != null && state.canBuy) {
                        if (plan.periods.size > 1) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.sdp)) {
                                plan.periods.forEach { p ->
                                    val label = periodLabel(p.months) +
                                        if (p.savePercent > 0) " · " + stringResource(R.string.billing_save_percent, p.savePercent) else ""
                                    Chip(label, state.periodMonths == p.months) { onIntent(BillingIntent.Period(p.months)) }
                                }
                            }
                            Spacer(Modifier.height(12.sdp))
                        }
                        // Google Play sets the price: no coupon field or server breakup there.
                        if (state.playPeriod == null) {
                            CouponField(state, onIntent)
                            Spacer(Modifier.height(12.sdp))
                            QuoteBlock(state)
                        }
                        if (state.quoteErrorCode == "DOWNGRADE_AT_RENEWAL") {
                            Spacer(Modifier.height(8.sdp))
                            OutlineAction(stringResource(R.string.billing_switch_at_renewal), enabled = !state.actionBusy, modifier = Modifier.fillMaxWidth()) { onIntent(BillingIntent.SwitchAtRenewal) }
                        }
                    }
                    Spacer(Modifier.height(16.sdp))
                }
            }
        }
        if (state.canBuy) PayBar(state, onIntent)
    }
}

@Composable
private fun PlanCard(
    p: BillingPlan, periodMonths: Int?, selected: Boolean, suggested: Boolean, current: Boolean, showPrice: Boolean = true,
    priceOf: (com.saferenttechnologies.android.domain.model.BillingPeriod) -> String? = { null },
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.sdp)
    val complete = p.family == BillingState.FAMILY_ALL
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (complete) AuthColors.OrangeSoft else AuthColors.Surface)
            .border(if (selected) 2.sdp else 1.sdp, if (selected || complete) AuthColors.Orange else AuthColors.Border, shape)
            .clickable(role = Role.RadioButton, onClick = onClick).padding(14.sdp),
    ) {
        if (complete) {
            Text(stringResource(R.string.billing_complete_highlight), color = AuthColors.OrangeText, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 12.ssp)
            Spacer(Modifier.height(4.sdp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 17.ssp, modifier = Modifier.weight(1f))
            if (current) { StatusPill(stringResource(R.string.billing_current), AuthColors.Green); Spacer(Modifier.width(6.sdp)) }
            if (suggested) StatusPill(stringResource(R.string.billing_suggested), AuthColors.OrangeText)
        }
        // Price of the chosen period (same chip for every card), else the plan's first period.
        if (showPrice) (p.period(periodMonths) ?: p.periods.firstOrNull())?.let { per ->
            Text(
                // Google Play's own price when this period is sold there, else the Android price list.
                (priceOf(per) ?: BillingText.rupees(per.pricePaise)) + " / " + periodLabel(per.months).lowercase(),
                color = AuthColors.OrangeText, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.ssp,
            )
        }
        val unit = p.unitLabel.ifBlank { stringResource(if (p.family == BillingState.FAMILY_PG) R.string.billing_word_beds else R.string.billing_word_units) }
        Text(
            if (p.unitLimit == null) stringResource(R.string.billing_unlimited, unit) else stringResource(R.string.billing_up_to, p.unitLimit, unit),
            color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp,
        )
        Text(coversText(p.family, p.groupLabel, p.propertyTypes), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
        if (p.description.isNotBlank()) Text(p.description, color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp, modifier = Modifier.padding(top = 4.sdp))
        if (selected && p.features.isNotEmpty()) {
            Spacer(Modifier.height(8.sdp))
            p.features.forEach { f ->
                Row(Modifier.padding(vertical = 2.sdp), verticalAlignment = Alignment.CenterVertically) {
                    val on = f.included != false && (f.value == null || f.value > 0)
                    Icon(painterResource(if (on) R.drawable.ic_check else R.drawable.ic_close), null, tint = if (on) AuthColors.GreenText else AuthColors.Muted, modifier = Modifier.size(16.sdp))
                    Spacer(Modifier.width(8.sdp))
                    Text(
                        if (f.value != null) stringResource(R.string.billing_feature_count, f.label, f.value) else f.label,
                        color = if (on) AuthColors.Ink else AuthColors.Muted, fontFamily = Inter, fontSize = 13.ssp,
                    )
                }
            }
        }
    }
}

/** "Covers: Apartment, Villa" / "Covers: all homes and flats" / "Every property type". */
@Composable
private fun coversText(family: String, groupLabel: String, types: List<com.saferenttechnologies.android.domain.model.BillingTypeRef>?): String = when {
    family == BillingState.FAMILY_ALL -> stringResource(R.string.billing_covers_every)
    types != null && types.isNotEmpty() -> stringResource(R.string.billing_covers, types.joinToString(", ") { it.label })
    else -> stringResource(R.string.billing_covers_all, groupLabel.ifBlank { groupName(family) }.lowercase())
}

/** Fallback tab / group names when the server sends no groupLabel. */
@Composable
private fun groupName(family: String): String = when (family) {
    com.saferenttechnologies.android.domain.model.BillingGroups.RESIDENTIAL -> stringResource(R.string.billing_tab_homes)
    com.saferenttechnologies.android.domain.model.BillingGroups.PG -> stringResource(R.string.billing_tab_pg)
    com.saferenttechnologies.android.domain.model.BillingGroups.COMMERCIAL -> stringResource(R.string.billing_tab_commercial)
    com.saferenttechnologies.android.domain.model.BillingGroups.LAND -> stringResource(R.string.billing_tab_land)
    com.saferenttechnologies.android.domain.model.BillingGroups.ALL -> stringResource(R.string.billing_tab_complete)
    else -> family.lowercase().replaceFirstChar(Char::uppercase)
}

@Composable
private fun UncoveredCard(list: String, coveredBy: String?, onChoose: () -> Unit) {
    val shape = RoundedCornerShape(14.sdp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Amber.copy(alpha = 0.1f)).border(1.sdp, Amber.copy(alpha = 0.4f), shape).padding(12.sdp)) {
        Text(stringResource(R.string.billing_uncovered, list), color = Amber, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.ssp)
        coveredBy?.let { Text(stringResource(R.string.billing_uncovered_have, it.lowercase()), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp) }
        Spacer(Modifier.height(6.sdp))
        OutlineAction(stringResource(R.string.billing_choose_plan), compact = true, onClick = onChoose)
    }
}

/** 1 → "Monthly", 12 → "Yearly", 24 → "2 years", else "N months". */
@Composable
private fun periodLabel(months: Int): String = when (months) {
    1 -> stringResource(R.string.billing_monthly)
    12 -> stringResource(R.string.billing_yearly)
    24 -> stringResource(R.string.billing_two_years)
    else -> stringResource(R.string.billing_unit_months, months)
}

@Composable
private fun CouponField(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    val applied = state.quote?.coupon?.takeIf { state.couponCode != null }
    if (applied != null) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.sdp)).background(AuthColors.GreenBg).border(1.sdp, AuthColors.GreenBorder, RoundedCornerShape(12.sdp)).padding(12.sdp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.billing_coupon_applied, applied.title.ifBlank { applied.code }), color = AuthColors.GreenText, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 13.ssp)
                if (applied.extraDays > 0) Text(stringResource(R.string.billing_coupon_extra_days, applied.extraDays), color = AuthColors.GreenText, fontFamily = Inter, fontSize = 12.ssp)
            }
            TextButton(onClick = { onIntent(BillingIntent.RemoveCoupon) }) { Text(stringResource(R.string.billing_remove), color = AuthColors.Error, fontFamily = Inter) }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = state.couponInput,
            onValueChange = { onIntent(BillingIntent.CouponText(it)) },
            label = { Text(stringResource(R.string.billing_coupon), fontFamily = Inter) },
            singleLine = true,
            isError = state.couponError != null,
            supportingText = state.couponError?.let { { Text(it, fontFamily = Inter) } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            colors = propertyFieldColors(),
            shape = RoundedCornerShape(12.sdp),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.sdp))
        OutlineAction(stringResource(R.string.billing_apply), compact = true, enabled = state.couponInput.isNotBlank() && !state.quoting) { onIntent(BillingIntent.ApplyCoupon) }
    }
}

@Composable
private fun QuoteBlock(state: BillingState) {
    val q = state.quote
    when {
        state.quoting && q == null -> Loading()
        state.quoteError != null -> Text(state.quoteError, color = AuthColors.Error, fontFamily = Inter, fontSize = 13.ssp)
        q != null -> Breakup(q, dim = state.quoting)
    }
}

@Composable
private fun Breakup(q: BillingQuote, dim: Boolean) {
    val b = q.breakup
    val half = trimNumber(q.gstPercent / 2.0)
    Card {
        Text(stringResource(R.string.billing_summary), color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 15.ssp)
        Spacer(Modifier.height(4.sdp))
        val ink = if (dim) AuthColors.Muted else AuthColors.Ink
        Line(stringResource(R.string.billing_row_price), BillingText.rupees(b.listPaise), ink)
        if (b.savePercent > 0) Text(stringResource(R.string.billing_you_save, b.savePercent), color = AuthColors.GreenText, fontFamily = Inter, fontSize = 12.ssp)
        if (b.discountPaise > 0) Line(stringResource(R.string.billing_row_coupon), "−" + BillingText.rupees(b.discountPaise), AuthColors.GreenText)
        Line(stringResource(R.string.billing_row_taxable), BillingText.rupees(b.taxablePaise), ink)
        if (q.intraState && b.igstPaise == 0L) {
            Line(stringResource(R.string.billing_row_cgst, half), BillingText.rupees(b.cgstPaise), ink)
            Line(stringResource(R.string.billing_row_sgst, half), BillingText.rupees(b.sgstPaise), ink)
        } else {
            Line(stringResource(R.string.billing_row_igst, trimNumber(q.gstPercent.toDouble())), BillingText.rupees(b.igstPaise), ink)
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 6.sdp).height(1.sdp).background(AuthColors.Divider))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.billing_row_total), color = ink, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.ssp, modifier = Modifier.weight(1f))
            Text(BillingText.rupees(b.totalPaise), color = ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 17.ssp)
        }
        if (q.proratedRemainingDays != null && q.proratedPeriodDays != null) {
            Text(stringResource(R.string.billing_prorated, q.proratedRemainingDays, q.proratedPeriodDays), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
        }
        val start = BillingText.date(q.startsAt)
        val end = BillingText.date(q.endsAt)
        if (end.isNotBlank()) {
            Text(
                if (start.isNotBlank()) stringResource(R.string.billing_valid, start, end) else stringResource(R.string.billing_valid_till, end),
                color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp,
            )
        }
    }
}

@Composable
private fun Line(label: String, value: String, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.sdp)) {
        Text(label, color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp, modifier = Modifier.weight(1f))
        Text(value, color = color, fontFamily = Inter, fontSize = 13.ssp)
    }
}

@Composable
private fun PayBar(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    if (state.playPeriod != null) return PlayPayBar(state, onIntent)
    val q = state.quote ?: return
    Column(Modifier.fillMaxWidth().background(AuthColors.Background).padding(horizontal = 16.sdp, vertical = 10.sdp)) {
        state.payError?.let {
            Text(it, color = AuthColors.Error, fontFamily = Inter, fontSize = 13.ssp)
            Spacer(Modifier.height(6.sdp))
        }
        if (state.checkout != null && !state.paying && state.payError != null) {
            AuthPrimaryButton(text = stringResource(R.string.billing_try_again), enabled = true, loading = false, onClick = { onIntent(BillingIntent.TryAgain) }, fontSize = 16.ssp)
        } else {
            AuthPrimaryButton(
                text = stringResource(R.string.billing_pay, BillingText.rupees(q.breakup.totalPaise)),
                enabled = !state.quoting && q.breakup.totalPaise >= 0,
                loading = state.paying,
                onClick = { onIntent(BillingIntent.Pay) },
                fontSize = 16.ssp,
            )
        }
    }
}

// ======================= history =======================

@Composable
private fun History(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.sdp, vertical = 8.sdp)) {
        when {
            state.history.isEmpty() && state.historyLoading -> Loading()
            state.history.isEmpty() && state.historyError != null -> ErrorRetry(state.historyError) { onIntent(BillingIntent.MoreHistory) }
            state.history.isEmpty() -> Text(stringResource(R.string.billing_history_empty), color = AuthColors.Body, fontFamily = Inter, fontSize = 14.ssp, modifier = Modifier.padding(top = 24.sdp).fillMaxWidth(), textAlign = TextAlign.Center)
            else -> {
                state.history.forEach { h -> HistoryRow(h, state.invoiceBusy == h.invoiceId) { onIntent(BillingIntent.Invoice(h)) }; Spacer(Modifier.height(8.sdp)) }
                if (state.historyPage < state.historyPages) {
                    OutlineAction(stringResource(R.string.billing_load_more), enabled = !state.historyLoading, modifier = Modifier.fillMaxWidth()) { onIntent(BillingIntent.MoreHistory) }
                }
            }
        }
        Spacer(Modifier.height(24.sdp))
    }
}

@Composable
private fun HistoryRow(h: BillingHistoryItem, busy: Boolean, onInvoice: () -> Unit) {
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(h.title, color = AuthColors.Ink, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.ssp)
                Text(listOfNotNull(BillingText.date(h.paidAt ?: h.createdAt).ifBlank { null }, h.method).joinToString(" · "), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(BillingText.rupees(h.totalPaise), color = AuthColors.Ink, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.ssp)
                StatusPill(orderLabel(h.status), orderColor(h.status))
            }
        }
        if (h.refundedPaise > 0) Text(stringResource(R.string.billing_refunded, BillingText.rupees(h.refundedPaise)), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
        if (h.invoiceId != null) {
            Spacer(Modifier.height(4.sdp))
            OutlineAction(h.invoiceNumber ?: stringResource(R.string.billing_invoice), icon = R.drawable.ic_document, compact = true, enabled = !busy, onClick = onInvoice)
        }
    }
}

// ======================= referral =======================

@Composable
private fun Referral(state: BillingState, onIntent: (BillingIntent) -> Unit, share: (String) -> Unit) {
    val r = state.referral
    val shareText = r?.let { stringResource(R.string.billing_referral_share_text, it.code) }.orEmpty()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.sdp, vertical = 8.sdp)) {
        when {
            r == null && state.referralError != null -> ErrorRetry(state.referralError) { onIntent(BillingIntent.OpenReferral) }
            r == null -> Loading()
            else -> {
                Text(stringResource(R.string.billing_referral_body, r.rewardDays), color = AuthColors.Body, fontFamily = Inter, fontSize = 14.ssp)
                Spacer(Modifier.height(12.sdp))
                Card(fill = AuthColors.OrangeSoft, stroke = AuthColors.OrangeSoft) {
                    Text(stringResource(R.string.billing_referral_code), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
                    Text(r.code, color = AuthColors.OrangeText, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 24.ssp)
                    Text(stringResource(R.string.billing_referral_stats, r.joined, r.rewarded), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
                }
                Spacer(Modifier.height(12.sdp))
                AuthPrimaryButton(text = stringResource(R.string.billing_referral_share), enabled = r.code.isNotBlank(), loading = false, onClick = { share(shareText) }, leadingIcon = R.drawable.ic_share, fontSize = 16.ssp)
                val paidBefore = state.me?.plans?.any { it.source == "PAID" } == true
                if (r.referredBy == null && !paidBefore) {
                    Spacer(Modifier.height(24.sdp))
                    Text(stringResource(R.string.billing_referral_have), color = AuthColors.Ink, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.ssp)
                    Spacer(Modifier.height(6.sdp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = state.referralInput,
                            onValueChange = { onIntent(BillingIntent.ReferralText(it)) },
                            label = { Text(stringResource(R.string.billing_referral_hint), fontFamily = Inter) },
                            singleLine = true,
                            isError = state.referralApplyError != null,
                            supportingText = state.referralApplyError?.let { { Text(it, fontFamily = Inter) } },
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                            colors = propertyFieldColors(),
                            shape = RoundedCornerShape(12.sdp),
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.sdp))
                        OutlineAction(stringResource(R.string.billing_apply), compact = true, enabled = state.referralInput.isNotBlank() && !state.referralBusy) { onIntent(BillingIntent.ApplyReferral) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.sdp))
    }
}

// ======================= overlays & bits =======================

@Composable
private fun Confirming() {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(enabled = true, onClick = {}), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.sdp).clip(RoundedCornerShape(20.sdp)).background(AuthColors.Background).padding(24.sdp), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = AuthColors.Orange, strokeWidth = 3.sdp, modifier = Modifier.size(36.sdp))
            Spacer(Modifier.height(12.sdp))
            Text(stringResource(R.string.billing_confirming), color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 17.ssp)
            Text(stringResource(R.string.billing_confirming_body), color = AuthColors.Body, fontFamily = Inter, fontSize = 13.ssp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Success(s: BillingSuccess, onDone: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(AuthColors.Background).statusBarsPadding().navigationBarsPadding().padding(24.sdp).clickable(enabled = true, onClick = {}),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(72.sdp).clip(CircleShape).background(AuthColors.GreenBg), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_check_circle), null, tint = AuthColors.GreenText, modifier = Modifier.size(40.sdp))
        }
        Spacer(Modifier.height(16.sdp))
        Text(stringResource(R.string.billing_success_title), color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 22.ssp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.sdp))
        val end = BillingText.date(s.endsAt)
        Text(
            when {
                s.title.isNotBlank() && end.isNotBlank() -> stringResource(R.string.billing_success_body, s.title, end)
                end.isNotBlank() -> stringResource(R.string.billing_success_till, end)
                s.title.isNotBlank() -> s.title
                else -> stringResource(R.string.billing_success_plain)
            },
            color = AuthColors.Body, fontFamily = Inter, fontSize = 15.ssp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.sdp))
        AuthPrimaryButton(text = stringResource(R.string.billing_done), enabled = true, loading = false, onClick = onDone, fontSize = 16.ssp)
    }
}

@Composable
private fun CodeDialog(
    title: String,
    body: String?,
    value: String,
    label: String,
    error: String?,
    busy: Boolean,
    confirm: String,
    onValue: (String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title, fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                body?.let { Text(it, fontFamily = Inter, fontSize = 13.ssp, color = AuthColors.Body); Spacer(Modifier.height(8.sdp)) }
                OutlinedTextField(
                    value = value,
                    onValueChange = onValue,
                    label = { Text(label, fontFamily = Inter) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it, fontFamily = Inter) } },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                    colors = propertyFieldColors(),
                    shape = RoundedCornerShape(12.sdp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = value.isNotBlank() && !busy) {
                if (busy) CircularProgressIndicator(color = AuthColors.Orange, strokeWidth = 2.sdp, modifier = Modifier.size(18.sdp))
                else Text(confirm, color = if (value.isNotBlank()) AuthColors.OrangeText else AuthColors.Muted, fontFamily = Inter)
            }
        },
        dismissButton = {
            Row {
                extra?.invoke()
                TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.billing_cancel), color = AuthColors.Body, fontFamily = Inter) }
            }
        },
        containerColor = AuthColors.Background,
    )
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.sdp, vertical = 6.sdp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(TOP_ICON).clip(CircleShape).background(AuthColors.Surface).clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_chevron_left), stringResource(R.string.add_property_back), tint = AuthColors.Ink, modifier = Modifier.size(TOP_ICON_GLYPH)) }
        Spacer(Modifier.width(12.sdp))
        Text(title, color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.ExtraBold, fontSize = 20.ssp)
    }
}

@Composable
private fun Card(fill: Color = AuthColors.Surface, stroke: Color = AuthColors.Border, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.sdp)
    Column(Modifier.fillMaxWidth().clip(shape).background(fill).border(1.sdp, stroke, shape).padding(14.sdp), verticalArrangement = Arrangement.spacedBy(4.sdp), content = content)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = AuthColors.Ink, fontFamily = PlusJakartaSans, fontWeight = FontWeight.Bold, fontSize = 15.ssp, modifier = Modifier.padding(vertical = 6.sdp))
}

@Composable
private fun LinkRow(icon: Int, title: String, value: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.sdp).clip(RoundedCornerShape(14.sdp)).background(AuthColors.Surface).clickable(role = Role.Button, onClick = onClick).padding(14.sdp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = AuthColors.OrangeText, modifier = Modifier.size(20.sdp))
        Spacer(Modifier.width(12.sdp))
        Column(Modifier.weight(1f)) {
            Text(title, color = AuthColors.Ink, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 14.ssp)
            value?.let { Text(it, color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp) }
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, tint = AuthColors.Muted, modifier = Modifier.size(18.sdp))
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text,
        color = if (selected) AuthColors.OrangeText else AuthColors.Body,
        fontFamily = Inter, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.ssp,
        modifier = Modifier.clip(shape).background(if (selected) AuthColors.OrangeSoft else AuthColors.Surface)
            .border(1.sdp, if (selected) AuthColors.Orange else AuthColors.Border, shape)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.sdp, vertical = 8.sdp),
    )
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxWidth().padding(32.sdp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = AuthColors.Orange, strokeWidth = 3.sdp, modifier = Modifier.size(32.sdp))
    }
}

@Composable
private fun ErrorRetry(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.sdp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = AuthColors.Body, fontFamily = Inter, fontSize = 14.ssp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.sdp))
        OutlineAction(stringResource(R.string.billing_try_again), icon = R.drawable.ic_refresh, compact = true, onClick = onRetry)
    }
}

@Composable
private fun statusLabel(s: String) = stringResource(
    when (s) {
        "ACTIVE" -> R.string.billing_status_active
        "GRACE" -> R.string.billing_status_grace
        "EXPIRED" -> R.string.billing_status_expired
        "CANCELLED" -> R.string.billing_status_cancelled
        else -> R.string.billing_status_none
    },
)

@Composable
private fun statusColor(s: String) = when (s) {
    "ACTIVE" -> AuthColors.Green
    "GRACE" -> AuthColors.Error
    else -> AuthColors.Body
}

@Composable
private fun orderLabel(s: String) = stringResource(
    when (s) {
        "PAID" -> R.string.billing_order_paid
        "FAILED" -> R.string.billing_order_failed
        "REFUNDED", "PARTIALLY_REFUNDED" -> R.string.billing_order_refunded
        "EXPIRED" -> R.string.billing_order_expired
        else -> R.string.billing_order_pending
    },
)

@Composable
private fun orderColor(s: String) = when (s) {
    "PAID" -> AuthColors.Green
    "FAILED" -> AuthColors.Error
    "CREATED", "PENDING" -> Amber
    else -> AuthColors.Body
}

/** "STARTER" → "Starter". */
private fun humanCode(code: String) = code.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

/** 9.0 → "9", 4.5 → "4.5". */
private fun trimNumber(d: Double) = if (d % 1.0 == 0.0) d.toInt().toString() else d.toString()

/** Dashboard card: plan ending soon / in grace / expired, with Renew → plans (preselected). */
@Composable
fun PlanRenewCard(r: com.saferenttechnologies.android.domain.model.PlanReminder, inAppPurchase: Boolean, modifier: Modifier = Modifier, onRenew: () -> Unit) {
    val kind = r.kind
    val color = when (kind) {
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRED -> AuthColors.Error
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.GRACE -> AuthColors.Error
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRING -> Amber
    }
    val label = r.label.ifBlank { stringResource(R.string.billing_title) }
    val title = when (kind) {
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRED -> stringResource(R.string.plan_card_expired, label)
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.GRACE -> stringResource(R.string.plan_card_grace, label)
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRING ->
            if (r.daysLeft <= 0) stringResource(R.string.plan_card_today, label)
            else androidx.compose.ui.res.pluralStringResource(R.plurals.plan_card_expiring, r.daysLeft, label, r.daysLeft)
    }
    val graceDay = com.saferenttechnologies.android.domain.model.IsoTime.prettyDay(r.graceEndsAt)
    val body = when (kind) {
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRED -> stringResource(if (inAppPurchase) R.string.plan_card_expired_body else R.string.plan_card_expired_info)
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.GRACE ->
            if (graceDay.isNotBlank()) stringResource(if (inAppPurchase) R.string.plan_card_grace_body else R.string.plan_card_grace_info, graceDay)
            else stringResource(if (inAppPurchase) R.string.plan_card_grace_body_plain else R.string.plan_card_grace_info_plain)
        com.saferenttechnologies.android.domain.model.PlanReminder.Kind.EXPIRING -> stringResource(if (inAppPurchase) R.string.plan_card_expiring_body else R.string.plan_card_expiring_info)
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.sdp)).background(color.copy(alpha = 0.08f))
            .border(1.sdp, color.copy(alpha = 0.35f), RoundedCornerShape(14.sdp)).padding(12.sdp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_star), null, tint = color, modifier = Modifier.size(20.sdp))
        Spacer(Modifier.width(10.sdp))
        Column(Modifier.weight(1f)) {
            Text(title, color = AuthColors.Ink, fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.ssp)
            Text(body, color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
        }
        Spacer(Modifier.width(8.sdp))
        Text(
            stringResource(if (inAppPurchase) R.string.billing_renew else R.string.plan_card_see_plan),
            color = Color.White,
            fontFamily = Inter,
            fontWeight = FontWeight.Bold,
            fontSize = 12.ssp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(AuthColors.Orange).clickable(role = Role.Button, onClick = onRenew)
                .padding(horizontal = 14.sdp, vertical = 8.sdp),
        )
    }
}


/** Google Play period: "Pay ₹199.00" with Play's price; Google shows Play or Razorpay (user choice) after this. */
@Composable
private fun PlayPayBar(state: BillingState, onIntent: (BillingIntent) -> Unit) {
    val price = state.playPrice
    Column(Modifier.fillMaxWidth().background(AuthColors.Background).padding(horizontal = 16.sdp, vertical = 10.sdp)) {
        state.payError?.let {
            Text(it, color = AuthColors.Error, fontFamily = Inter, fontSize = 13.ssp)
            Spacer(Modifier.height(6.sdp))
        }
        // New end date from the quote; an upgrade starts now with the unused days added.
        state.quote?.let { q ->
            val line = when {
                q.purpose == "UPGRADE" -> stringResource(R.string.billing_upgrade_note, BillingText.date(q.endsAt))
                q.endsAt != null -> stringResource(R.string.billing_runs_until, BillingText.date(q.endsAt))
                else -> null
            }
            line?.let { Text(it, color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp); Spacer(Modifier.height(6.sdp)) }
        }
        if (price == null && state.storePrices.isNotEmpty()) {
            Text(stringResource(R.string.billing_store_unavailable), color = AuthColors.Body, fontFamily = Inter, fontSize = 12.ssp)
            Spacer(Modifier.height(6.sdp))
        }
        AuthPrimaryButton(
            text = if (price != null) stringResource(R.string.billing_pay, price) else stringResource(R.string.billing_pay_plain),
            enabled = price != null && !state.paying,
            loading = state.paying,
            onClick = { onIntent(BillingIntent.Pay) },
            fontSize = 16.ssp,
        )
        Spacer(Modifier.height(4.sdp))
        Text(stringResource(R.string.billing_play_note), color = AuthColors.Muted, fontFamily = Inter, fontSize = 11.ssp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    }
}
