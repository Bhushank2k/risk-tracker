# Risk Tracker — Information Architecture

The app is organized around a trading-first workflow. Keep one authoritative screen for each kind of information and avoid presenting optional reporting tools as core trading actions.

## Primary navigation

The bottom navigation has four stable destinations:

- **Market Overview** — portfolio snapshot, BTC/market context and current account state.
- **Signals** — generated trade ideas and the SMC view in one destination.
- **Trade History** — execution and position-cycle history.
- **Explore** — execution tools, exchange services, optional reports and app settings.

## Core trading workflow

1. **Market Overview** — establish broad market direction and account context.
2. **Signals** — discover a setup in Ideas and validate market structure in SMC.
3. **Risk Calculator** — determine position size, stop-loss, target, leverage and risk/reward before entry.
4. **Live Positions & Orders** — monitor exposure and manage open trades.
5. **Trade History** — review completed trades and execution outcomes.
6. **Binance Sync** — keep exchange fills and account data current for monitoring and review.

## Explore organization

| Group | Destinations | Purpose |
|---|---|---|
| Trading & Tools | Live positions & orders; Position & leverage calculator | Immediate execution and pre-trade risk tasks |
| Exchange & Account | Binance Sync & imports; Account activity & statements | Exchange connectivity and source records |
| Optional & Reports | Automatic daily target & risk; Forecasts & Market Regime; P&L Calendar; India Business Tax Center; Crypto tax report | Supporting analysis, performance review and compliance |
| App | Settings; About Risk Tracker | App configuration and information |

Signals is already a primary destination, so it must not be duplicated in Explore. The Signals screen owns both Ideas and SMC entry points. Route IDs remain stable; legacy destinations that were retired from the UI continue to redirect to the canonical Signals destination where compatibility requires it.

## Screen and data ownership

| Screen / capability | Owns | Avoid repeating |
|---|---|---|
| Market Overview | Current account snapshot, market context and headline risk | Full trade history and import diagnostics |
| Signals | Generated setups, entry/stop/target context, validation and SMC presentation | Portfolio accounting and journal history |
| Risk Calculator | User inputs, position sizing, leverage scenarios and risk calculations | A second portfolio dashboard |
| Live Positions & Orders | Current open positions, orders and exposure | Completed trade ledger |
| Trade History / Journal | Exchange executions and grouped position cycles | Portfolio totals and aggregate performance dashboards |
| Binance Sync | Credentials, connection tests, sync controls and import workflows | Full journal or tax calculations |
| Account Activity & Statements | Deposits, withdrawals, transfers and statement records | Trading P&L |
| Optional reports | Aggregations, forecasts, tax datasets and performance summaries | A second trade ledger or conflicting source assumptions |

## Consolidation rules

1. Overview is the compact portfolio snapshot; the Journal owns record-level trade history.
2. Signals is the single user-facing destination for Ideas and SMC. Do not add another scanner destination to primary navigation.
3. Binance Sync owns connection and import controls. Legacy route 18 redirects to canonical route 6.
4. Account Activity owns external cash flows. Do not silently combine transfers/deposits with trading P&L.
5. Tax and performance reports remain available as secondary tools, not as primary trading steps.
6. Keep source distinctions, reconciliation warnings, risk gates, historical records and legal/tax qualifications.
7. Do not add more scanners or dashboards unless they materially improve setup quality, confirmation, risk control or trade management.

## Retirement policy

A screen, worker, store, model or scanner may be removed only after a repository-wide dependency and usage audit confirms:

- no navigation, deep-link, notification, WorkManager, reflection or serialized-name entry point remains;
- no active worker or scheduler enqueues it, and upgrade/migration paths cancel or migrate prior work safely;
- no other screen, test, cloud module or shared scanner depends on its types or calculations;
- stored data has a tested migration/retention plan;
- replacement behavior is covered by tests and the replacement has shipped through a reviewed migration.

An absent direct route in `MainActivity` is not by itself proof that a composable or worker is unused.

## Layout rules

- The app bar supplies the page title; screen content should not repeat the same large title.
- Use consistent page gutters and compact vertical spacing.
- Prefer one clear hero panel plus compact metric groups on overview.
- Prefer dense rows with dividers for histories and breakdowns.
- Place filters directly above the data they control.
- Use expandable sections for advanced diagnostics, methodology and historical detail.
