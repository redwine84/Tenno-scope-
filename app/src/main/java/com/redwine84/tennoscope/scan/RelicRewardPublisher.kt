package com.redwine84.tennoscope.scan

import android.content.Context
import com.redwine84.tennoscope.data.TennoDatabase
import java.util.Locale

object RelicRewardPublisher {
    suspend fun publish(context: Context, matches: List<Pair<String, Double>>) {
        val dao = TennoDatabase.get(context).dao()
        val owned = dao.allOwned().associateBy { normalize(it.name) }
        val prices = dao.prices().associateBy { normalize(it.itemName) }
        val candidates = matches.map { (name, _) ->
            val key = normalize(name)
            val ownedCount = owned[key]?.ownedCount ?: 0
            val price = prices[key]
            RewardCandidate(
                itemName = name,
                ownedCount = ownedCount,
                ducatValue = price?.ducats ?: 0,
                marketPlatinum = price?.platinum,
                missingSet = ownedCount == 0,
                vaulted = VaultedPrimeCatalog.isVaulted(name)
            )
        }
        RelicRewardStore.publish(candidates)
    }
    private fun normalize(value: String) = value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
}
