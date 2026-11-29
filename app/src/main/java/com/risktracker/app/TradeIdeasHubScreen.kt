package com.risktracker.app
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
/** Trade Ideas workspace: strategy ideas, cross-scanner and signal-model research. */
@Composable
internal fun TradeIdeasHubScreen(onOpenSmc: () -> Unit = {}) {
 var selected by remember { mutableStateOf("Ideas") }
 Column(Modifier.fillMaxSize()) {
  Row(Modifier.fillMaxWidth().padding(horizontal=12.dp, vertical=8.dp), horizontalArrangement=Arrangement.spacedBy(8.dp)) {
   FilterChip(selected=="Ideas", { selected="Ideas" }, label={Text("Ideas")})
   FilterChip(selected=="Best", { selected="Best" }, label={Text("Cross-Scanner")})
   FilterChip(selected=="Compare", { selected="Compare" }, label={Text("Backtest")})
  }
  Text(when(selected) { "Ideas"->"Strategy-generated setups and execution checks"; "Best"->"Trade Ideas cross-checked with Core and Advanced SMC"; else->"Historical comparison of legacy and strict V2 policies" }, style=MaterialTheme.typography.labelSmall, color=MaterialTheme.colorScheme.onSurfaceVariant, modifier=Modifier.padding(start=16.dp,end=16.dp,bottom=4.dp))
  when(selected) { "Ideas"->DailyTradeIdeasScreen(); "Best"->BestOpportunitiesScreen(onOpenTradeIdeas={selected="Ideas"},onOpenSmc=onOpenSmc); else->SignalPolicyComparisonScreen() }
 }
}