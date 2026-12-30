package com.redwine84.tennoscope.domain

import com.redwine84.tennoscope.data.CatalogPrimeSet
import com.redwine84.tennoscope.data.CatalogRelic
import java.util.Locale
import kotlin.math.min

data class OwnedRelicStack(val name: String, val count: Int, val refinement: String = "intact")
data class FarmPartTarget(val partName: String, val ducats: Int, val vaulted: Boolean?, val ownedRelicNames: List<String>, val expectedChance: Double)
data class FarmPriority(
    val setName: String,
    val vaulted: Boolean?,
    val missingParts: List<FarmPartTarget>,
    val obtainableMissingCount: Int,
    val ownedRelicCount: Int,
    val priorityScore: Double
)

object FarmPlanner {
    fun rank(
        sets: List<CatalogPrimeSet>,
        ownedCounts: Map<String, Int>,
        ownedRelics: List<OwnedRelicStack>,
        relicCatalog: List<CatalogRelic>
    ): List<FarmPriority> {
        val owned = ownedCounts.entries.associate { normalize(it.key) to it.value.coerceAtLeast(0) }
        val relicStacks = ownedRelics.filter { it.count > 0 }.groupBy { normalize(it.name) }
        return sets.mapNotNull { set ->
            val ownsBuiltSet = (owned[normalize(set.id)] ?: owned[normalize(set.name)] ?: 0) > 0
            val missing = if (ownsBuiltSet) emptyList() else set.parts.filter { part ->
                (owned[normalize(part.id)] ?: owned[normalize(part.name)] ?: 0) <= 0
            }.map { part ->
                val sources = relicCatalog.filter { relic ->
                    if (relicStacks[normalize(relic.name)].isNullOrEmpty()) return@filter false
                    relic.rewards.any { it.itemId.equals(part.id, true) || normalize(it.itemName) == normalize(part.name) }
                }
                val ownedSources = sources.flatMap { relic ->
                    val stacks = relicStacks[normalize(relic.name)].orEmpty()
                    val reward = relic.rewards.firstOrNull { it.itemId.equals(part.id, true) || normalize(it.itemName) == normalize(part.name) }
                        ?: return@flatMap emptyList()
                    stacks.map { stack ->
                        val chance = effectiveChance(reward.chance, reward.rarity, stack.refinement)
                        Triple(relic.name, stack.count, chance)
                    }
                }
                val expected = ownedSources.sumOf { (_, count, chance) -> count * chance / 100.0 }
                FarmPartTarget(part.name, part.ducats, part.vaulted, ownedSources.map { it.first }.distinct(), expected)
            }
            if (missing.isEmpty()) return@mapNotNull null
            val ready = missing.count { it.ownedRelicNames.isNotEmpty() }
            val relicCount = missing.flatMap { it.ownedRelicNames }.distinct().sumOf { name -> relicStacks[normalize(name)].orEmpty().sumOf { it.count } }
            val expected = missing.sumOf { min(1.0, it.expectedChance) }
            val score = ready * 100.0 + expected * 25.0 + relicCount * 2.0
            FarmPriority(set.name, set.vaulted, missing, ready, relicCount, score)
        }.sortedWith(compareByDescending<FarmPriority> { it.priorityScore }.thenBy { it.setName.lowercase(Locale.ROOT) })
    }

    private fun effectiveChance(intactChance: Double, rarity: String, refinement: String): Double {
        val r = rarity.lowercase(Locale.ROOT)
        val f = refinement.lowercase(Locale.ROOT)
        return when (f) {
            "radiant" -> when (r) { "common" -> 16.67; "uncommon" -> 20.0; "rare" -> 10.0; else -> intactChance }
            "flawless" -> when (r) { "common" -> 20.0; "uncommon" -> 17.0; "rare" -> 6.0; else -> intactChance }
            "exceptional" -> when (r) { "common" -> 23.33; "uncommon" -> 13.0; "rare" -> 4.0; else -> intactChance }
            else -> intactChance
        }
    }

    private fun normalize(value: String) = value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
}
