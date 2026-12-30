package com.redwine84.tennoscope.scan

import android.content.Context
import com.redwine84.tennoscope.data.TennoDatabase
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import java.util.Locale

object RelicRewardPublisher {
    suspend fun publish(context: Context, matches: List<Pair<String, Double>>) {
        val dao = TennoDatabase.get(context).dao()
        val catalog = runCatching { WarframePrimeCatalog.load(context) }.getOrNull()
        val ownedRows = dao.allOwned()
        val profileRows = TennoDatabase.get(context).profileImportDao().latestEquipment()
        val manualOwned = ownedRows.flatMap { row -> listOf(normalize(row.name) to row.ownedCount, normalize(row.itemId) to row.ownedCount) }.toMap()
        val profileOwned = profileRows.flatMap { row -> listOf(normalize(row.uniqueName) to row.count, normalize(row.displayName) to row.count) }.toMap()
        val prices = dao.prices().flatMap { row -> listOf(normalize(row.itemName) to row, normalize(row.itemId) to row) }.toMap()
        val candidates = matches.map { (name, _) ->
            val key = normalize(name)
            val part = catalog?.findPart(name)
            val itemCount = maxOf(manualOwned[normalize(part?.id.orEmpty())] ?: 0, manualOwned[key] ?: 0,
                profileOwned[normalize(part?.id.orEmpty())] ?: 0, profileOwned[key] ?: 0)
            val rootCount = part?.let { profileOwned[normalize(it.setId)] ?: manualOwned[normalize(it.setId)] } ?: 0
            val ownedCount = maxOf(itemCount, rootCount)
            val price = prices[key] ?: part?.marketSlug?.let { slug -> prices[normalize(slug)] }
            RewardCandidate(
                itemName = part?.name ?: name,
                ownedCount = ownedCount,
                ducatValue = part?.ducats ?: price?.ducats ?: 0,
                marketPlatinum = price?.platinum,
                missingSet = part != null && ownedCount == 0,
                vaulted = part?.vaulted == true
            )
        }
        RelicRewardStore.publish(candidates)
    }
    private fun normalize(value: String) = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
