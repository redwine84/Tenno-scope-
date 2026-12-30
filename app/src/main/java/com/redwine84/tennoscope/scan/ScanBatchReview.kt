package com.redwine84.tennoscope.scan

import com.redwine84.tennoscope.data.AutoScanEntity
import java.util.Locale

data class ScanReviewRow(
    val source: AutoScanEntity,
    val selected: Boolean = true,
    val itemName: String = source.itemName,
    val quantity: Int = source.quantity.coerceAtLeast(1),
    val refinement: String = source.refinement,
    val duplicateFrame: Boolean = source.duplicateFrame,
    val duplicateMatch: Boolean = false
)
data class ScanConfirmation(val rowId: Long, val itemId: String, val itemName: String, val quantity: Int, val refinement: String)

object ScanBatchReview {
    fun rows(pending: List<AutoScanEntity>): List<ScanReviewRow> {
        val seen = mutableSetOf<String>()
        return pending.map { row ->
            val key = row.itemName.trim().lowercase(Locale.ROOT)
            val duplicateMatch = !seen.add(key)
            val duplicate = row.duplicateFrame || duplicateMatch
            ScanReviewRow(row, selected = !duplicate, duplicateFrame = row.duplicateFrame, duplicateMatch = duplicateMatch)
        }
    }
    fun confirmations(rows: List<ScanReviewRow>): List<ScanConfirmation> =
        rows.filter { it.selected && it.itemName.isNotBlank() && it.quantity > 0 }.map { row ->
            ScanConfirmation(row.source.id, row.itemName.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_'), row.itemName.trim(), row.quantity, row.refinement)
        }.filter { it.itemId.isNotBlank() }
    fun commitStatuses(pending: List<AutoScanEntity>, selected: List<ScanConfirmation>): Map<Long, String> {
        val validIds = pending.map { it.id }.toSet()
        val confirmedIds = selected.filter { it.rowId in validIds && it.itemId.isNotBlank() && it.quantity > 0 }.map { it.rowId }.toSet()
        return pending.associate { it.id to if (it.id in confirmedIds) "CONFIRMED" else "DISCARDED" }
    }
    fun clearSelection(rows: List<ScanReviewRow>) = rows.map { it.copy(selected = false) }
}

object ScanBatchEventBus {
    private val events = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)
    val batchIds = events
    fun publish(batchId: String) { events.tryEmit(batchId) }
}
