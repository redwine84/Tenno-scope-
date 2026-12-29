package com.redwine84.tennoscope.data

import androidx.room.*
import androidx.room.Room

@Dao
interface TennoDao {
    @Query("SELECT * FROM owned_parts ORDER BY name") fun ownedParts(): kotlinx.coroutines.flow.Flow<List<OwnedPartEntity>>
    @Query("SELECT * FROM relics ORDER BY era, code") fun relics(): kotlinx.coroutines.flow.Flow<List<RelicEntity>>
    @Query("SELECT * FROM market_prices") suspend fun prices(): List<MarketPriceEntity>
    @Query("SELECT * FROM prime_sets") suspend fun sets(): List<PrimeSetEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putOwned(item: OwnedPartEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRelic(item: RelicEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrice(item: MarketPriceEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSet(item: PrimeSetEntity)
    @Insert suspend fun stage(items: List<AutoScanEntity>)
    @Query("SELECT * FROM autoscan_history WHERE batchId = :batch AND status = 'PENDING'") suspend fun pending(batch: String): List<AutoScanEntity>
    @Query("UPDATE autoscan_history SET status = 'CONFIRMED' WHERE batchId = :batch") suspend fun confirm(batch: String)
    @Query("SELECT * FROM autoscan_history ORDER BY createdAt DESC LIMIT 100") fun history(): kotlinx.coroutines.flow.Flow<List<AutoScanEntity>>
}

@Database(entities = [OwnedPartEntity::class, RelicEntity::class, PrimeSetEntity::class, MarketPriceEntity::class, AutoScanEntity::class], version = 1, exportSchema = false)
abstract class TennoDatabase : RoomDatabase() {
    abstract fun dao(): TennoDao
    companion object {
        @Volatile private var INSTANCE: TennoDatabase? = null
        fun get(context: android.content.Context): TennoDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, TennoDatabase::class.java, "tenno-scope.db").build().also { INSTANCE = it }
        }
    }
}
