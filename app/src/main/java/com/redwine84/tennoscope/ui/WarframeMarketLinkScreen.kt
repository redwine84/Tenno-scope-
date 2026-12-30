package com.redwine84.tennoscope.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.redwine84.tennoscope.data.MarketLinkSettingsEntity
import com.redwine84.tennoscope.data.MarketPriceEntity
import com.redwine84.tennoscope.data.TennoDatabase
import com.redwine84.tennoscope.data.MarketOrder
import com.redwine84.tennoscope.data.ProfileImportDao
import com.redwine84.tennoscope.data.WarframeMarketClient
import com.redwine84.tennoscope.data.RoomMarketResponseCacheStore
import com.redwine84.tennoscope.data.buildVerifiedWhisper
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun WarframeMarketLinkScreen(
    dao: ProfileImportDao,
    client: WarframeMarketClient? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val marketClient = remember(context, client) {
        client ?: WarframeMarketClient(persistentCache = RoomMarketResponseCacheStore(TennoDatabase.get(context).dao()))
    }
    val scope = rememberCoroutineScope()
    val stored by dao.marketSettings().collectAsState(initial = null)
    var slug by remember { mutableStateOf("") }
    var platform by remember { mutableStateOf("pc") }
    var initialized by remember { mutableStateOf(false) }
    var orders by remember { mutableStateOf<List<MarketOrder>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var source by remember { mutableStateOf("user") }
    var whisperDraft by remember { mutableStateOf<String?>(null) }

    fun refresh(request: suspend () -> List<MarketOrder>) {
        scope.launch {
            loading = true
            error = null
            runCatching { request() }
                .onSuccess { result ->
                    orders = result
                    if (source == "item" && result.isNotEmpty()) {
                        val sellOrders = result.filter { it.orderType.equals("sell", true) && it.platinum.isFinite() && it.platinum >= 0.0 }
                        if (sellOrders.isNotEmpty()) {
                            val itemId = result.first().itemSlug.ifBlank { slug.trim() }.lowercase(Locale.ROOT)
                            val cacheDao = TennoDatabase.get(context).dao()
                            val oldPrice = cacheDao.prices().firstOrNull { it.itemId.equals(itemId, true) }
                            cacheDao.putPrice(MarketPriceEntity(
                                itemId = itemId,
                                itemName = result.first().itemName.ifBlank { result.first().itemSlug },
                                platinum = sellOrders.map { it.platinum }.average(),
                                ducats = oldPrice?.ducats ?: 0,
                                updatedAt = System.currentTimeMillis()
                            ))
                        }
                    }
                }
                .onFailure { error = it.message ?: "Market request failed." }
            loading = false
        }
    }

    val displayOrders = orders.filter {
        it.orderId.isNotBlank() && !it.orderId.equals("null", true) &&
            it.seller.isNotBlank() && !it.seller.equals("null", true)
    }.distinctBy { it.orderId.trim().lowercase(Locale.ROOT) }

    LaunchedEffect(stored) {
        if (!initialized && stored != null) {
            slug = stored!!.slug
            platform = stored!!.platform
            initialized = true
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("WARFRAME MARKET • READ ONLY", style = MaterialTheme.typography.titleLarge)
        Text("Public v2 endpoints. No OAuth, account credentials, game-chat access, or background refresh.")
        OutlinedTextField(
            value = slug,
            onValueChange = { slug = it; error = null },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Warframe Market user or item slug") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("pc", "ps4", "xbox", "switch", "mobile").forEach { value ->
                FilterChip(selected = platform == value, onClick = { platform = value }, label = { Text(value.uppercase()) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !loading && slug.isNotBlank(), onClick = {
                source = "user"
                refresh { marketClient.getUserOrders(slug, platform) }
            }) { Text("Refresh user orders") }
            OutlinedButton(enabled = !loading && slug.isNotBlank(), onClick = {
                source = "item"
                refresh { marketClient.getItemOrders(slug, platform) }
            }) { Text("Refresh item orders") }
        }
        OutlinedButton(
            onClick = { scope.launch { dao.saveMarketSettings(MarketLinkSettingsEntity(slug = slug.trim(), platform = platform)) } },
            enabled = slug.isNotBlank()
        ) { Text("Save slug & platform") }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("${displayOrders.size} orders • ${source.uppercase()}")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(displayOrders, key = { it.orderId.trim().lowercase(Locale.ROOT) }) { order ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${order.itemName.ifBlank { order.itemSlug }} • ${order.orderType.uppercase()}", style = MaterialTheme.typography.titleSmall)
                        Text("${order.platinum}p • Qty ${order.quantity} • ${order.seller} • ${order.status}")
                        val whisper = buildVerifiedWhisper(order)
                        OutlinedButton(
                            enabled = whisper != null,
                            onClick = { whisper?.let { whisperDraft = it } }
                        ) { Text(if (whisper == null) "Whisper unavailable" else "Copy verified /w") }
                    }
                }
            }
        }
    }
    whisperDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { whisperDraft = null },
            title = { Text("Verify exact whisper") },
            text = { Text(draft) },
            confirmButton = {
                TextButton(onClick = { context.copyText(draft); whisperDraft = null }) { Text("Copy exact text") }
            },
            dismissButton = {
                TextButton(onClick = { whisperDraft = null }) { Text("Cancel") }
            }
        )
    }
}

private fun Context.copyText(value: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .setPrimaryClip(ClipData.newPlainText("Warframe Market whisper", value))
}
