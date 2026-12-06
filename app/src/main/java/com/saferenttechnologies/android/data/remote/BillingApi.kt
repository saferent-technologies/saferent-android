package com.saferenttechnologies.android.data.remote

import com.saferenttechnologies.android.data.remote.dto.ApiEnvelope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

/** Landlord billing: plans, quote, Razorpay checkout, history, invoices, coupons, referral. */
interface BillingApi {
    @Headers("Cache-Control: no-cache")
    @GET("api/v1/billing/me")
    suspend fun me(): Response<ApiEnvelope<JsonElement>>

    @Headers("Cache-Control: no-cache")
    @GET("api/v1/billing/plans")
    suspend fun plans(): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/quote")
    suspend fun quote(@Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/checkout")
    suspend fun checkout(@Header("Idempotency-Key") idempotencyKey: String, @Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/checkout/{orderId}/verify")
    suspend fun verify(@Path("orderId") orderId: String, @Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @Headers("Cache-Control: no-cache")
    @GET("api/v1/billing/orders/{orderId}")
    suspend fun order(@Path("orderId") orderId: String): Response<ApiEnvelope<JsonElement>>

    @Headers("Cache-Control: no-cache")
    @GET("api/v1/billing/history")
    suspend fun history(@Query("page") page: Int, @Query("pageSize") pageSize: Int): Response<ApiEnvelope<JsonElement>>

    @Streaming
    @GET("api/v1/billing/invoices/{invoiceId}/pdf")
    suspend fun invoicePdf(@Path("invoiceId") invoiceId: String): Response<ResponseBody>

    @POST("api/v1/billing/redeem")
    suspend fun redeem(@Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @Headers("Cache-Control: no-cache")
    @GET("api/v1/billing/referral")
    suspend fun referral(): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/referral/apply")
    suspend fun applyReferral(@Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/subscriptions/{family}/cancel")
    suspend fun cancel(@Path("family") family: String): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/subscriptions/{family}/resume")
    suspend fun resume(@Path("family") family: String): Response<ApiEnvelope<JsonElement>>

    @PUT("api/v1/billing/subscriptions/{family}/scheduled-change")
    suspend fun scheduledChange(@Path("family") family: String, @Body body: JsonObject): Response<ApiEnvelope<JsonElement>>

    @POST("api/v1/billing/free-listing/renew")
    suspend fun renewFreeListing(): Response<ApiEnvelope<JsonElement>>

    @PUT("api/v1/billing/gstin")
    suspend fun gstin(@Body body: JsonObject): Response<ApiEnvelope<JsonElement>>
}
