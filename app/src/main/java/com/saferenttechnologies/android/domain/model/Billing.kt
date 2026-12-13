package com.saferenttechnologies.android.domain.model

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

// ======================= /billing/me =======================

data class BillingPlanRef(val code: String, val name: String)

/** A property type a plan covers ({"key":"APARTMENT","label":"Apartment"}). */
data class BillingTypeRef(val key: String, val label: String)

/** Property types the landlord has that no live plan covers ("Shop (2)"). */
data class BillingUncovered(val typeKey: String, val label: String, val group: String, val count: Int)

/**
 * One plan the signed in landlord has. [family] = the plan's group:
 * RESIDENTIAL | PG | COMMERCIAL | LAND | ALL (admin can add more).
 */
data class BillingFamily(
    val family: String,
    val groupLabel: String,
    val plan: BillingPlanRef?,
    /** null = every type of the group (ALL: every type). */
    val propertyTypes: List<BillingTypeRef>?,
    /** NONE | ACTIVE | GRACE | EXPIRED | CANCELLED */
    val status: String,
    val live: Boolean,
    /** null = unlimited. */
    val unitLimit: Int?,
    val unitsUsed: Int,
    val occupied: Int,
    val periodMonths: Int?,
    val startsAt: String?,
    val endsAt: String?,
    val graceEndsAt: String?,
    val daysLeft: Int?,
    val autoRenew: Boolean,
    val cancelAtPeriodEnd: Boolean,
    /** Plan code of a downgrade waiting for the next renewal (null = none). */
    val scheduledPlanCode: String?,
    val source: String?,
) {
    val hasPlan: Boolean get() = plan != null && status != "NONE"

    /** Does this plan cover [typeKey] of [group]? */
    fun covers(group: String, typeKey: String): Boolean =
        family == BillingGroups.ALL || (family == group && (propertyTypes == null || propertyTypes.any { it.key.equals(typeKey, true) }))
}

data class BillingFree(
    /** AVAILABLE | IN_USE | USED_UP | RESET | USED_ON_ANOTHER_ACCOUNT */
    val status: String,
    val propertyId: String?,
    /** UNIT | PG_BEDS */
    val kind: String?,
    val listingLive: Boolean,
    val listingEndsAt: String?,
    val listingRenewalsLeft: Int,
    val pgFreeUntil: String?,
    val pgBedsLimit: Int,
    val firstTenancyUsed: Boolean,
    val usedUpReason: String?,
)

data class BillingBalance(val addonCode: String, val quantity: Int)

/** type: GRACE | EXPIRING | EXPIRED | … */
data class BillingBanner(val type: String, val family: String?, val message: String)

data class BillingMe(
    val enforcement: Boolean,
    /** Only the plans the landlord has (one card each). */
    val plans: List<BillingFamily>,
    val uncovered: List<BillingUncovered>,
    val free: BillingFree?,
    val features: Map<String, Boolean>,
    val allowances: Map<String, Int>,
    val balances: List<BillingBalance>,
    val billingGstin: String?,
    val banner: BillingBanner?,
) {
    fun family(code: String) = plans.firstOrNull { it.family == code }

    /** A live plan covers this type (ALL covers everything). */
    fun covered(group: String, typeKey: String) = plans.any { it.live && it.covers(group, typeKey) }

    /** The free property is gone (used up here or on another account). */
    val freeUsed: Boolean get() = free?.status in setOf("USED_UP", "USED_ON_ANOTHER_ACCOUNT")

    /** Missing key = allowed (the server decides; we only grey out what it says is off). */
    fun allows(feature: String) = features[feature] != false
}

// ======================= /billing/plans =======================

/** One billing period of a plan with its own server price. */
data class BillingPeriod(
    val months: Int,
    /** Android price list from the server (also what Razorpay charges when the user picks it on the choice screen). */
    val pricePaise: Long,
    val savePercent: Int,
    /** Google Play subscription product + prepaid base plan for this period (null = not sold in this app). */
    val googleProductId: String? = null,
    val googleBasePlanId: String? = null,
)

/** POST billing/google/intent: our order for one Play purchase. */
data class GooglePlayIntent(val orderId: String, val obfuscatedAccountId: String, val productId: String, val basePlanId: String)
data class BillingFeature(val key: String, val label: String, val included: Boolean?, val value: Int?)

data class BillingPlan(
    val code: String,
    val name: String,
    /** RESIDENTIAL | PG | COMMERCIAL | LAND | ALL (admin can add more). */
    val family: String,
    /** "Homes and flats" … (from the server). */
    val groupLabel: String,
    /** null = every type of the group (ALL: every type). */
    val propertyTypes: List<BillingTypeRef>?,
    val description: String,
    val version: Int,
    val sortOrder: Int,
    /** null = unlimited. */
    val unitLimit: Int?,
    /** "units", "beds" … (from the server). */
    val unitLabel: String,
    val periods: List<BillingPeriod>,
    val features: List<BillingFeature>,
) {
    fun period(months: Int?) = periods.firstOrNull { it.months == months }
}

data class BillingAddon(val code: String, val name: String, val pricePaise: Long)

data class BillingFreeInfo(val pgBeds: Int, val pgMonths: Int, val listingDays: Int, val listingRenewals: Int, val features: List<BillingFeature>)

data class BillingCatalog(
    val plans: List<BillingPlan>,
    val addons: List<BillingAddon>,
    val free: BillingFreeInfo?,
    val gstPercent: Int,
    /** Server: plans can be bought on this platform right now (false → show plans only, no prices / Pay). */
    val sellable: Boolean = true,
)

// ======================= quote / checkout =======================

/** What the landlord wants to buy (the body of /quote and /checkout). */
sealed interface BillingRequest {
    val couponCode: String?

    data class Plan(val planCode: String, val periodMonths: Int, override val couponCode: String? = null) : BillingRequest
    data class Addon(val addonCode: String, val quantity: Int, override val couponCode: String? = null) : BillingRequest

    fun withCoupon(code: String?): BillingRequest = when (this) {
        is Plan -> copy(couponCode = code)
        is Addon -> copy(couponCode = code)
    }
}

data class BillingBreakup(
    val listPaise: Long,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val taxablePaise: Long,
    val cgstPaise: Long,
    val sgstPaise: Long,
    val igstPaise: Long,
    val gstPaise: Long,
    val totalPaise: Long,
    /** How much this period saves against paying monthly (0 = none). */
    val savePercent: Int,
)

data class BillingCouponApplied(val code: String, val title: String, val discountPaise: Long, val extraDays: Int)
data class BillingCouponError(val code: String, val message: String)

data class BillingQuote(
    /** NEW | RENEW | UPGRADE | ADDON */
    val purpose: String,
    val family: String?,
    val planName: String?,
    val periodMonths: Int?,
    val breakup: BillingBreakup,
    val startsAt: String?,
    val endsAt: String?,
    val proratedRemainingDays: Int?,
    val proratedPeriodDays: Int?,
    val coupon: BillingCouponApplied?,
    val couponError: BillingCouponError?,
    val gstPercent: Int,
    val intraState: Boolean,
)

data class BillingCheckout(
    val orderId: String,
    /** CREATED | PAID (total was 0) */
    val status: String,
    val gatewayOrderId: String?,
    val keyId: String?,
    val amountPaise: Long,
    val currency: String,
    val prefillName: String,
    val prefillEmail: String,
    val prefillContact: String,
)

data class BillingOrderStatus(val id: String, val purpose: String, val status: String)

// ======================= history, redeem, referral =======================

data class BillingHistoryItem(
    val id: String,
    val purpose: String,
    val title: String,
    val status: String,
    val totalPaise: Long,
    val refundedPaise: Long,
    val method: String?,
    val paidAt: String?,
    val createdAt: String,
    val invoiceId: String?,
    val invoiceNumber: String?,
)

data class BillingHistoryPage(val items: List<BillingHistoryItem>, val page: Int, val totalPages: Int)

data class BillingRedeemResult(val type: String, val planCode: String?, val days: Int?, val endsAt: String?, val title: String)

data class BillingReferral(val code: String, val joined: Int, val rewarded: Int, val rewardDays: Int, val referredBy: String?)

// ======================= 402 =======================

/** HTTP 402 PLAN_REQUIRED. reason: FEATURE | UNIT_LIMIT | FREE_USED_UP | EXPIRED. suggestedPlan: STARTER, PRO, PG_STARTER, PG_PRO … */
data class PlanRequiredInfo(
    val message: String,
    val feature: String?,
    val suggestedPlan: String?,
    val reason: String,
    /** App side check (Add property, reason PLAN_NEEDED): the group's tab to open and the texts for the body. */
    val group: String? = null,
    val groupLabel: String? = null,
    val typeLabel: String? = null,
)

// ======================= helpers (pure, unit-testable) =======================

object BillingText {
    private val IST: TimeZone = TimeZone.getTimeZone("Asia/Kolkata")

    /** 99900 → "₹999"; 212294 → "₹2,122.94". Indian grouping. */
    fun rupees(paise: Long): String {
        val negative = paise < 0
        val abs = kotlin.math.abs(paise)
        val whole = Money.inr(BigDecimal(abs / 100))
        val rest = abs % 100
        val text = if (rest == 0L) whole else whole + "." + rest.toString().padStart(2, '0')
        return if (negative) "-$text" else text
    }

    /** ISO instant → "4 Dec 2027" in IST (plan dates end 23:59:59 IST). */
    fun date(iso: String?): String {
        if (iso.isNullOrBlank()) return ""
        val parsed = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd'T'HH:mm:ssX").firstNotNullOfOrNull { p ->
            runCatching { SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso) }.getOrNull()
        } ?: return runCatching {
            SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso.take(10))!!)
        }.getOrDefault(iso)
        return SimpleDateFormat("d MMM yyyy", Locale.getDefault()).apply { timeZone = IST }.format(parsed)
    }

    /** Days between now and [iso] (rounded up), null if it can't be read. */
    fun daysUntil(iso: String?, now: Long = System.currentTimeMillis()): Int? {
        if (iso.isNullOrBlank()) return null
        val t = listOf("yyyy-MM-dd'T'HH:mm:ss.SSSX", "yyyy-MM-dd'T'HH:mm:ssX").firstNotNullOfOrNull { p ->
            runCatching { SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)?.time }.getOrNull()
        } ?: return null
        val diff = t - now
        return if (diff <= 0) 0 else ((diff + 86_399_999L) / 86_400_000L).toInt()
    }

    /** GSTIN format: 2 digits, 5 letters, 4 digits, 1 letter, 1 alnum, Z, 1 alnum. */
    fun gstinOk(text: String) = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$").matches(text.trim().uppercase())
}

/** Plan groups (families). Codes and prices always come from the API; only the group order is fixed here. */
object BillingGroups {
    const val RESIDENTIAL = "RESIDENTIAL"
    const val PG = "PG"
    const val COMMERCIAL = "COMMERCIAL"
    const val LAND = "LAND"
    const val ALL = "ALL"

    /** Tab order: Homes and flats, PG and hostels, Commercial, Land and plots, Complete (unknown groups after). */
    val ORDER = listOf(RESIDENTIAL, PG, COMMERCIAL, LAND, ALL)

    fun sorted(groups: Collection<String>): List<String> =
        groups.distinct().sortedWith(compareBy({ ORDER.indexOf(it).let { i -> if (i < 0) ORDER.size else i } }, { it }))

    /**
     * Billing group of a property type: a plan that lists the type wins; else PG / hostel types → PG,
     * the type's category (COMMERCIAL, LAND / PLOT / AGRICULTURAL) → that group, everything else → RESIDENTIAL.
     */
    fun groupOf(typeKey: String, category: String?, plans: List<BillingPlan>): String {
        plans.firstOrNull { it.family != ALL && it.propertyTypes?.any { t -> t.key.equals(typeKey, true) } == true }?.let { return it.family }
        val key = typeKey.uppercase()
        val cat = category.orEmpty().uppercase()
        return when {
            key == "PG" || key.startsWith("PG_") || key.contains("HOSTEL") || cat.contains("PG") || cat.contains("HOSTEL") -> PG
            cat.contains("COMMERCIAL") -> COMMERCIAL
            cat.contains("LAND") || cat.contains("PLOT") || cat.contains("AGRI") || key.contains("PLOT") || key.contains("LAND") -> LAND
            else -> RESIDENTIAL
        }
    }
}

/**
 * Dashboard "renew" card (pure, unit-tested): the most urgent plan. EXPIRED first, then GRACE,
 * then a live plan ending within [WARN_DAYS] days. null = nothing to say.
 */
data class PlanReminder(
    val kind: Kind,
    val family: String,
    val label: String,
    val planCode: String?,
    /** Days until the plan ends (0 = today). */
    val daysLeft: Int,
    /** Grace: last day everything still works ("" when unknown). */
    val graceEndsAt: String,
) {
    enum class Kind { EXPIRING, GRACE, EXPIRED }

    companion object {
        const val WARN_DAYS = 7
        private const val DAY = 24L * 60 * 60 * 1000

        fun of(me: BillingMe?, nowMillis: Long = System.currentTimeMillis()): PlanReminder? {
            val plans = me?.plans.orEmpty().filter { it.plan != null }
            fun days(f: BillingFamily): Int? = f.daysLeft ?: f.endsAt?.let(IsoTime::parse)?.let { ((it - nowMillis).coerceAtLeast(0) / DAY).toInt() }
            fun make(f: BillingFamily, kind: Kind) = PlanReminder(kind, f.family, f.groupLabel.ifBlank { f.plan?.name.orEmpty() }, f.plan?.code, days(f) ?: 0, f.graceEndsAt.orEmpty())
            // Expired, or cancelled and already ended (not live any more).
            plans.firstOrNull { it.status == "EXPIRED" || (it.status == "CANCELLED" && !it.live) }?.let { return make(it, Kind.EXPIRED) }
            plans.firstOrNull { it.status == "GRACE" }?.let { return make(it, Kind.GRACE) }
            return plans.filter { it.status == "ACTIVE" && !it.cancelAtPeriodEnd }
                .mapNotNull { f -> days(f)?.takeIf { it <= WARN_DAYS }?.let { f to it } }
                .minByOrNull { it.second }
                ?.let { make(it.first, Kind.EXPIRING) }
        }
    }
}
