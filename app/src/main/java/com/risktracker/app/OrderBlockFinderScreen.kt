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

@Composable
fun OrderBlockFinderScreen() {
    val scope= rememberCoroutineScope()
    var result by remember { mutableStateOf<OrderBlockScanResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var side by remember { mutableStateOf("ALL") }
    var expanded by remember { mutableStateOf<String?>(null) }
    fun scan() {
        if (loading) return
        loading=true; error=null
        scope.launch {
            runCatching { OrderBlockDataSource.scan() }
                .onSuccess { result=it }
                .onFailure { error=AppErrorMessage.from(it,"Order-block scan failed. Check connection and retry.") }
            loading=false
        }
    }
    LaunchedEffect(Unit) { scan(); while(true) { delay(300_000L); scan() } }
    val rows=result?.signals.orEmpty().filter { side=="ALL" || it.side.name==side }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Text("Order Block Finder",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            Text("Binance USDⓈ-M USDT perpetuals · 15m completed candles · public market data",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Automatically scans liquid contracts every 5 minutes while open. A zone is not an entry signal.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
        if (!loading && result!=null && rows.isEmpty()) item { Text("No fresh or mitigated order blocks found. This is a valid scan result.") }
        items(rows,key={"${it.symbol}-${it.side}-${it.candleCloseTime}"}) { block ->
            val key="${block.symbol}-${block.side}-${block.candleCloseTime}"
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
                    if(expanded==key) {
                        HorizontalDivider()
                        Text("Structure break: ${"%.8f".format(block.structureBreak)}",style=MaterialTheme.typography.bodySmall)
                        Text("Invalidation: ${"%.8f".format(block.invalidation)}",style=MaterialTheme.typography.bodySmall)
                        Text("Entry idea: wait for price to revisit the zone and show a confirmed rejection. No automatic READY signal is implied.",
                            style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
