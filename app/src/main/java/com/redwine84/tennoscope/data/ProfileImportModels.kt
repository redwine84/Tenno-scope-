package com.redwine84.tennoscope.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "imported_profile_summaries")
data class ImportedProfileSummaryEntity(
    @PrimaryKey val profileHash: String,
    val playerName: String,
    val masteryRank: Int,
    val masteryXp: Long,
    val equipmentCount: Int,
    val importedAt: Long
)

@Entity(
    tableName = "owned_equipment",
    primaryKeys = ["profileHash", "uniqueName"],
    indices = [Index("uniqueName")]
)
data class OwnedEquipmentEntity(
    val profileHash: String,
    val uniqueName: String,
    val displayName: String,
    val itemType: String,
    val rank: Int,
    val count: Int
)

@Entity(tableName = "market_link_settings")
data class MarketLinkSettingsEntity(
    @PrimaryKey val id: Int = 1,
    val slug: String,
    val platform: String,
    val updatedAt: Long = System.currentTimeMillis()
)
