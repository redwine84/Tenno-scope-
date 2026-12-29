package com.redwine84.tennoscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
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
import com.redwine84.tennoscope.scan.ScanBatch
import com.redwine84.tennoscope.scan.ScreenCaptureService
import com.redwine84.tennoscope.ui.ProfileImportScreen
import com.redwine84.tennoscope.ui.WarframeMarketLinkScreen
import kotlinx.coroutines.launch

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
                val scope = rememberCoroutineScope()
                val scanBatch = remember { ScanBatch(dao) }
                val owned by dao.ownedParts().collectAsState(initial = emptyList())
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
                            "Relics" -> Text("Relic catalogue and refinement valuation. Use Camera mode for external monitor scanning or Screen for explicit MediaProjection consent.")
                            "Screen" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("ON-DEVICE SCREEN SCAN", style = MaterialTheme.typography.titleMedium)
                                Text("Android requests explicit screen-capture consent. No game-chat injection.")
                                Button(onClick = {
                                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    projectionLauncher.launch(manager.createScreenCaptureIntent())
                                }) { Text("Start screen capture") }
                            }
                            "Camera" -> CameraScannerScreen(
                                dictionary = (owned.map { it.name } + listOf("Ash Prime Neuroptics", "Volt Prime Systems", "Forma Blueprint", "Orokin Cell")).distinct(),
                                onMatches = { matches -> scope.launch {
                                    val batch = scanBatch.stage(matches)
                                    pendingBatch = batch
                                    pendingReview = dao.pending(batch)
                                } },
                                modifier = Modifier.weight(1f)
                            )
                            "Profile" -> ProfileImportScreen(profileDao, Modifier.weight(1f))
                            "Market" -> WarframeMarketLinkScreen(profileDao, modifier = Modifier.weight(1f))
                            else -> Text("Farm priorities are calculated from missing Prime set components and relic rewards as catalogue data is synced.")
                        }
                        if (pendingReview.isNotEmpty()) AlertDialog(
                            onDismissRequest = { pendingReview = emptyList(); pendingBatch = null },
                            title = { Text("Review & confirm scan") },
                            text = { Column { pendingReview.forEach { Text("${it.itemName} • ${(it.confidence * 100).toInt()}%") } } },
                            confirmButton = { TextButton(onClick = { scope.launch {
                                pendingBatch?.let { batch ->
                                    pendingReview.forEach { row ->
                                        val id = row.itemName.lowercase().replace(" ", "_")
                                        val existing = owned.firstOrNull { it.itemId == id }
                                        dao.putOwned(OwnedPartEntity(id, row.itemName, existing?.ducats ?: 0, (existing?.ownedCount ?: 0) + row.quantity))
                                    }
                                    scanBatch.confirm(batch)
                                }
                                pendingReview = emptyList(); pendingBatch = null
                            } }) { Text("Confirm") } },
                            dismissButton = { TextButton(onClick = { pendingReview = emptyList(); pendingBatch = null }) { Text("Discard") } }
                        )
                        if (tab in setOf("Inventory", "Relics", "Farm")) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { copyTradeMessage("WTS [Prime Part] 10p") }) { Text("Copy trade-chat template") }
                        }
                    }
                }
            }
        }
    }

    private fun copyTradeMessage(value: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Warframe trade", value))
    }
}
