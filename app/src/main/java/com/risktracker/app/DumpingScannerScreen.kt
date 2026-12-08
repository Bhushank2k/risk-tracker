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
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DumpingScannerScreen() {
    val scope= rememberCoroutineScope()
    var result by remember { mutableStateOf(PumpDumpScanResultCache.dump) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(PumpDumpScanResultCache.dump?.signals?.firstOrNull()?.symbol) }
    var lastUpdated by remember { mutableStateOf(PumpDumpScanResultCache.dump?.updatedAt) }
    val config = remember { DumpingConfig() }
    fun scan() {
        if(loading) return
        loading=true; error=null
        scope.launch {
            runCatching { DumpingScannerDataSource.scan(config) }
                .onSuccess { PumpDumpScanResultCache.dump=it; result=it; selected=it.signals.firstOrNull()?.symbol; lastUpdated=it.updatedAt }
                .onFailure { error=AppErrorMessage.from(it,"Dumping scan failed. Check connection and retry.") }
            loading=false
        }
    }
    LaunchedEffect(Unit) {
        scan()
        while (true) { delay(300_000L); scan() }
    }
    val rows=result?.signals.orEmpty()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.SpaceBetween, verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Binance Dumping Detection",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold, modifier=Modifier.weight(1f))
                    Button(onClick={ scan() }, enabled=!loading) {
                        if (loading) CircularProgressIndicator(modifier=Modifier.size(16.dp), strokeWidth=2.dp)
                        else Text("Refresh")
                    }
                }
                Text(lastUpdated?.let { "Last updated: "+SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it)) } ?: "Not scanned yet",
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("USDⓈ-M USDT perpetuals · completed 15m candles · distribution and downside-risk monitoring",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if(error!=null) item { Text(error!!, color=MaterialTheme.colorScheme.error, style=MaterialTheme.typography.bodySmall) }
        item { Text("Automatic mode · scans all active USDT perpetuals every 5 minutes while open. Built-in liquidity, spread and scoring rules are applied automatically; no manual thresholds.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            Card { Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("Dump Risk score · 0–100",fontWeight=FontWeight.SemiBold)
                Text("Taker selling 20 · relative volume 15 · price weakness 15 · lower highs 10 · support pressure 10 · OI context 10 · order-book imbalance 10 · BTC weakness 5 · spread/liquidity 5. Missing data earns zero. This ranks observed risk, not probability.",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text("85–100 Extreme · 70–84 High · 55–69 Warning · below 55 hidden",
                    style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
            } }
        }
        if(rows.isEmpty() && result!=null) item { Text("No contracts currently meet the dump-risk threshold.") }
        items(rows,key={it.symbol}) { signal ->
            Card(Modifier.fillMaxWidth().clickable { selected=if(selected==signal.symbol) null else signal.symbol }) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(signal.symbol,fontWeight=FontWeight.Bold)
                            Text(signal.stage.name.replace('_',' '),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
                        }
                        Text("${signal.score}/100",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.error)
                    }
                    Text("Price ${"%.8f".format(signal.price)} · Prior support ${"%.8f".format(signal.support)} · 24h volume ${"%.1f".format(signal.quoteVolume24h/1_000_000)}M USDT",
                        style=MaterialTheme.typography.bodySmall)
                    Text("Sell pressure ${signal.breakdown.takerSelling}/20 · RVOL ${signal.breakdown.relativeVolume}/15 · Weakness ${signal.breakdown.priceWeakness}/15 · Lower highs ${signal.breakdown.lowerHighs}/10",
                        style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(selected==signal.symbol) {
                        HorizontalDivider()
                        signal.reasons.forEach { Text("• $it",style=MaterialTheme.typography.bodySmall) }
                        Text("Support pressure ${signal.breakdown.supportPressure}/10 · OI ${signal.breakdown.openInterest}/10 · Book ${signal.breakdown.orderBook}/10 · BTC ${signal.breakdown.btcContext}/5 · Liquidity ${signal.breakdown.liquidity}/5",
                            style=MaterialTheme.typography.bodySmall)
                        if(signal.riskFlags.isNotEmpty()) Text(signal.riskFlags.joinToString(" · "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
                        val trigger = signal.support * 0.999
                        val stop = signal.invalidation
                        val risk = stop - trigger
                        Text("CONDITIONAL SHORT SETUP",fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.error)
                        if (trigger.isFinite() && stop.isFinite() && risk > 0.0 && trigger > 0.0) {
                            Text("Entry trigger: 15m candle close below ${"%.8f".format(trigger)} (support - 0.1%); do not enter before confirmation.")
                            Text("Invalidation / stop reference: ${"%.8f".format(stop)}")
                            Text("Target 1 (1R): ${"%.8f".format(trigger - risk)} · Target 2 (2R): ${"%.8f".format(trigger - 2.0*risk)}")
                        } else {
                            Text("No valid short setup geometry. Wait for a fresh scan; do not use this signal as an entry.")
                        }
                        Text("Setup is conditional, not an order: squeeze risk is high. Calculate size from your fixed account-risk limit and include fees/slippage. Invalidation reference: ${"%.8f".format(signal.invalidation)}.",
                            style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Text("Read-only public market data. No API keys, orders or automatic trading. Order-book snapshots can be spoofed or withdrawn; OI changes do not establish direction. A high score is not a guaranteed decline. Do not short solely from this scanner.",
            style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
