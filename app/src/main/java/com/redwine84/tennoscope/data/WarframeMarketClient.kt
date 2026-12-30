package com.redwine84.tennoscope.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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
    val platform: String,
    val syntheticId: Boolean = false
)

data class CachedMarketResponse(val responseJson: String, val updatedAt: Long)

interface MarketResponseCacheStore {
    suspend fun get(key: String): CachedMarketResponse?
    suspend fun put(key: String, responseJson: String, updatedAt: Long)
    suspend fun remove(key: String)
}

class RoomMarketResponseCacheStore(private val dao: TennoDao) : MarketResponseCacheStore {
    override suspend fun get(key: String): CachedMarketResponse? =
        dao.marketCache(key)?.let { CachedMarketResponse(it.responseJson, it.updatedAt) }
    override suspend fun put(key: String, responseJson: String, updatedAt: Long) {
        dao.putMarketCache(MarketResponseCacheEntity(key, responseJson, updatedAt))
        dao.pruneMarketCache(updatedAt - TimeUnit.DAYS.toMillis(7))
    }
    override suspend fun remove(key: String) { dao.deleteMarketCache(key) }
}

fun buildVerifiedWhisper(order: MarketOrder): String? {
    if (order.syntheticId || order.orderId.isBlank() || order.orderId.equals("null", true)) return null
    val seller = order.seller.trim()
    val item = order.itemName.trim().takeIf { it.isNotBlank() && !it.equals("null", true) } ?: return null
    if (!seller.matches(Regex("[\\p{L}\\p{N}_ -]{1,32}"))) return null
    if (!order.status.equals("ingame", true) && !order.status.equals("online", true)) return null
    if (!order.platinum.isFinite() || order.platinum <= 0.0) return null
    if (!order.orderType.equals("sell", true) && !order.orderType.equals("buy", true)) return null
    val safeItem = item.replace(Regex("[\\r\\n\\[\\]]"), " ").replace(Regex("\\s+"), " ").trim()
    if (safeItem.isBlank()) return null
    val verb = if (order.orderType.equals("sell", true)) "buy" else "sell"
    return "/w $seller Hi! I want to $verb [$safeItem] for ${order.platinum} platinum."
}

class WarframeMarketClient(
    private val client: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
    private val baseUrl: String = "https://api.warframe.market",
    private val cacheTtlMs: Long = 30_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val persistentCache: MarketResponseCacheStore? = null
) {
    private data class CacheEntry(val savedAt: Long, val orders: List<MarketOrder>)
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    private val failures = ConcurrentHashMap<String, Int>()

    suspend fun getUserOrders(slug: String, platform: String): List<MarketOrder> =
        getOrders("/v2/orders/user/${encodeSlug(slug)}", platform)

    suspend fun getItemOrders(slug: String, platform: String): List<MarketOrder> =
        getOrders("/v2/orders/item/${encodeSlug(slug)}", platform, slug)

    private suspend fun getOrders(path: String, platform: String, fallbackItem: String = ""): List<MarketOrder> =
        withContext(Dispatchers.IO) {
            val normalizedPlatform = normalizePlatform(platform)
            val key = "$normalizedPlatform|$path"
            val now = clock()
            cache[key]?.takeIf { now - it.savedAt in 0..cacheTtlMs }?.let { return@withContext it.orders }
            val persisted = runCatching { persistentCache?.get(key) }.getOrNull()
            fun cachedOrders(allowStale: Boolean = false): List<MarketOrder>? = persisted?.let {
                val age = now - it.updatedAt
                val maxAge = if (allowStale) 5 * 60_000L else cacheTtlMs
                if (age !in 0..maxAge) null
                else runCatching { parseOrders(it.responseJson, fallbackItem, normalizedPlatform) }.getOrNull()
            }
            if (persisted != null && now - persisted.updatedAt in 0..cacheTtlMs) {
                cachedOrders()?.let { cache[key] = CacheEntry(persisted.updatedAt, it); return@withContext it }
                runCatching { persistentCache?.remove(key) }
            }
            val cooldown = cooldownUntil[key] ?: 0L
            if (now < cooldown) {
                cachedOrders(allowStale = true)?.let { return@withContext it }
                throw IOException("Warframe Market is rate-limiting this request. Retry in ${((cooldown - now + 999) / 1000)} seconds.")
            }
            val request = Request.Builder().url(baseUrl.trimEnd('/') + path)
                .header("Platform", normalizedPlatform).header("Language", "en").get().build()
            val response = try {
                client.newCall(request).execute()
            } catch (error: IOException) {
                cachedOrders(allowStale = true)?.let { return@withContext it }
                throw error
            }
            response.use { response ->
                if (!response.isSuccessful) {
                    if (response.code == 429 || response.code in 500..599) {
                        val attempt = (failures[key] ?: 0) + 1
                        failures[key] = attempt
                        val retryAfter = response.header("Retry-After")?.toLongOrNull()?.times(1000L)
                        val backoff = retryAfter ?: minOf(60_000L, 2_000L * (1L shl (attempt - 1).coerceAtMost(5)))
                        cooldownUntil[key] = clock() + backoff
                        cachedOrders(allowStale = true)?.let { return@withContext it }
                    }
                    throw IOException("Warframe Market HTTP ${response.code}")
                }
                val raw = response.body?.string()?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Warframe Market returned an empty response.")
                val parsed = try {
                    parseOrders(raw, fallbackItem, normalizedPlatform)
                } catch (error: JSONException) {
                    throw IOException("Warframe Market returned invalid JSON.", error)
                } catch (error: IllegalArgumentException) {
                    throw IOException("Warframe Market returned an unexpected response.", error)
                }
                val savedAt = clock()
                cache[key] = CacheEntry(savedAt, parsed)
                runCatching { persistentCache?.put(key, raw, savedAt) }
                failures.remove(key)
                cooldownUntil.remove(key)
                parsed
            }
        }

    fun parseOrders(json: String, fallbackItem: String = "", fallbackPlatform: String = "pc"): List<MarketOrder> {
        val normalizedPlatform = normalizePlatform(fallbackPlatform)
        val root = try { JSONObject(json) } catch (error: JSONException) {
            throw IllegalArgumentException("Invalid Warframe Market JSON.", error)
        }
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
            val itemSlug = string(item, "slug", "urlName", "url_name") ?: fallbackItem
            val itemName = string(item, "en", "name", "i18n") ?: itemSlug
            val orderType = string(order, "type", "orderType", "order_type") ?: "sell"
            val quantity = (number(order.opt("quantity")) ?: 1.0).toInt().coerceAtLeast(1)
            val status = string(user, "status") ?: string(order, "status") ?: "unknown"
            val platform = normalizePlatform(string(order, "platform") ?: normalizedPlatform)
            val rawId = string(order, "id", "_id", "orderId", "order_id")
            val synthetic = rawId == null
            val id = rawId ?: syntheticOrderId(normalizedPlatform, itemSlug, seller, orderType, price, quantity, i)
            val parsed = MarketOrder(id, itemSlug, itemName, orderType, price, quantity, seller, status, platform, synthetic)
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

    private fun syntheticOrderId(platform: String, item: String, seller: String, type: String, price: Double, quantity: Int, index: Int): String {
        val source = "$platform|$item|$seller|$type|$price|$quantity|$index"
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return "local-" + digest.take(10).joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun normalizePlatform(value: String): String {
            val key = value.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "")
            return when (key) {
                "pc", "computer", "windows" -> "pc"
                "ps4", "ps5", "playstation", "playstation4", "playstation5" -> "ps4"
                "xbox", "xboxone", "xboxseries", "xboxseriesx", "xboxseriess" -> "xbox"
                "switch", "nintendoswitch" -> "switch"
                "mobile", "android", "ios", "warframemobile" -> "mobile"
                else -> throw IllegalArgumentException("Unsupported Warframe Market platform: $value")
            }
        }
    }
}
