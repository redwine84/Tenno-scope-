package com.redwine84.tennoscope.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Locale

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
            val unique = firstString(obj, "uniqueName", "unique_name", "itemPath", "ItemPath", "itemType", "ItemType", "type")
                ?: firstString(obj.optJSONObject("XPInfo") ?: JSONObject(), "itemPath", "ItemPath", "uniqueName", "ItemType", "itemType")
                ?: continue
            if (!unique.startsWith("/")) continue
            val name = firstString(obj, "displayName", "name", "itemName", "Name") ?: unique.substringAfterLast('/')
            val itemType = firstString(obj, "type", "itemType", "ItemType", "category") ?: "Unknown"
            val xpInfo = obj.optJSONObject("XPInfo") ?: obj.optJSONObject("xpInfo") ?: JSONObject()
            val xpInfoArray = obj.optJSONArray("XPInfo") ?: obj.optJSONArray("xpInfo")
            val arrayRank = xpInfoArray?.let { array ->
                (0 until array.length()).mapNotNull { row -> array.optJSONObject(row)?.let { firstInt(it, "rank", "level", "xpRank", "Rank") } }.maxOrNull()
            }
            val rank = (firstInt(obj, "rank", "level", "xpLevel", "modRank")
                ?: firstInt(xpInfo, "rank", "level", "xpRank", "Rank") ?: arrayRank ?: 0).coerceAtLeast(0)
            val count = (firstInt(obj, "count", "quantity", "itemCount", "Count") ?: 1).coerceAtLeast(1)
            val key = unique.trim().lowercase(Locale.ROOT)
            val incoming = OwnedEquipmentEntity(hash, unique.trim(), name, itemType, rank, count)
            val previous = items[key]
            items[key] = if (previous == null) incoming else previous.copy(
                displayName = if (previous.displayName.isBlank() || previous.displayName == previous.uniqueName.substringAfterLast('/')) name else previous.displayName,
                itemType = if (previous.itemType == "Unknown") itemType else previous.itemType,
                rank = maxOf(previous.rank, rank),
                count = (previous.count.toLong() + count.toLong()).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            )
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
        listOf("equipment", "ownedEquipment", "LoadOutInventory", "loadOutInventory", "Equipped", "Inventory", "items", "masteryRank", "playerLevel")
            .any { obj.has(it) }

    private fun findEquipmentArray(obj: JSONObject): JSONArray? {
        val keys = listOf("equipment", "ownedEquipment", "LoadOutInventory", "loadOutInventory", "Equipped", "Inventory", "items", "Equipment")
        for (key in keys) {
            obj.optJSONArray(key)?.let { return it }
            val wrapped = obj.optJSONObject(key)
            if (wrapped != null) {
                wrapped.optJSONArray("items")?.let { return it }
                wrapped.optJSONArray("equipment")?.let { return it }
                wrapped.optJSONArray("LoadOutInventory")?.let { return it }
                wrapped.optJSONArray("Inventory")?.let { return it }
            }
        }
        return null
    }

    private fun firstString(obj: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            val value = obj.opt(key)
            when (value) {
                is String -> value.trim().takeIf { it.isNotEmpty() && !it.equals("null", true) }
                is JSONObject -> firstString(value, "displayName", "name", "value", "itemPath", "ItemPath")
                else -> null
            }?.let { return it }
        }
        return null
    }

    private fun firstInt(obj: JSONObject, vararg keys: String): Int? {
        for (key in keys) {
            val value = obj.opt(key)
            val parsed = when (value) {
                is Number -> value.toInt()
                is String -> value.trim().takeIf { !it.equals("null", true) }?.toIntOrNull()
                is JSONObject -> firstInt(value, "rank", "level", "xpRank", "Rank", "value")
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
                is String -> value.trim().takeIf { !it.equals("null", true) }?.toLongOrNull()
                is JSONObject -> firstLong(value, "xp", "XP", "value")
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
