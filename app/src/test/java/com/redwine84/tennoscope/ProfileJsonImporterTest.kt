package com.redwine84.tennoscope

import com.redwine84.tennoscope.data.ProfileJsonImporter
import org.junit.Assert.*
import org.junit.Test

class ProfileJsonImporterTest {
    @Test fun parsesDirectProfileAndHashesSource() {
        val json = """{"displayName":"TestTenno","masteryRank":18,"masteryXp":12345,"equipment":[{"uniqueName":"/Lotus/Weapons/Tenno/Rifle/A","displayName":"Braton Prime","type":"Weapon","rank":30},{"uniqueName":"/Lotus/Pets/Cat","name":"Kavat","count":2}]}"""
        val parsed = ProfileJsonImporter().parse(json, 100L)
        assertEquals("TestTenno", parsed.summary.playerName)
        assertEquals(18, parsed.summary.masteryRank)
        assertEquals(12345L, parsed.summary.masteryXp)
        assertEquals(2, parsed.summary.equipmentCount)
        assertEquals(64, parsed.summary.profileHash.length)
        assertEquals("Braton Prime", parsed.equipment.first().displayName)
    }

    @Test fun parsesWrappedPayloadAndIgnoresMalformedEquipmentRows() {
        val json = """{"data":{"profile":{"playerName":"Wrapped","playerLevel":22,"ownedEquipment":[null,{"unique_name":"/Lotus/Weapons/A","name":"Item","quantity":3}]}}}"""
        val parsed = ProfileJsonImporter().parse(json)
        assertEquals("Wrapped", parsed.summary.playerName)
        assertEquals(22, parsed.summary.masteryRank)
        assertEquals(1, parsed.equipment.size)
        assertEquals(3, parsed.equipment.single().count)
    }

    @Test fun nullAndLiteralNullFieldsUseSafeDefaultsAndSkipInvalidRows() {
        val json = """{"displayName":"null","masteryRank":"null","masteryXp":null,"equipment":[null,{"uniqueName":null,"itemPath":"null","name":"null","rank":"null","count":"null"},{"itemPath":"/Lotus/Valid","displayName":"Valid","XPInfo":{"Rank":7}}]}"""
        val parsed = ProfileJsonImporter().parse(json)
        assertEquals("Unknown Tenno", parsed.summary.playerName)
        assertEquals(0, parsed.summary.masteryRank)
        assertEquals(0L, parsed.summary.masteryXp)
        assertEquals(1, parsed.equipment.size)
        assertEquals("Valid", parsed.equipment.single().displayName)
        assertEquals(7, parsed.equipment.single().rank)
    }

    @Test fun mergesDuplicateItemPathsCaseInsensitivelyAndCombinesXpInfo() {
        val json = """{"displayName":"MergeTest","equipment":[{"itemPath":"/Lotus/Weapons/Braton","displayName":"Braton","count":2,"XPInfo":{"Rank":12}},{"ItemPath":"/lotus/weapons/braton","displayName":"Braton Prime","count":3,"XPInfo":{"Rank":30}},{"itemPath":"/LOTUS/WEAPONS/BRATON","count":1,"XPInfo":[{"Rank":35}]}]}"""
        val parsed = ProfileJsonImporter().parse(json)
        assertEquals(1, parsed.summary.equipmentCount)
        val braton = parsed.equipment.single { it.uniqueName.equals("/Lotus/Weapons/Braton", true) }
        assertEquals(6, braton.count)
        assertEquals(35, braton.rank)
        assertEquals("Braton Prime", braton.displayName)
    }


    @Test fun parsesAndMergesLoadOutInventoryWithXpInfo() {
        val json = """{"data":{"profile":{"playerName":"LoadoutTenno","LoadOutInventory":[{"ItemType":"/Lotus/Weapons/Tenno/Rifle/Braton","Name":"Braton","XPInfo":{"Rank":12},"Count":2},{"ItemType":"/lotus/weapons/tenno/rifle/braton","Name":"Braton Prime","XPInfo":{"Rank":30},"Count":1},{"ItemType":"/Lotus/Powersuits/Ninja/AshPrime","Name":"Ash Prime","XPInfo":[{"Rank":20},{"Rank":30}] }]}}}"""
        val parsed = ProfileJsonImporter().parse(json)
        assertEquals("LoadoutTenno", parsed.summary.playerName)
        assertEquals(2, parsed.summary.equipmentCount)
        val braton = parsed.equipment.single { it.uniqueName.endsWith("/Braton", true) }
        assertEquals(3, braton.count)
        assertEquals(30, braton.rank)
        assertEquals("Braton Prime", braton.displayName)
        val ash = parsed.equipment.single { it.displayName == "Ash Prime" }
        assertEquals(30, ash.rank)
    }

    @Test fun rejectsJsonWithoutEquipment() {
        try {
            ProfileJsonImporter().parse("""{"displayName":"No inventory"}""")
            fail("Expected a missing equipment error")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("equipment"))
        }
    }
}
