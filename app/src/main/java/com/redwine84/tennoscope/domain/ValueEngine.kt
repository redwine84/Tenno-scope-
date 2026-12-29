package com.redwine84.tennoscope.domain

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
    fun missingSet(parts: List<SetPart>, owned: Map<String, Int>, setPricePlat: Double): SetResult {
        val missing = parts.filter { (owned[it.itemId] ?: 0) <= 0 }
        val ownedValue = parts.filterNot { it in missing }.sumOf { it.marketPlat }
        return SetResult("", missing, ownedValue, setPricePlat - ownedValue - missing.sumOf { it.marketPlat })
    }
}
