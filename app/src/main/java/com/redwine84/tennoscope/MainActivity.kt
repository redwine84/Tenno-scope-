package com.redwine84.tennoscope

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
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

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dao = TennoDatabase.get(this).dao()
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var tab by remember { mutableStateOf("Inventory") }
                var name by remember { mutableStateOf("") }
                var count by remember { mutableStateOf("1") }
                val owned by dao.ownedParts().collectAsState(initial = emptyList())
                Scaffold(topBar = { TopAppBar(title = { Text("TENNO SCOPE") }) }) { padding ->
                    Column(Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
                        Text("Prime inventory • relic intelligence", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Inventory", "Relics", "Farm").forEach { label -> FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) }) }
                        }
                        Spacer(Modifier.height(16.dp))
                        when (tab) {
                            "Inventory" -> {
                                OutlinedTextField(name, { name = it }, label = { Text("Prime part name") }, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(count, { count = it.filter(Char::isDigit) }, label = { Text("Owned count") })
                                Button(onClick = { if (name.isNotBlank()) { kotlinx.coroutines.MainScope().launch { dao.putOwned(OwnedPartEntity(name.lowercase().replace(" ", "_"), name.trim(), 0, count.toIntOrNull() ?: 1)) }; name = "" } }) { Text("Add part") }
                                LazyColumn { items(owned) { part -> ListItem(headlineContent = { Text(part.name) }, supportingContent = { Text("Owned: ${part.ownedCount} • Ducats: ${part.ducats}") }) } }
                            }
                            "Relics" -> Text("Relic catalogue sync and refinement valuation are available through the data layer. Screen scanning requires explicit Android screen-capture consent.")
                            else -> Text("Farm priorities are calculated from missing Prime set components and relic rewards as catalogue data is synced.")
                        }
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
