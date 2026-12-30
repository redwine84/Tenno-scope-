package com.redwine84.tennoscope.scan

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.redwine84.tennoscope.data.AutoScanEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanBatchReviewSheet(
    pending: List<AutoScanEntity>,
    onDiscard: () -> Unit,
    onConfirm: (List<ScanConfirmation>) -> Unit
) {
    val rows = remember(pending) { mutableStateListOf<ScanReviewRow>().apply { addAll(ScanBatchReview.rows(pending)) } }
    var expandedId by remember { mutableStateOf<Long?>(null) }
    ModalBottomSheet(onDismissRequest = onDiscard) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text("Review scan batch", style = MaterialTheme.typography.titleLarge)
            Text("Only checked rows are added to your Prime inventory. OCR history remains separate from profile gear.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(rows, key = { it.source.id }) { row ->
                    val index = rows.indexOfFirst { it.source.id == row.source.id }
                    Card(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Checkbox(checked = row.selected, onCheckedChange = { checked -> rows[index] = row.copy(selected = checked) })
                                Column(Modifier.weight(1f)) {
                                    Text(row.itemName, style = MaterialTheme.typography.titleSmall)
                                    Text("OCR confidence ${(row.source.confidence * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                                }
                                if (row.duplicateFrame) Text("Duplicate frame", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                                if (row.duplicateMatch) Text("Repeated match", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedTextField(value = row.itemName, onValueChange = { rows[index] = row.copy(itemName = it) },
                                label = { Text("Matched item") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = row.quantity.toString(), onValueChange = {
                                    rows[index] = row.copy(quantity = it.toIntOrNull()?.coerceIn(1, 999) ?: 1)
                                }, label = { Text("Quantity") }, modifier = Modifier.weight(1f), singleLine = true)
                                Box(Modifier.weight(1f)) {
                                    OutlinedButton(onClick = { expandedId = if (expandedId == row.source.id) null else row.source.id }) {
                                        Text("Refine: ${row.refinement}")
                                    }
                                    DropdownMenu(expanded = expandedId == row.source.id, onDismissRequest = { expandedId = null }) {
                                        listOf("intact", "exceptional", "flawless", "radiant").forEach { refinement ->
                                            DropdownMenuItem(text = { Text(refinement.replaceFirstChar { it.uppercase() }) }, onClick = {
                                                rows[index] = row.copy(refinement = refinement); expandedId = null
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDiscard) { Text("Discard batch") }
                Button(onClick = { onConfirm(ScanBatchReview.confirmations(rows)) }, enabled = rows.any { it.selected && it.itemName.isNotBlank() && it.quantity > 0 }) {
                    Text("Confirm to Inventory")
                }
            }
        }
    }
}
