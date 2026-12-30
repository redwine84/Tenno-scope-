package com.redwine84.tennoscope.data

import androidx.room.*
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.redwine84.tennoscope.scan.ScanConfirmation
import com.redwine84.tennoscope.scan.ScanBatchReview

@Dao
interface TennoDao {
    @Query("SELECT * FROM owned_parts ORDER BY name") fun ownedParts(): kotlinx.coroutines.flow.Flow<List<OwnedPartEntity>>
    @Query("SELECT * FROM relics ORDER BY era, code") fun relics(): kotlinx.coroutines.flow.Flow<List<RelicEntity>>
    @Query("SELECT * FROM market_prices") suspend fun prices(): List<MarketPriceEntity>
    @Query("SELECT * FROM market_prices") fun pricesFlow(): kotlinx.coroutines.flow.Flow<List<MarketPriceEntity>>
    @Query("SELECT * FROM prime_sets") suspend fun sets(): List<PrimeSetEntity>
    @Query("SELECT * FROM owned_parts WHERE itemId = :id LIMIT 1") suspend fun ownedById(id: String): OwnedPartEntity?
    @Query("SELECT * FROM relics WHERE code = :code AND era = :era AND refinement = :refinement LIMIT 1") suspend fun relicByKey(code: String, era: String, refinement: String): RelicEntity?
    @Query("SELECT * FROM owned_parts") suspend fun allOwned(): List<OwnedPartEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putOwned(item: OwnedPartEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putRelic(item: RelicEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putPrice(item: MarketPriceEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSet(item: PrimeSetEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putSets(items: List<PrimeSetEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCatalogParts(items: List<PrimeCatalogPartEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCatalogRelicRewards(items: List<PrimeCatalogRelicRewardEntity>)
    @Query("DELETE FROM prime_catalog_parts") suspend fun clearCatalogParts()
    @Query("DELETE FROM prime_catalog_relic_rewards") suspend fun clearCatalogRelicRewards()
    @Query("SELECT COUNT(*) FROM prime_catalog_parts") suspend fun catalogPartCount(): Int
    @Query("DELETE FROM prime_sets") suspend fun clearPrimeSets()

    @Transaction
    suspend fun replacePrimeCatalog(catalogSets: List<PrimeSetEntity>, parts: List<PrimeCatalogPartEntity>, rewards: List<PrimeCatalogRelicRewardEntity>) {
        val existingPrices = sets().associate { it.setId to it.setPricePlat }
        val mergedSets = catalogSets.map { incoming ->
            incoming.copy(setPricePlat = existingPrices[incoming.setId] ?: incoming.setPricePlat)
        }
        clearPrimeSets()
        clearCatalogParts()
        clearCatalogRelicRewards()
        if (mergedSets.isNotEmpty()) putSets(mergedSets)
        if (parts.isNotEmpty()) putCatalogParts(parts)
        if (rewards.isNotEmpty()) putCatalogRelicRewards(rewards)
    }

    @Query("""
        SELECT p.setId AS setId, s.name AS setName, p.itemId AS itemId, p.name AS itemName,
               p.ducats AS ducats, p.vaulted AS vaulted
        FROM prime_catalog_parts p
        INNER JOIN prime_sets s ON s.setId = p.setId
        WHERE
          COALESCE((SELECT SUM(op.ownedCount) FROM owned_parts op
                    WHERE lower(op.itemId) = lower(p.itemId) OR lower(op.name) = lower(p.name)), 0)
          + COALESCE((SELECT SUM(oe.count) FROM owned_equipment oe
                      WHERE oe.profileHash = :profileHash AND lower(oe.uniqueName) = lower(p.itemId)), 0) <= 0
          AND COALESCE((SELECT SUM(oe2.count) FROM owned_equipment oe2
                        WHERE oe2.profileHash = :profileHash AND lower(oe2.uniqueName) = lower(p.setId)), 0) = 0
          AND COALESCE((SELECT SUM(op2.ownedCount) FROM owned_parts op2
                        WHERE lower(op2.itemId) = lower(p.setId) OR lower(op2.name) = lower(s.name)), 0) = 0
        ORDER BY s.name, p.name
    """)
    fun missingPrimeParts(profileHash: String): kotlinx.coroutines.flow.Flow<List<MissingPrimePartRow>>

    @Query("""
        SELECT p.setId AS setId, s.name AS setName, p.itemId AS itemId, p.name AS itemName,
               r.relicName AS relicName, inv.refinement AS refinement, inv.count AS relicCount,
               r.chance AS chance, r.rarity AS rarity, p.vaulted AS vaulted
        FROM prime_catalog_parts p
        INNER JOIN prime_sets s ON s.setId = p.setId
        INNER JOIN prime_catalog_relic_rewards r ON lower(r.itemId) = lower(p.itemId)
        INNER JOIN relics inv ON lower(inv.era || ' ' || inv.code) = lower(r.relicName)
        WHERE inv.count > 0
          AND COALESCE((SELECT SUM(op.ownedCount) FROM owned_parts op
                    WHERE lower(op.itemId) = lower(p.itemId) OR lower(op.name) = lower(p.name)), 0)
          + COALESCE((SELECT SUM(oe.count) FROM owned_equipment oe
                      WHERE oe.profileHash = :profileHash AND lower(oe.uniqueName) = lower(p.itemId)), 0) <= 0
          AND COALESCE((SELECT SUM(oe2.count) FROM owned_equipment oe2
                        WHERE oe2.profileHash = :profileHash AND lower(oe2.uniqueName) = lower(p.setId)), 0) = 0
          AND COALESCE((SELECT SUM(op2.ownedCount) FROM owned_parts op2
                        WHERE lower(op2.itemId) = lower(p.setId) OR lower(op2.name) = lower(s.name)), 0) = 0
        ORDER BY s.name, p.name, r.relicName
    """)
    fun ownedRelicFarmMatches(profileHash: String): kotlinx.coroutines.flow.Flow<List<OwnedRelicFarmMatch>>
    @Insert suspend fun stage(items: List<AutoScanEntity>)
    @Query("SELECT * FROM autoscan_history WHERE batchId = :batch AND status = 'PENDING' ORDER BY id") suspend fun pending(batch: String): List<AutoScanEntity>
    @Query("UPDATE autoscan_history SET status = 'DISCARDED' WHERE batchId = :batch AND status = 'PENDING'") suspend fun discardPending(batch: String)
    @Query("UPDATE autoscan_history SET status = 'CONFIRMED' WHERE batchId = :batch AND id IN (:ids)") suspend fun markConfirmed(batch: String, ids: List<Long>)
    @Query("UPDATE autoscan_history SET itemName = :itemName, quantity = :quantity, refinement = :refinement WHERE id = :rowId AND batchId = :batch") suspend fun applyReviewEdits(batch: String, rowId: Long, itemName: String, quantity: Int, refinement: String)
    @Query("SELECT * FROM autoscan_history ORDER BY createdAt DESC LIMIT 100") fun history(): kotlinx.coroutines.flow.Flow<List<AutoScanEntity>>
    @Query("SELECT * FROM market_response_cache WHERE cacheKey = :key LIMIT 1") suspend fun marketCache(key: String): MarketResponseCacheEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMarketCache(item: MarketResponseCacheEntity)
    @Query("DELETE FROM market_response_cache WHERE cacheKey = :key") suspend fun deleteMarketCache(key: String)
    @Query("DELETE FROM market_response_cache WHERE updatedAt < :before") suspend fun pruneMarketCache(before: Long)

    @Transaction
    suspend fun confirmSelected(batch: String, selected: List<ScanConfirmation>) {
        val pendingRows = pending(batch)
        val statuses = ScanBatchReview.commitStatuses(pendingRows, selected)
        val accepted = selected.filter { statuses[it.rowId] == "CONFIRMED" }
        discardPending(batch)
        accepted.forEach { row ->
            applyReviewEdits(batch, row.rowId, row.itemName, row.quantity, row.refinement)
            val old = ownedById(row.itemId)
            putOwned(OwnedPartEntity(row.itemId, row.itemName, old?.ducats ?: 0, (old?.ownedCount ?: 0) + row.quantity))
        }
        if (accepted.isNotEmpty()) markConfirmed(batch, accepted.map { it.rowId })
    }

    @Query("UPDATE autoscan_history SET status = 'DISCARDED' WHERE batchId = :batch AND status = 'PENDING'")
    suspend fun discardBatch(batch: String)
}

@Database(
    entities = [OwnedPartEntity::class, RelicEntity::class, PrimeSetEntity::class, MarketPriceEntity::class, AutoScanEntity::class,
        ImportedProfileSummaryEntity::class, OwnedEquipmentEntity::class, MarketLinkSettingsEntity::class, MarketResponseCacheEntity::class,
        PrimeCatalogPartEntity::class, PrimeCatalogRelicRewardEntity::class],
    version = 6, exportSchema = true
)
abstract class TennoDatabase : RoomDatabase() {
    abstract fun dao(): TennoDao
    abstract fun profileImportDao(): ProfileImportDao
    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS imported_profile_summaries (profileHash TEXT NOT NULL PRIMARY KEY, playerName TEXT NOT NULL, masteryRank INTEGER NOT NULL, masteryXp INTEGER NOT NULL, equipmentCount INTEGER NOT NULL, importedAt INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS owned_equipment (profileHash TEXT NOT NULL, uniqueName TEXT NOT NULL, displayName TEXT NOT NULL, itemType TEXT NOT NULL, rank INTEGER NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(profileHash, uniqueName))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_owned_equipment_uniqueName ON owned_equipment(uniqueName)")
                db.execSQL("CREATE TABLE IF NOT EXISTS market_link_settings (id INTEGER NOT NULL PRIMARY KEY, slug TEXT NOT NULL, platform TEXT NOT NULL, updatedAt INTEGER NOT NULL)")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE autoscan_history ADD COLUMN refinement TEXT NOT NULL DEFAULT 'intact'")
                db.execSQL("ALTER TABLE autoscan_history ADD COLUMN frameHash TEXT")
                db.execSQL("ALTER TABLE autoscan_history ADD COLUMN duplicateFrame INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS market_response_cache (cacheKey TEXT NOT NULL, responseJson TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(cacheKey))")
            }
        }
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS prime_catalog_parts (setId TEXT NOT NULL, name TEXT NOT NULL, itemId TEXT NOT NULL, ducats INTEGER NOT NULL, vaulted INTEGER, marketSlug TEXT, PRIMARY KEY(setId, itemId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prime_catalog_parts_itemId ON prime_catalog_parts(itemId)")
                db.execSQL("CREATE TABLE IF NOT EXISTS prime_catalog_relic_rewards (relicId TEXT NOT NULL, relicName TEXT NOT NULL, era TEXT NOT NULL, relicVaulted INTEGER NOT NULL, itemId TEXT NOT NULL, itemName TEXT NOT NULL, chance REAL NOT NULL, rarity TEXT NOT NULL, marketSlug TEXT, PRIMARY KEY(relicId, itemId))")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prime_catalog_relic_rewards_itemId ON prime_catalog_relic_rewards(itemId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_prime_catalog_relic_rewards_relicName ON prime_catalog_relic_rewards(relicName)")
            }
        }
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE relics_new (code TEXT NOT NULL, era TEXT NOT NULL, refinement TEXT NOT NULL, count INTEGER NOT NULL, PRIMARY KEY(era, code, refinement))")
                db.execSQL("INSERT OR REPLACE INTO relics_new (code, era, refinement, count) SELECT code, era, refinement, count FROM relics")
                db.execSQL("DROP TABLE relics")
                db.execSQL("ALTER TABLE relics_new RENAME TO relics")
            }
        }
        @Volatile private var INSTANCE: TennoDatabase? = null
        fun get(context: android.content.Context): TennoDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(context.applicationContext, TennoDatabase::class.java, "tenno-scope.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { INSTANCE = it }
        }
    }
}
