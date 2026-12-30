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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.redwine84.tennoscope.data.AutoScanEntity
import com.redwine84.tennoscope.data.OwnedPartEntity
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
import kotlinx.coroutines.launch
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
                var tab by remember { mutableStateOf("Inventory") }
                var name by remember { mutableStateOf("") }
                var count by remember { mutableStateOf("1") }
                var pendingReview by remember { mutableStateOf<List<AutoScanEntity>>(emptyList()) }
                var pendingBatch by remember { mutableStateOf<String?>(null) }
                var overlayLocked by remember { mutableStateOf(true) }
                val scope = rememberCoroutineScope()
                val scanBatch = remember { ScanBatch(dao) }
                val owned by dao.ownedParts().collectAsState(initial = emptyList())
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
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("Inventory", "Relics", "Screen", "Camera", "Farm", "Profile", "Market").forEach { label ->
                                FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) })
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        when (tab) {
                            "Inventory" -> {
                                OutlinedTextField(name, { name = it }, label = { Text("Prime part name") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(count, { count = it.filter(Char::isDigit) }, label = { Text("Owned count") })
                                Button(onClick = {
                                    if (name.isNotBlank()) scope.launch {
                                        dao.putOwned(OwnedPartEntity(name.trim().lowercase().replace(" ", "_"), name.trim(), 0, count.toIntOrNull() ?: 1))
                                        name = ""
                                    }
                                }) { Text("Add part") }
                                LazyColumn(Modifier.weight(1f)) {
                                    items(owned) { part -> ListItem(headlineContent = { Text(part.name) }, supportingContent = { Text("Owned: ${part.ownedCount} • Ducats: ${part.ducats}") }) }
                                }
                            }
                            "Relics" -> Text("Relic catalogue and refinement valuation. Camera and screen scanners feed the same four-slot reward overlay.")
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
                                dictionary = (owned.map { it.name } + RewardScanDictionary.items).distinct(),
                                onMatches = { matches, frameHash -> scope.launch {
                                    RelicRewardPublisher.publish(this@MainActivity, matches)
                                    val batch = scanBatch.stage(matches, frameHash = frameHash)
                                    ScanBatchEventBus.publish(batch)
                                } },
                                modifier = Modifier.weight(1f)
                            )
                            "Profile" -> ProfileImportScreen(profileDao, Modifier.weight(1f))
                            "Market" -> WarframeMarketLinkScreen(profileDao, modifier = Modifier.weight(1f))
                            else -> Text("Farm priorities are calculated from missing Prime set components and relic rewards as catalogue data is synced.")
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
