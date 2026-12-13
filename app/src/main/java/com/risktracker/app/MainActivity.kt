package com.risktracker.app

import android.content.Intent
import android.os.Bundle
import android.graphics.pdf.PdfDocument
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Monitor
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Calendar
import java.util.Locale

private fun pageIcon(destination: Int): ImageVector = when (destination) {
    0 -> Icons.Filled.Dashboard
    1 -> Icons.Filled.MenuBook
    2 -> Icons.Filled.Calculate
    5 -> Icons.Filled.Info
    6 -> Icons.Filled.Sync
    7 -> Icons.Filled.Settings
    9 -> Icons.Filled.Assignment
    11 -> Icons.Filled.Security
    13 -> Icons.Filled.Science
    14 -> Icons.Filled.History
    16 -> Icons.Filled.ShowChart
    17 -> Icons.Filled.AccountBalanceWallet
    18 -> Icons.Filled.Monitor
    19 -> Icons.Filled.Notifications
    21 -> Icons.Filled.Lightbulb
    23 -> Icons.Filled.Receipt
    25 -> Icons.Filled.ShowChart
    28 -> Icons.Filled.ShowChart
    26 -> Icons.Filled.ShowChart
    27 -> Icons.Filled.Notifications
    30 -> Icons.Filled.ShowChart
    31 -> Icons.Filled.ShowChart
    32 -> Icons.Filled.ShowChart
    33 -> Icons.Filled.ShowChart
    34 -> Icons.Filled.ShowChart
    36 -> Icons.Filled.ShowChart
    37 -> Icons.Filled.Security
    38 -> Icons.Filled.AccountBalanceWallet
    39 -> Icons.Filled.ShowChart
    40 -> Icons.Filled.ShowChart
    44 -> Icons.Filled.TrendingDown
    41 -> Icons.Filled.ShowChart
    42 -> Icons.Filled.Warning
    43 -> Icons.Filled.ShowChart
    else -> Icons.Filled.Apps
}

fun Double.usd(d: Int = 2) = "$" + "%,.${d}f".format(this)
fun Double.pct(d: Int = 2) = "%.${d}f%%".format(this)
fun Double.num(d: Int = 2) = "%,.${d}f".format(this)

/** Theme-aware color for a P&L value; neutral gray when it is zero. */
@Composable
@ReadOnlyComposable
fun pnlColor(v: Double): Color = if (v > 0) profitColor() else if (v < 0) lossColor() else Color.Gray

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(applicationContext)
        inrRate = store.inr
        setContent {
            var themeMode by remember { mutableStateOf(store.themeMode) }
            val dark = when (themeMode) { "Light" -> false; "Dark" -> true; else -> isSystemInDarkTheme() }
            val ctx = LocalContext.current
            val scheme = if (dark) {
                darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    onPrimary = Color(0xFF062033),
                    secondary = Color(0xFF22C58B),
                    onSecondary = Color(0xFF06271A),
                    tertiary = Color(0xFFA78BFA),
                    onTertiary = Color(0xFF21133F),
                    background = Color(0xFF0B1018),
                    surface = Color(0xFF141C27),
                    surfaceVariant = Color(0xFF202B38),
                    outline = Color(0xFF344253),
                    outlineVariant = Color(0xFF293646),
                    primaryContainer = Color(0xFF12364A),
                    onPrimaryContainer = Color(0xFFD8F3FF),
                    secondaryContainer = Color(0xFF123B31),
                    onSecondaryContainer = Color(0xFFD5F8EA),
                    tertiaryContainer = Color(0xFF30234F),
                    onTertiaryContainer = Color(0xFFE9DFFF),
                    error = Color(0xFFF05260),
                    onError = Color.White
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFF087EA4),
                    onPrimary = Color.White,
                    secondary = Color(0xFF16865D),
                    onSecondary = Color.White,
                    tertiary = Color(0xFF7652B5),
                    onTertiary = Color.White,
                    background = Color(0xFFF3F6FA),
                    surface = Color(0xFFFFFFFF),
                    surfaceVariant = Color(0xFFE9EFF5),
                    outline = Color(0xFFD3DDE7),
                    outlineVariant = Color(0xFFDCE4EC),
                    primaryContainer = Color(0xFFD9F1FA),
                    onPrimaryContainer = Color(0xFF07394B),
                    secondaryContainer = Color(0xFFDDF4E8),
                    onSecondaryContainer = Color(0xFF123D2C),
                    tertiaryContainer = Color(0xFFEDE5FA),
                    onTertiaryContainer = Color(0xFF35205D),
                    error = Color(0xFFD94352),
                    onError = Color.White
                )
            }
            MaterialTheme(colorScheme = scheme, shapes = RiskTrackerShapes, typography = RiskTrackerTypography) {
                Surface(Modifier.fillMaxSize()) { App(store, themeMode, onThemeModeChange = { themeMode = it; store.themeMode = it }) }
            }
        }
    }
}

internal fun primaryDestinationForNavItem(index: Int): Int = when (index) {
    0 -> 0  // Market overview
    1 -> 21 // Daily trade ideas
    2 -> 1  // Trade history
    3 -> 29 // Explore
    else -> 0
}

internal fun isPrimaryNavigationDestination(destination: Int): Boolean =
    destination == 0 || destination == 21 || destination == 1

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App(store: Store, themeMode: String, onThemeModeChange: (String) -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var importedPnl by remember { mutableStateOf(BinanceSyncData.load(context)) }
    var entries by remember { mutableStateOf(store.loadEntries()) }
    var input by remember { mutableStateOf(store.loadInput()) }
    var syncedCount by remember { mutableIntStateOf(store.syncedCount) }
    var trades by remember { mutableStateOf(store.loadTrades()) }
    val todayPnlDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    var exchangeFills by remember { mutableStateOf(BinanceAutoJournalStore.load(context)) }
    var exchangeSyncStatus by remember { mutableStateOf(BinanceAutoJournalStore.syncStatus(context)) }
    val appScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        BinanceMarketScanner.initialize(context)
        UnifiedBackgroundScanScheduler.schedule(context)
        if (context.getSharedPreferences(PumpDumpBackgroundMonitor.PREFS, android.content.Context.MODE_PRIVATE)
                .getBoolean(PumpDumpBackgroundMonitor.KEY_ENABLED, false)) {
            PumpDumpBackgroundMonitor.schedule(context)
        }
        AdvancedSMCScanScheduler.cancelLegacyWork(context)
        if (BinanceCredentialStore(context).read() != null) {
            BinanceJournalWorker.schedule(context)
            BinanceDailyWorker.schedule(context)
            runCatching {
                withContext(Dispatchers.IO) { BinanceAutoJournalRunner.sync(context) }
                exchangeFills = BinanceAutoJournalStore.load(context)
                exchangeSyncStatus = BinanceAutoJournalStore.syncStatus(context)
            }
        }
    }
    // Compatibility routes converge on their canonical owner screens.
    // Route 18 was a second entry to Binance Sync; route 34 is Best Opportunities.
    LaunchedEffect(tab) {
        when (tab) {
            18 -> tab = 6
            32, 34, 35, 39 -> tab = 21
        }
    }
    LaunchedEffect(tab) {
        val credentialsAvailable = BinanceCredentialStore(context).read() != null
        if (credentialsAvailable) BinanceDailyWorker.schedule(context)
        if (tab == 0 && credentialsAvailable &&
            System.currentTimeMillis() - BinanceSyncData.lastSync(context) >= 15L * 60L * 1000L) {
            appScope.launch {
                runCatching {
                    withContext(Dispatchers.IO) { BinanceSyncRunner.sync(context) }
                    importedPnl = BinanceSyncData.load(context)
                }
            }
        }
        if ((tab == 1 || tab == 40 || tab == 44) && credentialsAvailable) {
            // A background WorkManager run may have updated disk while this Activity was alive.
            // Reload persisted fills on entering History or Analytics, even when a new API request is throttled.
            exchangeFills = BinanceAutoJournalStore.load(context)
            exchangeSyncStatus = BinanceAutoJournalStore.syncStatus(context)
            val lastAttempt = exchangeSyncStatus.lastAttempt
            if (shouldSyncOnOpen(lastAttempt, System.currentTimeMillis())) {
                appScope.launch {
                    runCatching { withContext(Dispatchers.IO) { BinanceAutoJournalRunner.sync(context) } }
                    exchangeFills = BinanceAutoJournalStore.load(context)
                    exchangeSyncStatus = BinanceAutoJournalStore.syncStatus(context)
                }
            }
        }
    }
    val titles = listOf("Market", "Signals", "History", "Explore")
    val icons = listOf(Icons.Filled.Dashboard, Icons.Filled.Lightbulb, Icons.Filled.History, Icons.Filled.Apps)
    // Keep the bottom bar focused on the remaining core destinations; specialist tools live in Explore.
    // Destination indices map to the existing screen router below.
    // Secondary destinations stay available, but are grouped by the task they support.
    // Keep route IDs unchanged: these values are consumed by the screen router below.
    val menuGroups = exploreMenuGroups()

    val activeNavIndex = when (tab) { 0 -> 0; 21 -> 1; 1 -> 2; 29 -> 3; else -> -1 }
    Scaffold(
        topBar = {
            val pageTitle = when (tab) {
                0 -> "Market Overview"
                1 -> "Trade History"
                2 -> "Position Calculator"
                5 -> "About"
                6 -> "Binance Sync"
                7 -> "Settings"
                9 -> "Tax Report"
                16 -> "Live Trades"
                17 -> "Account Activity"
                18 -> "Binance Sync"
                21 -> "Signals"
                23 -> "P&L Calendar"
                29 -> "Explore"
                33 -> "Unified SMC Signals"
                36 -> "Forecasts & Market Regime"
                37 -> "Daily Target & Risk"
                38 -> "India Business Tax Center"
                40 -> "Trading Analytics"
                44 -> "Post-Loss Analyzer"
                41 -> "Pump & Dump Radar"
                42 -> "Pump & Dump Radar"
                43 -> "Order Block Finder"
                else -> "Explore"
            }

            val barShape = RoundedCornerShape(18.dp)
            val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val glassBorder = androidx.compose.foundation.BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDarkSurface) 0.18f else 0.16f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDarkSurface) 0.38f else 0.62f)
                    )
                )
            )
            Box(
                Modifier.fillMaxWidth()
                    .statusBarsPadding()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = barShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                    border = glassBorder,
                    tonalElevation = 0.dp,
                    shadowElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val pageIconAccent = if (isDarkSurface) {
                            Color(0xFF78CDEB)
                        } else {
                            Color(0xFF087EA4)
                        }
                        val timeAccent = if (isDarkSurface) {
                            Color(0xFF65CFF0)
                        } else {
                            Color(0xFF087EA4)
                        }
                        val dateAccent = if (isDarkSurface) {
                            Color(0xFFEBC477)
                        } else {
                            Color(0xFF946200)
                        }
                        var currentHeaderTime by remember { mutableStateOf(Date()) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                currentHeaderTime = Date()
                                delay(60_000)
                            }
                        }
                        val indiaTimeZone = remember {
                            java.util.TimeZone.getTimeZone("Asia/Kolkata")
                        }
                        val headerTime = remember(currentHeaderTime) {
                            SimpleDateFormat("HH:mm", Locale.ENGLISH).apply {
                                timeZone = indiaTimeZone
                            }.format(currentHeaderTime)
                        }
                        val headerDate = remember(currentHeaderTime) {
                            SimpleDateFormat("EEE, dd MMM", Locale.ENGLISH).apply {
                                timeZone = indiaTimeZone
                            }.format(currentHeaderTime)
                        }
                        Icon(
                            imageVector = pageIcon(tab),
                            contentDescription = pageTitle,
                            tint = pageIconAccent,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = pageTitle,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(0.dp)
                        ) {
                            Text(
                                text = headerTime,
                                style = MaterialTheme.typography.titleSmall,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = timeAccent,
                                maxLines = 1
                            )
                            Text(
                                text = headerDate,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = dateAccent,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            Box(
                Modifier.fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                val navShape = RoundedCornerShape(26.dp)
                NavigationBar(
                    modifier = Modifier.fillMaxWidth()
                        .shadow(2.dp, navShape)
                        .clip(navShape)
                        .border(
                            1.dp,
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.22f else 0.58f),
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
                                )
                            ),
                            navShape
                        ),
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 0.dp,
                    windowInsets = WindowInsets(0.dp)
                ) {
                titles.forEachIndexed { i, title ->
                    val selected = activeNavIndex == i
                    NavigationBarItem(selected = selected,
                        onClick = { tab = primaryDestinationForNavItem(i) },
                        icon = { Icon(icons[i], contentDescription = null, modifier = Modifier.size(if (selected) 23.dp else 21.dp)) },
                        label = { Text(title, style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium) },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF78CDEB) else Color(0xFF087EA4),
                            selectedTextColor = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF78CDEB) else Color(0xFF087EA4),
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            AnimatedContent(
                targetState = if (tab == 18) 6 else tab,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) },
                label = "screen-transition"
            ) { destination ->
                when (destination) {
                0 -> PnlScreen(entries, syncedCount, store.maxDailyLoss, importedPnl, trades, onNavigate = { tab = it }, onImportedPnlChange = { importedPnl = it }) {
                    entries = it
                    store.saveEntries(it)
                }
                1 -> TradeJournalScreen(exchangeFills)
                40 -> TradingAnalyticsScreen(exchangeFills, exchangeSyncStatus, entries, trades, importedPnl)
                44 -> PostLossAnalyzerScreen(exchangeFills)
                41 -> PumpDumpRadarScreen()
                42 -> PumpDumpRadarScreen()
                43 -> OrderBlockFinderScreen()
                2 -> CombinedTradingCalculatorScreen(
                    input = input,
                    accountEquity = BinanceAccountSnapshotStore(context).load()?.let { it.spot.valueUsdt + it.futures.totalEquity },
                    onChange = {
                        input = it
                        store.saveInput(it)
                    }
                )
                5 -> AboutScreen()
                6 -> BinanceSyncScreen(onSynced = { importedPnl = BinanceSyncData.load(context); exchangeFills = BinanceAutoJournalStore.load(context) }, onJournalImported = { exchangeFills = BinanceAutoJournalStore.load(context) }, onNavigate = { tab = it })
                9 -> CryptoTaxReportScreen(onJournalImported = { exchangeFills = BinanceAutoJournalStore.load(context) })
                16 -> LiveTradesScreen()
                17 -> BinanceStatementsScreen(onBack = { tab = 6 })
                21 -> TradeIdeasHubScreen(onOpenSmc = { tab = 33 })
                23 -> PnlCalendarScreen(trades, exchangeFills, importedPnl)
                29 -> ExploreScreen(menuGroups, onNavigate = { tab = it })
                33 -> UnifiedSMCSignalsScreen(onOpenTradeIdeas = { tab = 21 })
                36 -> TradingIntelligenceScreen(entries, trades, importedPnl, store.maxDailyLoss)
                37 -> DailyTargetRiskScreen(entries, trades, exchangeFills)
                38 -> IndiaBusinessTaxCenterScreen(CryptoTaxHistory.load(context), onNavigate = { tab = it })
                else -> MoreScreen(store, entries, trades, themeMode, onThemeModeChange,
                    onRestore = { pair ->
                        entries = pair.first
                        trades = pair.second
                        importedPnl = BinanceSyncData.load(context)
                    },
                    onClearExchangeHistory = {
                        BinanceAutoJournalStore.clear(context)
                        BinanceSyncData.clear(context)
                        CryptoTaxHistory.clear(context)
                        exchangeFills = emptyList()
                        importedPnl = emptyList()
                    }) { tab = it }
                }
            }
        }
    }

}


@Composable
private fun ExploreScreen(
    menuGroups: List<Pair<String, List<Pair<String, Int>>>>,
    onNavigate: (Int) -> Unit
) {
    val categoryAccents = mapOf(
        "TRADING & TOOLS" to Color(0xFF2874DC),
        "EXCHANGE & ACCOUNT" to Color(0xFFDB8730),
        "OPTIONAL & REPORTS" to Color(0xFF9254D1),
        "APP" to Color(0xFFD45B83)
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Text(
                "Trading workflow: Market → Signals → Risk → Live positions → History",

                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        menuGroups.forEachIndexed { groupIndex, (group, destinations) ->
            item(key = "explore-heading-$groupIndex") {
                val accent = categoryAccents[group] ?: MaterialTheme.colorScheme.primary
                Row(
                    modifier = Modifier.padding(top = 5.dp, bottom = 1.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        Modifier.size(7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(accent)
                    )
                    Text(
                        group.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (group == "TRADING & TOOLS") {
                items(
                    destinations.chunked(2),
                    key = { row -> "explore-grid-$groupIndex-${row.first().second}" }
                ) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { (label, destination) ->
                            ExploreToolCard(
                                label = label,
                                destination = destination,
                                modifier = Modifier.weight(1f),
                                onClick = { onNavigate(destination) }
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                items(
                    destinations,
                    key = { destination -> "explore-item-$groupIndex-${destination.second}" }
                ) { (label, destination) ->
                    val accent = categoryAccents[group] ?: MaterialTheme.colorScheme.primary
                    ExploreToolRow(
                        label = label,
                        destination = destination,
                        accent = accent,
                        onClick = { onNavigate(destination) }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
}

@Composable
private fun ExploreToolRow(
    label: String,
    destination: Int,
    accent: Color,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = accent.copy(
                alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.13f else 0.075f
            )
        ),
        border = androidx.compose.foundation.BorderStroke(0.7.dp, accent.copy(alpha = 0.22f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = pageIcon(destination),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Text(
                "›",
                color = accent,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun ExploreToolCard(
    label: String,
    destination: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val accent = if (destination == 16) Color(0xFF2874DC) else Color(0xFFDB8730)
    val subtitle = when (destination) {
        16 -> "Orders & exposure"
        2 -> "Position & leverage"
        else -> "Exchange connection & imports"
    }
    Card(
        onClick = onClick,
        modifier = modifier.heightIn(min = 76.dp),
        shape = RoundedCornerShape(13.dp),
        colors = CardDefaults.cardColors(
            containerColor = accent.copy(
                alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.18f else 0.10f
            )
        ),
        border = androidx.compose.foundation.BorderStroke(0.8.dp, accent.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = pageIcon(destination),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(23.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

// ---------------- Live trades ----------------

@Composable
fun LiveTradesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var liveTrades by remember { mutableStateOf<List<BinanceLiveTrade>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }

    fun refresh() {
        if (loading) return
        val credentials = BinanceCredentialStore(context).read()
        if (credentials == null) {
            status = "Binance is not connected. Open Binance trade history and save read-only API credentials first."
            return
        }
        loading = true
        status = ""
        scope.launch {
            try {
                val rows = withContext(Dispatchers.IO) {
                    BinanceApi(credentials.first, credentials.second).liveTrades()
                }
                liveTrades = rows
                status = ""
            } catch (e: Exception) {
                status = AppErrorMessage.from(e, "Could not load live trades. Check API access and try again.")
            } finally {
                loading = false
            }
        }
    }

    
    val streamSymbols = liveTrades
        .filter { it.market == "USDⓈ-M Futures" }
        .map { it.symbol }
        .distinct()
        .sorted()
    LaunchedEffect(Unit) {
        refresh()
        while (true) {
            delay(60_000L)
            refresh()
        }
    }
    val currentLiveTrades by rememberUpdatedState(liveTrades)
    DisposableEffect(streamSymbols) {
        val stream = BinanceMarkPriceStream(
            symbols = streamSymbols,
            onMarkPrice = { symbol, price ->
                liveTrades = currentLiveTrades.withStreamedMarkPrice(symbol, price)
            },
            onStatus = {}
        )
        stream.start()
        onDispose { stream.close() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (liveTrades.isNotEmpty()) {
            item {
                val futuresPositions = liveTrades.filter { it.market == "USDⓈ-M Futures" }
                val spotOrders = liveTrades.filter { it.market == "Spot order" }
                val unrealizedTotal = futuresPositions.sumOf { it.unrealizedPnl }
                val futuresNotional = futuresPositions.sumOf { it.quantity * it.markPrice }
                RiskCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Open Futures positions", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(futuresPositions.size.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Pending Spot orders", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(spotOrders.size.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            }
                        }
                        HorizontalDivider()
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total unrealized Futures P&L", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text((if (unrealizedTotal > 0) "+" else "") + unrealizedTotal.usd(), color = pnlColor(unrealizedTotal), fontWeight = FontWeight.Bold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Approx. open Futures notional", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(futuresNotional.usd(), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        items(liveTrades, key = { it.id }) { trade ->
            RiskCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(trade.symbol, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(trade.market, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(trade.side, color = if (trade.side == "LONG" || trade.side == "BUY") profitColor() else lossColor(), fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Quantity", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(trade.quantity.num(6))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (trade.market == "Spot order") "Limit price" else "Entry price", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(trade.entryPrice.usd(4))
                    }
                    if (trade.market == "USDⓈ-M Futures") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Mark price", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(trade.markPrice.usd(4))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Unrealized P&L", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(trade.unrealizedPnl.usd(), color = pnlColor(trade.unrealizedPnl), fontWeight = FontWeight.SemiBold)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Leverage", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(trade.leverage.toString() + "×")
                        }
                        if (trade.liquidationPrice > 0.0) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Liquidation price", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(trade.liquidationPrice.usd(4), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Order status", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(trade.status)
                        }
                    }
                }
            }
        }
    }
}

// ---------------- Daily PNL ----------------

@Composable
fun PnlScreen(
    entries: List<PnlEntry>,
    syncedCount: Int,
    maxDailyLoss: Double,
    importedPnl: List<BinanceDailyResult> = emptyList(),
    trades: List<TradeEntry> = emptyList(),
    onNavigate: (Int) -> Unit = {},
    onImportedPnlChange: (List<BinanceDailyResult>) -> Unit = {},
    onChange: (List<PnlEntry>) -> Unit
) {
    RiskOverviewScreen(
        entries = entries,
        importedPnl = importedPnl,
        trades = trades,
        maxDailyLoss = maxDailyLoss,
        onNavigate = onNavigate,
        onChange = onChange,
        onImportedPnlChange = onImportedPnlChange
    )
}

@Composable
fun BalanceChart(entries: List<PnlEntry>) {
    if (entries.size < 2) return
    var metric by remember { mutableStateOf("Balance") }
    var range by remember { mutableStateOf("All") }
    val timed = remember(entries) { entries.withReportTimes().sortedBy { it.second ?: Long.MIN_VALUE } }
    val datedEntries = timed.map { it.first }
    var cumulative = 0.0
    val allPoints = datedEntries.map { entry ->
        cumulative += entry.pnl
        entry to if (metric == "Balance") entry.closing else cumulative
    }
    val latestTime = timed.mapNotNull { it.second }.maxOrNull()
    val rangeDays = when (range) { "1W" -> 7; "1M" -> 30; "3M" -> 90; else -> null }
    val filteredPoints = if (rangeDays == null || latestTime == null) allPoints else {
        val cutoff = latestTime - rangeDays * 24L * 60L * 60L * 1000L
        allPoints.filterIndexed { index, _ -> timed[index].second?.let { it >= cutoff } == true }
            .ifEmpty { allPoints }
    }
    val points = filteredPoints.map { it.second }
    val lo = points.minOrNull() ?: 0.0
    val hi = points.maxOrNull() ?: 0.0
    val line = MaterialTheme.colorScheme.primary
    RiskCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (metric == "Balance") "Balance trend" else "Cumulative net P&L",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Balance", "Net P&L").forEach { option ->
                    FilterChip(selected = metric == option, onClick = { metric = option }, label = { Text(option) })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("1W", "1M", "3M", "All").forEach { option ->
                    FilterChip(selected = range == option, onClick = { range = option }, label = { Text(option) })
                }
            }
            Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                val rangeValue = (hi - lo).takeIf { it > 0 } ?: 1.0
                val path = Path()
                points.forEachIndexed { i, value ->
                    val x = size.width * i / (points.size - 1).coerceAtLeast(1)
                    val y = (size.height * (1 - (value - lo) / rangeValue)).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, line, style = Stroke(width = 4f))
                drawLine(Color.LightGray.copy(alpha = 0.5f), Offset(0f, size.height), Offset(size.width, size.height))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Low ${lo.usd()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("High ${hi.usd()}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}


@Composable
fun EquityDrawdownCard(entries: List<PnlEntry>) {
    if (entries.isEmpty()) return
    val ordered = remember(entries) { entries.sortedByReportDate() }
    var peak = ordered.first().closing
    var maxDd = 0.0
    ordered.forEach { e -> peak = maxOf(peak, e.closing); maxDd = maxOf(maxDd, peak - e.closing) }
    val currentPeak = ordered.lastOrNull()?.let { last -> ordered.takeWhile { it.date != last.date }.fold(0.0) { p, e -> maxOf(p, e.closing) }.let { maxOf(it, last.closing) } } ?: 0.0
    val current = ordered.last().closing
    val drawdown = (currentPeak - current).coerceAtLeast(0.0)
    RiskCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.TrendingDown, contentDescription = null,
                tint = if (drawdown > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp))
            Text("Equity & drawdown", style = MaterialTheme.typography.titleMedium)
        }
        Text("Current balance: " + current.usd() + " · Peak-to-current drawdown: " + drawdown.usd(), color = if (drawdown > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text("Maximum historical drawdown: " + maxDd.usd(), style = MaterialTheme.typography.bodySmall)
        Text("Drawdown compares recorded closing balances with the highest prior closing balance; deposits/withdrawals may affect it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

// SimpleDateFormat is not thread-safe, so each thread gets its own set of parsers, created once and reused.
private val reportDateFormats = object : ThreadLocal<List<SimpleDateFormat>>() {
    override fun initialValue(): List<SimpleDateFormat> =
        listOf("d/M/yyyy", "dd/MM/yyyy", "yyyy-MM-dd", "M/d/yyyy").map { SimpleDateFormat(it, Locale.US).apply { isLenient = false } }
}

private fun reportDate(value: String): Date? {
    for (format in reportDateFormats.get().orEmpty()) {
        try { return format.parse(value) } catch (_: Exception) { }
    }
    return null
}

/** Pairs each entry with its parsed report time (null when the date cannot be parsed). Each date is parsed once. */
private fun List<PnlEntry>.withReportTimes(): List<Pair<PnlEntry, Long?>> = map { it to reportDate(it.date)?.time }

/** Oldest first; entries with unparseable dates sort before dated entries, keeping their original order. */
private fun List<PnlEntry>.sortedByReportDate(): List<PnlEntry> =
    withReportTimes().sortedBy { it.second ?: Long.MIN_VALUE }.map { it.first }

@Composable
fun PnlCalendar(entries: List<PnlEntry>) {
    if (entries.isEmpty()) return
    val keyFormat = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val parsed = remember(entries) { entries.mapNotNull { e -> reportDate(e.date)?.let { it to e } } }
    if (parsed.isEmpty()) return
    val latest = remember(parsed) { parsed.maxBy { it.first.time }.first }
    val cal = Calendar.getInstance().apply { time = latest; set(Calendar.DAY_OF_MONTH, 1) }
    val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
    val startOffset = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val byDay = remember(parsed) { parsed.associate { keyFormat.format(it.first) to it.second } }
    RiskCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("P&L calendar · " + monthTitle, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth()) { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelSmall) } }
        val cells = List(startOffset) { 0 } + (1..days).toList()
        cells.chunked(7).forEach { week -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            (week + List(7 - week.size) { 0 }).forEach { day ->
                val key = if (day > 0) keyFormat.format(Calendar.getInstance().apply { time = latest; set(Calendar.DAY_OF_MONTH, day) }.time) else ""
                val e = byDay[key]
                val bg = when { day == 0 -> MaterialTheme.colorScheme.surface; e == null -> MaterialTheme.colorScheme.surfaceVariant; e.pnl > 0 -> profitColor().copy(alpha = 0.18f); e.pnl < 0 -> lossColor().copy(alpha = 0.18f); else -> MaterialTheme.colorScheme.surfaceVariant }
                Column(Modifier.weight(1f).padding(vertical = 2.dp).background(bg, MaterialTheme.shapes.small).padding(vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (day == 0) " " else day.toString(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
                    if (e != null) Text(if (e.pnl > 0) "+" + e.pnl.num(0) else e.pnl.num(0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
            }
        } }
        Text("Green = profit · Red = loss · Empty = no recorded result", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

@Composable
fun DailyInsights(entries: List<PnlEntry>) {
    if (entries.isEmpty()) return
    val ordered = remember(entries) { entries.sortedByReportDate() }
    var currentStreak = 0
    var streakSign = 0
    var bestWinStreak = 0
    var bestLossStreak = 0
    ordered.forEach { e ->
        val sign = when { e.pnl > 0 -> 1; e.pnl < 0 -> -1; else -> 0 }
        if (sign == 0) { currentStreak = 0; streakSign = 0 } else if (sign == streakSign) currentStreak++ else { currentStreak = 1; streakSign = sign }
        if (sign > 0) bestWinStreak = maxOf(bestWinStreak, currentStreak)
        if (sign < 0) bestLossStreak = maxOf(bestLossStreak, currentStreak)
    }
    val weekdayTotals = remember(ordered) { ordered.mapNotNull { e -> reportDate(e.date)?.let { Calendar.getInstance().apply { time = it }.get(Calendar.DAY_OF_WEEK) to e.pnl } }.groupBy({ it.first }, { it.second }).mapValues { it.value.sum() } }
    val bestWeekday = weekdayTotals.maxByOrNull { it.value }
    val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    RiskCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Streaks & weekday insights", style = MaterialTheme.typography.titleMedium)
        Text("Current streak: " + if (streakSign == 0) "No active win/loss streak" else "$currentStreak consecutive ${if (streakSign > 0) "winning" else "losing"} days")
        Text("Longest winning streak: $bestWinStreak days · Longest losing streak: $bestLossStreak days")
        Text("Best recorded weekday: " + (bestWeekday?.let { names[it.key - 1] + " (" + it.value.usd() + ")" } ?: "Not enough data"))
        Text("Weekday totals combine all recorded years and may reflect deposits/withdrawals in balances, not just trading skill.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } }
}

@Composable
fun MoreScreen(store: Store, entries: List<PnlEntry>, trades: List<TradeEntry>, themeMode: String, onThemeModeChange: (String) -> Unit, onRestore: (Pair<List<PnlEntry>, List<TradeEntry>>) -> Unit, onClearExchangeHistory: () -> Unit, onNavigate: (Int) -> Unit) {
    val context = LocalContext.current
    var dailyLimit by remember { mutableStateOf(store.maxDailyLoss.toString()) }
    var tradeLimit by remember { mutableStateOf(store.maxTradeRisk.toString()) }
    var backupMessage by remember { mutableStateOf("") }
    var showClearExchangeHistory by remember { mutableStateOf(false) }
    val quickSetup = remember { QuickSetupProfileStore.load(context) }
    var pendingBackupRaw by remember { mutableStateOf<String?>(null) }
    val exportPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try { context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(store.exportBackup()) }; backupMessage = "Backup exported." } catch (e: Exception) { backupMessage = AppErrorMessage.from(e, "Backup export failed. Check storage access and try again.") }
    }
    val importPicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Could not read file")
                pendingBackupRaw = raw
                backupMessage = "Backup file loaded. Confirm below before replacing current journal and daily records."
            } catch (e: Exception) {
                backupMessage = AppErrorMessage.from(e, "Backup could not be restored. Check that the file is valid.")
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings & data", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quick Setup profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("All trading styles · All active USDT-M perpetual pairs · 1.0% risk per trade", style = MaterialTheme.typography.bodyMedium)
                Text("Balanced confirmation keeps the existing strategy-specific entry and safety checks. Ready and entry alerts are enabled.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (TradeIdeaNotifications.hasPermission(context)) "Android notification permission is available." else "Allow Risk Tracker notifications in Android settings to receive alerts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = {
                    QuickSetupProfileStore.apply(context, quickSetup)
                    backupMessage = "Quick Setup applied. Existing journal, exchange imports and saved records were preserved."
                }, modifier = Modifier.fillMaxWidth()) { Text("Apply Quick Setup profile") }
            }
        }
        val performanceSettings = remember { mutableStateOf(PerformanceSettingsStore.load(context)) }
        fun savePerformanceSettings(updated: PerformanceSettings) {
            PerformanceSettingsStore.save(context, updated)
            performanceSettings.value = updated
            UnifiedBackgroundScanScheduler.schedule(context)
            backupMessage = "Performance settings saved. Signal rules and existing active signals are unchanged."
        }
        HorizontalDivider()
        Text("Performance mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Choose resource usage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        PerformanceSettingsStore.MODE_BALANCED to "Balanced",
                        PerformanceSettingsStore.MODE_LIGHTWEIGHT to "Light",
                        PerformanceSettingsStore.MODE_BATTERY_SAVER to "Battery"
                    ).forEach { (value, label) ->
                        FilterChip(
                            selected = performanceSettings.value.mode == value,
                            onClick = { savePerformanceSettings(performanceSettings.value.copy(mode = value)) },
                            label = { Text(label) }
                        )
                    }
                }
                Text("Background scan interval", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 60).forEach { minutes ->
                        FilterChip(
                            selected = performanceSettings.value.refreshIntervalMinutes == minutes,
                            onClick = { savePerformanceSettings(performanceSettings.value.copy(refreshIntervalMinutes = minutes)) },
                            label = { Text("${minutes}m") }
                        )
                    }
                }
                Text("Signal history retention", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(7, 30, 90).forEach { days ->
                        FilterChip(
                            selected = performanceSettings.value.signalHistoryDays == days,
                            onClick = { savePerformanceSettings(performanceSettings.value.copy(signalHistoryDays = days)) },
                            label = { Text("${days}d") }
                        )
                    }
                }
                val effectiveMinutes = performanceSettings.value.effectiveRefreshIntervalMinutes
                Text(
                    "Effective background scan cadence: every ${effectiveMinutes} minutes. " +
                        "Light mode enforces at least 30 minutes; Battery mode enforces at least 60 minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "This only changes scan scheduling and old signal-history cleanup. Indicator calculations, signal scores, confirmation gates, risk checks, active signal caches and trading features remain unchanged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text("Risk limits", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(dailyLimit, { dailyLimit = it }, label = { Text("Maximum daily loss (USD)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(tradeLimit, { tradeLimit = it }, label = { Text("Maximum planned risk per trade (USD)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        Text("Daily profit target is fixed at 2% of the applicable opening balance and is calculated in the Daily P&L dashboard.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { val d = dailyLimit.toDoubleOrNull(); val t = tradeLimit.toDoubleOrNull(); if (d != null && t != null && d > 0 && t > 0) { store.maxDailyLoss = d; store.maxTradeRisk = t; backupMessage = "Risk limits saved. The daily profit target remains fixed at 2%." } else backupMessage = "Enter positive numbers for both risk limits." }, modifier = Modifier.fillMaxWidth()) { Text("Save risk limits") }
        HorizontalDivider()
        Text("Backup & restore", style = MaterialTheme.typography.titleMedium)
        Text("Exports daily P&L, journal trades, saved trade plans/reviews, risk targets, and imported daily Binance P&L. API credentials, raw exchange fills/statements, and external screenshot files are not included; keep original exchange exports separately.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { exportPicker.launch("risk-tracker-backup.json") }, modifier = Modifier.fillMaxWidth()) { Text("Export journal & settings (JSON)") }
        OutlinedButton(onClick = { importPicker.launch(arrayOf("application/json", "text/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Choose backup to restore") }
        if (backupMessage.isNotBlank()) Text(backupMessage, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        if (pendingBackupRaw != null) {
            AlertDialog(
                onDismissRequest = { pendingBackupRaw = null },
                title = { Text("Replace current records?") },
                text = { Text("Restoring replaces your current daily P&L and journal entries, and may replace saved trade plans, reviews, and risk limits. Export a backup of the current data first if you may need it.") },
                confirmButton = {
                    TextButton(onClick = {
                        val raw = pendingBackupRaw
                        pendingBackupRaw = null
                        if (raw != null) {
                            try {
                                onRestore(store.importBackup(raw))
                                backupMessage = "Backup restored. The selected backup replaced current daily P&L and journal entries."
                            } catch (e: Exception) {
                                backupMessage = AppErrorMessage.from(e, "Backup could not be restored. Check that the file is valid.")
                            }
                        }
                    }) { Text("Replace records") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingBackupRaw = null; backupMessage = "Restore cancelled. Current records were unchanged." }) { Text("Cancel") }
                }
            )
        }
        HorizontalDivider()
        Text("Exchange trade history", style = MaterialTheme.typography.titleMedium)
        Text("Synced Binance executions, CSV-imported trades, and Binance daily P&L are retained on this device until you clear them. Clearing does not remove manual Daily P&L entries, manual journal trades, account statements, or API credentials. Export or keep your original Binance files before clearing.", 
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = { showClearExchangeHistory = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Clear saved Binance trade data")
        }
        if (showClearExchangeHistory) {
            AlertDialog(
                onDismissRequest = { showClearExchangeHistory = false },
                title = { Text("Clear saved Binance trade data?") },
                text = { Text("This permanently clears synced execution history, CSV-imported trade history, and saved Binance daily P&L from this device. Manual Daily P&L, manual journal trades, account statements, and API credentials will remain. Automatic sync may add new records again after the next sync.") },
                confirmButton = {
                    TextButton(onClick = {
                        onClearExchangeHistory()
                        showClearExchangeHistory = false
                        backupMessage = "Saved Binance trade data cleared. Manual records and account statements were preserved."
                    }) { Text("Clear Binance data") }
                },
                dismissButton = {
                    TextButton(onClick = { showClearExchangeHistory = false }) { Text("Cancel") }
                }
            )
        }
        HorizontalDivider()
        Text("Appearance", style = MaterialTheme.typography.titleMedium)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) { listOf("System", "Light", "Dark").forEachIndexed { index, mode -> SegmentedButton(selected = themeMode == mode, onClick = { onThemeModeChange(mode) }, shape = SegmentedButtonDefaults.itemShape(index, 3)) { Text(mode) } } }
    }
}

// ---------------- P&L calendar ----------------

@Composable
fun PnlCalendarScreen(trades: List<TradeEntry>, exchangeFills: List<BinanceJournalFill>, importedDailyPnl: List<BinanceDailyResult> = emptyList()) {
    var visibleYear by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.YEAR)) }
    var visibleMonth by remember { mutableIntStateOf(Calendar.getInstance().get(Calendar.MONTH)) }
    var periodDays by remember { mutableStateOf<Int?>(30) }
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    var selectedDate by remember { mutableStateOf(dateFormatter.format(Date())) }
    val monthCalendar = Calendar.getInstance().apply { set(visibleYear, visibleMonth, 1) }
    val monthTitle = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(monthCalendar.time)

    fun changeMonth(delta: Int) {
        val next = Calendar.getInstance().apply { set(visibleYear, visibleMonth, 1); add(Calendar.MONTH, delta) }
        visibleYear = next.get(Calendar.YEAR)
        visibleMonth = next.get(Calendar.MONTH)
        selectedDate = dateFormatter.format(next.time)
    }

    val manualByDate = remember(trades) {
        trades.filter { it.pnl.isFinite() }.mapNotNull { trade ->
            canonicalPnlDate(trade.date)?.let { it to trade }
        }.groupBy({ it.first }, { it.second })
    }
    val futuresByDate = remember(exchangeFills) {
        exchangeFills.filter { it.market.contains("Futures", true) && it.realizedPnl?.isFinite() == true && it.time > 0L }
            .mapNotNull { fill -> runCatching { dateFormatter.format(Date(fill.time)) to fill }.getOrNull() }
            .groupBy({ it.first }, { it.second })
    }
    val allFutures = remember(futuresByDate) { futuresByDate.values.flatten() }
    // Binance daily income history is the authoritative full-day total; execution fills remain the drill-down source.
    val futuresDailyByDate = remember(importedDailyPnl) { importedDailyPnl.associate { it.date to it.futuresPnl } }
    val now = System.currentTimeMillis()
    fun startOfDay(days: Int): Long = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, -(days - 1))
    }.timeInMillis
    fun fillsForDays(days: Int?): List<BinanceJournalFill> {
        if (days == null) return allFutures
        return allFutures.filter { it.time in startOfDay(days)..now }
    }
    fun dailyPnlForDays(days: Int?): Map<String, Double> {
        val startDate = days?.let { dateFormatter.format(Date(startOfDay(it))) }
        val endDate = dateFormatter.format(Date(now))
        val fillTotals = fillsForDays(days).groupBy { dateFormatter.format(Date(it.time)) }
            .mapValues { (_, rows) -> rows.sumOf { it.realizedPnl ?: 0.0 } }
        val dates = (fillTotals.keys + futuresDailyByDate.keys).filter { date ->
            (startDate == null || date >= startDate) && date <= endDate
        }.toSet()
        return dates.associateWith { date -> futuresDailyByDate[date] ?: fillTotals[date] ?: 0.0 }
    }

    val todayFills = fillsForDays(1)
    val todayKey = dateFormatter.format(Date(now))
    val todayPnl = futuresDailyByDate[todayKey] ?: todayFills.sumOf { it.realizedPnl ?: 0.0 }
    val periodFills = fillsForDays(periodDays)
    val periodPnlByDate = dailyPnlForDays(periodDays)
    val totalProfit = periodPnlByDate.values.sumOf { it.coerceAtLeast(0.0) }
    val totalLoss = -periodPnlByDate.values.sumOf { it.coerceAtMost(0.0) }
    val netPnl = totalProfit - totalLoss
    val winningDays = periodPnlByDate.count { (_, pnl) -> pnl > 0.0 }
    val losingDays = periodPnlByDate.count { (_, pnl) -> pnl < 0.0 }
    val periodLabel = when (periodDays) {
        7 -> "Last 7 days"
        30 -> "Last 30 days"
        90 -> "Last 90 days"
        365 -> "Last 1 year"
        else -> "All history"
    }
    val offset = (monthCalendar.get(Calendar.DAY_OF_WEEK) + 5) % 7
    val dayCount = monthCalendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    val calendarCells = List<Int?>(offset) { null } + (1..dayCount).map { it }
    val selectedManual = manualByDate[selectedDate].orEmpty()
    val selectedFutures = futuresByDate[selectedDate].orEmpty()
    val selectedFuturesPnl = futuresDailyByDate[selectedDate] ?: selectedFutures.sumOf { it.realizedPnl ?: 0.0 }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Futures P&L", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Exchange-reported realized P&L", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(periodLabel, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RiskCard(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("TODAY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text((if (todayPnl > 0.0) "+" else "") + todayPnl.usd(),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = pnlColor(todayPnl))
                    Text("${todayFills.size} executions", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            RiskCard(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("NET · ${periodLabel.uppercase(Locale.getDefault())}", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text((if (netPnl > 0.0) "+" else "") + netPnl.usd(),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = pnlColor(netPnl))
                    Text("${periodFills.size} executions", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("7D" to 7, "30D" to 30, "90D" to 90, "1Y" to 365, "ALL" to null).forEach { (label, days) ->
                FilterChip(selected = periodDays == days, onClick = { periodDays = days },
                    label = { Text(label) })
            }
        }

        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Profit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(totalProfit.usd(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            color = pnlColor(totalProfit))
                    }
                    Column {
                        Text("Loss", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(totalLoss.usd(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            color = pnlColor(-totalLoss))
                    }
                    Column {
                        Text("Win days", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(winningDays.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                    Column {
                        Text("Loss days", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(losingDays.toString(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Daily P&L", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { changeMonth(-1) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("‹") }
                        Text(monthTitle, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = {
                            val today = Calendar.getInstance()
                            visibleYear = today.get(Calendar.YEAR)
                            visibleMonth = today.get(Calendar.MONTH)
                            selectedDate = dateFormatter.format(today.time)
                        }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("Today") }
                        TextButton(onClick = { changeMonth(1) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) { Text("›") }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    listOf("M", "T", "W", "T", "F", "S", "S").forEach { day ->
                        Text(day, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                calendarCells.chunked(7).forEach { week ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        week.forEach { day ->
                            if (day == null) {
                                Spacer(Modifier.weight(1f).height(48.dp))
                            } else {
                                val date = Calendar.getInstance().apply {
                                    set(visibleYear, visibleMonth, day, 0, 0, 0)
                                    set(Calendar.MILLISECOND, 0)
                                }
                                val key = dateFormatter.format(date.time)
                                val dayFutures = futuresByDate[key].orEmpty()
                                val dayPnl = futuresDailyByDate[key] ?: dayFutures.sumOf { it.realizedPnl ?: 0.0 }
                                val hasData = key in futuresDailyByDate || dayFutures.isNotEmpty()
                                val cellColor = when {
                                    !hasData -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
                                    dayPnl > 0.0 -> profitColor().copy(alpha = 0.13f)
                                    dayPnl < 0.0 -> lossColor().copy(alpha = 0.13f)
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                                Surface(
                                    onClick = { selectedDate = key },
                                    modifier = Modifier.weight(1f).height(48.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (selectedDate == key) MaterialTheme.colorScheme.primaryContainer else cellColor,
                                    border = if (selectedDate == key) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null
                                ) {
                                    Column(Modifier.fillMaxSize().padding(horizontal = 1.dp, vertical = 3.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(day.toString(), style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (selectedDate == key) FontWeight.Bold else FontWeight.Medium)
                                        if (hasData) Text((if (dayPnl > 0.0) "+" else "") + dayPnl.num(0),
                                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                            color = pnlColor(dayPnl))
                                    }
                                }
                            }
                        }
                        repeat(7 - week.size) { Spacer(Modifier.weight(1f).height(48.dp)) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Profit", style = MaterialTheme.typography.labelSmall, color = profitColor())
                    Text("Loss", style = MaterialTheme.typography.labelSmall, color = lossColor())
                    Text("${periodPnlByDate.size} active days in selected period",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(runCatching {
                    SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(dateFormatter.parse(selectedDate) ?: Date())
                }.getOrDefault(selectedDate), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (selectedFutures.isEmpty() && selectedManual.isEmpty() && selectedDate !in futuresDailyByDate) {
                    Text("No closed-trade P&L records for this date.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (selectedDate in futuresDailyByDate) {
                    Text("Binance daily Futures P&L · " + futuresDailyByDate[selectedDate]!!.usd(),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (selectedFutures.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Binance Futures · ${selectedFutures.size} executions", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        Text((if (selectedFuturesPnl > 0.0) "+" else "") + selectedFuturesPnl.usd(),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = pnlColor(selectedFuturesPnl))
                    }
                    selectedFutures.sortedBy { it.time }.forEach { fill ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(fill.symbol, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(fill.side + " · " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(fill.time)),
                                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text((fill.realizedPnl ?: 0.0).usd(), style = MaterialTheme.typography.bodySmall,
                                color = pnlColor(fill.realizedPnl ?: 0.0), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (selectedManual.isNotEmpty()) {
                    if (selectedFutures.isNotEmpty()) HorizontalDivider()
                    Text("Manual journal · ${selectedManual.size} trades (separate)", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary)
                    selectedManual.forEach { trade ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(trade.symbol, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text(trade.side + " · " + trade.date, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(trade.pnl.usd(), style = MaterialTheme.typography.bodySmall,
                                color = pnlColor(trade.pnl), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        Text("Binance Futures realized P&L uses exchange-reported executions. Partial fills are listed individually. Manual journal entries remain separate to prevent double-counting.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------- About ----------------

@Composable
fun AboutScreen() {
    val ctx = LocalContext.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Risk Tracker", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Crypto futures trading tracker: daily PNL, position sizing and leverage risk in one place.",
            style = MaterialTheme.typography.bodyMedium)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AboutRow("Developer", "Bhushank2k")
                AboutRow("Version", version)
            }
        }
        Warn("Not financial advice. Futures trading carries a high risk of loss. Verify every number against your exchange.")
    }
}

@Composable
fun AboutRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------------- Calculator ----------------

@Composable
fun CalculatorScreen(input: CalcInput, accountEquity: Double? = null, onChange: (CalcInput) -> Unit) {
    // Text state is kept as strings so partially typed numbers (e.g. "2.") are not rewritten.
    var balance by remember { mutableStateOf(input.balance.toString()) }
    var risk by remember { mutableStateOf(input.riskPercent.toString()) }
    var entry by remember { mutableStateOf(input.entry.toString()) }
    var sl by remember { mutableStateOf(input.stopLoss.toString()) }
    var tp by remember { mutableStateOf(input.target.toString()) }
    var lev by remember { mutableStateOf(input.leverage.toString()) }
    var mmr by remember { mutableStateOf(input.mmrPercent.toString()) }

    val parsed = CalcInput(
        balance.toDoubleOrNull() ?: 0.0, risk.toDoubleOrNull() ?: 0.0, entry.toDoubleOrNull() ?: 0.0,
        sl.toDoubleOrNull() ?: 0.0, tp.toDoubleOrNull() ?: 0.0, lev.toDoubleOrNull() ?: 0.0,
        mmr.toDoubleOrNull() ?: 0.0
    )
    LaunchedEffect(parsed) { if (parsed != input) onChange(parsed) }

    val long = calcSide(parsed, true)
    val short = calcSide(parsed, false)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Account & risk settings", style = MaterialTheme.typography.titleMedium)
        if (accountEquity != null && accountEquity.isFinite() && accountEquity > 0.0) {
            RiskCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Binance account equity", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(accountEquity.usd(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { balance = accountEquity.toString() }) { Text("Use balance") }
                }
            }
        }
        Field("Account balance (USD)", balance) { balance = it }
        Field("Risk per trade (%)", risk) { risk = it }
        Field("Entry price (USD)", entry) { entry = it }
        Field("Stop loss price (USD)", sl) { sl = it }
        Field("Target price (USD)", tp) { tp = it }
        Field("Leverage (x)", lev) { lev = it }
        Field("Maintenance margin rate (%)", mmr) { mmr = it }

        Spacer(Modifier.height(8.dp))
        Text("Position metrics", style = MaterialTheme.typography.titleMedium)
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                ResultRow("", "Long", "Short", header = true)
                ResultRow("Max risk", long.riskAmount.usd(), short.riskAmount.usd())
                ResultRow("SL distance", long.slDistancePercent.pct(), short.slDistancePercent.pct())
                ResultRow("Position size", long.positionSize.usd(), short.positionSize.usd())
                ResultRow("Tokens", long.tokens.num(4), short.tokens.num(4))
                ResultRow("Margin", long.margin.usd(), short.margin.usd())
                ResultRow("Liq. (simple)", long.liqSimple.usd(), short.liqSimple.usd())
                ResultRow("Liq. (with MMR)", long.liqExact.usd(), short.liqExact.usd())
                ResultRow("Target TP", long.tpPercent.pct(), short.tpPercent.pct())
                ResultRow("Profit", long.profit.usd(), short.profit.usd())
                ResultRow("ROI", long.roiPercent.pct(0), short.roiPercent.pct(0))
                ResultRow("R:R", long.rr.num(2), short.rr.num(2))
            }
        }
        long.message?.let { Warn("Long: $it") }
        short.message?.let { Warn("Short: $it") }
    }
}

@Composable
fun Field(label: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onValue, label = { Text(label) },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
    )
}

@Composable
fun ResultRow(label: String, a: String, b: String, header: Boolean = false) {
    val w = if (header) FontWeight.Bold else FontWeight.Normal
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.weight(1.3f), fontWeight = FontWeight.Medium)
        Text(a, Modifier.weight(1f), fontWeight = w, color = if (header) profitColor() else Color.Unspecified)
        Text(b, Modifier.weight(1f), fontWeight = w, color = if (header) lossColor() else Color.Unspecified)
    }
}

@Composable
fun Warn(text: String) {
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.tertiaryContainer).padding(10.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.bodySmall)
    }
}

// ---------------- Leverage matrix ----------------

@Composable
fun CombinedTradingCalculatorScreen(input: CalcInput, accountEquity: Double? = null, onChange: (CalcInput) -> Unit) {
    var selectedTool by remember { mutableStateOf("Position sizing") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Position sizing", "Leverage & liquidation").forEach { tool ->
                FilterChip(selected = selectedTool == tool, onClick = { selectedTool = tool }, label = { Text(tool) })
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (selectedTool == "Position sizing") CalculatorScreen(input, accountEquity, onChange) else LeverageScreen(input)
        }
    }
}
@Composable
fun LeverageScreen(input: CalcInput) {
    val rows = leverageMatrix(input.entry)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Leverage risk & liquidation boundaries", style = MaterialTheme.typography.titleMedium)
        Text("Based on the entry price from the Calculator tab: ${input.entry.usd()}",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        RiskCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("Lev", Modifier.weight(0.6f), fontWeight = FontWeight.Bold)
                    Text("Max move", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    Text("Long liq", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = profitColor())
                    Text("Short liq", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = lossColor())
                }
                rows.forEach { r ->
                    val current = r.lev.toDouble() == input.leverage
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .padding(vertical = 6.dp)
                    ) {
                        Text("${r.lev}x", Modifier.weight(0.6f), fontWeight = FontWeight.Medium)
                        Text(r.movePercent.pct(), Modifier.weight(1f))
                        Text(r.longLiq.usd(), Modifier.weight(1f))
                        Text(r.shortLiq.usd(), Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Your current leverage (${input.leverage.num(0)}x) is highlighted when it matches a row.",
            style = MaterialTheme.typography.bodySmall)
    }
}
