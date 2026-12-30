package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.AutoScanEntity
import com.redwine84.tennoscope.scan.*
import org.junit.Assert.*
import org.junit.Test

class ScanBatchReviewTest {
    @Test fun duplicateMatchesAreMarkedAndNotPreselected() {
        val rows = ScanBatchReview.rows(listOf(
            AutoScanEntity(id = 1, batchId = "b", itemName = "Ash Prime Systems", confidence = .98f, quantity = 1, status = "PENDING"),
            AutoScanEntity(id = 2, batchId = "b", itemName = "ash prime systems", confidence = .90f, quantity = 1, status = "PENDING")
        ))
        assertTrue(rows[0].selected)
        assertFalse(rows[1].selected)
        assertTrue(rows[1].duplicateMatch)
    }

    @Test fun persistedDuplicateFrameFlagIsVisibleAndUnselected() {
        val row = AutoScanEntity(id = 3, batchId = "b", itemName = "Volt Prime", confidence = .92f, quantity = 1, status = "PENDING", frameHash = "abc", duplicateFrame = true)
        val reviewed = ScanBatchReview.rows(listOf(row)).single()
        assertTrue(reviewed.duplicateFrame)
        assertFalse(reviewed.selected)
    }

    @Test fun confirmationsIncludeOnlyCheckedValidRowsAndCarryEdits() {
        val source = AutoScanEntity(id = 8, batchId = "b", itemName = "Ash Prime Systems", confidence = .95f, quantity = 1, status = "PENDING")
        val rows = listOf(
            ScanReviewRow(source, selected = true, itemName = "Ash Prime Systems", quantity = 3, refinement = "radiant"),
            ScanReviewRow(source.copy(id = 9), selected = false, itemName = "Forma Blueprint", quantity = 5)
        )
        val selected = ScanBatchReview.confirmations(rows)
        assertEquals(1, selected.size)
        assertEquals("ash_prime_systems", selected.single().itemId)
        assertEquals(3, selected.single().quantity)
        assertEquals("radiant", selected.single().refinement)
    }

    @Test fun commitPlanConfirmsOnlySelectedRowsAndDiscardsTheRest() {
        val pending = listOf(
            AutoScanEntity(id = 10, batchId = "batch", itemName = "Ash", confidence = .9f, quantity = 1, status = "PENDING"),
            AutoScanEntity(id = 11, batchId = "batch", itemName = "Volt", confidence = .8f, quantity = 1, status = "PENDING")
        )
        val selected = listOf(ScanConfirmation(10, "ash", "Ash", 2, "radiant"))
        val states = ScanBatchReview.commitStatuses(pending, selected)
        assertEquals("CONFIRMED", states[10])
        assertEquals("DISCARDED", states[11])
    }

    @Test fun clearSelectionTransitionsEveryRowToUnselected() {
        val rows = ScanBatchReview.rows(listOf(
            AutoScanEntity(id = 1, batchId = "b", itemName = "A", confidence = .9f, quantity = 1, status = "PENDING")
        ))
        assertFalse(ScanBatchReview.clearSelection(rows).single().selected)
    }
}
