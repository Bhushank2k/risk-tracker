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
fun EarlyPumpScannerScreen() {
    val scope= rememberCoroutineScope()
    var result by remember { mutableStateOf<EarlyPumpScanResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var config by remember { mutableStateOf(EarlyPumpConfig()) }
    fun scan() {
        if(loading) return
        loading=true; error=null
        scope.launch {
            runCatching { EarlyPumpScannerDataSource.scan(config) }
                .onSuccess { result=it; selected=it.signals.firstOrNull()?.symbol }
                .onFailure { error=AppErrorMessage.from(it,"Early pump scan failed. Check connection and retry.") }
            loading=false
        }
    }
    LaunchedEffect(config) {
        scan()
        while (true) { delay(300_000L); scan() }
    }
    val rows=result?.signals.orEmpty().filter { it.score >= config.minimumScore }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item {
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text("Binance Early Pump Scanner",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text("USDⓈ-M USDT perpetuals · 15m completed candles · pre-breakout accumulation · public market data only",
                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card {
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("Universe & thresholds",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                    Text("Enumerates all active USDT perpetual contracts. Candle analysis runs for every contract above the liquidity floor; order-book and open-interest enrichment is limited to the top 60 scored candidates to respect Binance request limits.",
                        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Minimum 24h quote volume: ${(config.minimumQuoteVolumeUsd/1_000_000.0).toInt()}M USDT")
                    Slider(value=(config.minimumQuoteVolumeUsd/1_000_000.0).toFloat(),onValueChange={config=config.copy(minimumQuoteVolumeUsd=it.toDouble()*1_000_000.0)},valueRange=2f..20f)
                    Text("Maximum spread: ${config.maximumSpreadBps.toInt()} bps")
                    Slider(value=config.maximumSpreadBps.toFloat(),onValueChange={config=config.copy(maximumSpreadBps=it.toDouble())},valueRange=5f..40f)
                    Text("Minimum opportunity score: ${config.minimumScore}/100")
                    Slider(value=config.minimumScore.toFloat(),onValueChange={config=config.copy(minimumScore=it.toInt())},valueRange=35f..80f,steps=8)
                    Button(onClick={scan()},enabled=!loading,modifier=Modifier.fillMaxWidth()) {
                        Text(if(loading) "Scanning futures universe…" else "Scan all USDT perpetuals")
                    }
                    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall) }
                    result?.let { Text("Updated ${SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(Date(it.updatedAt))} · ${it.universeCount} contracts · ${it.eligibleCount} liquid contracts · ${it.failedCount} data failures",
                        style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        item {
            Card {
                Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    Text("Opportunity score · 0–100",fontWeight=FontWeight.SemiBold)
                    Text("Taker-buy accumulation 20 · relative volume 15 · compression 15 · order-book imbalance 15 · higher lows 10 · RSI momentum 10 · open-interest growth 10 · relative strength vs BTC 5. Missing data receives zero points. Scores rank evidence; they are not pump probabilities.",
                        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if(rows.isEmpty() && result!=null) item { Text("No qualifying pre-breakout accumulation setups found. The scanner intentionally excludes completed breakouts and late momentum chases.") }
        items(rows,key={it.symbol}) { signal ->
            Card(Modifier.fillMaxWidth().clickable { selected=if(selected==signal.symbol) null else signal.symbol }) {
                Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(signal.symbol,fontWeight=FontWeight.Bold)
                            Text(signal.stage.name.replace('_',' '),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.primary)
                        }
                        Text("${signal.score}/100",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    }
                    Text("Price ${"%.8f".format(signal.price)} · Resistance ${"%.8f".format(signal.resistance)} · ${"%.2f".format((signal.resistance-signal.price)/signal.price*100)}% below",
                        style=MaterialTheme.typography.bodySmall)
                    Text("24h volume ${"%.1f".format(signal.quoteVolume24h/1_000_000.0)}M USDT · Spread ${signal.spreadBps?.let { "%.1f bps".format(it) } ?: "unverified"}",
                        style=MaterialTheme.typography.bodySmall)
                    Text("Accumulation ${signal.breakdown.takerAccumulation}/20 · RVOL ${signal.breakdown.relativeVolume}/15 · Compression ${signal.breakdown.compression}/15 · Book ${signal.breakdown.orderBook}/15",
                        style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(selected==signal.symbol) {
                        HorizontalDivider()
                        signal.reasons.forEach { Text("• $it",style=MaterialTheme.typography.bodySmall) }
                        Text("Higher lows ${signal.breakdown.higherLows}/10 · Momentum ${signal.breakdown.momentum}/10 · OI ${signal.breakdown.openInterest}/10 · BTC RS ${signal.breakdown.relativeStrength}/5",
                            style=MaterialTheme.typography.bodySmall)
                        if(signal.riskFlags.isNotEmpty()) Text(signal.riskFlags.joinToString(" · "),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.error)
                        val trigger = signal.resistance * 1.001
                        val stop = signal.invalidation
                        val risk = trigger - stop
                        Text("CONDITIONAL LONG SETUP",fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary)
                        if (trigger.isFinite() && stop.isFinite() && risk > 0.0) {
                            Text("Entry trigger: 15m candle close above ${"%.8f".format(trigger)} (resistance + 0.1%); do not enter before confirmation.")
                            Text("Invalidation / stop reference: ${"%.8f".format(stop)}")
                            Text("Target 1 (1R): ${"%.8f".format(trigger + risk)} · Target 2 (2R): ${"%.8f".format(trigger + 2.0*risk)}")
                        } else {
                            Text("No valid long setup geometry. Wait for a fresh scan; do not use this signal as an entry.")
                        }
                        Text("Setup is conditional, not an order: calculate size from your fixed account-risk limit and include fees/slippage. Invalidation reference: ${"%.8f".format(signal.invalidation)}.",
                            style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Text("Read-only scanner: no API keys, orders or automatic trading. Order-book imbalance is a snapshot and can be spoofed or withdrawn. Futures open interest does not prove directional accumulation. Pre-breakout setups can fail; use independent risk controls.",
                style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
