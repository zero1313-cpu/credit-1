package com.example.data.sync

import android.content.Context
import com.example.data.export.ExportScope
import com.example.data.export.ImportMode
import com.example.data.export.JsonBackupManager
import com.example.data.local.CreditLoggerDatabase
import com.example.data.remote.ApiClient
import com.example.data.remote.ApiErrors
import com.example.data.remote.ApiException
import com.example.security.AuthStore
import org.json.JSONArray
import org.json.JSONObject

data class SyncOutcome(
    val pushedRecords: Int,
    val pulledRecords: Int,
    val tombstones: Int,
    val serverTime: Long
)

/**
 * Bidirectional synchronization with the account API.
 *
 * Flow: export the local ledger, push it with locally recorded tombstones, then
 * merge the authoritative server snapshot back into Room. The server resolves
 * conflicts with last-write-wins, and Room applies the same rule locally, so
 * edits made offline on two devices converge without dropping rows.
 */
class SyncEngine(
    private val context: Context,
    private val db: CreditLoggerDatabase,
    private val authStore: AuthStore
) {
    private val api = ApiClient(context, authStore)
    private val backup = JsonBackupManager(db)

    companion object {
        private val COLLECTIONS = listOf(
            "persons", "credits", "events", "payments", "adjustments", "reminders"
        )
    }

    suspend fun syncNow(): SyncOutcome {
        val session = authStore.currentSession()
            ?: throw ApiException(ApiErrors.AUTH_REQUIRED, "Sign in to synchronize.", 401)
        if (!api.isConfigured) {
            throw ApiException(
                ApiErrors.NOT_CONFIGURED,
                "This build has no account server configured. Local data is still safe."
            )
        }
        if (session.accessToken.isBlank() && session.refreshToken.isBlank()) {
            throw ApiException(ApiErrors.AUTH_REQUIRED, "Sign in to synchronize.", 401)
        }

        val cutoff = System.currentTimeMillis()
        val exported = JSONObject(backup.exportJson(ExportScope.ALL_DATA))
        val records = JSONObject().apply {
            COLLECTIONS.forEach { key ->
                put(key, exported.optJSONArray(key) ?: JSONArray())
            }
        }
        val localTombstones = db.syncTombstoneDao().getAll()
        val tombstonePayload = JSONArray().apply {
            localTombstones.forEach { tombstone ->
                put(
                    JSONObject()
                        .put("entityType", tombstone.entityType.lowercase())
                        .put("entityId", tombstone.entityId)
                        .put("deletedAt", tombstone.deletedAt)
                )
            }
        }

        val response = try {
            api.sync(records, tombstonePayload)
        } catch (error: ApiException) {
            authStore.recordSync(
                status = if (error.code == ApiErrors.NETWORK) "Offline — changes queued" else "Sync failed",
                error = error.message
            )
            throw error
        }

        val serverRecords = response.optJSONObject("records") ?: JSONObject()
        val bundle = JSONObject()
            .put("app", "CREDIT LOGGER")
            .put("schemaVersion", 1)
            .put("exportScope", ExportScope.ALL_DATA.name)
            .put("exportTimestamp", response.optLong("serverTime", System.currentTimeMillis()))
        COLLECTIONS.forEach { key ->
            bundle.put(key, serverRecords.optJSONArray(key) ?: JSONArray())
        }
        bundle.put("auditLogs", JSONArray())

        val preview = backup.parseAndPreviewImport(bundle.toString())
        backup.applyImport(preview, ImportMode.SAFE_MERGE)
        applyServerTombstones(response.optJSONArray("tombstones") ?: JSONArray())

        // Everything up to the snapshot has round-tripped; keep newer deletions
        // that may have happened while the request was in flight.
        db.syncTombstoneDao().deleteUpTo(cutoff)

        val pulled = COLLECTIONS.sumOf { key -> serverRecords.optJSONArray(key)?.length() ?: 0 }
        val pushed = COLLECTIONS.sumOf { key -> records.optJSONArray(key)?.length() ?: 0 }
        val outcome = SyncOutcome(
            pushedRecords = pushed,
            pulledRecords = pulled,
            tombstones = localTombstones.size,
            serverTime = response.optLong("serverTime", System.currentTimeMillis())
        )
        authStore.recordSync(
            status = "Synced $pulled records • ${localTombstones.size} deletions"
        )
        return outcome
    }

    /**
     * Deletes local rows that the server tombstoned after their last edit. This
     * is what makes a deletion on another device propagate here; the local
     * delete trigger records a fresh tombstone automatically.
     */
    private suspend fun applyServerTombstones(tombstones: JSONArray) {
        if (tombstones.length() == 0) return
        val persons = db.personDao().getAll().associateBy { it.id }
        val credits = db.creditDao().getAll().associateBy { it.id }
        val events = db.creditEventDao().getAll().associateBy { it.id }
        val payments = db.paymentDao().getAll().associateBy { it.id }
        val adjustments = db.adjustmentDao().getAll().associateBy { it.id }
        val reminders = db.reminderDao().getAll().associateBy { it.id }
        for (i in 0 until tombstones.length()) {
            val tombstone = tombstones.optJSONObject(i) ?: continue
            val entityId = tombstone.optString("entityId", "")
            val deletedAt = tombstone.optLong("deletedAt", 0L)
            if (entityId.isBlank() || deletedAt <= 0L) continue
            when (tombstone.optString("entityType")) {
                "persons" -> if ((persons[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.personDao().deleteById(entityId)
                }
                "credits" -> if ((credits[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.creditDao().deleteById(entityId)
                }
                "events" -> if ((events[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.creditEventDao().deleteById(entityId)
                }
                "payments" -> if ((payments[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.paymentDao().deleteById(entityId)
                }
                "adjustments" -> if ((adjustments[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.adjustmentDao().deleteById(entityId)
                }
                "reminders" -> if ((reminders[entityId]?.updatedAt ?: 0L) < deletedAt) {
                    db.reminderDao().deleteById(entityId)
                }
            }
        }
    }
}
