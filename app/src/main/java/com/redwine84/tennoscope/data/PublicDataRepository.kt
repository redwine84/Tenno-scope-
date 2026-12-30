package com.redwine84.tennoscope.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

class PublicDataRepository(
    private val dao: TennoDao,
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()
) {
    suspend fun syncRelics(): Result<Int> = runCatching {
        val request = Request.Builder()
            .url("https://raw.githubusercontent.com/WFCD/warframe-drop-data/main/data/all.json")
            .header("User-Agent", "TennoScope-Android/0.1")
            .get().build()
        val raw = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("WFCD drop-data HTTP ${response.code}")
            response.body?.string()?.takeIf { it.isNotBlank() } ?: throw IOException("WFCD returned an empty drop table.")
        }
        val rows = JSONObject(raw).optJSONArray("relics") ?: throw IOException("WFCD response has no relic list.")
        val unique = linkedMapOf<String, Pair<String, String>>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (!row.optString("state", "Intact").equals("Intact", true)) continue
            val era = row.optString("tier").trim()
            val code = row.optString("relicName").trim().uppercase(Locale.ROOT)
            if (era.isBlank() || code.isBlank()) continue
            unique["${era.lowercase(Locale.ROOT)}|${code.lowercase(Locale.ROOT)}"] = era to code
        }
        unique.values.forEach { (era, code) ->
            val old = dao.relicByKey(code, era, "intact")
            dao.putRelic(RelicEntity(code, era, "intact", old?.count ?: 0))
        }
        unique.size
    }

    suspend fun fetchMarketOrders(urlName: String, platform: String = "pc"): Result<List<JSONObject>> = runCatching {
        val orders = WarframeMarketClient(
            client = client,
            persistentCache = RoomMarketResponseCacheStore(dao)
        ).getItemOrders(urlName, platform)
        orders.map { order ->
            JSONObject()
                .put("id", order.orderId)
                .put("itemSlug", order.itemSlug)
                .put("itemName", order.itemName)
                .put("type", order.orderType)
                .put("platinum", order.platinum)
                .put("quantity", order.quantity)
                .put("seller", order.seller)
                .put("status", order.status)
                .put("platform", order.platform)
                .put("syntheticId", order.syntheticId)
        }
    }
}
