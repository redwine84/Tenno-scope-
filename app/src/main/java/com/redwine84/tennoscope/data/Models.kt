package com.redwine84.tennoscope.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "owned_parts", primaryKeys = ["itemId"])
data class OwnedPartEntity(val itemId: String, val name: String, val ducats: Int, val ownedCount: Int = 0)
@Entity(tableName = "relics", primaryKeys = ["code", "refinement"])
data class RelicEntity(val code: String, val era: String, val refinement: String, val count: Int)
@Entity(tableName = "prime_sets")
data class PrimeSetEntity(@PrimaryKey val setId: String, val name: String, val partsJson: String, val setPricePlat: Double)
@Entity(tableName = "market_prices")
data class MarketPriceEntity(@PrimaryKey val itemId: String, val itemName: String, val platinum: Double, val ducats: Int, val updatedAt: Long)
@Entity(tableName = "autoscan_history")
data class AutoScanEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val batchId: String,
    val itemName: String,
    val confidence: Float,
    val quantity: Int,
    val status: String,
    val createdAt: Long = System.currentTimeMillis(),
    @androidx.room.ColumnInfo(defaultValue = "'intact'") val refinement: String = "intact",
    val frameHash: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val duplicateFrame: Boolean = false
)

@Entity(tableName = "market_response_cache", primaryKeys = ["cacheKey"])
data class MarketResponseCacheEntity(
    val cacheKey: String,
    val responseJson: String,
    val updatedAt: Long
)
