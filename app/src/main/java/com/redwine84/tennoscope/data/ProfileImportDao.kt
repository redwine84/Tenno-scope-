package com.redwine84.tennoscope.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileImportDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSummary(summary: ImportedProfileSummaryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putEquipment(items: List<OwnedEquipmentEntity>)

    @Transaction
    suspend fun commitProfile(summary: ImportedProfileSummaryEntity, items: List<OwnedEquipmentEntity>) {
        putSummary(summary)
        putEquipment(items)
    }

    @Query("SELECT * FROM imported_profile_summaries ORDER BY importedAt DESC")
    fun summaries(): Flow<List<ImportedProfileSummaryEntity>>

    @Query("SELECT * FROM owned_equipment WHERE profileHash = :profileHash ORDER BY displayName")
    fun equipment(profileHash: String): Flow<List<OwnedEquipmentEntity>>
    @Query("SELECT * FROM owned_equipment WHERE profileHash = (SELECT profileHash FROM imported_profile_summaries ORDER BY importedAt DESC LIMIT 1)")
    suspend fun latestEquipment(): List<OwnedEquipmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMarketSettings(settings: MarketLinkSettingsEntity)

    @Query("SELECT * FROM market_link_settings WHERE id = 1")
    fun marketSettings(): Flow<MarketLinkSettingsEntity?>
}
