package com.risktracker.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private object OrderBlockScanCache {
    var latestResult: OrderBlockScanResult? = null
}

@Composable
fun OrderBlockFinderScreen() {
    val scope= rememberCoroutineScope()
    var result by remember { mutableStateOf(OrderBlockScanCache.latestResult) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var side by remember { mutableStateOf("ALL") }
    var expanded by remember { mutableStateOf<String?>(null) }
    fun scan() {
        if (loading) return
        loading=true; error=null
        scope.launch {
            runCatching { OrderBlockDataSource.scan() }
                .onSuccess { result=it; OrderBlockScanCache.latestResult=it }
                .onFailure { error=AppErrorMessage.from(it,"Order-block scan failed. Check connection and retry.") }
            loading=false
        }
    }
    LaunchedEffect(Unit) { scan(); while(true) { delay(300_000L); scan() } }
    val rows=result?.signals.orEmpty().filter { side=="ALL" || it.side.name==side }
    val readyRows=rows.filter { it.status==OrderBlockStatus.READY }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Text("Order Block Finder",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            Text("Binance USDⓈ-M USDT perpetuals · 5m + 15m completed candles · public market data",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Automatically scans liquid contracts every 5 minutes while open. A zone is not an entry signal.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Button(onClick={scan()},enabled=!loading) { Text(if(loading) "Refreshing…" else "Refresh now") }
                Text(result?.let { "Updated ${java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.getDefault()).format(java.util.Date(it.updatedAt))}" } ?: "Not scanned yet",
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("ALL","BULLISH","BEARISH").forEach { choice ->
                    FilterChip(selected=side==choice,onClick={side=choice},label={Text(choice)})
                }
            }
        }
        item { Text("Scanned ${result?.scannedCount ?: 0} liquid contracts · ${result?.signals?.size ?: 0} active zones",
            style=MaterialTheme.typography.labelMedium) }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { msg -> item { Text(msg,color=MaterialTheme.colorScheme.error) } }
        if (!loading && result!=null && readyRows.isEmpty()) item { Text("No READY order-block retest confirmations right now. Fresh and mitigated zones are watch-only; wait for a completed 5m or 15m rejection candle.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
        items(rows,key={"${it.symbol}-${it.side}-${it.timeframe}-${it.candleCloseTime}"}) { block ->
            val key="${block.symbol}-${block.side}-${block.timeframe}-${block.candleCloseTime}"
            Card(Modifier.fillMaxWidth().clickable { expanded=if(expanded==key)null else key }) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(block.symbol,fontWeight=FontWeight.Bold)
                            Text("${block.side.name} · ${block.status.name}",style=MaterialTheme.typography.labelMedium,
                                color=if(block.side==OrderBlockSide.BULLISH) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                        }
                        Text(block.timeframe,fontWeight=FontWeight.SemiBold)
                    }
                    Text("Zone: ${"%.8f".format(block.zoneLow)} – ${"%.8f".format(block.zoneHigh)}",
                        style=MaterialTheme.typography.bodyMedium)
                    Text("Current: ${"%.8f".format(block.currentPrice)} · Displacement: ${"%.2f".format(block.displacementPct)}% · RVOL: ${"%.2f".format(block.relativeVolume)}×",
                        style=MaterialTheme.typography.bodySmall)
                    if (block.status==OrderBlockStatus.READY) {
                        Text("READY · confirmed ${block.timeframe} retest rejection",fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                        Text("Entry reference: ${"%.8f".format(block.entry)} · Stop: ${"%.8f".format(block.stop)}",style=MaterialTheme.typography.bodySmall)
                        Text("Target 1 (1R): ${"%.8f".format(block.target1)} · Target 2 (2R): ${"%.8f".format(block.target2)}",style=MaterialTheme.typography.bodySmall)
                        Text("Check spread, fees and position risk before acting.",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if(expanded==key) {
                        HorizontalDivider()
                        Text("Structure break: ${"%.8f".format(block.structureBreak)}",style=MaterialTheme.typography.bodySmall)
                        Text("Invalidation: ${"%.8f".format(block.invalidation)}",style=MaterialTheme.typography.bodySmall)
                        Text(if(block.status==OrderBlockStatus.READY) "READY is based on the latest completed ${block.timeframe} retest/rejection candle; it can invalidate quickly." else "Watch only: wait for price to revisit the zone and show a confirmed rejection.",
                            style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
