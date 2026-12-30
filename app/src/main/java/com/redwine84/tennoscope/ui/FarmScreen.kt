package com.redwine84.tennoscope.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.redwine84.tennoscope.data.OwnedEquipmentEntity
import com.redwine84.tennoscope.data.MissingPrimePartRow
import com.redwine84.tennoscope.data.OwnedRelicFarmMatch
import com.redwine84.tennoscope.data.OwnedPartEntity
import com.redwine84.tennoscope.data.RelicEntity
import com.redwine84.tennoscope.data.MarketPriceEntity
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import com.redwine84.tennoscope.domain.FarmPlanner
import com.redwine84.tennoscope.domain.OwnedRelicStack
import com.redwine84.tennoscope.domain.ValueEngine

@Composable
fun FarmScreen(
    catalog: WarframePrimeCatalog?,
    equipment: List<OwnedEquipmentEntity>,
    ownedParts: List<OwnedPartEntity>,
    ownedRelics: List<RelicEntity>,
    marketPrices: List<MarketPriceEntity>,
    roomMissingParts: List<MissingPrimePartRow>,
    roomFarmMatches: List<OwnedRelicFarmMatch>,
    syncing: Boolean,
    syncMessage: String?,
    onSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val counts = buildMap<String, Int> {
        equipment.forEach { item ->
            put(item.uniqueName, (get(item.uniqueName) ?: 0) + item.count)
            put(item.displayName, (get(item.displayName) ?: 0) + item.count)
        }
        ownedParts.forEach { item ->
            put(item.itemId, (get(item.itemId) ?: 0) + item.ownedCount)
            put(item.name, (get(item.name) ?: 0) + item.ownedCount)
        }
    }
    val relicStacks = ownedRelics.map { OwnedRelicStack("${it.era} ${it.code}", it.count, it.refinement) }
    val marketPlatinum = marketPrices.flatMap { listOf(normalize(it.itemName) to it.platinum, normalize(it.itemId) to it.platinum) }.toMap()
    val priorities = catalog?.let { FarmPlanner.rank(it.sets, counts, relicStacks, it.relics) }.orEmpty()
    Column(modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text("PRIME FARM PLANNER", style = MaterialTheme.typography.titleLarge)
                Text(catalog?.let { "WFCD catalogue • ${it.sets.size} sets • ${it.relics.size} relics" } ?: "Loading offline catalogue…", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onSync, enabled = !syncing && catalog != null) { Text(if (syncing) "Syncing…" else "Sync WFCD") }
        }
        syncMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (it.contains("failed", true)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        Text("Room inventory query: ${roomMissingParts.size} missing parts • ${roomFarmMatches.size} owned-relic reward matches", style = MaterialTheme.typography.labelSmall)
        if (catalog == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("The bundled Prime catalogue is being loaded.")
        } else {
            Text("Farm priority ranks missing Prime parts that can be opened from relics you already own. No relics are consumed or modified.", style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(priorities, key = { it.setName }) { priority ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(priority.setName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(when (priority.vaulted) { true -> "VAULTED"; false -> "AVAILABLE"; null -> "MIXED / UNKNOWN" },
                                    color = if (priority.vaulted == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            Text("${priority.missingParts.size} missing • ${priority.obtainableMissingCount} targetable from owned relics • ${priority.ownedRelicCount} relics", style = MaterialTheme.typography.labelMedium)
                            val set = catalog?.sets?.firstOrNull { it.name == priority.setName }
                            val setPrice = marketPlatinum[normalize(priority.setName)]
                                ?: marketPlatinum[normalize("${priority.setName} Set")] ?: 0.0
                            val valuationPrices = marketPlatinum + (normalize(priority.setName) to setPrice)
                            val setValue = set?.let { ValueEngine.missingPrimeSet(it, counts, valuationPrices) }
                            if (setPrice > 0.0 && setValue != null) {
                                Text("Market set ${"%.1f".format(setPrice)}p • owned parts ${"%.1f".format(setValue.ownedPartValue)}p • estimated margin ${"%.1f".format(setValue.setBonusProfit)}p", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text("Set Market price not cached yet. Refresh this Prime set on the Market tab to calculate margin.", style = MaterialTheme.typography.bodySmall)
                            }
                            priority.missingParts.forEach { part ->
                                HorizontalDivider()
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(part.partName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        Text(if (part.vaulted == true) "Vaulted" else "${part.ducats} Ducats", style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (part.ownedRelicNames.isNotEmpty()) {
                                        Text("Owned relics: ${part.ownedRelicNames.joinToString()} • expected hits ${"%.2f".format(part.expectedChance)}", style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        Text(if (part.vaulted == true) "No matching owned relic; currently vaulted." else "No matching owned relic in inventory.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (priorities.isEmpty()) item {
                    Card(Modifier.fillMaxWidth()) {
                        Text("No incomplete Prime sets found. Import a profile or add owned parts to Inventory to calculate missing components.", Modifier.padding(16.dp))
                    }
                }
            }
            Text("Catalog snapshot: ${catalog.sourceDate}. Sync refreshes Prime part names, Ducats, vault availability and relic drop chances.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun normalize(value: String): String =
    value.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
