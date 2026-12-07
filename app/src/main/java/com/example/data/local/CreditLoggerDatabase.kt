package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Database(
    entities = [
        PersonEntity::class,
        CreditEntity::class,
        CreditEventEntity::class,
        PaymentEntity::class,
        AdjustmentEntity::class,
        AuditLogEntity::class,
        ReminderEntity::class,
        SettingsEntity::class,
        SyncTombstoneEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CreditLoggerDatabase : RoomDatabase() {
    abstract fun personDao(): PersonDao
    abstract fun creditDao(): CreditDao
    abstract fun creditEventDao(): CreditEventDao
    abstract fun paymentDao(): PaymentDao
    abstract fun adjustmentDao(): AdjustmentDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun reminderDao(): ReminderDao
    abstract fun settingsDao(): SettingsDao
    abstract fun syncTombstoneDao(): SyncTombstoneDao

    companion object {
        const val DATABASE_NAME = "credit_logger_ledger.db"
        const val GUEST_SCOPE = "guest"
        private const val PREFS = "credit_logger_db_scope"
        private const val KEY_SCOPE = "active_scope"

        /**
         * One open Room database per account scope. Account switching swaps the
         * active database without ever mixing two owners' rows in one file.
         */
        private val INSTANCES = ConcurrentHashMap<String, CreditLoggerDatabase>()

        /** Stable, filesystem-safe scope name derived from the account id. */
        fun scopeForUser(userId: String): String =
            "u" + userId.lowercase().replace(Regex("[^a-z0-9]"), "").take(32)

        fun databaseNameFor(scope: String): String =
            if (scope == GUEST_SCOPE) DATABASE_NAME else "credit_logger_ledger_$scope.db"

        fun getActiveScope(context: Context): String =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SCOPE, GUEST_SCOPE) ?: GUEST_SCOPE

        private fun setActiveScope(context: Context, scope: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_SCOPE, scope).apply()
        }

        /** Creates or returns the database bound to an explicit account scope. */
        fun getInstanceForScope(context: Context, scope: String): CreditLoggerDatabase {
            INSTANCES[scope]?.let { return it }
            return synchronized(this) {
                INSTANCES[scope] ?: Room.databaseBuilder(
                    context.applicationContext,
                    CreditLoggerDatabase::class.java,
                    databaseNameFor(scope)
                )
                    .addMigrations(MIGRATION_1_2)
                    .addCallback(TRIGGER_CALLBACK)
                    .build()
                    .also { INSTANCES[scope] = it }
            }
        }

        /** Returns the database for the currently active account scope. */
        fun getInstance(context: Context): CreditLoggerDatabase =
            getInstanceForScope(context, getActiveScope(context))

        /** Closes one scope's handle without affecting other account databases. */
        fun closeScope(context: Context, scope: String) {
            synchronized(this) {
                INSTANCES.remove(scope)?.let { runCatching { it.close() } }
            }
        }

        /** Release every open database. Used by tests and process teardown. */
        fun closeAll() {
            synchronized(this) {
                INSTANCES.values.forEach { runCatching { it.close() } }
                INSTANCES.clear()
            }
        }

        /**
         * Switches to an account scope. When [includeLocalData] is true and the
         * account database does not exist yet, the guest database is copied so
         * existing local records appear in the new account. The guest copy is
         * retained as a safety net and never modified.
         *
         * Returns true when local records were copied.
         */
        fun activateScope(
            context: Context,
            scope: String,
            includeLocalData: Boolean
        ): Boolean {
            val target = context.getDatabasePath(databaseNameFor(scope))
            var copied = false
            if (scope != GUEST_SCOPE && includeLocalData && !target.exists()) {
                val guest = context.getDatabasePath(DATABASE_NAME)
                if (guest.exists()) {
                    // Flush the WAL so the copied snapshot is complete without
                    // closing the database that the running UI is still using.
                    INSTANCES[GUEST_SCOPE]?.let { openGuest ->
                        runCatching {
                            openGuest.openHelper.writableDatabase
                                .query("PRAGMA wal_checkpoint(FULL)")
                                .use { it.moveToFirst() }
                        }
                    }
                    target.parentFile?.mkdirs()
                    copyDatabaseFiles(guest, target)
                    copied = true
                }
            }
            setActiveScope(context, scope)
            return copied
        }

        fun deleteScope(context: Context, scope: String) {
            if (scope == GUEST_SCOPE) return
            closeScope(context, scope)
            val target = context.getDatabasePath(databaseNameFor(scope))
            listOf(target, File(target.path + "-wal"), File(target.path + "-shm")).forEach {
                runCatching { if (it.exists()) it.delete() }
            }
            setActiveScope(context, GUEST_SCOPE)
        }

        private fun copyDatabaseFiles(source: File, target: File) {
            source.copyTo(target, overwrite = true)
            listOf("-wal", "-shm").forEach { suffix ->
                val from = File(source.path + suffix)
                if (from.exists()) from.copyTo(File(target.path + suffix), overwrite = true)
            }
        }

        private val SYNC_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS `sync_tombstones` (
                `entityType` TEXT NOT NULL,
                `entityId` TEXT NOT NULL,
                `deletedAt` INTEGER NOT NULL,
                PRIMARY KEY(`entityType`, `entityId`)
            )
        """.trimIndent()

        private val TOMBSTONE_TRIGGERS: List<Pair<String, String>> = listOf(
            "persons" to "PERSONS",
            "credits" to "CREDITS",
            "credit_events" to "EVENTS",
            "payments" to "PAYMENTS",
            "adjustments" to "ADJUSTMENTS",
            "reminders" to "REMINDERS"
        )

        private fun triggerSql(table: String, entity: String): List<String> = listOf(
            """
            CREATE TRIGGER IF NOT EXISTS trg_${table}_tombstone
            AFTER DELETE ON `$table`
            BEGIN
                INSERT OR REPLACE INTO sync_tombstones (entityType, entityId, deletedAt)
                VALUES ('$entity', OLD.id, CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER));
            END
            """.trimIndent(),
            """
            CREATE TRIGGER IF NOT EXISTS trg_${table}_revive_insert
            AFTER INSERT ON `$table`
            BEGIN
                DELETE FROM sync_tombstones WHERE entityType = '$entity' AND entityId = NEW.id;
            END
            """.trimIndent(),
            """
            CREATE TRIGGER IF NOT EXISTS trg_${table}_revive_update
            AFTER UPDATE ON `$table`
            BEGIN
                DELETE FROM sync_tombstones WHERE entityType = '$entity' AND entityId = NEW.id;
            END
            """.trimIndent()
        )

        private fun installTriggers(db: SupportSQLiteDatabase) {
            db.execSQL(SYNC_TABLE_SQL)
            TOMBSTONE_TRIGGERS.forEach { (table, entity) ->
                triggerSql(table, entity).forEach { db.execSQL(it) }
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                installTriggers(db)
            }
        }

        private val TRIGGER_CALLBACK = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                installTriggers(db)
            }
        }
    }
}
