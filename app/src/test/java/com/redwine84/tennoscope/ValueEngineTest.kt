package com.redwine84.tennoscope
import com.redwine84.tennoscope.domain.*
import org.junit.Assert.*
import org.junit.Test
class ValueEngineTest {
 @Test fun radiantExpectedValueUsesRewardWeights() {
  val rewards = listOf(Reward("a",10.0,15),Reward("b",20.0,45),Reward("c",30.0,65),Reward("d",100.0,100))
  assertEquals(19.0, ValueEngine.expectedRelicValue(rewards,"radiant"),0.0001)
 }
 @Test fun missingPartsAndProfitAreCalculated() {
  val parts = listOf(SetPart("a","A",10.0),SetPart("b","B",20.0),SetPart("c","C",30.0))
  val result = ValueEngine.missingSet(parts,mapOf("a" to 1),80.0)
  assertEquals(listOf("b","c"),result.missing.map { it.itemId })
  assertEquals(20.0,result.setBonusProfit,0.0001)
 }
}
