package com.saferenttechnologies.android.data.billing

import com.saferenttechnologies.android.data.remote.ApiCache
import com.saferenttechnologies.android.data.remote.ApiResult
import com.saferenttechnologies.android.data.remote.BillingApi
import com.saferenttechnologies.android.data.remote.SafeApiCall
import com.saferenttechnologies.android.data.remote.dto.ApiEnvelope
import com.saferenttechnologies.android.domain.model.AppError
import com.saferenttechnologies.android.domain.model.AppResult
import com.saferenttechnologies.android.domain.model.BillingAddon
import com.saferenttechnologies.android.domain.model.BillingBalance
import com.saferenttechnologies.android.domain.model.BillingBanner
import com.saferenttechnologies.android.domain.model.BillingBreakup
import com.saferenttechnologies.android.domain.model.BillingCatalog
import com.saferenttechnologies.android.domain.model.BillingCheckout
import com.saferenttechnologies.android.domain.model.BillingCouponApplied
import com.saferenttechnologies.android.domain.model.BillingCouponError
import com.saferenttechnologies.android.domain.model.BillingFamily
import com.saferenttechnologies.android.domain.model.BillingFeature
import com.saferenttechnologies.android.domain.model.BillingFree
import com.saferenttechnologies.android.domain.model.BillingFreeInfo
import com.saferenttechnologies.android.domain.model.BillingHistoryItem
import com.saferenttechnologies.android.domain.model.BillingHistoryPage
import com.saferenttechnologies.android.domain.model.BillingMe
import com.saferenttechnologies.android.domain.model.BillingOrderStatus
import com.saferenttechnologies.android.domain.model.BillingPeriod
import com.saferenttechnologies.android.domain.model.BillingPlan
import com.saferenttechnologies.android.domain.model.BillingPlanRef
import com.saferenttechnologies.android.domain.model.BillingQuote
import com.saferenttechnologies.android.domain.model.BillingRedeemResult
import com.saferenttechnologies.android.domain.model.BillingReferral
import com.saferenttechnologies.android.domain.model.BillingRequest
import com.saferenttechnologies.android.domain.model.BillingTypeRef
import com.saferenttechnologies.android.domain.model.BillingUncovered
import com.saferenttechnologies.android.domain.repository.BillingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import retrofit2.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Billing calls. Every call name starts with "billing" so SafeApiCall never logs the URL
 * (order / invoice ids) or server messages (may hold amounts). Nothing here logs codes or amounts.
 */
@Singleton
class BillingRepositoryImpl @Inject constructor(
    private val api: BillingApi,
    private val safeApiCall: SafeApiCall,
) : BillingRepository {

    override suspend fun me() = call("billing GET me", { api.me() }) { d, _ -> BillingMapper.me(d) }

    override suspend fun plans() = call("billing GET plans", { api.plans() }) { d, _ -> BillingMapper.catalog(d) }

    override suspend fun quote(request: BillingRequest) =
        call("billing POST quote", { api.quote(BillingMapper.requestBody(request)) }, clearCache = false) { d, _ -> BillingMapper.quote(d) }

    override suspend fun googleIntent(planCode: String, months: Int) =
        call("billing POST google intent", { api.googleIntent(buildJsonObject { put("planCode", planCode); put("periodMonths", months) }) }) { d, _ -> BillingMapper.googleIntent(d) }

    override suspend fun googleVerify(purchaseToken: String, productId: String, orderId: String?) =
        call("billing POST google verify", {
            api.googleVerify(buildJsonObject {
                put("purchaseToken", purchaseToken)
                put("productId", productId)
                if (orderId != null) put("orderId", orderId)
            })
        }) { d, _ -> (d as? JsonObject)?.get("pending")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content == "true" } ?: false }

    override suspend fun googleAlternative(orderId: String, externalTransactionToken: String) =
        call("billing POST google alternative", {
            api.googleAlternative(buildJsonObject { put("orderId", orderId); put("externalTransactionToken", externalTransactionToken) })
        }) { d, _ -> BillingMapper.checkout(d) }

    override suspend fun checkout(request: BillingRequest, idempotencyKey: String) =
        call("billing POST checkout", { api.checkout(idempotencyKey, BillingMapper.requestBody(request)) }) { d, _ -> BillingMapper.checkout(d) }

    override suspend fun verify(orderId: String, paymentId: String, gatewayOrderId: String, signature: String) =
        call("billing POST verify", {
            api.verify(
                orderId,
                buildJsonObject {
                    put("razorpayPaymentId", paymentId)
                    put("razorpayOrderId", gatewayOrderId)
                    put("razorpaySignature", signature)
                },
            )
        }) { d, _ -> BillingMapper.orderStatus((d as? JsonObject)?.get("order") ?: d) }

    override suspend fun order(orderId: String) =
        call("billing GET order", { api.order(orderId) }) { d, _ -> BillingMapper.orderStatus((d as? JsonObject)?.get("order") ?: d) }

    override suspend fun history(page: Int): AppResult<BillingHistoryPage> =
        when (val r = safeApiCall("billing GET history") { api.history(page, PAGE_SIZE) }) {
            is ApiResult.Success -> AppResult.Success(BillingMapper.history(r.data ?: JsonNull, r.meta, page))
            is ApiResult.NotModified -> AppResult.Failure(AppError.Parse())
            is ApiResult.Failure -> AppResult.Failure(r.error)
        }

    override suspend fun invoicePdf(invoiceId: String): AppResult<ByteArray> = withContext(Dispatchers.IO) {
        try {
            val res = api.invoicePdf(invoiceId)
            val body = res.body()
            if (res.isSuccessful && body != null) AppResult.Success(body.use { it.bytes() })
            else AppResult.Failure(AppError.Server(res.code(), message = "Couldn't get the invoice. Please try again."))
        } catch (e: IOException) {
            AppResult.Failure(AppError.Network())
        }
    }

    override suspend fun redeem(code: String) =
        call("billing POST redeem", { api.redeem(buildJsonObject { put("code", code.trim()) }) }) { d, _ -> BillingMapper.redeem(d) }

    override suspend fun referral() = call("billing GET referral", { api.referral() }) { d, _ -> BillingMapper.referral(d) }

    override suspend fun applyReferral(code: String) =
        call("billing POST referral apply", { api.applyReferral(buildJsonObject { put("code", code.trim()) }) }) { d, _ ->
            (d as? JsonObject)?.let { BillingMapper.intOf(it, "rewardDays") } ?: 0
        }

    override suspend fun cancel(family: String) = call("billing POST cancel", { api.cancel(family) }) { d, _ -> BillingMapper.me(d) }

    override suspend fun resume(family: String) = call("billing POST resume", { api.resume(family) }) { d, _ -> BillingMapper.me(d) }

    override suspend fun scheduleChange(family: String, planCode: String?) =
        call("billing PUT scheduled change", { api.scheduledChange(family, buildJsonObject { put("planCode", planCode) }) }) { d, _ -> BillingMapper.me(d) }

    override suspend fun renewFreeListing() = call("billing POST free listing renew", { api.renewFreeListing() }) { d, _ -> BillingMapper.me(d) }

    override suspend fun saveGstin(gstin: String?) =
        call("billing PUT gstin", { api.gstin(buildJsonObject { put("gstin", gstin?.trim()?.uppercase()?.ifBlank { null }) }) }) { d, _ -> BillingMapper.me(d) }

    /** Errors stay as they come (Server with errorCode / details) so screens can read the billing codes. */
    private suspend fun <R> call(
        name: String,
        request: suspend () -> Response<ApiEnvelope<JsonElement>>,
        clearCache: Boolean = true,
        map: (data: JsonElement, message: String) -> R?,
    ): AppResult<R> = when (val r = safeApiCall(name, request)) {
        is ApiResult.Success -> {
            // A plan change unlocks / locks features everywhere → no stale cached screens.
            if (clearCache && !name.startsWith("billing GET")) ApiCache.clear()
            map(r.data ?: JsonNull, r.message)?.let { AppResult.Success(it) } ?: AppResult.Failure(AppError.Parse())
        }
        is ApiResult.NotModified -> AppResult.Failure(AppError.Parse())
        is ApiResult.Failure -> AppResult.Failure(r.error)
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}

/** JSON → billing models (pure). */
object BillingMapper {
    fun googleIntent(d: JsonElement): com.saferenttechnologies.android.domain.model.GooglePlayIntent? {
        val o = d as? JsonObject ?: return null
        return com.saferenttechnologies.android.domain.model.GooglePlayIntent(
            orderId = o.strOrNull("orderId") ?: return null,
            obfuscatedAccountId = o.strOrNull("obfuscatedAccountId") ?: return null,
            productId = o.strOrNull("productId") ?: return null,
            basePlanId = o.strOrNull("basePlanId") ?: return null,
        )
    }

    private fun JsonObject.obj(k: String) = this[k] as? JsonObject
    private fun JsonObject.arr(k: String) = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.prim(k: String) = (this[k] as? JsonPrimitive)?.takeUnless { it is JsonNull }
    private fun JsonObject.str(k: String) = prim(k)?.content?.trim().orEmpty()
    private fun JsonObject.strOrNull(k: String) = str(k).ifBlank { null }
    private fun JsonObject.bool(k: String) = prim(k)?.let { it.booleanOrNull ?: it.content.equals("true", true) } == true
    private fun JsonObject.long(k: String): Long? = prim(k)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    private fun JsonObject.paise(k: String) = long(k) ?: 0L
    fun intOf(o: JsonObject, k: String): Int? = o.long(k)?.toInt()
    private fun JsonObject.int(k: String): Int? = long(k)?.toInt()

    fun me(d: JsonElement): BillingMe? {
        val o = d as? JsonObject ?: return null
        return BillingMe(
            enforcement = o.bool("enforcement"),
            plans = (o.arr("plans").ifEmpty { o.arr("families") }).mapNotNull { e -> (e as? JsonObject)?.let(::family) },
            uncovered = o.arr("uncovered").mapNotNull { e ->
                val u = e as? JsonObject ?: return@mapNotNull null
                BillingUncovered(u.str("typeKey").uppercase().ifBlank { return@mapNotNull null }, u.str("label"), u.str("group").uppercase(), u.int("count") ?: 0)
            },
            free = o.obj("free")?.let { f ->
                BillingFree(
                    status = f.str("status").uppercase().ifBlank { "AVAILABLE" },
                    propertyId = f.strOrNull("propertyId"),
                    kind = f.strOrNull("kind")?.uppercase(),
                    listingLive = f.bool("listingLive"),
                    listingEndsAt = f.strOrNull("listingEndsAt"),
                    listingRenewalsLeft = f.int("listingRenewalsLeft") ?: 0,
                    pgFreeUntil = f.strOrNull("pgFreeUntil"),
                    pgBedsLimit = f.int("pgBedsLimit") ?: 10,
                    firstTenancyUsed = f.bool("firstTenancyUsed"),
                    usedUpReason = f.strOrNull("usedUpReason"),
                )
            },
            features = o.obj("features")?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.booleanOrNull?.let { k to it } }?.toMap().orEmpty(),
            allowances = o.obj("allowances")?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { p -> (p.longOrNull ?: p.doubleOrNull?.toLong())?.let { k to it.toInt() } } }?.toMap().orEmpty(),
            balances = o.arr("balances").mapNotNull { e ->
                val b = e as? JsonObject ?: return@mapNotNull null
                BillingBalance(b.str("addonCode").uppercase().ifBlank { return@mapNotNull null }, b.int("quantity") ?: 0)
            },
            billingGstin = o.strOrNull("billingGstin"),
            banner = o.obj("banner")?.let { b -> b.strOrNull("message")?.let { BillingBanner(b.str("type").uppercase(), b.strOrNull("family")?.uppercase(), it) } },
        )
    }

    private fun family(f: JsonObject): BillingFamily? {
        val code = f.str("family").uppercase().ifBlank { return null }
        return BillingFamily(
            family = code,
            groupLabel = f.str("groupLabel"),
            propertyTypes = types(f),
            plan = f.obj("plan")?.let { p -> p.strOrNull("code")?.let { BillingPlanRef(it.uppercase(), p.str("name").ifBlank { it }) } },
            status = f.str("status").uppercase().ifBlank { "NONE" },
            live = f.bool("live"),
            unitLimit = f.int("unitLimit"),
            unitsUsed = f.int("unitsUsed") ?: 0,
            occupied = f.int("occupied") ?: 0,
            periodMonths = f.int("periodMonths"),
            startsAt = f.strOrNull("startsAt"),
            endsAt = f.strOrNull("endsAt"),
            graceEndsAt = f.strOrNull("graceEndsAt"),
            daysLeft = f.int("daysLeft"),
            autoRenew = f.bool("autoRenew"),
            cancelAtPeriodEnd = f.bool("cancelAtPeriodEnd"),
            scheduledPlanCode = f.obj("scheduledChange")?.strOrNull("planCode")?.uppercase() ?: f.strOrNull("scheduledChange")?.uppercase(),
            source = f.strOrNull("source"),
        )
    }

    /** null / missing = every type of the group. */
    private fun types(o: JsonObject): List<BillingTypeRef>? = (o["propertyTypes"] as? JsonArray)?.mapNotNull { e ->
        val t = e as? JsonObject ?: return@mapNotNull null
        t.str("key").uppercase().ifBlank { null }?.let { BillingTypeRef(it, t.str("label").ifBlank { it }) }
    }

    private fun feature(e: JsonElement): BillingFeature? {
        val f = e as? JsonObject ?: return null
        val key = f.str("key").ifBlank { return null }
        return BillingFeature(key, f.str("label").ifBlank { key }, f.prim("included")?.booleanOrNull, f.int("value"))
    }

    fun catalog(d: JsonElement): BillingCatalog? {
        val o = d as? JsonObject ?: return null
        return BillingCatalog(
            sellable = o.prim("sellable")?.let { it.booleanOrNull ?: !it.content.equals("false", true) } ?: true,
            plans = o.arr("plans").mapNotNull { e ->
                val p = e as? JsonObject ?: return@mapNotNull null
                BillingPlan(
                    code = p.str("code").uppercase().ifBlank { return@mapNotNull null },
                    name = p.str("name"),
                    family = p.str("family").uppercase().ifBlank { "RESIDENTIAL" },
                    groupLabel = p.str("groupLabel"),
                    propertyTypes = types(p),
                    description = p.str("description"),
                    version = p.int("version") ?: 1,
                    sortOrder = p.int("sortOrder") ?: 0,
                    unitLimit = p.int("unitLimit"),
                    unitLabel = p.str("unitLabel"),
                    periods = p.arr("periods").mapNotNull { x ->
                        (x as? JsonObject)?.let { pr ->
                            pr.int("months")?.takeIf { it > 0 }?.let {
                                BillingPeriod(it, pr.paise("pricePaise"), pr.int("savePercent") ?: 0, pr.strOrNull("googleProductId"), pr.strOrNull("googleBasePlanId"))
                            }
                        }
                    }.sortedBy { it.months },
                    features = p.arr("features").mapNotNull(::feature),
                )
            }.sortedWith(compareBy({ it.sortOrder }, { it.name })),
            addons = o.arr("addons").mapNotNull { e ->
                val a = e as? JsonObject ?: return@mapNotNull null
                BillingAddon(a.str("code").uppercase().ifBlank { return@mapNotNull null }, a.str("name"), a.paise("pricePaise"))
            },
            free = o.obj("free")?.let { f ->
                BillingFreeInfo(f.int("pgBeds") ?: 10, f.int("pgMonths") ?: 6, f.int("listingDays") ?: 90, f.int("listingRenewals") ?: 1, f.arr("features").mapNotNull(::feature))
            },
            gstPercent = o.int("gstPercent") ?: 18,
        )
    }

    /** Body for /quote and /checkout. Prices are never sent. */
    fun requestBody(r: BillingRequest): JsonObject = buildJsonObject {
        when (r) {
            is BillingRequest.Plan -> { put("kind", "PLAN"); put("planCode", r.planCode); put("periodMonths", r.periodMonths) }
            is BillingRequest.Addon -> { put("kind", "ADDON"); put("addonCode", r.addonCode); put("quantity", r.quantity) }
        }
        r.couponCode?.trim()?.uppercase()?.ifBlank { null }?.let { put("couponCode", it) }
        // Android price list (quote / checkout / Razorpay picked on Google's choice screen).
        put("platform", "android")
    }

    fun quote(d: JsonElement): BillingQuote? {
        val o = d as? JsonObject ?: return null
        val b = o.obj("breakup") ?: return null
        val pr = o.obj("prorated")
        return BillingQuote(
            purpose = o.str("purpose").uppercase(),
            family = o.strOrNull("family")?.uppercase(),
            planName = o.obj("plan")?.strOrNull("name"),
            periodMonths = o.int("periodMonths"),
            breakup = BillingBreakup(
                listPaise = b.paise("listPaise"),
                subtotalPaise = b.paise("subtotalPaise"),
                discountPaise = b.paise("discountPaise"),
                taxablePaise = b.paise("taxablePaise"),
                cgstPaise = b.paise("cgstPaise"),
                sgstPaise = b.paise("sgstPaise"),
                igstPaise = b.paise("igstPaise"),
                gstPaise = b.paise("gstPaise"),
                totalPaise = b.paise("totalPaise"),
                savePercent = b.int("savePercent") ?: 0,
            ),
            startsAt = o.strOrNull("startsAt"),
            endsAt = o.strOrNull("endsAt"),
            proratedRemainingDays = pr?.int("remainingDays"),
            proratedPeriodDays = pr?.int("periodDays"),
            coupon = o.obj("coupon")?.let { c -> BillingCouponApplied(c.str("code"), c.str("title"), c.paise("discountPaise"), c.int("extraDays") ?: 0) },
            couponError = o.obj("couponError")?.let { e -> BillingCouponError(e.str("code").uppercase(), e.str("message")) },
            gstPercent = o.int("gstPercent") ?: 18,
            intraState = o.prim("intraState")?.booleanOrNull ?: true,
        )
    }

    fun checkout(d: JsonElement): BillingCheckout? {
        val o = d as? JsonObject ?: return null
        val prefill = o.obj("prefill")
        return BillingCheckout(
            orderId = o.strOrNull("orderId") ?: o.obj("order")?.strOrNull("id") ?: return null,
            status = o.str("status").uppercase().ifBlank { o.obj("order")?.str("status")?.uppercase().orEmpty() },
            gatewayOrderId = o.strOrNull("gatewayOrderId"),
            keyId = o.strOrNull("keyId"),
            amountPaise = o.paise("amount"),
            currency = o.str("currency").ifBlank { "INR" },
            prefillName = prefill?.str("name").orEmpty(),
            prefillEmail = prefill?.str("email").orEmpty(),
            prefillContact = prefill?.str("contact").orEmpty(),
        )
    }

    fun orderStatus(d: JsonElement): BillingOrderStatus? {
        val o = d as? JsonObject ?: return null
        return BillingOrderStatus(o.strOrNull("id") ?: o.strOrNull("orderId") ?: return null, o.str("purpose").uppercase(), o.str("status").uppercase())
    }

    fun history(d: JsonElement, meta: JsonElement?, page: Int): BillingHistoryPage {
        val items = (d as? JsonArray ?: (d as? JsonObject)?.arr("items")?.let { JsonArray(it) }).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            BillingHistoryItem(
                id = o.strOrNull("id") ?: return@mapNotNull null,
                purpose = o.str("purpose").uppercase(),
                title = o.str("title"),
                status = o.str("status").uppercase(),
                totalPaise = o.paise("totalPaise"),
                refundedPaise = o.paise("refundedPaise"),
                method = o.strOrNull("method"),
                paidAt = o.strOrNull("paidAt"),
                createdAt = o.str("createdAt"),
                invoiceId = o.obj("invoice")?.strOrNull("id"),
                invoiceNumber = o.obj("invoice")?.strOrNull("number"),
            )
        }
        val m = meta as? JsonObject
        return BillingHistoryPage(items, m?.int("page") ?: page, m?.int("totalPages") ?: page)
    }

    fun redeem(d: JsonElement): BillingRedeemResult? {
        val o = d as? JsonObject ?: return null
        return BillingRedeemResult(o.str("type").uppercase(), o.strOrNull("planCode"), o.int("days"), o.strOrNull("endsAt"), o.str("title"))
    }

    fun referral(d: JsonElement): BillingReferral? {
        val o = d as? JsonObject ?: return null
        return BillingReferral(o.str("code"), o.int("joined") ?: 0, o.int("rewarded") ?: 0, o.int("rewardDays") ?: 0, o.strOrNull("referredBy"))
    }
}
