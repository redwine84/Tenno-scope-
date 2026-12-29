package com.redwine84.tennoscope.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class PublicDataRepository(private val dao: TennoDao, private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()) {
    suspend fun syncRelics(): Result<Int> = runCatching {
        val request = Request.Builder().url("https://raw.githubusercontent.com/WFCD/warframe-drop-data/master/data/relics.json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Drop data HTTP ${response.code}")
            val root = JSONObject(response.body?.string() ?: throw IOException("Empty drop data"))
            val all = mutableListOf<RelicEntity>()
            root.keys().forEach { era ->
                val eraObj = root.optJSONObject(era) ?: return@forEach
                eraObj.keys().forEach { code ->
                    val entry = eraObj.optJSONObject(code) ?: return@forEach
                    all += RelicEntity(code, era, "intact", 0)
                }
            }
            all.forEach { dao.putRelic(it) }
            all.size
        }
    }
    suspend fun fetchMarketOrders(urlName: String): Result<List<JSONObject>> = runCatching {
        val request = Request.Builder().url("https://api.warframe.market/v2/orders/item/${urlName}").header("Platform", "pc").header("Language", "en").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Market HTTP ${response.code}")
            val root = JSONObject(response.body?.string() ?: throw IOException("Empty market response"))
            val data = root.optJSONArray("data") ?: JSONArray()
            (0 until data.length()).map { data.getJSONObject(it) }
        }
    }
}
