package com.redwine84.tennoscope.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class MarketOrder(
    val orderId: String,
    val itemSlug: String,
    val itemName: String,
    val orderType: String,
    val platinum: Double,
    val quantity: Int,
    val seller: String,
    val status: String,
    val platform: String
)

class WarframeMarketClient(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
    private val baseUrl: String = "https://api.warframe.market"
) {
    suspend fun getUserOrders(slug: String, platform: String): List<MarketOrder> =
        getOrders("/v2/orders/user/${encodeSlug(slug)}", platform)

    suspend fun getItemOrders(slug: String, platform: String): List<MarketOrder> =
        getOrders("/v2/orders/item/${encodeSlug(slug)}", platform, slug)

    private suspend fun getOrders(path: String, platform: String, fallbackItem: String = ""): List<MarketOrder> =
        withContext(Dispatchers.IO) {
            require(platform in setOf("pc", "ps4", "xbox", "switch")) { "Unsupported platform." }
            val request = Request.Builder().url(baseUrl.trimEnd('/') + path)
                .header("Platform", platform).header("Language", "en").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Warframe Market HTTP ${response.code}")
                val raw = response.body?.string() ?: throw IOException("Warframe Market returned an empty response.")
                parseOrders(raw, fallbackItem, platform)
            }
        }

    fun parseOrders(json: String, fallbackItem: String = "", fallbackPlatform: String = "pc"): List<MarketOrder> {
        val root = JSONObject(json)
        val data = when (val value = root.opt("data")) {
            is JSONArray -> value
            is JSONObject -> value.optJSONArray("orders") ?: value.optJSONArray("items") ?: JSONArray()
            else -> root.optJSONArray("orders") ?: JSONArray()
        }
        val result = linkedMapOf<String, MarketOrder>()
        for (i in 0 until data.length()) {
            val order = data.optJSONObject(i) ?: continue
            val user = order.optJSONObject("user") ?: order.optJSONObject("owner") ?: JSONObject()
            val item = order.optJSONObject("item") ?: JSONObject()
            val priceObj = order.optJSONObject("platinum") ?: order.optJSONObject("price") ?: JSONObject()
            val price = number(order.opt("platinum")) ?: number(order.opt("price"))
                ?: number(priceObj.opt("amount")) ?: number(priceObj.opt("value")) ?: continue
            val seller = (string(user, "ingameName", "ingame_name", "name", "slug")
                ?: string(order, "seller", "username", "userName"))?.takeIf(::isUsableText) ?: continue
            val id = (string(order, "id", "orderId", "order_id"))?.takeIf(::isUsableText) ?: continue
            val itemSlug = string(item, "slug", "urlName", "url_name") ?: fallbackItem
            val itemName = string(item, "en", "name", "i18n") ?: itemSlug
            val orderType = string(order, "type", "orderType", "order_type") ?: "sell"
            val quantity = (number(order.opt("quantity")) ?: 1.0).toInt().coerceAtLeast(1)
            val status = string(user, "status") ?: string(order, "status") ?: "unknown"
            val platform = string(order, "platform") ?: fallbackPlatform
            val parsed = MarketOrder(id, itemSlug, itemName, orderType, price, quantity, seller, status, platform)
            result.putIfAbsent(id.lowercase(Locale.ROOT), parsed)
        }
        return result.values.toList()
    }

    private fun string(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            when (val value = obj.opt(key)) {
                is String -> value.trim().takeIf(::isUsableText)?.let { return it }
                is JSONObject -> {
                    val nested = value.optString("en", "").trim()
                    if (isUsableText(nested)) return nested
                }
            }
        }
        return null
    }

    private fun isUsableText(value: String): Boolean =
        value.isNotBlank() && !value.equals("null", ignoreCase = true)

    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble().takeIf { it.isFinite() }
        is String -> value.trim().takeIf { !it.equals("null", true) }?.toDoubleOrNull()?.takeIf { it.isFinite() }
        else -> null
    }

    private fun encodeSlug(slug: String): String {
        val clean = slug.trim()
        require(clean.matches(Regex("[A-Za-z0-9_-]{1,80}"))) { "Enter a valid Warframe Market slug." }
        return clean
    }
}
