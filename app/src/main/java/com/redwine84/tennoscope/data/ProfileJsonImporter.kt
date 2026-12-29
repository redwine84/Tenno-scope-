package com.redwine84.tennoscope.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

data class ParsedProfile(
    val summary: ImportedProfileSummaryEntity,
    val equipment: List<OwnedEquipmentEntity>
)

class ProfileJsonImporter {
    fun parse(json: String, importedAt: Long = System.currentTimeMillis()): ParsedProfile {
        require(json.isNotBlank()) { "Profile JSON is empty." }
        val root = JSONObject(json)
        val profile = findProfileObject(root)
        val hash = sha256(json.trim())
        val playerName = firstString(profile, "displayName", "playerName", "name", "userName")
            ?: firstString(root, "displayName", "playerName", "name") ?: "Unknown Tenno"
        val masteryRank = firstInt(profile, "masteryRank", "playerLevel", "level", "MasteryRank")
            ?: firstInt(root, "masteryRank", "playerLevel", "level") ?: 0
        val masteryXp = firstLong(profile, "masteryXp", "masteryXP", "xp", "MasteryXp")
            ?: firstLong(root, "masteryXp", "masteryXP", "xp") ?: 0L

        val rows = findEquipmentArray(profile) ?: findEquipmentArray(root)
            ?: throw IllegalArgumentException("No equipment array was found in this profile JSON.")
        val items = linkedMapOf<String, OwnedEquipmentEntity>()
        for (index in 0 until rows.length()) {
            val obj = rows.optJSONObject(index) ?: continue
            val unique = firstString(obj, "uniqueName", "unique_name", "itemType", "ItemType", "type")
                ?: continue
            if (!unique.startsWith("/")) continue
            val name = firstString(obj, "displayName", "name", "itemName", "Name") ?: unique.substringAfterLast('/')
            val itemType = firstString(obj, "type", "itemType", "ItemType", "category") ?: "Unknown"
            val rank = firstInt(obj, "rank", "level", "xpLevel", "modRank") ?: 0
            val count = (firstInt(obj, "count", "quantity", "itemCount") ?: 1).coerceAtLeast(1)
            items[unique] = OwnedEquipmentEntity(hash, unique, name, itemType, rank.coerceAtLeast(0), count)
        }
        val equipment = items.values.toList()
        return ParsedProfile(
            ImportedProfileSummaryEntity(hash, playerName, masteryRank.coerceAtLeast(0), masteryXp.coerceAtLeast(0), equipment.size, importedAt),
            equipment
        )
    }

    private fun findProfileObject(root: JSONObject): JSONObject {
        val keys = listOf("profile", "data", "payload", "result", "ProfileViewingData")
        for (key in keys) {
            val candidate = root.optJSONObject(key) ?: continue
            if (hasProfileFields(candidate)) return candidate
            val nested = findNestedProfile(candidate, 0)
            if (nested != null) return nested
        }
        return root
    }

    private fun findNestedProfile(obj: JSONObject, depth: Int): JSONObject? {
        if (depth > 3) return null
        if (hasProfileFields(obj)) return obj
        val keys = obj.keys()
        while (keys.hasNext()) {
            val child = obj.optJSONObject(keys.next()) ?: continue
            val found = findNestedProfile(child, depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun hasProfileFields(obj: JSONObject): Boolean =
        listOf("equipment", "ownedEquipment", "Equipped", "Inventory", "items", "masteryRank", "playerLevel")
            .any { obj.has(it) }

    private fun findEquipmentArray(obj: JSONObject): JSONArray? {
        val keys = listOf("equipment", "ownedEquipment", "Equipped", "Inventory", "items", "Equipment")
        for (key in keys) {
            obj.optJSONArray(key)?.let { return it }
            val wrapped = obj.optJSONObject(key)
            if (wrapped != null) {
                wrapped.optJSONArray("items")?.let { return it }
                wrapped.optJSONArray("equipment")?.let { return it }
            }
        }
        return null
    }

    private fun firstString(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val value = obj.opt(key)
            if (value is String && value.isNotBlank()) return value
            if (value is JSONObject) {
                val nested = firstString(value, "displayName", "name", "value")
                if (nested != null) return nested
            }
        }
        return null
    }

    private fun firstInt(obj: JSONObject, vararg keys: String): Int? {
        for (key in keys) {
            val value = obj.opt(key)
            val parsed = when (value) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return null
    }

    private fun firstLong(obj: JSONObject, vararg keys: String): Long? {
        for (key in keys) {
            val value = obj.opt(key)
            val parsed = when (value) {
                is Number -> value.toLong()
                is String -> value.toLongOrNull()
                else -> null
            }
            if (parsed != null) return parsed
        }
        return null
    }

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
