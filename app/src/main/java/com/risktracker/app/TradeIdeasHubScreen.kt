package com.risktracker.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Unified Signals workspace for strategy ideas, cross-scanner checks and SMC research. */
@Composable
internal fun TradeIdeasHubScreen(onOpenSmc: () -> Unit = {}) {
    var selected by remember { mutableStateOf("Ideas") }
    val tabs = listOf("Ideas", "Cross-Scanner", "SMC", "Backtest")

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            tabs.forEach { tab ->
                FilterChip(
                    selected = selected == tab,
                    onClick = { selected = tab },
                    label = { Text(tab) }
                )
            }
        }
        Text(
            when (selected) {
                "Ideas" -> "Daily strategy setups and execution checks"
                "Cross-Scanner" -> "Trade Ideas validated against Core and Advanced SMC"
                "SMC" -> "Unified market-structure signals from Core and Advanced SMC"
                else -> "Compare historical signal policies and outcomes"
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
        )
        when (selected) {
            "Ideas" -> DailyTradeIdeasScreen()
            "Cross-Scanner" -> BestOpportunitiesScreen(
                onOpenTradeIdeas = { selected = "Ideas" },
                onOpenSmc = { selected = "SMC" }
            )
            "SMC" -> UnifiedSMCSignalsScreen(onOpenTradeIdeas = { selected = "Ideas" })
            else -> SignalPolicyComparisonScreen()
        }
    }
}
