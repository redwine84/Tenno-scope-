package com.redwine84.tennoscope.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class CatalogPrimePart(
    val id: String,
    val name: String,
    val ducats: Int,
    val setId: String,
    val vaulted: Boolean?,
    val marketSlug: String?
)

data class CatalogPrimeSet(
    val id: String,
    val name: String,
    val category: String,
    val parts: List<CatalogPrimePart>,
    val vaulted: Boolean?
)

data class CatalogReward(
    val itemId: String,
    val itemName: String,
    val chance: Double,
    val rarity: String,
    val marketSlug: String?
)

data class CatalogRelic(
    val id: String,
    val name: String,
    val era: String,
    val vaulted: Boolean,
    val rewards: List<CatalogReward>
)

data class WarframePrimeCatalog(
    val sets: List<CatalogPrimeSet>,
    val relics: List<CatalogRelic>,
    val sourceDate: String
) {
    private val byPath = buildMap {
        sets.forEach { set ->
            put(set.id.lowercase(Locale.ROOT), set.name)
            set.parts.forEach { put(it.id.lowercase(Locale.ROOT), it.name) }
        }
    }
    private val byDisplay = buildMap {
        sets.forEach { set ->
            put(normalize(set.name), set.name)
            set.parts.forEach { put(normalize(it.name), it.name) }
        }
    }

    fun resolve(uniqueName: String, fallback: String = ""): String {
        val path = uniqueName.trim()
        if (path.isNotEmpty()) byPath[path.lowercase(Locale.ROOT)]?.let { return it }
        val cleanFallback = fallback.trim()
        if (cleanFallback.isNotEmpty() && !cleanFallback.startsWith("/Lotus/", true) &&
            !cleanFallback.equals("null", true)) return byDisplay[normalize(cleanFallback)] ?: cleanFallback
        if (path.isNotEmpty()) {
            val leaf = path.substringAfterLast('/').replace(Regex("([a-z])([A-Z])"), "$1 $2")
                .replace(Regex("([A-Z])([A-Z][a-z])"), "$1 $2")
                .replace(Regex("([0-9])([A-Za-z])"), "$1 $2")
                .replace(Regex("([A-Za-z])([0-9])"), "$1 $2")
                .replace(Regex("(?i)prime(?=[A-Z])"), "Prime ")
                .replace('_', ' ').trim()
            if (leaf.isNotBlank()) return leaf
        }
        return cleanFallback.ifBlank { "Unknown item" }
    }

    val scanNames: List<String>
        get() = sets.flatMap { set -> set.parts.flatMap { part ->
            if (part.name.endsWith(" Blueprint", true)) listOf(part.name)
            else listOf(part.name, "${part.name} Blueprint")
        } }.distinct()

    fun roomSets(): List<PrimeSetEntity> = sets.map { set ->
        PrimeSetEntity(set.id, set.name, org.json.JSONArray(set.parts.map { it.id }).toString(), 0.0)
    }

    fun roomParts(): List<PrimeCatalogPartEntity> = sets.flatMap { set ->
        set.parts.map { part ->
            PrimeCatalogPartEntity(set.id, set.name, part.id, part.ducats, part.vaulted, part.marketSlug)
        }
    }

    fun roomRewards(): List<PrimeCatalogRelicRewardEntity> = relics.flatMap { relic ->
        relic.rewards.filter { it.itemId.isNotBlank() }.map { reward ->
            PrimeCatalogRelicRewardEntity(relic.id, relic.name, relic.era, relic.vaulted,
                reward.itemId, reward.itemName, reward.chance, reward.rarity, reward.marketSlug)
        }
    }

    fun findPart(idOrName: String): CatalogPrimePart? {
        val key = normalize(idOrName)
        return sets.asSequence().flatMap { it.parts.asSequence() }
            .firstOrNull {
                it.id.equals(idOrName.trim(), true) ||
                    normalize(it.name) == key ||
                    normalize(it.name + " Blueprint") == key ||
                    normalize(it.name.removeSuffix(" Blueprint")) == key
            }
    }

    companion object {
        private const val CACHE_FILE = "warframe_prime_catalog_cache.json"
        private const val DROP_TABLE_URL = "https://raw.githubusercontent.com/WFCD/warframe-drop-data/main/data/all.json"
        private const val COMPONENTS_URL = "https://raw.githubusercontent.com/WFCD/warframe-items/master/data/json/Components.json"
        private const val RELICS_URL = "https://raw.githubusercontent.com/WFCD/warframe-items/master/data/json/Relics.json"
        @Volatile private var memoryCatalog: WarframePrimeCatalog? = null
        @Volatile private var memoryCatalogModified: Long = Long.MIN_VALUE
        private val client = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()

        suspend fun load(context: Context): WarframePrimeCatalog = withContext(Dispatchers.IO) {
            val cached = File(context.filesDir, CACHE_FILE)
            val modified = if (cached.exists()) cached.lastModified() else -1L
            memoryCatalog?.takeIf { memoryCatalogModified == modified }?.let { return@withContext it }
            val json = if (cached.exists() && cached.length() > 0L) cached.readText()
            else context.assets.open("warframe_prime_catalog.json").bufferedReader().use { it.readText() }
            parse(json).also {
                memoryCatalog = it
                memoryCatalogModified = modified
            }
        }

        suspend fun syncDropTables(context: Context): Result<Int> = withContext(Dispatchers.IO) {
            runCatching {
                val current = load(context)
                val request = Request.Builder().url(DROP_TABLE_URL)
                    .header("User-Agent", "TennoScope-Android/0.1").get().build()
                val raw = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("WFCD drop-table sync failed (HTTP ${response.code}).")
                    response.body?.string()?.takeIf { it.isNotBlank() }
                        ?: throw IOException("WFCD returned an empty drop-table response.")
                }
                val root = JSONObject(raw)
                val componentsRequest = Request.Builder().url(COMPONENTS_URL)
                    .header("User-Agent", "TennoScope-Android/0.1").get().build()
                val componentsRaw = client.newCall(componentsRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("WFCD component sync failed (HTTP ${response.code}).")
                    response.body?.string()?.takeIf { it.isNotBlank() }
                        ?: throw IOException("WFCD returned an empty component catalogue.")
                }
                val componentRows = JSONArray(componentsRaw)
                val componentsById = HashMap<String, JSONObject>()
                for (index in 0 until componentRows.length()) {
                    val component = componentRows.optJSONObject(index) ?: continue
                    val id = component.optString("uniqueName")
                    if (id.isNotBlank()) componentsById[id] = component
                }
                val relicsRequest = Request.Builder().url(RELICS_URL)
                    .header("User-Agent", "TennoScope-Android/0.1").get().build()
                val relicsRaw = client.newCall(relicsRequest).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("WFCD relic catalogue sync failed (HTTP ${response.code}).")
                    response.body?.string()?.takeIf { it.isNotBlank() }
                        ?: throw IOException("WFCD returned an empty relic catalogue.")
                }
                val relicRows = JSONArray(relicsRaw)
                val vaultedByName = HashMap<String, Boolean>()
                for (index in 0 until relicRows.length()) {
                    val relic = relicRows.optJSONObject(index) ?: continue
                    if (!relic.optString("type").equals("Relic", true)) continue
                    val name = relic.optString("name")
                    if (!name.endsWith(" Intact", true)) continue
                    vaultedByName[normalize(name.replace(Regex("(?i)\\s+Intact$"), ""))] = relic.optBoolean("vaulted")
                }
                val dropRelics = root.optJSONArray("relics") ?: throw IOException("WFCD response has no relic table.")
                val chances = HashMap<String, Double>()
                for (i in 0 until dropRelics.length()) {
                    val relic = dropRelics.optJSONObject(i) ?: continue
                    val state = relic.optString("state", "Intact")
                    if (!state.equals("Intact", true)) continue
                    val relicKey = normalize(relic.optString("tier") + " " + relic.optString("relicName"))
                    val rewards = relic.optJSONArray("rewards") ?: continue
                    for (j in 0 until rewards.length()) {
                        val reward = rewards.optJSONObject(j) ?: continue
                        val name = reward.optString("itemName").takeIf { it.isNotBlank() } ?: continue
                        chances["$relicKey|${normalize(name)}"] = reward.optDouble("chance", 0.0)
                    }
                }
                val activeRelicNames = linkedSetOf<String>()
                fun collectActive(value: Any?) {
                    when (value) {
                        is JSONObject -> {
                            val itemName = value.optString("itemName")
                            val relicName = itemName.replace(Regex("(?i)\\s+Relic$"), "").trim()
                            if (Regex("(?i)^(Lith|Meso|Neo|Axi|Requiem|Omnia)\\s+(?:[A-Z]\\d+|[IVX]+)$").matches(relicName)) {
                                activeRelicNames.add(normalize(relicName))
                            }
                            val keys = value.keys()
                            while (keys.hasNext()) collectActive(value.opt(keys.next()))
                        }
                        is JSONArray -> for (index in 0 until value.length()) collectActive(value.opt(index))
                    }
                }
                val rootKeys = root.keys()
                while (rootKeys.hasNext()) {
                    val key = rootKeys.next()
                    if (key != "relics") collectActive(root.opt(key))
                }
                val updatedRelics = current.relics.distinctBy { normalize(it.name) }.map { relic ->
                    val key = normalize(relic.name)
                    val vaulted = if (key in activeRelicNames) false else vaultedByName[key] ?: relic.vaulted
                    relic.copy(vaulted = vaulted, rewards = relic.rewards.map { reward ->
                        reward.copy(chance = chances["$key|${normalize(reward.itemName)}"] ?: reward.chance)
                    })
                }
                val updatedSets = current.sets.map { set ->
                    val updatedParts = set.parts.map { part ->
                        val component = componentsById[part.id]
                        val rawName = component?.optString("name")?.takeIf { it.isNotBlank() && !it.equals("null", true) }
                        val displayName = rawName?.let { if (it.startsWith(set.name, true)) it else "${set.name} $it" } ?: part.name
                        val ducats = if (component?.has("primeSellingPrice") == true) component.optInt("primeSellingPrice") else part.ducats
                        val sourceStates = updatedRelics.filter { relic -> relic.rewards.any { it.itemId.equals(part.id, true) } }.map { it.vaulted }
                        val vaulted = when {
                            sourceStates.any { !it } -> false
                            sourceStates.isNotEmpty() -> true
                            else -> part.vaulted
                        }
                        part.copy(name = displayName, ducats = ducats, vaulted = vaulted)
                    }
                    val setVaulted = when {
                        updatedParts.isNotEmpty() && updatedParts.all { it.vaulted == true } -> true
                        updatedParts.isNotEmpty() && updatedParts.all { it.vaulted == false } -> false
                        else -> null
                    }
                    set.copy(parts = updatedParts, vaulted = setVaulted)
                }
                val updated = current.copy(sets = updatedSets, relics = updatedRelics, sourceDate = "WFCD synced ${System.currentTimeMillis()}")
                val file = File(context.filesDir, CACHE_FILE)
                val temp = File(context.filesDir, "$CACHE_FILE.tmp")
                temp.writeText(toJson(updated))
                if (!temp.renameTo(file)) {
                    file.writeText(temp.readText())
                    temp.delete()
                }
                memoryCatalog = updated
                memoryCatalogModified = file.lastModified()
                updatedRelics.size
            }
        }

        fun parse(json: String): WarframePrimeCatalog {
            val root = JSONObject(json)
            val rootRows = root.optJSONArray("roots") ?: JSONArray()
            val partRows = root.optJSONArray("parts") ?: JSONArray()
            val relicRows = root.optJSONArray("relics") ?: JSONArray()
            data class RootRow(val id: String, val name: String, val category: String, val parts: List<String>)
            data class PartRow(val id: String, val name: String, val ducats: Int, val parents: List<String>)
            data class RewardRow(val id: String, val name: String, val chance: Double, val rarity: String, val slug: String?)
            data class RelicRow(val id: String, val name: String, val vaulted: Boolean, val rewards: List<RewardRow>)
            val roots = (0 until rootRows.length()).mapNotNull { i ->
                val o = rootRows.optJSONObject(i) ?: return@mapNotNull null
                val parts = o.optJSONArray("parts") ?: JSONArray()
                RootRow(o.optString("id"), o.optString("name"), o.optString("category"),
                    (0 until parts.length()).map { parts.optString(it) }.filter { it.isNotBlank() })
            }.filter { it.id.isNotBlank() && it.name.isNotBlank() }
            val parts = (0 until partRows.length()).mapNotNull { i ->
                val o = partRows.optJSONObject(i) ?: return@mapNotNull null
                val parents = o.optJSONArray("parents") ?: JSONArray()
                PartRow(o.optString("id"), o.optString("name"), o.optInt("ducats"),
                    (0 until parents.length()).map { parents.optString(it) })
            }.filter { it.id.isNotBlank() }
            val relicData = (0 until relicRows.length()).mapNotNull { i ->
                val o = relicRows.optJSONObject(i) ?: return@mapNotNull null
                val rewards = o.optJSONArray("rewards") ?: JSONArray()
                RelicRow(o.optString("id"), o.optString("name"), o.optBoolean("vaulted"),
                    (0 until rewards.length()).mapNotNull rewardLoop@ { j ->
                        val r = rewards.optJSONObject(j) ?: return@rewardLoop null
                        val name = r.optString("name")
                        if (name.isBlank()) null else RewardRow(r.optString("id"), name, r.optDouble("chance"),
                            r.optString("rarity"), r.optString("marketSlug").takeIf { it.isNotBlank() && !it.equals("null", true) })
                    })
            }.filter { it.id.isNotBlank() }
                .distinctBy { normalize(it.name.replace(Regex("(?i)\\s+(intact|exceptional|flawless|radiant)$"), "")) }
            val itemSources = HashMap<String, MutableList<Boolean>>()
            val slugs = HashMap<String, String>()
            relicData.forEach { relic -> relic.rewards.forEach { reward ->
                if (reward.id.isNotBlank()) {
                    itemSources.getOrPut(reward.id) { mutableListOf() }.add(relic.vaulted)
                    reward.slug?.let { slugs.putIfAbsent(reward.id, it) }
                }
            } }
            val partById = parts.associateBy { it.id }
            val sets = roots.map { rootRow ->
                val setParts = rootRow.parts.mapNotNull { id ->
                    val raw = partById[id] ?: return@mapNotNull null
                    val display = if (raw.name.startsWith(rootRow.name, true)) raw.name else "${rootRow.name} ${raw.name}".trim()
                    val sourceStates = itemSources[id].orEmpty()
                    val vaulted = when {
                        sourceStates.isEmpty() -> null
                        sourceStates.any { !it } -> false
                        else -> true
                    }
                    CatalogPrimePart(id, display, raw.ducats, rootRow.id, vaulted, slugs[id])
                }.distinctBy { it.id }
                val states = setParts.mapNotNull { it.vaulted }
                val vaulted = when {
                    setParts.isNotEmpty() && setParts.all { it.vaulted == true } -> true
                    setParts.isNotEmpty() && setParts.all { it.vaulted == false } -> false
                    else -> null
                }
                CatalogPrimeSet(rootRow.id, rootRow.name, rootRow.category, setParts, vaulted)
            }.filter { it.parts.isNotEmpty() }
            val relics = relicData.map { row ->
                val name = row.name.replace(Regex("(?i)\\s+(intact|exceptional|flawless|radiant)$"), "")
                val era = name.substringBefore(' ').takeIf { it in setOf("Lith", "Meso", "Neo", "Axi", "Requiem", "Omnia") } ?: "Unknown"
                CatalogRelic(row.id, name, era, row.vaulted,
                    row.rewards.map { CatalogReward(it.id, it.name, it.chance, it.rarity, it.slug) })
            }
            return WarframePrimeCatalog(sets, relics, root.optString("generatedAt", "Bundled WFCD snapshot"))
        }

        private fun toJson(catalog: WarframePrimeCatalog): String {
            val rootRows = JSONArray()
            val partRows = JSONArray()
            val relicRows = JSONArray()
            catalog.sets.forEach { set ->
                val ids = JSONArray()
                set.parts.forEach { part ->
                    ids.put(part.id)
                    val row = JSONObject().put("id", part.id).put("name", part.name.substringAfter(set.name).trim().ifBlank { "Blueprint" })
                        .put("ducats", part.ducats).put("parents", JSONArray().put(set.id))
                    partRows.put(row)
                }
                rootRows.put(JSONObject().put("id", set.id).put("name", set.name).put("category", set.category).put("parts", ids))
            }
            catalog.relics.forEach { relic ->
                val rewards = JSONArray()
                relic.rewards.forEach { reward ->
                    rewards.put(JSONObject().put("id", reward.itemId).put("name", reward.itemName)
                        .put("chance", reward.chance).put("rarity", reward.rarity).put("marketSlug", reward.marketSlug ?: JSONObject.NULL))
                }
                relicRows.put(JSONObject().put("id", relic.id).put("name", relic.name + " Intact")
                    .put("vaulted", relic.vaulted).put("rewards", rewards))
            }
            return JSONObject().put("source", "WFCD/warframe-items + WFCD/warframe-drop-data")
                .put("generatedAt", catalog.sourceDate).put("roots", rootRows).put("parts", partRows)
                .put("relics", relicRows).toString()
        }

        private fun normalize(value: String): String = value.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
