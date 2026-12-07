package com.example.data.remote

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.domain.account.AuthSession
import com.example.security.AuthStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

/**
 * Minimal HTTPS client for the Credit Logger account API. Tokens are read from
 * [AuthStore]; the Neon connection string never exists in the APK.
 */
class ApiClient(
    context: Context,
    private val authStore: AuthStore
) {
    private val deviceName = buildDeviceName()
    private val refreshMutex = Mutex()

    private val baseUrl: String = BuildConfig.API_BASE_URL.trim().trimEnd('/')

    val isConfigured: Boolean get() = baseUrl.isNotBlank()

    suspend fun register(email: String, password: String, name: String): AuthSession {
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("name", name.trim())
            .put("deviceName", deviceName)
        return parseSession(request("POST", "/v1/auth/register", body, null))
    }

    suspend fun login(email: String, password: String): AuthSession {
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", password)
            .put("deviceName", deviceName)
        return parseSession(request("POST", "/v1/auth/login", body, null))
    }

    suspend fun loginWithGoogle(idToken: String): AuthSession {
        val body = JSONObject()
            .put("idToken", idToken)
            .put("deviceName", deviceName)
        return parseSession(request("POST", "/v1/auth/google", body, null))
    }

    suspend fun forgotPassword(email: String): ForgotPasswordResult {
        val body = JSONObject().put("email", email.trim())
        val response = request("POST", "/v1/auth/password/forgot", body, null)
        return ForgotPasswordResult(
            message = response.optString(
                "message",
                "If an account exists, a reset code has been sent."
            ),
            devCode = response.optString("devCode", "").ifBlank { null }
        )
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String) {
        val body = JSONObject()
            .put("email", email.trim())
            .put("code", code.trim())
            .put("newPassword", newPassword)
        request("POST", "/v1/auth/password/reset", body, null)
    }

    suspend fun logout(refreshToken: String) {
        val body = JSONObject().put("refreshToken", refreshToken)
        runCatching { request("POST", "/v1/auth/logout", body, null) }
    }

    suspend fun fetchProfile(): JSONObject {
        val response = authorizedRequest("GET", "/v1/me", null)
        return response.getJSONObject("user")
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) {
        authorizedRequest(
            "POST",
            "/v1/me/password",
            JSONObject().put("currentPassword", currentPassword).put("newPassword", newPassword)
        )
    }

    suspend fun deleteAccount(password: String) {
        authorizedRequest(
            "DELETE",
            "/v1/me",
            JSONObject().put("password", password).put("confirmation", "DELETE")
        )
    }

    /**
     * Pushes local changes and returns the full server snapshot. The caller
     * applies it to Room with last-write-wins semantics.
     */
    suspend fun sync(records: JSONObject, tombstones: org.json.JSONArray): JSONObject {
        val body = JSONObject()
            .put("records", records)
            .put("tombstones", tombstones)
        return authorizedRequest("POST", "/v1/sync", body)
    }

    private suspend fun authorizedRequest(
        method: String,
        path: String,
        body: JSONObject?
    ): JSONObject {
        var session = authStore.currentSession()
            ?: throw ApiException(ApiErrors.AUTH_REQUIRED, "Please sign in to continue.", 401)
        if (session.accessToken.isBlank() ||
            session.accessExpiresAt - System.currentTimeMillis() < 60_000L
        ) {
            session = refresh(session)
        }
        return try {
            request(method, path, body, session.accessToken)
        } catch (error: ApiException) {
            if (error.status == 401) {
                val refreshed = refresh(session)
                request(method, path, body, refreshed.accessToken)
            } else {
                throw error
            }
        }
    }

    private suspend fun refresh(staleSession: AuthSession): AuthSession = refreshMutex.withLock {
        val current = authStore.currentSession() ?: staleSession
        // Another coroutine may already have rotated the token.
        if (current.accessToken.isNotBlank() &&
            current.accessExpiresAt - System.currentTimeMillis() > 60_000L &&
            current.refreshToken != staleSession.refreshToken
        ) {
            return@withLock current
        }
        val response = request(
            "POST",
            "/v1/auth/refresh",
            JSONObject().put("refreshToken", current.refreshToken),
            null
        )
        val refreshed = parseSession(response)
        authStore.saveSession(refreshed)
        refreshed
    }

    private suspend fun parseSession(response: JSONObject): AuthSession =
        response.toAuthSession()

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject?,
        bearer: String?
    ): JSONObject = withContext(Dispatchers.IO) {
        if (!isConfigured) {
            throw ApiException(
                ApiErrors.NOT_CONFIGURED,
                "The account server is not configured for this build. Add CREDIT_LOGGER_API_URL when building the APK."
            )
        }
        val connection = try {
            (URL("$baseUrl$path").openConnection() as HttpURLConnection)
        } catch (error: Exception) {
            throw ApiException(ApiErrors.NETWORK, "Cannot reach the account server.", 0)
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("User-Agent", "CreditLogger-Android/${BuildConfig.VERSION_NAME}")
            if (!bearer.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $bearer")
            }
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(StandardCharsets.UTF_8))
                }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
            if (status !in 200..299) {
                throw parseError(status, raw)
            }
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } catch (error: ApiException) {
            throw error
        } catch (error: IOException) {
            throw ApiException(
                ApiErrors.NETWORK,
                "You appear to be offline. Your data stays safe on this device.",
                0
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun parseError(status: Int, raw: String): ApiException {
        val fallback = when (status) {
            401 -> "Please sign in again."
            403 -> "You are not allowed to do that."
            404 -> "The account server could not be found."
            429 -> "Too many attempts. Please wait and try again."
            in 500..599 -> "The account server is temporarily unavailable."
            else -> "Request failed. Please try again."
        }
        val parsed = runCatching {
            JSONObject(raw).getJSONObject("error").let {
                it.optString("code", "REQUEST_FAILED") to it.optString("message", fallback)
            }
        }.getOrNull()
        return ApiException(
            code = parsed?.first ?: "REQUEST_FAILED",
            message = parsed?.second ?: fallback,
            status = status
        )
    }

    private fun buildDeviceName(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" }
        val model = Build.MODEL.orEmpty().ifBlank { "device" }
        return "$manufacturer $model".take(120)
    }
}
