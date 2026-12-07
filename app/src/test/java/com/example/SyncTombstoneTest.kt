package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CreditLoggerDatabase
import com.example.data.local.PersonEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies the local half of the sync contract: deleted rows leave tombstones
 * that the next sync uploads, re-inserting a row cancels its tombstone, and
 * separate account scopes never share one Room file.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncTombstoneTest {

    private lateinit var context: Context
    private val scopes = mutableListOf<String>()

    private fun openScope(scope: String): CreditLoggerDatabase {
        scopes += scope
        return CreditLoggerDatabase.getInstanceForScope(context, scope)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        scopes.forEach { scope -> CreditLoggerDatabase.deleteScope(context, scope) }
    }

    @Test
    fun `deleting a row records a tombstone and re-inserting clears it`() = runTest {
        val db = openScope("usynctombstone")

        db.personDao().upsert(
            PersonEntity(
                id = "person-1",
                name = "Asha",
                phone = "",
                address = "",
                photoRef = "",
                note = "",
                createdAt = 1_000L,
                updatedAt = 1_000L,
                archivedAt = null
            )
        )
        assertEquals(0, db.syncTombstoneDao().getAll().size)

        db.personDao().deleteById("person-1")

        val tombstones = db.syncTombstoneDao().getAll()
        assertEquals(1, tombstones.size)
        assertEquals("PERSONS", tombstones[0].entityType)
        assertEquals("person-1", tombstones[0].entityId)
        assertTrue(tombstones[0].deletedAt > 0L)

        db.personDao().upsert(
            PersonEntity(
                id = "person-1",
                name = "Asha restored",
                phone = "",
                address = "",
                photoRef = "",
                note = "",
                createdAt = 1_000L,
                updatedAt = 2_000L,
                archivedAt = null
            )
        )

        assertEquals(0, db.syncTombstoneDao().getAll().size)
    }

    @Test
    fun `different account scopes use isolated databases`() = runTest {
        val first = openScope("uisolationone")
        val second = openScope("uisolationtwo")

        assertNotSame(first, second)

        first.personDao().upsert(
            PersonEntity(
                id = "shared-id",
                name = "Only in first",
                phone = "",
                address = "",
                photoRef = "",
                note = "",
                createdAt = 1_000L,
                updatedAt = 1_000L,
                archivedAt = null
            )
        )

        assertEquals(1, first.personDao().getAll().size)
        assertEquals(0, second.personDao().getAll().size)
    }
}
