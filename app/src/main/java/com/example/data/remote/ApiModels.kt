package com.example.data.remote

import com.example.domain.account.AccountUser
import com.example.domain.account.AuthSession
import org.json.JSONObject

class ApiException(
    val code: String,
    override val message: String,
    val status: Int = 0
) : Exception(message)

data class ForgotPasswordResult(
    val message: String,
    val devCode: String?
)

data class SyncRequestResult(
    val payload: JSONObject
)

object ApiErrors {
    const val NOT_CONFIGURED = "SERVER_NOT_CONFIGURED"
    const val NETWORK = "NETWORK_UNAVAILABLE"
    const val AUTH_REQUIRED = "AUTH_REQUIRED"
    const val TOKEN_EXPIRED = "TOKEN_EXPIRED"
    const val OFFLINE_QUEUED = "OFFLINE_QUEUED"
}

fun JSONObject.toAccountUser(): AccountUser = AccountUser(
    id = getString("id"),
    email = optString("email", ""),
    name = optString("name", ""),
    provider = optString("provider", "local"),
    photoUrl = optString("photoUrl", "")
)

fun JSONObject.toAuthSession(now: Long = System.currentTimeMillis()): AuthSession {
    val user = getJSONObject("user").toAccountUser()
    val expiresIn = optLong("expiresIn", 900L)
    return AuthSession(
        user = user,
        accessToken = getString("accessToken"),
        refreshToken = getString("refreshToken"),
        accessExpiresAt = now + expiresIn * 1000L,
        dbScope = com.example.data.local.CreditLoggerDatabase.scopeForUser(user.id)
    )
}
