package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.*
import com.redwine84.tennoscope.domain.FarmPlanner
import com.redwine84.tennoscope.domain.OwnedRelicStack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FarmPlannerTest {
    @Test fun ranksSetsWithMissingPartsAvailableFromOwnedRelicsFirst() {
        val setA = CatalogPrimeSet("a", "Ash Prime", "Warframes", listOf(
            CatalogPrimePart("a1", "Ash Prime Blueprint", 45, "a", false, null),
            CatalogPrimePart("a2", "Ash Prime Systems", 15, "a", false, null)
        ), false)
        val setB = CatalogPrimeSet("b", "Banshee Prime", "Warframes", listOf(
            CatalogPrimePart("b1", "Banshee Prime Blueprint", 45, "b", true, null)
        ), true)
        val relic = CatalogRelic("r1", "Axi A1", "Axi", false, listOf(
            CatalogReward("a2", "Ash Prime Systems", 2.0, "Rare", null)
        ))
        val ranked = FarmPlanner.rank(
            listOf(setA, setB),
            mapOf("a1" to 1),
            listOf(OwnedRelicStack("Axi A1", 3, "radiant")),
            listOf(relic)
        )
        assertEquals("Ash Prime", ranked.first().setName)
        assertEquals(1, ranked.first().obtainableMissingCount)
        assertEquals(3, ranked.first().ownedRelicCount)
        assertTrue(ranked.first().priorityScore > ranked.last().priorityScore)
        assertEquals("Ash Prime Systems", ranked.first().missingParts.single().partName)
    }


    @Test fun ownedPrimeBuildMarksItsPartsComplete() {
        val set = CatalogPrimeSet("root-path", "Ash Prime", "Warframes", listOf(
            CatalogPrimePart("part-a", "Ash Prime Blueprint", 45, "root-path", false, null),
            CatalogPrimePart("part-b", "Ash Prime Systems", 15, "root-path", false, null)
        ), false)
        assertTrue(FarmPlanner.rank(listOf(set), mapOf("root-path" to 1), emptyList(), emptyList()).isEmpty())
    }

    @Test fun completeSetsAreExcludedAndMissingVaultedPartIsNotFarmableWithoutRelic() {
        val set = CatalogPrimeSet("a", "Ash Prime", "Warframes", listOf(
            CatalogPrimePart("a1", "Ash Prime Blueprint", 45, "a", true, null)
        ), true)
        val result = FarmPlanner.rank(listOf(set), emptyMap(), emptyList(), emptyList()).single()
        assertEquals(0, result.obtainableMissingCount)
        assertEquals(true, result.missingParts.single().vaulted)
    }
}
