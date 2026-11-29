package com.risktracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Single Trade Ideas workspace. Best Opportunities is a cross-scanner view of the
 * same idea universe, so it lives here instead of a separate Explore destination.
 */
@Composable
internal fun TradeIdeasHubScreen(onOpenSmc: () -> Unit = {}) {
    var selected by remember { mutableStateOf("Ideas") }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selected == "Ideas",
                onClick = { selected = "Ideas" },
                label = { Text("Trade Ideas") }
            )
            FilterChip(
                selected = selected == "Best",
                onClick = { selected = "Best" },
                label = { Text("Cross-Scanner") }
            )
        }
        Text(
            if (selected == "Ideas") "Strategy-generated setups and execution checks"
            else "Trade Ideas cross-checked with Core and Advanced SMC",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 4.dp)
        )
        if (selected == "Ideas") {
            DailyTradeIdeasScreen()
        } else {
            BestOpportunitiesScreen(
                onOpenTradeIdeas = { selected = "Ideas" },
                onOpenSmc = onOpenSmc
            )
        }
    }
}
