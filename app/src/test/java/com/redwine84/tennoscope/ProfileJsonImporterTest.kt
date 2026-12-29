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

    @Test fun rejectsJsonWithoutEquipment() {
        try {
            ProfileJsonImporter().parse("""{"displayName":"No inventory"}""")
            fail("Expected a missing equipment error")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("equipment"))
        }
    }
}
