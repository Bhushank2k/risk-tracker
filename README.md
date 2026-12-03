# Risk Tracker

Risk Tracker is a native Android companion for **honest, auditable crypto-futures risk tracking and behavioral guardrails**. It helps traders understand recorded exposure, review execution history, and plan risk. It does not place trades.

## Features

- Daily P&L with source-aware reconciliation and a manual balance ledger.
- Separate manual trade journal and Binance-imported execution/position journals.
- Read-only Binance sync, sync health, historical CSV import, audit and recovery.
- Per-trade analytics, daily performance insights and behavioral review.
- Position sizing, leverage reference, Trade Risk Gate and loss-streak stress tests.
- Risk alerts, saved trade plans and post-trade reviews.
- Historical crypto transaction review and CSV/PDF reports.
- Local backup/restore and light/dark appearance settings.

## Market Activity Lab

The Market Activity Lab is a research-only screen backed by Binance USD-M Futures public market-data endpoints. It includes a configurable 5m/15m/1h/4h/1d candle interval, a locally configurable universe (up to 40 symbols), adjustable detection thresholds, a persistent in-app setup transition history, a local watchlist, 24-hour ticker context, EMA/RSI/MACD/Bollinger/ATR/VWAP/relative-volume calculations, a weighted 0–100 activity score, a candle/volume view, and a causal fixed-horizon historical replay. It does not place orders or use Binance credentials. WATCH and confirmed historical breakout are descriptive states, not forecasts. See [Market Activity Lab methodology](docs/market-activity-lab.md) for assumptions and limitations.

## Build and test

Requirements: JDK 17, Android SDK API 36, Gradle 8.13.

```bash
gradle testDebugUnitTest --no-daemon
gradle assembleDebug --no-daemon
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions runs the Android unit tests and debug build for pull requests. The standalone scanner-core JVM suite currently has 7 failing tests out of 63 (historical replay expectations and scanner scoring/momentum behavior); it is documented as a separate follow-up and is not represented as passing in CI. Run it separately with: `gradle :scanner-core:test --no-daemon`.

## Data trust

Source precedence, accounting separation, historical coverage and estimate limitations are documented in [Binance sync and coverage](docs/binance-sync-and-coverage.md).

## Security

Use a Binance API key with read-only permissions only. The app does not request trading or withdrawal access. Never put API secrets in source code, logs, exports, screenshots, or build artifacts.

## Documentation

- [Binance sync, coverage and data-trust caveats](docs/binance-sync-and-coverage.md)
- [Product roadmap and usability/reliability plan](docs/roadmap.md)
- [Design decisions](docs/design-notes.md)
- [Google Sheets sync (experimental / unsupported)](docs/sheets-sync.md)

Older backup bundles remain importable. When an older bundle does not contain trade plans or review notes, importing it leaves the existing plans and reviews unchanged. Import validation, audit, and pre-import recovery behavior are retained.


Trading performance analytics (realized order P&L, expectancy, streaks, equity curve, monthly reconciliation and data-quality checks) are documented in [Trading analytics methodology](docs/trading-analytics.md).