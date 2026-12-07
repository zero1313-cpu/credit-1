package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.account.AccountUser
import com.example.domain.account.AuthSession
import com.example.data.local.CreditLoggerDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.authDataStore: DataStore<Preferences> by preferencesDataStore(name = "credit_logger_auth")

data class AccountState(
    val isReady: Boolean = false,
    val session: AuthSession? = null,
    val guestMode: Boolean = false,
    val backendConfigured: Boolean = true,
    val isOnline: Boolean = false,
    val isSyncing: Boolean = false,
    val lastSyncAt: Long = 0L,
    val lastSyncStatus: String = "",
    val lastError: String = "",
    val sessionEpoch: Int = 0
) {
    val isSignedIn: Boolean get() = session != null
    val displayEmail: String get() = session?.user?.email ?: ""
    val displayName: String get() = session?.user?.name ?: ""
}

/**
 * Persists the account session. Access and refresh tokens are encrypted with an
 * Android Keystore AES/GCM key, so the plaintext token never touches disk.
 * The database scope is stored in SharedPreferences because it must be readable
 * synchronously before the Room singleton is created.
 */
class AuthStore(private val context: Context) {

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        val ACCESS_EXPIRES_AT = longPreferencesKey("access_expires_at")
        val USER_JSON = stringPreferencesKey("user_json")
        val DB_SCOPE = stringPreferencesKey("db_scope")
        val GUEST_MODE = booleanPreferencesKey("guest_mode")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
        val LAST_SYNC_STATUS = stringPreferencesKey("last_sync_status")
        val LAST_ERROR = stringPreferencesKey("last_error")
    }

    private val tokenCipher = TokenCipher()

    val accountState: Flow<AccountState> = context.authDataStore.data.map { prefs ->
        val userJson = prefs[Keys.USER_JSON]
        val encryptedAccess = prefs[Keys.ACCESS_TOKEN]
        val encryptedRefresh = prefs[Keys.REFRESH_TOKEN]
        val user = parseUser(userJson)
        val session = if (user != null && encryptedRefresh != null) {
            val access = tokenCipher.decrypt(encryptedAccess)
            val refresh = tokenCipher.decrypt(encryptedRefresh)
            if (refresh != null) {
                AuthSession(
                    user = user,
                    accessToken = access ?: "",
                    refreshToken = refresh,
                    accessExpiresAt = prefs[Keys.ACCESS_EXPIRES_AT] ?: 0L,
                    dbScope = prefs[Keys.DB_SCOPE] ?: CreditLoggerDatabase.scopeForUser(user.id)
                )
            } else null
        } else null
        AccountState(
            isReady = true,
            session = session,
            guestMode = prefs[Keys.GUEST_MODE] ?: false,
            lastSyncAt = prefs[Keys.LAST_SYNC_AT] ?: 0L,
            lastSyncStatus = prefs[Keys.LAST_SYNC_STATUS] ?: "",
            lastError = prefs[Keys.LAST_ERROR] ?: ""
        )
    }

    suspend fun currentSession(): AuthSession? = accountState.first().session

    suspend fun saveSession(session: AuthSession) {
        val encryptedAccess = tokenCipher.encrypt(session.accessToken)
        val encryptedRefresh = tokenCipher.encrypt(session.refreshToken)
        if (encryptedRefresh == null) {
            throw IllegalStateException("Secure storage is unavailable on this device.")
        }
        context.authDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = encryptedAccess ?: ""
            prefs[Keys.REFRESH_TOKEN] = encryptedRefresh
            prefs[Keys.ACCESS_EXPIRES_AT] = session.accessExpiresAt
            prefs[Keys.USER_JSON] = userToJson(session.user).toString()
            prefs[Keys.DB_SCOPE] = session.dbScope
            prefs[Keys.GUEST_MODE] = false
            prefs[Keys.LAST_ERROR] = ""
        }
    }

    suspend fun updateTokens(accessToken: String, refreshToken: String, expiresAt: Long) {
        context.authDataStore.edit { prefs ->
            val current = prefs[Keys.ACCESS_TOKEN]
            if (current == null) return@edit
            prefs[Keys.ACCESS_TOKEN] = tokenCipher.encrypt(accessToken) ?: ""
            prefs[Keys.REFRESH_TOKEN] = tokenCipher.encrypt(refreshToken) ?: ""
            prefs[Keys.ACCESS_EXPIRES_AT] = expiresAt
        }
    }

    suspend fun updateUser(user: AccountUser) {
        context.authDataStore.edit { prefs -> prefs[Keys.USER_JSON] = userToJson(user).toString() }
    }

    suspend fun setGuestMode(enabled: Boolean) {
        context.authDataStore.edit { prefs -> prefs[Keys.GUEST_MODE] = enabled }
    }

    suspend fun recordSync(status: String, timestamp: Long = System.currentTimeMillis(), error: String = "") {
        context.authDataStore.edit { prefs ->
            if (error.isBlank()) {
                prefs[Keys.LAST_SYNC_AT] = timestamp
                prefs[Keys.LAST_SYNC_STATUS] = status
                prefs[Keys.LAST_ERROR] = ""
            } else {
                prefs[Keys.LAST_SYNC_STATUS] = status
                prefs[Keys.LAST_ERROR] = error
            }
        }
    }

    suspend fun recordError(message: String) {
        context.authDataStore.edit { prefs -> prefs[Keys.LAST_ERROR] = message }
    }

    suspend fun clearSession(guestMode: Boolean = false) {
        context.authDataStore.edit { prefs ->
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.REFRESH_TOKEN)
            prefs.remove(Keys.ACCESS_EXPIRES_AT)
            prefs.remove(Keys.USER_JSON)
            prefs.remove(Keys.DB_SCOPE)
            prefs[Keys.GUEST_MODE] = guestMode
            prefs[Keys.LAST_SYNC_AT] = 0L
            prefs[Keys.LAST_SYNC_STATUS] = ""
            prefs[Keys.LAST_ERROR] = ""
        }
    }

    private fun parseUser(raw: String?): AccountUser? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val json = JSONObject(raw)
            AccountUser(
                id = json.getString("id"),
                email = json.optString("email", ""),
                name = json.optString("name", ""),
                provider = json.optString("provider", "local"),
                photoUrl = json.optString("photoUrl", "")
            )
        }.getOrNull()
    }

    private fun userToJson(user: AccountUser): JSONObject = JSONObject().apply {
        put("id", user.id)
        put("email", user.email)
        put("name", user.name)
        put("provider", user.provider)
        put("photoUrl", user.photoUrl)
    }

    /**
     * AES/GCM key that never leaves the Android Keystore. Returns null when the
     * keystore is unavailable so callers can fail closed instead of persisting
     * a plaintext token.
     */
    private class TokenCipher {
        private val alias = "credit_logger_session_key_v1"

        fun encrypt(value: String): String? {
            if (value.isBlank()) return null
            return runCatching {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = cipher.iv
                val body = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
                Base64.encodeToString(iv, Base64.NO_WRAP) + "." +
                    Base64.encodeToString(body, Base64.NO_WRAP)
            }.getOrNull()
        }

        fun decrypt(payload: String?): String? {
            if (payload.isNullOrBlank()) return null
            return runCatching {
                val parts = payload.split('.')
                if (parts.size != 2) return null
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val body = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(body), StandardCharsets.UTF_8)
            }.getOrNull()
        }

        private fun getOrCreateKey(): SecretKey {
            val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }

        private companion object {
            const val ANDROID_KEY_STORE = "AndroidKeyStore"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
        }
    }
}
