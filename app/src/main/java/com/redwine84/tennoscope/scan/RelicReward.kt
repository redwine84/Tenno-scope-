package com.redwine84.tennoscope.scan

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class RewardHighlight { VAULTED, MISSING_SET, BEST_VALUE, NONE }
data class RewardCandidate(val itemName: String, val ownedCount: Int, val ducatValue: Int, val marketPlatinum: Double?, val vaulted: Boolean = false, val missingSet: Boolean = false)
data class RewardSlot(val itemName: String, val ownedCount: Int, val ducatValue: Int, val marketPlatinum: Double?, val highlight: RewardHighlight)

object RelicRewardRanker {
    fun rank(candidates: List<RewardCandidate>, limit: Int = 4): List<RewardSlot> {
        require(limit in 1..4)
        val unique = linkedMapOf<String, RewardCandidate>()
        candidates.filter { it.itemName.isNotBlank() }.forEach { c ->
            val key = c.itemName.trim().lowercase(Locale.ROOT)
            val old = unique[key]
            if (old == null) unique[key] = c
            else {
                val preferred = if (score(c) > score(old)) c else old
                unique[key] = preferred.copy(
                    ownedCount = maxOf(old.ownedCount, c.ownedCount),
                    ducatValue = maxOf(old.ducatValue, c.ducatValue),
                    marketPlatinum = listOfNotNull(old.marketPlatinum, c.marketPlatinum).maxOrNull(),
                    vaulted = old.vaulted || c.vaulted,
                    missingSet = old.missingSet || c.missingSet
                )
            }
        }
        val best = unique.values.maxOfOrNull(::score)?.takeIf { it > 0.0 }
        return unique.values.sortedWith(compareByDescending<RewardCandidate> { score(it) }.thenBy { it.itemName.lowercase(Locale.ROOT) })
            .take(limit).map { c ->
                val tag = when {
                    c.vaulted -> RewardHighlight.VAULTED
                    c.missingSet -> RewardHighlight.MISSING_SET
                    best != null && score(c) == best -> RewardHighlight.BEST_VALUE
                    else -> RewardHighlight.NONE
                }
                RewardSlot(c.itemName.trim(), c.ownedCount.coerceAtLeast(0), c.ducatValue.coerceAtLeast(0), c.marketPlatinum?.takeIf { it >= 0.0 }, tag)
            }
    }
    private fun score(c: RewardCandidate): Double = c.ducatValue.coerceAtLeast(0) + (c.marketPlatinum?.coerceAtLeast(0.0) ?: 0.0) * 10.0
}

object RelicRewardStore {
    private val state = MutableStateFlow<List<RewardSlot>>(emptyList())
    val slots: StateFlow<List<RewardSlot>> = state.asStateFlow()
    fun publish(candidates: List<RewardCandidate>) { state.value = RelicRewardRanker.rank(candidates) }
    fun clear() { state.value = emptyList() }
}
