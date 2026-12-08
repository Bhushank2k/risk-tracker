package com.risktracker.app

/**
 * Keeps the most recent successful radar snapshots while users switch between
 * the Pump and Dump tabs or navigate away and back within the same app process.
 * A snapshot is replaced only after its next scan succeeds.
 */
object PumpDumpScanResultCache {
    @Volatile var pump: EarlyPumpScanResult? = null
    @Volatile var dump: DumpingScanResult? = null
}
