package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.WarframeMarketClient
import com.redwine84.tennoscope.data.MarketResponseCacheStore
import com.redwine84.tennoscope.data.CachedMarketResponse
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class WarframeMarketClientTest {
    @Test fun parsesV2OrdersAndNestedPriceShapes() {
        val json = """{"data":[{"id":"order-1","type":"sell","platinum":12.5,"quantity":2,"item":{"slug":"ash_prime_set","i18n":{"en":"Ash Prime Set"}},"user":{"ingameName":"TennoSeller","status":"ingame"}},{"order_id":"order-2","order_type":"buy","price":{"amount":9},"item":{"urlName":"braton_prime_barrel"},"owner":{"name":"Buyer","status":"online"}}]}"""
        val orders = WarframeMarketClient().parseOrders(json)
        assertEquals(2, orders.size)
        assertEquals("TennoSeller", orders[0].seller)
        assertEquals(12.5, orders[0].platinum, 0.001)
        assertEquals("Ash Prime Set", orders[0].itemName)
        assertEquals("Buyer", orders[1].seller)
        assertEquals(9.0, orders[1].platinum, 0.001)
        assertEquals("buy", orders[1].orderType)
    }

    @Test fun skipsMalformedRowsAndUsesFallbackItemSlug() {
        val orders = WarframeMarketClient().parseOrders("""{"data":[{},{"id":"ok-1","platinum":5,"user":{"ingame_name":"Trader"}}]}""", "forma_blueprint")
        assertEquals(1, orders.size)
        assertEquals("ok-1", orders.single().orderId)
        assertEquals("forma_blueprint", orders.single().itemSlug)
    }

    @Test fun cleansLiteralNullsAndDeduplicatesRealOrderIdsCaseInsensitively() {
        val json = """{"data":[{"id":"null","platinum":5,"user":{"ingameName":"ValidSeller"}},{"id":"order-A","platinum":5,"user":{"ingameName":"null"}},{"id":"order-A","platinum":6,"user":{"ingameName":"FirstSeller"}},{"id":"ORDER-a","platinum":7,"user":{"ingameName":"SecondSeller"}},{"id":"order-B","platinum":8,"user":{"ingameName":"   "}}]}"""
        val orders = WarframeMarketClient().parseOrders(json)
        assertEquals(2, orders.size)
        assertTrue(orders.any { it.syntheticId && it.orderId.startsWith("local-") })
        val real = orders.single { !it.syntheticId }
        assertEquals("order-A", real.orderId)
        assertEquals("FirstSeller", real.seller)
        assertTrue(orders.all { it.orderId.isNotBlank() && !it.orderId.equals("null", true) })
    }

    @Test fun blankMarketOrderIdsGetDistinctLocalFallbackIds() {
        val json = """{"data":[{"id":"","platinum":5,"item":{"slug":"ash_prime_set"},"user":{"ingameName":"SellerA"}},{"id":"   ","platinum":6,"item":{"slug":"ash_prime_set"},"user":{"ingameName":"SellerB"}},{"platinum":7,"item":{"slug":"ash_prime_set"},"user":{"ingameName":"SellerC"}}]}"""
        val orders = WarframeMarketClient().parseOrders(json, fallbackPlatform = "pc")
        assertEquals(3, orders.size)
        assertTrue(orders.all { it.syntheticId })
        assertEquals(3, orders.map { it.orderId }.distinct().size)
    }

    @Test fun normalizesSupportedPlatformSlugs() {
        assertEquals("pc", WarframeMarketClient.normalizePlatform(" Windows "))
        assertEquals("ps4", WarframeMarketClient.normalizePlatform("PlayStation 5"))
        assertEquals("xbox", WarframeMarketClient.normalizePlatform("Xbox Series X"))
        assertEquals("switch", WarframeMarketClient.normalizePlatform("Nintendo Switch"))
        assertEquals("mobile", WarframeMarketClient.normalizePlatform("Android"))
    }



    @Test fun persistentTtlCacheServesFreshResponseWithoutNetwork() = runBlocking {
        val json = """{"data":[{"id":"cached-1","type":"sell","platinum":10,"item":{"slug":"ash_prime_set","i18n":{"en":"Ash Prime Set"}},"user":{"ingameName":"CacheSeller"}}]}"""
        var networkCalls = 0
        val store = object : MarketResponseCacheStore {
            override suspend fun get(key: String) = CachedMarketResponse(json, 100_000L)
            override suspend fun put(key: String, responseJson: String, updatedAt: Long) = Unit
            override suspend fun remove(key: String) = Unit
        }
        val http = OkHttpClient.Builder().addInterceptor { networkCalls++; throw IOException("offline") }.build()
        val client = WarframeMarketClient(client = http, clock = { 100_000L }, persistentCache = store)
        val result = client.getItemOrders("ash_prime_set", "pc")
        assertEquals("cached-1", result.single().orderId)
        assertEquals(0, networkCalls)
    }

    @Test fun stalePersistentCacheIsUsedWhenMarketNetworkFails() = runTest {
        val json = """{"data":[{"id":"cached-stale","type":"sell","platinum":11,"item":{"slug":"ash_prime_set","i18n":{"en":"Ash Prime Set"}},"user":{"ingameName":"StaleSeller"}}]}"""
        val store = object : MarketResponseCacheStore {
            override suspend fun get(key: String) = CachedMarketResponse(json, 1L)
            override suspend fun put(key: String, responseJson: String, updatedAt: Long) = Unit
            override suspend fun remove(key: String) = Unit
        }
        val http = OkHttpClient.Builder().addInterceptor { throw IOException("offline") }.build()
        val client = WarframeMarketClient(client = http, clock = { 100_000L }, persistentCache = store)
        val result = client.getItemOrders("ash_prime_set", "pc")
        assertEquals("cached-stale", result.single().orderId)
    }

    @Test fun whisperDraftRequiresRealOrderAndSanitizesItemText() {
        val order = com.redwine84.tennoscope.data.MarketOrder(
            orderId = "market-order-1", itemSlug = "ash_prime_set", itemName = "Ash Prime Set",
            orderType = "sell", platinum = 12.0, quantity = 1, seller = "Tenno_Seller",
            status = "ingame", platform = "pc"
        )
        assertEquals("/w Tenno_Seller Hi! I want to buy [Ash Prime Set] for 12.0 platinum.",
            com.redwine84.tennoscope.data.buildVerifiedWhisper(order))
        assertNull(com.redwine84.tennoscope.data.buildVerifiedWhisper(order.copy(syntheticId = true)))
        assertNull(com.redwine84.tennoscope.data.buildVerifiedWhisper(order.copy(status = "offline")))
        assertNull(com.redwine84.tennoscope.data.buildVerifiedWhisper(order.copy(seller = "Bad/Name")))
        assertNull(com.redwine84.tennoscope.data.buildVerifiedWhisper(order.copy(platinum = Double.NaN)))
    }

    @Test fun rejectsMalformedNonJsonPayloads() {
        try {
            WarframeMarketClient().parseOrders("<html>rate limited</html>")
            fail("Expected malformed JSON to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("JSON"))
        }
    }
}
