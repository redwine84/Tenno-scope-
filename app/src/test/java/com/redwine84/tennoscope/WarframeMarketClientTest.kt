package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.WarframeMarketClient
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

    @Test fun rejectsNullIdsAndUsernamesAndDeduplicatesOrderIdsIgnoringCase() {
        val json = """{"data":[{"id":"null","platinum":5,"user":{"ingameName":"ValidSeller"}},{"id":"order-A","platinum":5,"user":{"ingameName":"null"}},{"id":"order-A","platinum":6,"user":{"ingameName":"FirstSeller"}},{"id":"ORDER-a","platinum":7,"user":{"ingameName":"SecondSeller"}},{"id":"order-B","platinum":8,"user":{"ingameName":"   "}}]}"""
        val orders = WarframeMarketClient().parseOrders(json)
        assertEquals(1, orders.size)
        assertEquals("order-A", orders.single().orderId)
        assertEquals("FirstSeller", orders.single().seller)
        assertTrue(orders.all { it.orderId.isNotBlank() && it.seller.isNotBlank() })
    }
}
