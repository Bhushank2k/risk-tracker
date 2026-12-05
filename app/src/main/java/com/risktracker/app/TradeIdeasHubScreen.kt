package com.risktracker.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Signals workspace: generated ideas and the unified SMC signal view. */
@Composable
internal fun TradeIdeasHubScreen(onOpenSmc: () -> Unit = {}) {
    var selected by remember { mutableStateOf("Ideas") }
    val tabs = listOf("Ideas", "SMC")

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
            if (selected == "Ideas") "Daily strategy setups and execution checks"
            else "Unified market-structure signals from Core and Advanced SMC",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
        )
        if (selected == "Ideas") {
            DailyTradeIdeasScreen()
        } else {
            UnifiedSMCSignalsScreen(onOpenTradeIdeas = { selected = "Ideas" })
        }
    }
}
