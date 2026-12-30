package com.redwine84.tennoscope.scan

import com.redwine84.tennoscope.data.AutoScanEntity
import com.redwine84.tennoscope.data.TennoDao
import java.util.Locale
import java.util.UUID

class ScanBatch(private val dao: TennoDao) {
    private var lastFrameHash: Int? = null
    private var duplicateNotifiedHash: String? = null
    fun acceptFrame(hash: Int): Boolean {
        if (lastFrameHash == hash) return false
        lastFrameHash = hash
        return true
    }
    suspend fun stage(matches: List<Pair<String, Double>>, quantity: Int = 1, frameHash: String? = null): String {
        if (matches.isEmpty()) return ""
        val duplicateFrame = frameHash?.let { !acceptFrame(it.hashCode()) } ?: false
        if (duplicateFrame && duplicateNotifiedHash == frameHash) return ""
        duplicateNotifiedHash = if (duplicateFrame) frameHash else null
        val batch = UUID.randomUUID().toString()
        dao.stage(matches.map { match ->
            AutoScanEntity(batchId = batch, itemName = match.first, confidence = match.second.toFloat(),
                quantity = quantity.coerceAtLeast(1), status = "PENDING", refinement = "intact",
                frameHash = frameHash, duplicateFrame = duplicateFrame)
        })
        return batch
    }
    suspend fun confirm(batch: String, selected: List<ScanConfirmation>) = dao.confirmSelected(batch, selected)
    suspend fun discard(batch: String) = dao.discardBatch(batch)
}
