package com.redwine84.tennoscope
import com.redwine84.tennoscope.domain.ItemMatcher
import org.junit.Assert.*
import org.junit.Test
class ItemMatcherTest {
 @Test fun exactAndFuzzyMatches() {
  assertEquals("Ash Prime Neuroptics", ItemMatcher.match("Ash Prime Neuroptics", listOf("Ash Prime Neuroptics"))?.first)
  assertNotNull(ItemMatcher.match("Ash Prme Neuroptics", listOf("Ash Prime Neuroptics")))
  assertNull(ItemMatcher.match("unrelated text", listOf("Ash Prime Neuroptics")))
 }
}
