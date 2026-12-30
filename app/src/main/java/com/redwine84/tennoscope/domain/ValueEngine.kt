package com.redwine84.tennoscope.domain

import com.redwine84.tennoscope.data.CatalogPrimeSet
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import java.util.Locale

data class Reward(val name: String, val platinum: Double, val ducats: Int)
data class SetPart(val itemId: String, val name: String, val marketPlat: Double)
data class SetResult(val setName: String, val missing: List<SetPart>, val ownedPartValue: Double, val setBonusProfit: Double)

object ValueEngine {
    fun inventoryValue(owned: Map<String, Int>, prices: Map<String, Double>, ducats: Map<String, Int>): Pair<Double, Int> {
        val plat = owned.entries.sumOf { (id, count) -> (prices[id] ?: 0.0) * count }
        val duc = owned.entries.sumOf { (id, count) -> (ducats[id] ?: 0) * count }
        return plat to duc
    }
    fun expectedRelicValue(rewards: List<Reward>, refinement: String): Double {
        val weights = when (refinement.lowercase()) {
            "intact" -> listOf(0.76, 0.11, 0.11, 0.02)
            "exceptional" -> listOf(0.70, 0.13, 0.13, 0.04)
            "flawless" -> listOf(0.60, 0.17, 0.17, 0.06)
            "radiant" -> listOf(0.50, 0.20, 0.20, 0.10)
            else -> return 0.0
        }
        return rewards.take(4).mapIndexed { i, reward -> reward.platinum * (weights.getOrNull(i) ?: 0.0) }.sum()
    }
    fun missingSet(parts: List<SetPart>, owned: Map<String, Int>, setPricePlat: Double, setName: String = ""): SetResult {
        val normalizedOwned = owned.entries.associate { normalize(it.key) to it.value }
        val missing = parts.filter { (normalizedOwned[normalize(it.itemId)] ?: normalizedOwned[normalize(it.name)] ?: 0) <= 0 }
        val ownedValue = parts.filterNot { it in missing }.sumOf { it.marketPlat }
        return SetResult(setName, missing, ownedValue, setPricePlat - ownedValue - missing.sumOf { it.marketPlat })
    }

    fun catalogReward(uniqueNameOrDisplayName: String, catalog: WarframePrimeCatalog, marketPlatinum: Map<String, Double> = emptyMap()): Reward? {
        val part = catalog.findPart(uniqueNameOrDisplayName) ?: return null
        val platinum = marketPlatinum[normalize(part.marketSlug.orEmpty())]
            ?: marketPlatinum[normalize(part.name)]
            ?: 0.0
        return Reward(part.name, platinum, part.ducats)
    }

    fun missingPrimeSet(set: CatalogPrimeSet, owned: Map<String, Int>, marketPlatinum: Map<String, Double>): SetResult {
        val parts = set.parts.map { part ->
            val platinum = marketPlatinum[normalize(part.marketSlug.orEmpty())]
                ?: marketPlatinum[normalize(part.name)]
                ?: 0.0
            SetPart(part.id, part.name, platinum)
        }
        val setPrice = marketPlatinum[normalize(set.name)] ?: 0.0
        return missingSet(parts, owned, setPrice, set.name)
    }

    private fun normalize(value: String): String = value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
}
