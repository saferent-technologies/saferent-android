package com.saferenttechnologies.android.data.remote

import com.saferenttechnologies.android.core.log.AppLogger
import com.saferenttechnologies.android.data.mapper.isAccountBlocked
import com.saferenttechnologies.android.data.mapper.toAccountBlockedOrSelf
import com.saferenttechnologies.android.data.remote.dto.ApiEnvelope
import com.saferenttechnologies.android.data.remote.dto.ApiErrorDto
import com.saferenttechnologies.android.domain.model.AppError
import kotlinx.serialization.json.Json
import okhttp3.Headers
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException

/** Result of any SafeRent API call. Never an exception. */
sealed interface ApiResult<out T> {
    /** 2xx with "success": true. [data] is the envelope's "data" (may be null). */
    data class Success<T>(
        val data: T?,
        val message: String,
        val code: Int,
        val headers: Headers,
        /** Envelope "meta" (paging: page, pageSize, total, totalPages). */
        val meta: kotlinx.serialization.json.JsonElement? = null,
    ) : ApiResult<T>

    /** 304 — server says the cached copy is still valid (empty body). */
    data class NotModified(val headers: Headers) : ApiResult<Nothing>

    /** Anything that went wrong, mapped to a user-safe [AppError]. */
    data class Failure(val error: AppError) : ApiResult<Nothing>
}

/**
 * Wraps every Retrofit call that returns `Response<ApiEnvelope<T>>`:
 * - never throws (except coroutine cancellation),
 * - maps offline / timeout / HTTP errors / bad JSON to [AppError],
 * - logs every outcome (debug builds only) with endpoint, URL, HTTP code,
 *   server errorCode/reason and the exception stacktrace — so errors are visible in Logcat.
 *
 * Usage:
 * ```
 * when (val r = safeApiCall("GET app/config") { api.config(etag) }) {
 *     is ApiResult.Success -> r.data
 *     is ApiResult.NotModified -> …
 *     is ApiResult.Failure -> r.error
 * }
 * ```
 */
@Singleton
class SafeApiCall @Inject constructor(
    private val json: Json,
    private val logger: AppLogger,
    private val planRequired: com.saferenttechnologies.android.core.session.PlanRequiredEvents = com.saferenttechnologies.android.core.session.PlanRequiredEvents(),
) {

    suspend operator fun <T> invoke(
        name: String,
        call: suspend () -> Response<ApiEnvelope<T>>,
    ): ApiResult<T> {
        val response = try {
            call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val error = e.toAppError()
            logger.w(TAG, "✗ $name → ${e.describe()} → $error", e)
            return ApiResult.Failure(error)
        }

        val code = response.code()
        // Query strings can hold coordinates (geo/reverse?lat=…) → never logged.
        // Billing paths hold order / invoice ids → never logged either.
        val billing = name.startsWith("billing", ignoreCase = true)
        val url: Any = if (billing) "billing" else response.raw().request.url.newBuilder().query(null).build()

        if (code == HTTP_NOT_MODIFIED) {
            logger.d(TAG, "✓ $name → 304 Not Modified ($url)")
            return ApiResult.NotModified(response.headers())
        }

        if (code == HTTP_PAYMENT_REQUIRED) {
            val info = response.toServerError(json).toPlanRequired(json)
            logger.w(TAG, "✗ $name → HTTP 402 plan required reason=${info.reason}")
            planRequired.emit(info)
            return ApiResult.Failure(AppError.PlanRequired(info))
        }

        if (!response.isSuccessful) {
            val error = response.toServerError(json)
            // Reason / message text of a blocked account is personal → not logged.
            val blocked = isAccountBlocked(code, error.errorCode, error.reason)
            logger.w(
                TAG,
                "✗ $name → HTTP $code ($url) errorCode=${error.errorCode} " +
                    if (blocked) "(account blocked)" else if (billing) "reason=${error.reason}" else "reason=${error.reason} message=\"${error.message}\"",
            )
            return ApiResult.Failure(error.toAccountBlockedOrSelf(json))
        }

        val envelope = response.body()
        if (envelope == null) {
            logger.w(TAG, "✗ $name → HTTP $code ($url) but the body is empty")
            return ApiResult.Failure(AppError.Parse())
        }

        if (!envelope.success) {
            val error = AppError.Server(
                httpCode = code,
                message = envelope.message.ifBlank { AppError.Server(code).message },
            )
            logger.w(TAG, "✗ $name → HTTP $code ($url) success=false" + if (billing) "" else " message=\"${envelope.message}\"")
            return ApiResult.Failure(error)
        }

        logger.d(TAG, "✓ $name → HTTP $code ($url)")
        return ApiResult.Success(
            data = envelope.data,
            message = envelope.message,
            code = code,
            headers = response.headers(),
            meta = envelope.meta,
        )
    }

    private fun Throwable.describe(): String = "${this::class.java.simpleName}: ${message ?: "-"}"

    private companion object {
        const val TAG = "SafeRent-Api"
        const val HTTP_NOT_MODIFIED = 304
        const val HTTP_PAYMENT_REQUIRED = 402
    }
}

/** Maps a thrown exception (no HTTP response) to [AppError]. */
internal fun Throwable.toAppError(): AppError = when (this) {
    is SocketTimeoutException -> AppError.Timeout()
    is UnknownHostException, is ConnectException -> AppError.Network()
    is IOException -> AppError.Network()
    // kotlinx SerializationException extends IllegalArgumentException (bad / unexpected JSON).
    is IllegalArgumentException -> AppError.Parse()
    else -> AppError.Unknown()
}

/** Maps a non-2xx response using the server error envelope when it can be read. */
internal fun Response<*>.toServerError(json: Json): AppError.Server {
    val raw = try {
        errorBody()?.string()
    } catch (e: IOException) {
        null
    }
    val dto = raw?.takeIf { it.isNotBlank() }?.let {
        try {
            json.decodeFromString(ApiErrorDto.serializer(), it)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
    return AppError.Server(
        httpCode = code(),
        errorCode = dto?.errorCode,
        reason = dto?.reason,
        details = dto?.details?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.toString(),
        message = dto?.message?.takeIf { it.isNotBlank() }
            ?: "Server error (${code()}). Please try again.",
    )
}

/** 402 body: { errorCode: PLAN_REQUIRED, message, details: { feature, suggestedPlan, reason } }. */
internal fun AppError.Server.toPlanRequired(json: Json): com.saferenttechnologies.android.domain.model.PlanRequiredInfo {
    val d = details?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() } as? kotlinx.serialization.json.JsonObject
    fun text(k: String) = (d?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.takeUnless { it is kotlinx.serialization.json.JsonNull }?.content?.trim()?.ifBlank { null }
    return com.saferenttechnologies.android.domain.model.PlanRequiredInfo(
        message = message.takeUnless { it.startsWith("Server error (") }.orEmpty(),
        feature = text("feature"),
        suggestedPlan = text("suggestedPlan")?.uppercase(),
        reason = text("reason")?.uppercase() ?: "FEATURE",
    )
}
