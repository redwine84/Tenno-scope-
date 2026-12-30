package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.WarframePrimeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarframePrimeCatalogTest {
    @Test fun resolvesLotusPathsToPrimeSetAndPartNames() {
        val json = """{"generatedAt":"test","roots":[{"id":"/Lotus/Powersuits/Ninja/AshPrime","name":"Ash Prime","category":"Warframes","parts":["/Lotus/Types/Recipes/AshBlueprint","/Lotus/Types/Recipes/AshSystems"]}],"parts":[{"id":"/Lotus/Types/Recipes/AshBlueprint","name":"Blueprint","ducats":45,"parents":["/Lotus/Powersuits/Ninja/AshPrime"]},{"id":"/Lotus/Types/Recipes/AshSystems","name":"Systems","ducats":15,"parents":["/Lotus/Powersuits/Ninja/AshPrime"]}],"relics":[{"id":"r1","name":"Axi A1 Intact","vaulted":true,"rewards":[{"id":"/Lotus/Types/Recipes/AshSystems","name":"Ash Prime Systems","chance":2,"rarity":"Rare","marketSlug":"ash_prime_systems"},{"id":"/Lotus/Types/Recipes/AshBlueprint","name":"Ash Prime Blueprint","chance":2,"rarity":"Rare","marketSlug":"ash_prime_blueprint"}]}]}"""
        val catalog = WarframePrimeCatalog.parse(json)
        assertEquals("Ash Prime", catalog.resolve("/Lotus/Powersuits/Ninja/AshPrime"))
        assertEquals("Ash Prime Blueprint", catalog.resolve("/Lotus/Types/Recipes/AshBlueprint"))
        assertEquals(45, catalog.findPart("/Lotus/Types/Recipes/AshBlueprint")!!.ducats)
        assertEquals(true, catalog.findPart("/Lotus/Types/Recipes/AshSystems")!!.vaulted)
        assertEquals("ash_prime_systems", catalog.findPart("/Lotus/Types/Recipes/AshSystems")!!.marketSlug)
        assertTrue(catalog.sets.single().vaulted == true)
    }

    @Test fun fallbackHumanizesUnknownLotusLeafWithoutReturningRawPath() {
        val catalog = WarframePrimeCatalog.parse("""{"roots":[],"parts":[],"relics":[]}""")
        assertEquals("Braton Prime Receiver", catalog.resolve("/Lotus/Types/Recipes/BratonPrimeReceiver"))
    }
    @Test fun duplicateBaseRelicRowsAreCollapsedBeforeFarmMath() {
        val json = """{"roots":[{"id":"set","name":"Ash Prime","category":"Warframes","parts":["part"]}],"parts":[{"id":"part","name":"Systems","ducats":15,"parents":["set"]}],"relics":[{"id":"duplicate-a","name":"Lith G12","vaulted":true,"rewards":[{"id":"part","name":"Ash Prime Systems","chance":2,"rarity":"Rare"}]},{"id":"duplicate-b","name":"Lith G12","vaulted":true,"rewards":[{"id":"part","name":"Ash Prime Systems","chance":2,"rarity":"Rare"}]}]}"""
        val catalog = WarframePrimeCatalog.parse(json)
        assertEquals(1, catalog.relics.size)
        assertEquals("Lith G12", catalog.relics.single().name)
    }

}
