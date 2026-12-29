package com.redwine84.tennoscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.content.Intent
import android.media.projection.MediaProjectionManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.redwine84.tennoscope.scan.ScreenCaptureService
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.redwine84.tennoscope.data.TennoDatabase
import com.redwine84.tennoscope.data.OwnedPartEntity
import com.redwine84.tennoscope.scan.CameraScannerScreen
import com.redwine84.tennoscope.scan.ScanBatch
import com.redwine84.tennoscope.data.AutoScanEntity

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK && result.data != null) {
                val service = Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", result.resultCode)
                    .putExtra("data", result.data)
                ContextCompat.startForegroundService(this, service)
            }
        }
        val dao = TennoDatabase.get(this).dao()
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
                    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
                        Text("Prime inventory • relic intelligence", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Inventory", "Relics", "Screen", "Camera", "Farm").forEach { label -> FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) }) }
                        }
                        Spacer(Modifier.height(16.dp))
                        when (tab) {
                            "Inventory" -> {
                                OutlinedTextField(name, { name = it }, label = { Text("Prime part name") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(count, { count = it.filter(Char::isDigit) }, label = { Text("Owned count") })
                                Button(onClick = { if (name.isNotBlank()) { kotlinx.coroutines.MainScope().launch { dao.putOwned(OwnedPartEntity(name.lowercase().replace(" ", "_"), name.trim(), 0, count.toIntOrNull() ?: 1)) }; name = "" } }) { Text("Add part") }
                                LazyColumn { items(owned) { part -> ListItem(headlineContent = { Text(part.name) }, supportingContent = { Text("Owned: ${part.ownedCount} • Ducats: ${part.ducats}") }) } }
                            }
                            "Relics" -> Text("Relic catalogue sync and refinement valuation are available through the data layer. Use Camera mode for console and PC monitor scans, or MediaProjection for on-device capture.")
                            "Screen" -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("ON-DEVICE SCREEN SCAN", style = MaterialTheme.typography.titleMedium)
                                Text("Android will ask for explicit screen-capture consent. This is the MediaProjection input mode, separate from the rear-camera monitor scanner.")
                                Button(onClick = { val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager; projectionLauncher.launch(manager.createScreenCaptureIntent()) }) { Text("Start screen capture") }
                            }
                            "Camera" -> CameraScannerScreen(
                                dictionary = (owned.map { it.name } + listOf("Ash Prime Neuroptics", "Volt Prime Systems", "Forma Blueprint", "Orokin Cell")).distinct(),
                                onMatches = { matches -> scope.launch {
                                    val batch = scanBatch.stage(matches)
                                    pendingBatch = batch
                                    pendingReview = dao.pending(batch)
                                } },
                                modifier = Modifier.fillMaxSize()
                            )
                            else -> Text("Farm priorities are calculated from missing Prime set components and relic rewards as catalogue data is synced.")
                        }
                        if (pendingReview.isNotEmpty()) AlertDialog(
                            onDismissRequest = { pendingReview = emptyList(); pendingBatch = null },
                            title = { Text("Review & confirm scan") },
                            text = { Column { pendingReview.forEach { Text("${it.itemName} • ${(it.confidence * 100).toInt()}%") } } },
                            confirmButton = { TextButton(onClick = { scope.launch {
                                pendingBatch?.let { batch -> scanBatch.confirm(batch); pendingReview.forEach { row ->
                                    val id = row.itemName.lowercase().replace(" ", "_")
                                    val existing = owned.firstOrNull { it.itemId == id }
                                    dao.putOwned(OwnedPartEntity(id, row.itemName, existing?.ducats ?: 0, (existing?.ownedCount ?: 0) + row.quantity))
                                } }
                                pendingReview = emptyList(); pendingBatch = null
                            } }) { Text("Confirm") } },
                            dismissButton = { TextButton(onClick = { pendingReview = emptyList(); pendingBatch = null }) { Text("Discard") } }
                        )
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { copyTradeMessage("WTS [Prime Part] 10p") }) { Text("Copy trade-chat template") }
                    }
                }
            }
        }
    }
    private fun copyTradeMessage(value: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Warframe trade", value))
    }
}
