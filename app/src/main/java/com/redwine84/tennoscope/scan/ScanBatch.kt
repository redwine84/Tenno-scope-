package com.redwine84.tennoscope.scan

import com.redwine84.tennoscope.data.AutoScanEntity
import com.redwine84.tennoscope.data.TennoDao
import java.util.UUID

class ScanBatch(private val dao: TennoDao) {
    private var lastFrameHash: Int? = null
    fun acceptFrame(hash: Int): Boolean {
        if (lastFrameHash == hash) return false
        lastFrameHash = hash
        return true
    }
    suspend fun stage(matches: List<Pair<String, Double>>, quantity: Int = 1): String {
        val batch = UUID.randomUUID().toString()
        dao.stage(matches.map { AutoScanEntity(batchId = batch, itemName = it.first, confidence = it.second.toFloat(), quantity = quantity, status = "PENDING") })
        return batch
    }
    suspend fun confirm(batch: String) = dao.confirm(batch)
}
