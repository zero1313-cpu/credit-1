package com.example.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "sync_tombstones", primaryKeys = ["entityType", "entityId"])
data class SyncTombstoneEntity(
    val entityType: String,
    val entityId: String,
    val deletedAt: Long
)

@Dao
interface SyncTombstoneDao {
    @Query("SELECT * FROM sync_tombstones ORDER BY deletedAt ASC")
    suspend fun getAll(): List<SyncTombstoneEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<SyncTombstoneEntity>)

    @Query("DELETE FROM sync_tombstones WHERE entityType = :entityType AND entityId = :entityId")
    suspend fun delete(entityType: String, entityId: String)

    @Query("DELETE FROM sync_tombstones WHERE deletedAt <= :cutoff")
    suspend fun deleteUpTo(cutoff: Long)

    @Query("DELETE FROM sync_tombstones")
    suspend fun deleteAll()
}
