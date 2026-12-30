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
        val owned = ownedRows.flatMap { row -> listOf(normalize(row.name) to row, normalize(row.itemId) to row) }.toMap()
        val prices = dao.prices().associateBy { normalize(it.itemName) }
        val candidates = matches.map { (name, _) ->
            val key = normalize(name)
            val part = catalog?.findPart(name)
            val ownedRow = part?.let { owned[normalize(it.id)] } ?: owned[key]
            val ownedCount = ownedRow?.ownedCount ?: 0
            val price = prices[key] ?: part?.marketSlug?.let { slug -> prices[normalize(slug)] }
            RewardCandidate(
                itemName = part?.name ?: name,
                ownedCount = ownedCount,
                ducatValue = part?.ducats ?: price?.ducats ?: 0,
                marketPlatinum = price?.platinum,
                missingSet = part != null && ownedCount == 0,
                vaulted = part?.vaulted ?: VaultedPrimeCatalog.isVaulted(name)
            )
        }
        RelicRewardStore.publish(candidates)
    }
    private fun normalize(value: String) = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
