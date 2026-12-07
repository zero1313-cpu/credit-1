package com.example

import com.example.data.local.CreditLoggerDatabase
import com.example.data.remote.toAccountUser
import com.example.data.remote.toAuthSession
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AccountSessionTest {

    @Test
    fun `auth response maps user tokens and expiry`() {
        val now = 1_750_000_000_000L
        val response = JSONObject(
            """
            {
              "user": {
                "id": "6b1f0c6e-8de0-4e2e-9a5e-2a4f6c8f1a11",
                "email": "asha@example.com",
                "name": "Asha",
                "provider": "local",
                "photoUrl": ""
              },
              "accessToken": "access-token",
              "refreshToken": "refresh-token",
              "expiresIn": 900
            }
            """.trimIndent()
        )

        val session = response.toAuthSession(now)

        assertEquals("asha@example.com", session.user.email)
        assertEquals("access-token", session.accessToken)
        assertEquals("refresh-token", session.refreshToken)
        assertEquals(now + 900_000L, session.accessExpiresAt)
        assertTrue(session.dbScope.startsWith("u"))
    }

    @Test
    fun `profile payload can refresh the stored user`() {
        val user = JSONObject(
            """{"id":"u-1","email":"new@example.com","name":"New Name","provider":"google"}"""
        ).toAccountUser()

        assertEquals("u-1", user.id)
        assertEquals("new@example.com", user.email)
        assertEquals("google", user.provider)
    }

    @Test
    fun `account database scopes are stable isolated and filesystem safe`() {
        val first = CreditLoggerDatabase.scopeForUser("USER-ABC-123")
        val again = CreditLoggerDatabase.scopeForUser("USER-ABC-123")
        val second = CreditLoggerDatabase.scopeForUser("USER-ABC-124")

        assertEquals(first, again)
        assertNotEquals(first, second)
        assertTrue(first.matches(Regex("u[a-z0-9]+")))
        assertTrue(
            CreditLoggerDatabase.databaseNameFor(first) !=
                CreditLoggerDatabase.databaseNameFor(CreditLoggerDatabase.GUEST_SCOPE)
        )
    }
}
