package com.example.domain.account

data class AccountUser(
    val id: String,
    val email: String,
    val name: String,
    val provider: String = "local",
    val photoUrl: String = ""
)

data class AuthSession(
    val user: AccountUser,
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAt: Long,
    val dbScope: String
)
