package com.risktracker.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Exchange-first execution history. Performance reporting lives on its own
 * Trading Analytics destination so fills and aggregate metrics are distinct workflows.
 */
@Composable
fun TradeJournalScreen(exchangeFills: List<BinanceJournalFill>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { BinancePositionJournalSection(exchangeFills) }
    }
}
