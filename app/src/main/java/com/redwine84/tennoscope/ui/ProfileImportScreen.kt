package com.redwine84.tennoscope.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.redwine84.tennoscope.data.ParsedProfile
import com.redwine84.tennoscope.data.ProfileImportDao
import com.redwine84.tennoscope.data.ProfileJsonImporter
import com.redwine84.tennoscope.data.WarframePrimeCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ProfileImportScreen(dao: ProfileImportDao, catalog: WarframePrimeCatalog? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var json by remember { mutableStateOf("") }
    var parsed by remember { mutableStateOf<ParsedProfile?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    val importer = remember { ProfileJsonImporter() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { context.readText(uri) } }
                .onSuccess { json = it; parsed = null; error = null; saved = false }
                .onFailure { error = it.message ?: "Unable to read selected JSON." }
        }
    }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("PROFILE JSON IMPORT", style = MaterialTheme.typography.titleLarge)
        Text("Import a locally saved getProfileViewingData.php JSON response once. Nothing is polled or sent to the game.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Choose JSON file") }
            OutlinedButton(onClick = { parsed = runCatching { importer.parse(json) }.getOrElse { error = it.message; null }; saved = false; error = error ?: if (parsed == null) "Could not parse profile JSON." else null }) { Text("Preview") }
        }
        OutlinedTextField(json, { json = it; parsed = null; saved = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp), label = { Text("Paste profile JSON") }, minLines = 6)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        parsed?.let { profile ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(profile.summary.playerName, style = MaterialTheme.typography.titleMedium)
                    Text("Mastery Rank: ${profile.summary.masteryRank}")
                    Text("Mastery XP: ${profile.summary.masteryXp}")
                    Text("Equipment records: ${profile.equipment.size}")
                    Text("Resolved Prime equipment preview", style = MaterialTheme.typography.titleSmall)
                    profile.equipment.take(8).forEach { item ->
                        Text(catalog?.resolve(item.uniqueName, item.displayName) ?: item.displayName, style = MaterialTheme.typography.bodySmall)
                    }
                    Text("SHA-256: ${profile.summary.profileHash.take(20)}…", style = MaterialTheme.typography.bodySmall)
                    Button(enabled = !saved, onClick = { scope.launch {
                        val resolvedEquipment = profile.equipment.map { item ->
                            item.copy(displayName = catalog?.resolve(item.uniqueName, item.displayName) ?: item.displayName)
                        }
                        runCatching { dao.commitProfile(profile.summary, resolvedEquipment) }
                            .onSuccess { saved = true; error = null }
                            .onFailure { error = it.message ?: "Room import failed." }
                    } }) { Text(if (saved) "Saved to local profile history" else "Commit to Room") }
                }
            }
        }
    }
}

private fun Context.readText(uri: Uri): String =
    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
        ?: throw IllegalStateException("Could not open selected file.")
