package com.redwine84.tennoscope

import com.redwine84.tennoscope.scan.*
import org.junit.Assert.*
import org.junit.Test

class RelicRewardRankerTest {
    @Test fun capsOverlayAtFourAndRanksBestValue() {
        val slots = RelicRewardRanker.rank(listOf(
            RewardCandidate("Low", 1, 15, 2.0),
            RewardCandidate("High", 0, 100, 20.0),
            RewardCandidate("Mid", 2, 45, 3.0),
            RewardCandidate("Fourth", 0, 25, 1.0),
            RewardCandidate("Fifth", 0, 10, 1.0)
        ))
        assertEquals(4, slots.size)
        assertEquals("High", slots.first().itemName)
        assertEquals(RewardHighlight.BEST_VALUE, slots.first().highlight)
    }

    @Test fun highlightPriorityAndCaseInsensitiveDeduplicationAreStable() {
        val slots = RelicRewardRanker.rank(listOf(
            RewardCandidate("Ash Prime Systems", 0, 45, 10.0, vaulted = true, missingSet = true),
            RewardCandidate(" ash prime systems ", 0, 45, 10.0),
            RewardCandidate("Volt Prime Chassis", 0, 25, 3.0, missingSet = true)
        ))
        assertEquals(2, slots.size)
        assertEquals(RewardHighlight.VAULTED, slots.first().highlight)
        assertTrue(slots.any { it.highlight == RewardHighlight.MISSING_SET })
    }
}
