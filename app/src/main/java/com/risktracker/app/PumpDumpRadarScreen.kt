package com.risktracker.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** One entry point for the two independent Binance USDT futures scanners. */
@Composable
fun PumpDumpRadarScreen() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences(PumpDumpBackgroundMonitor.PREFS, android.content.Context.MODE_PRIVATE) }
    var notificationsEnabled by remember { mutableStateOf(prefs.getBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, false)) }
    var permissionMissing by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            notificationsEnabled = true
            prefs.edit().putBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, true).apply()
            PumpDumpBackgroundMonitor.schedule(context)
            permissionMissing = false
        } else {
            notificationsEnabled = false
            prefs.edit().putBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, false).apply()
            PumpDumpBackgroundMonitor.cancel(context)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Background Pump & Dump alerts", style = MaterialTheme.typography.titleMedium)
                        Text("Checks both scanners about every 15 minutes, even when this screen is closed. Android may delay checks.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = notificationsEnabled, onCheckedChange = { enabled ->
                        if (!enabled) {
                            notificationsEnabled = false
                            prefs.edit().putBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, false).apply()
                            PumpDumpBackgroundMonitor.cancel(context)
                        } else if (Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                            permissionMissing = true
                            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            notificationsEnabled = true
                            prefs.edit().putBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, true).apply()
                            PumpDumpBackgroundMonitor.schedule(context)
                            permissionMissing = false
                        }
                    })
                }
                if (permissionMissing) Text("Notification permission is required to receive signal alerts.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Text("EARLY WATCH = heads-up only · READY = completed 15m candle confirmation plus setup checks. No orders are placed.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("PUMP · Accumulation") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("DUMP · Distribution") })
        }
        when (selectedTab) {
            0 -> EarlyPumpScannerScreen()
            else -> DumpingScannerScreen()
        }
    }
}
