package com.redwine84.tennoscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.redwine84.tennoscope.data.AutoScanEntity
import com.redwine84.tennoscope.data.OwnedPartEntity
import com.redwine84.tennoscope.data.OwnedEquipmentEntity
import com.redwine84.tennoscope.data.RelicEntity
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import com.redwine84.tennoscope.data.TennoDatabase
import com.redwine84.tennoscope.scan.CameraScannerScreen
import com.redwine84.tennoscope.scan.RelicOverlayController
import com.redwine84.tennoscope.scan.RelicRewardPublisher
import com.redwine84.tennoscope.scan.RewardScanDictionary
import com.redwine84.tennoscope.scan.ScanBatch
import com.redwine84.tennoscope.scan.ScanBatchEventBus
import com.redwine84.tennoscope.scan.ScanBatchReviewSheet
import com.redwine84.tennoscope.scan.ScreenCaptureService
import com.redwine84.tennoscope.ui.ProfileImportScreen
import com.redwine84.tennoscope.ui.WarframeMarketLinkScreen
import com.redwine84.tennoscope.ui.FarmScreen
import com.redwine84.tennoscope.domain.ValueEngine
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val service = Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", result.resultCode).putExtra("data", result.data)
                ContextCompat.startForegroundService(this, service)
            }
        }
        val overlayPermissionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (RelicOverlayController.hasPermission(this)) RelicOverlayController.start(this)
        }
        val database = TennoDatabase.get(this)
        val dao = database.dao()
        val profileDao = database.profileImportDao()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var tab by rememberSaveable { mutableStateOf("Inventory") }
                var name by rememberSaveable { mutableStateOf("") }
                var count by rememberSaveable { mutableStateOf("1") }
                var pendingReview by remember { mutableStateOf<List<AutoScanEntity>>(emptyList()) }
                var pendingBatch by remember { mutableStateOf<String?>(null) }
                var overlayLocked by rememberSaveable { mutableStateOf(true) }
                var relicCode by rememberSaveable { mutableStateOf("") }
                var relicEra by rememberSaveable { mutableStateOf("Axi") }
                var relicRefinement by rememberSaveable { mutableStateOf("intact") }
                var relicCount by rememberSaveable { mutableStateOf("1") }
                var catalog by remember { mutableStateOf<WarframePrimeCatalog?>(null) }
                var catalogSyncing by remember { mutableStateOf(false) }
                var catalogMessage by remember { mutableStateOf<String?>(null) }
                var profileEquipment by remember { mutableStateOf<List<OwnedEquipmentEntity>>(emptyList()) }
                val scope = rememberCoroutineScope()
                val scanDictionary = remember(catalog, owned) {
                    (catalog?.scanNames.orEmpty() + owned.map { it.name } + RewardScanDictionary.items).distinct()
                }
                val scanBatch = remember { ScanBatch(dao) }
                val owned by dao.ownedParts().collectAsState(initial = emptyList())
                val relics by dao.relics().collectAsState(initial = emptyList())
                val marketPrices by dao.pricesFlow().collectAsState(initial = emptyList())
                val summaries by profileDao.summaries().collectAsState(initial = emptyList())
                val latestProfileHash = summaries.firstOrNull()?.profileHash
                val roomMissingParts by remember(latestProfileHash) {
                    dao.missingPrimeParts(latestProfileHash.orEmpty())
                }.collectAsState(initial = emptyList())
                val roomFarmMatches by remember(latestProfileHash) {
                    dao.ownedRelicFarmMatches(latestProfileHash.orEmpty())
                }.collectAsState(initial = emptyList())
                LaunchedEffect(Unit) {
                    catalog = runCatching { WarframePrimeCatalog.load(this@MainActivity) }.getOrNull()
                }
                LaunchedEffect(catalog) {
                    catalog?.let { loaded ->
                        val prefs = getSharedPreferences("tenno_catalog", MODE_PRIVATE)
                        if (prefs.getString("source", null) != loaded.sourceDate || dao.catalogPartCount() == 0) {
                            runCatching {
                                val rows = withContext(Dispatchers.Default) {
                                    Triple(loaded.roomSets(), loaded.roomParts(), loaded.roomRewards())
                                }
                                dao.replacePrimeCatalog(rows.first, rows.second, rows.third)
                                prefs.edit().putString("source", loaded.sourceDate).apply()
                            }.onFailure { catalogMessage = "Local catalog database update failed: ${it.message}" }
                        }
                    }
                }
                LaunchedEffect(latestProfileHash) {
                    if (latestProfileHash == null) profileEquipment = emptyList()
                    else profileDao.equipment(latestProfileHash).collect { profileEquipment = it }
                }
                LaunchedEffect(Unit) {
                    launch {
                        dao.history().collect { history ->
                            val batch = history.firstOrNull { it.status == "PENDING" }?.batchId
                            if (batch != null && pendingBatch == null) {
                                val rows = dao.pending(batch)
                                if (rows.isNotEmpty()) { pendingBatch = batch; pendingReview = rows }
                            }
                        }
                    }
                    launch {
                        ScanBatchEventBus.batchIds.collect { batch ->
                            val rows = dao.pending(batch)
                            if (rows.isNotEmpty()) { pendingBatch = batch; pendingReview = rows }
                        }
                    }
                }
                Scaffold(topBar = { TopAppBar(title = { Text("TENNO SCOPE") }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text("Prime inventory • relic intelligence", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Inventory", "Relics", "Screen", "Camera", "Farm", "Profile", "Market").forEach { label ->
                                FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) })
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        when (tab) {
                            "Inventory" -> {
                                OutlinedTextField(name, { name = it }, label = { Text("Prime part or set name") }, modifier = Modifier.fillMaxWidth())
                                if (name.isNotBlank()) {
                                    catalog?.scanNames?.filter { it.contains(name.trim(), true) }?.take(4)?.forEach { suggestion ->
                                        TextButton(onClick = { name = suggestion }) { Text(suggestion) }
                                    }
                                    catalog?.sets?.filter { it.name.contains(name.trim(), true) }?.take(2)?.forEach { suggestion ->
                                        TextButton(onClick = { name = suggestion.name }) { Text("${suggestion.name} (complete build)") }
                                    }
                                }
                                OutlinedTextField(count, { count = it.filter(Char::isDigit) }, label = { Text("Owned count") })
                                Button(onClick = {
                                    if (name.isNotBlank()) scope.launch {
                                        val part = catalog?.findPart(name.trim())
                                        val set = catalog?.sets?.firstOrNull { it.name.equals(name.trim(), true) }
                                        val itemId = part?.id ?: set?.id ?: name.trim().lowercase().replace(" ", "_")
                                        val displayName = part?.name ?: set?.name ?: name.trim()
                                        val old = dao.ownedById(itemId)
                                        val amount = count.toIntOrNull()?.coerceAtLeast(1) ?: 1
                                        dao.putOwned(OwnedPartEntity(itemId, displayName, part?.ducats ?: old?.ducats ?: 0, (old?.ownedCount ?: 0) + amount))
                                        name = ""
                                    }
                                }) { Text("Add owned item") }
                                LazyColumn(Modifier.weight(1f)) {
                                    items(owned) { part ->
                                        ListItem(
                                            headlineContent = { Text(catalog?.resolve(part.itemId, part.name) ?: part.name) },
                                            supportingContent = { Text("Owned: ${part.ownedCount} • Ducats: ${catalog?.findPart(part.itemId)?.ducats ?: part.ducats}") },
                                            trailingContent = {
                                                Row {
                                                    TextButton(onClick = { scope.launch { dao.putOwned(part.copy(ownedCount = (part.ownedCount - 1).coerceAtLeast(0))) } }) { Text("−") }
                                                    TextButton(onClick = { scope.launch { dao.putOwned(part.copy(ownedCount = part.ownedCount + 1)) } }) { Text("+") }
                                                }
                                            }
                                        )
                                    }
                                    if (profileEquipment.isNotEmpty()) item {
                                        Text("IMPORTED PROFILE EQUIPMENT", style = MaterialTheme.typography.titleSmall)
                                    }
                                    items(profileEquipment.take(50), key = { it.uniqueName }) { item ->
                                        ListItem(
                                            headlineContent = { Text(catalog?.resolve(item.uniqueName, item.displayName) ?: item.displayName) },
                                            supportingContent = { Text("Rank ${item.rank} • Count ${item.count} • ${item.itemType}") }
                                        )
                                    }
                                }
                            }
                            "Relics" -> Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                val marketPlatinum = marketPrices.flatMap { listOf(marketKey(it.itemName) to it.platinum, marketKey(it.itemId) to it.platinum) }.toMap()
                                Text("OWNED RELICS", style = MaterialTheme.typography.titleLarge)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("Lith", "Meso", "Neo", "Axi", "Requiem", "Omnia").forEach { era ->
                                        FilterChip(selected = relicEra == era, onClick = { relicEra = era }, label = { Text(era) })
                                    }
                                }
                                OutlinedTextField(relicCode, { relicCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() } }, label = { Text("Relic code (e.g. A1)") }, singleLine = true)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf("intact", "exceptional", "flawless", "radiant").forEach { refinement ->
                                        FilterChip(selected = relicRefinement == refinement, onClick = { relicRefinement = refinement }, label = { Text(refinement.replaceFirstChar { it.uppercase() }) })
                                    }
                                }
                                OutlinedTextField(relicCount, { relicCount = it.filter(Char::isDigit) }, label = { Text("Quantity") }, singleLine = true)
                                Button(enabled = relicCode.isNotBlank() && (relicCount.toIntOrNull() ?: 0) > 0, onClick = {
                                    scope.launch {
                                        val code = relicCode.trim()
                                        val amount = relicCount.toIntOrNull() ?: 1
                                        val existing = dao.relicByKey(code, relicEra, relicRefinement)
                                        dao.putRelic(RelicEntity(code, relicEra, relicRefinement, (existing?.count ?: 0) + amount))
                                        relicCode = ""
                                    }
                                }) { Text("Add owned relic") }
                                LazyColumn(Modifier.weight(1f)) {
                                    if (relics.none { it.count > 0 }) item { Text("No owned relic stacks yet. Add the relics you have; catalogue rows with zero quantity stay hidden.") }
                                    items(relics.filter { it.count > 0 }, key = { "${it.era}-${it.code}-${it.refinement}" }) { relic ->
                                        ListItem(
                                            headlineContent = { Text("${relic.era} ${relic.code} • ${relic.refinement}") },
                                            supportingContent = {
                                                val catalogRelic = catalog?.relics?.firstOrNull { marketKey(it.name) == marketKey("${relic.era} ${relic.code}") }
                                                val expectedValue = catalogRelic?.let { ValueEngine.expectedCatalogRelicValue(it, relic.refinement, marketPlatinum) } ?: 0.0
                                                Text(if (expectedValue > 0.0) "Owned: ${relic.count} • Expected relic EV: ${"%.2f".format(expectedValue)}p" else "Owned: ${relic.count} • Market prices not cached")
                                            },
                                            trailingContent = {
                                                Row {
                                                    TextButton(onClick = { scope.launch { dao.putRelic(relic.copy(count = (relic.count - 1).coerceAtLeast(0))) } }) { Text("−") }
                                                    TextButton(onClick = { scope.launch { dao.putRelic(relic.copy(count = relic.count + 1)) } }) { Text("+") }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                            "Screen" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("ON-DEVICE SCREEN SCAN", style = MaterialTheme.typography.titleMedium)
                                Text("Android requests explicit screen-capture consent. OCR results feed the reward overlay and ScanBatch review. No game-chat injection.")
                                Button(onClick = {
                                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                                }) { Text("Start screen capture") }
                                OutlinedButton(onClick = { stopService(Intent(this@MainActivity, ScreenCaptureService::class.java)) }) { Text("Stop screen capture") }
                                Divider()
                                Text("Floating reward overlay", style = MaterialTheme.typography.titleMedium)
                                Text("Android opens Special app access for Display over other apps. Enable it only if you want the 4-slot panel above Warframe; when locked, the panel passes touches through.")
                                Button(onClick = {
                                    if (RelicOverlayController.hasPermission(this@MainActivity)) RelicOverlayController.start(this@MainActivity)
                                    else overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                                }) { Text(if (RelicOverlayController.hasPermission(this@MainActivity)) "Start 4-slot overlay" else "Grant overlay permission") }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { overlayLocked = false; RelicOverlayController.lock(this@MainActivity, false) }) { Text("Unlock / move") }
                                    OutlinedButton(onClick = { overlayLocked = true; RelicOverlayController.lock(this@MainActivity, true) }) { Text("Lock / passthrough") }
                                    OutlinedButton(onClick = { RelicOverlayController.stop(this@MainActivity) }) { Text("Stop overlay") }
                                }
                                Text(if (overlayLocked) "Locked: touches pass through the overlay." else "Unlocked: drag to reposition and adjust size.", style = MaterialTheme.typography.bodySmall)
                            }
                            "Camera" -> CameraScannerScreen(
                                dictionary = scanDictionary,
                                onMatches = { matches, frameHash -> scope.launch {
                                    val batch = scanBatch.stage(matches, frameHash = frameHash)
                                    if (batch.isNotBlank()) {
                                        RelicRewardPublisher.publish(this@MainActivity, matches)
                                        ScanBatchEventBus.publish(batch)
                                    }
                                } },
                                modifier = Modifier.weight(1f)
                            )
                            "Profile" -> ProfileImportScreen(profileDao, catalog, Modifier.weight(1f))
                            "Market" -> WarframeMarketLinkScreen(profileDao, modifier = Modifier.weight(1f))
                            "Farm" -> FarmScreen(
                                catalog = catalog,
                                equipment = profileEquipment,
                                ownedParts = owned,
                                ownedRelics = relics,
                                marketPrices = marketPrices,
                                roomMissingParts = roomMissingParts,
                                roomFarmMatches = roomFarmMatches,
                                syncing = catalogSyncing,
                                syncMessage = catalogMessage,
                                onSync = {
                                    scope.launch {
                                        catalogSyncing = true
                                        catalogMessage = "Syncing WFCD relic drop tables…"
                                        val result = WarframePrimeCatalog.syncDropTables(this@MainActivity)
                                        catalog = runCatching { WarframePrimeCatalog.load(this@MainActivity) }.getOrNull()
                                        catalogMessage = result.fold({ "Updated $it relics, Prime part names, Ducats and vault status." }, { it.message ?: "Sync failed; offline catalogue retained." })
                                        catalogSyncing = false
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            else -> Text("Select a section.")
                        }
                        if (tab in setOf("Inventory", "Relics", "Farm")) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { copyTradeMessage("WTS [Prime Part] 10p") }) { Text("Copy trade-chat template") }
                        }
                    }
                }
                if (pendingBatch != null && pendingReview.isNotEmpty()) {
                    ScanBatchReviewSheet(
                        pending = pendingReview,
                        onDiscard = {
                            val batch = pendingBatch
                            if (batch != null) scope.launch { scanBatch.discard(batch) }
                            pendingReview = emptyList(); pendingBatch = null
                        },
                        onConfirm = { selected ->
                            val batch = pendingBatch
                            if (batch != null) scope.launch {
                                scanBatch.confirm(batch, selected)
                                pendingReview = emptyList(); pendingBatch = null
                            }
                        }
                    )
                }
            }
        }
    }

    private fun copyTradeMessage(value: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Warframe trade", value))
    }
}

private fun marketKey(value: String): String =
    value.lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), " ").trim()
