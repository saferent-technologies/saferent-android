package com.saferenttechnologies.android.data.billing

import com.saferenttechnologies.android.data.push.PushPayload
import com.saferenttechnologies.android.data.remote.SafeRentJson
import com.saferenttechnologies.android.domain.model.BillingRequest
import com.saferenttechnologies.android.domain.model.BillingText
import com.saferenttechnologies.android.domain.model.DeepLinks
import com.saferenttechnologies.android.domain.model.NavRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingMapperTest {
    private fun json(s: String) = SafeRentJson.instance.parseToJsonElement(s)

    @Test fun `paise shown as rupees, decimals only when not whole`() {
        assertEquals("₹999", BillingText.rupees(99900))
        assertEquals("₹2,122.94", BillingText.rupees(212294))
        assertEquals("₹1,00,000", BillingText.rupees(10_000_000))
        assertEquals("₹0.05", BillingText.rupees(5))
    }

    @Test fun `plan end date is the IST day`() = assertTrue(BillingText.date("2027-12-04T18:29:59.999Z").startsWith("4 "))

    @Test fun `gstin format`() {
        assertTrue(BillingText.gstinOk("36ABCDE1234F1Z5"))
        assertFalse(BillingText.gstinOk("36ABCDE1234F1X5"))
    }

    @Test fun `me maps families, free and features`() {
        val me = BillingMapper.me(
            json(
                """{"enforcement":false,"families":[{"family":"RESIDENTIAL","plan":{"code":"PRO","name":"Pro"},"status":"ACTIVE","live":true,"unitLimit":null,"unitsUsed":8,"occupied":4,"periodMonths":12,"endsAt":"2027-12-04T18:29:59.999Z","daysLeft":364,"autoRenew":false,"cancelAtPeriodEnd":false,"scheduledChange":null,"source":"PAID"},
                {"family":"PG","plan":null,"status":"NONE","live":false,"unitLimit":10,"unitsUsed":0,"occupied":0}],
                "free":{"status":"IN_USE","kind":"UNIT","listingLive":true,"listingRenewalsLeft":1,"pgBedsLimit":10,"firstTenancyUsed":false},
                "features":{"inspections":true,"society":false},"allowances":{"tenant_reports_included":10},
                "balances":[{"addonCode":"TENANT_REPORT","quantity":10}],"billingGstin":null,"banner":{"type":"EXPIRING","family":"RESIDENTIAL","message":"Your plan ends in 5 days."}}""",
            ),
        )!!
        val r = me.family("RESIDENTIAL")!!
        assertEquals("PRO", r.plan?.code)
        assertNull(r.unitLimit)
        assertEquals(8, r.unitsUsed)
        assertEquals(4, r.occupied)
        assertFalse(me.family("PG")!!.hasPlan)
        assertEquals("IN_USE", me.free?.status)
        assertTrue(me.allows("inspections"))
        assertFalse(me.allows("society"))
        assertTrue(me.allows("unknown_key"))
        assertEquals("EXPIRING", me.banner?.type)
    }

    @Test fun `quote keeps the price when the coupon is bad`() {
        val q = BillingMapper.quote(
            json(
                """{"purpose":"NEW","family":"RESIDENTIAL","plan":{"code":"PRO","name":"Pro"},"periodMonths":12,
                "breakup":{"listPaise":199900,"subtotalPaise":199900,"discountPaise":0,"taxablePaise":199900,"cgstPaise":17991,"sgstPaise":17991,"igstPaise":0,"gstPaise":35982,"totalPaise":235882,"savePercent":17},
                "prorated":null,"coupon":null,"couponError":{"code":"COUPON_EXPIRED","message":"This coupon has expired."},"gstPercent":18,"intraState":true}""",
            ),
        )!!
        assertEquals(235882L, q.breakup.totalPaise)
        assertEquals(17, q.breakup.savePercent)
        assertEquals("COUPON_EXPIRED", q.couponError?.code)
        assertNull(q.coupon)
        assertNull(q.proratedRemainingDays)
    }

    @Test fun `request body never carries a price`() {
        val b = BillingMapper.requestBody(BillingRequest.Plan("PRO", 12, " welcome10 "))
        assertEquals("""{"kind":"PLAN","planCode":"PRO","periodMonths":12,"couponCode":"WELCOME10"}""", b.toString())
        assertEquals("""{"kind":"ADDON","addonCode":"TENANT_REPORT","quantity":3}""", BillingMapper.requestBody(BillingRequest.Addon("TENANT_REPORT", 3)).toString())
    }

    @Test fun `plans come from the API, sorted, with per period prices`() {
        val c = BillingMapper.catalog(
            json(
                """{"plans":[
                {"code":"PRO","name":"Landlord Pro","family":"RESIDENTIAL","version":2,"sortOrder":2,"unitLimit":null,"unitLabel":"units",
                 "periods":[{"months":12,"pricePaise":499900,"savePercent":17},{"months":1,"pricePaise":49900,"savePercent":0}],"features":[]},
                {"code":"STARTER","name":"Starter","family":"RESIDENTIAL","version":1,"sortOrder":1,"unitLimit":10,"unitLabel":"units","periods":[{"months":12,"pricePaise":99900,"savePercent":0}],"features":[]}],
                "addons":[],"gstPercent":18}""",
            ),
        )!!
        assertEquals(listOf("STARTER", "PRO"), c.plans.map { it.code })
        val pro = c.plans[1]
        assertNull(pro.unitLimit)
        assertEquals(listOf(1, 12), pro.periods.map { it.months })
        assertEquals(499900L, pro.period(12)?.pricePaise)
        assertEquals(17, pro.period(12)?.savePercent)
    }

    @Test fun `checkout with zero total is already paid`() {
        val c = BillingMapper.checkout(json("""{"orderId":"o1","status":"PAID","amount":0,"currency":"INR"}"""))!!
        assertEquals("PAID", c.status)
        assertNull(c.gatewayOrderId)
    }

    @Test fun `billing pushes open the billing screen, landlords only`() {
        assertEquals("/billing", PushPayload.billingLink(mapOf("type" to "PLAN_GRACE")))
        assertNull(PushPayload.billingLink(mapOf("type" to "GENERAL")))
        assertEquals(NavRoute.Billing, com.saferenttechnologies.android.domain.model.DeepLinkRouter.route("/billing"))
        assertFalse(DeepLinks.allowedFor(NavRoute.Billing, isTenant = true))
    }

    @Test fun `plans by property type, uncovered list and coverage`() {
        val me = BillingMapper.me(
            json(
                """{"enforcement":true,"plans":[{"family":"RESIDENTIAL","groupLabel":"Homes and flats","plan":{"code":"PRO","name":"Landlord Pro"},"propertyTypes":null,"status":"ACTIVE","live":true,"unitLimit":null,"unitsUsed":12,"occupied":9},
                {"family":"COMMERCIAL","groupLabel":"Commercial","plan":{"code":"COMMERCIAL_PRO","name":"Commercial"},"propertyTypes":[{"key":"OFFICE","label":"Office"}],"status":"ACTIVE","live":true,"unitLimit":5,"unitsUsed":1,"occupied":1}],
                "uncovered":[{"typeKey":"SHOP","label":"Shop","group":"COMMERCIAL","count":2}],
                "free":{"status":"USED_UP"},"features":{}}""",
            ),
        )!!
        assertEquals(2, me.plans.size)
        assertEquals("Shop", me.uncovered.single().label)
        assertTrue(me.covered("RESIDENTIAL", "APARTMENT"))
        assertTrue(me.covered("COMMERCIAL", "OFFICE"))
        assertFalse(me.covered("COMMERCIAL", "SHOP"))
        assertFalse(me.covered("LAND", "PLOT"))
        assertTrue(me.freeUsed)
    }

    @Test fun `billing group of a property type`() {
        val G = com.saferenttechnologies.android.domain.model.BillingGroups
        assertEquals(G.PG, G.groupOf("PG", "RESIDENTIAL", emptyList()))
        assertEquals(G.COMMERCIAL, G.groupOf("SHOP", "COMMERCIAL", emptyList()))
        assertEquals(G.LAND, G.groupOf("AGRICULTURAL_LAND", "LAND", emptyList()))
        assertEquals(G.RESIDENTIAL, G.groupOf("APARTMENT", "RESIDENTIAL", emptyList()))
        assertEquals(listOf(G.RESIDENTIAL, G.PG, G.COMMERCIAL, G.LAND, G.ALL), G.sorted(listOf(G.ALL, G.LAND, G.PG, G.COMMERCIAL, G.RESIDENTIAL)))
    }
}
