package com.redwine84.tennoscope
import com.redwine84.tennoscope.domain.*
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import com.redwine84.tennoscope.data.CatalogRelic
import com.redwine84.tennoscope.data.CatalogReward
import org.junit.Assert.*
import org.junit.Test
class ValueEngineTest {
 @Test fun radiantExpectedValueUsesRewardWeights() {
  val rewards = listOf(Reward("a",10.0,15),Reward("b",20.0,45),Reward("c",30.0,65),Reward("d",100.0,100))
  assertEquals(25.0, ValueEngine.expectedRelicValue(rewards,"radiant"),0.0001)
 }


 @Test fun catalogRelicExpectedValueUsesRefinementAndCachedMarketPrice() {
  val relic = com.redwine84.tennoscope.data.CatalogRelic(
   "r1", "Axi A1", "Axi", false,
   listOf(com.redwine84.tennoscope.data.CatalogReward("part", "Ash Prime Systems", 2.0, "Rare", "ash_prime_systems"))
  )
  assertEquals(10.0, ValueEngine.expectedCatalogRelicValue(relic, "radiant", mapOf("ash prime systems" to 100.0)), 0.001)
 }

 @Test fun catalogResolvesHumanNamesDucatsAndMissingPrimeSetValue() {
  val catalog = WarframePrimeCatalog.parse("""{"roots":[{"id":"root","name":"Ash Prime","category":"Warframes","parts":["part-a","part-b"]}],"parts":[{"id":"part-a","name":"Blueprint","ducats":45,"parents":["root"]},{"id":"part-b","name":"Systems","ducats":15,"parents":["root"]}],"relics":[]}""")
  val reward = ValueEngine.catalogReward("part-b", catalog, mapOf("ash prime systems" to 8.0))!!
  assertEquals("Ash Prime Systems", reward.name)
  assertEquals(15, reward.ducats)
  assertEquals(8.0, reward.platinum, 0.001)
  val set = catalog.sets.single()
  val result = ValueEngine.missingPrimeSet(set, mapOf("part-a" to 1), mapOf("ash prime" to 60.0, "ash prime blueprint" to 10.0, "ash prime systems" to 20.0))
  assertEquals("Ash Prime", result.setName)
  assertEquals(listOf("part-b"), result.missing.map { it.itemId })
  assertEquals(30.0, result.setBonusProfit, 0.001)
 }


 @Test fun catalogRelicValueUsesDropTableChanceAndRefinement() {
  val relic = CatalogRelic("r1", "Axi A1", "Axi", false, listOf(
   CatalogReward("rare", "Rare Part", 2.0, "Rare", "rare_part"),
   CatalogReward("common", "Common Part", 25.33, "Common", "common_part")
  ))
  val value = ValueEngine.expectedCatalogRelicValue(
   relic, "radiant", mapOf("rare_part" to 100.0, "common_part" to 10.0)
  )
  assertEquals(11.667, value, 0.001)
 }

 @Test fun missingPartsAndProfitAreCalculated() {
  val parts = listOf(SetPart("a","A",10.0),SetPart("b","B",20.0),SetPart("c","C",30.0))
  val result = ValueEngine.missingSet(parts,mapOf("a" to 1),80.0)
  assertEquals(listOf("b","c"),result.missing.map { it.itemId })
  assertEquals(20.0,result.setBonusProfit,0.0001)
 }
}
