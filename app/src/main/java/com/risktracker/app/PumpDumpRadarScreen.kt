package com.risktracker.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.*

/** One entry point for the two independent Binance USDT futures risk/opportunity scanners. */
@Composable
fun PumpDumpRadarScreen() {
    var selectedTab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 },
                text = { Text("PUMP · Accumulation") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 },
                text = { Text("DUMP · Distribution") })
        }
        when (selectedTab) {
            0 -> EarlyPumpScannerScreen()
            else -> DumpingScannerScreen()
        }
    }
}
