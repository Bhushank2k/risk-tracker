package com.risktracker.app

/** Aggregated reasons why deep-scanned markets/plans did not reach READY. */
internal data class ScanGateDiagnostics(
    val evaluatedPlans: Int = 0,
    val blockedPlans: Int = 0,
    val noSetupMarkets: Int = 0,
    val dataFailureMarkets: Int = 0,
    val gateHits: Map<TradeIdeaRiskCode, Int> = emptyMap(),
    val failedChecks: Map<String, Int> = emptyMap(),
    val unavailableHardChecks: Map<String, Int> = emptyMap()
) {
    fun record(ideas: List<TradeIdea>): ScanGateDiagnostics {
        if (ideas.isEmpty()) return this
        val nextRiskHits = gateHits.toMutableMap()
        val nextFailed = failedChecks.toMutableMap()
        val nextUnavailable = unavailableHardChecks.toMutableMap()
        ideas.forEach { idea ->
            idea.riskCodes.forEach { code -> nextRiskHits[code] = (nextRiskHits[code] ?: 0) + 1 }
            // Use the same eligibility evaluator as READY approval; diagnostics never
            // change the result or relax any gate.
            evaluateTradeIdeaEligibility(idea, snapshotAgeMs = 0L).checks.forEach { check ->
                val label = check.label.substringBefore(" (").trim()
                when {
                    check.hardGate && check.passed == false ->
                        nextFailed[label] = (nextFailed[label] ?: 0) + 1
                    check.hardGate && check.passed == null ->
                        nextUnavailable[label] = (nextUnavailable[label] ?: 0) + 1
                }
            }
        }
        return copy(
            evaluatedPlans = evaluatedPlans + ideas.size,
            blockedPlans = blockedPlans + ideas.count { idea -> idea.riskCodes.any { it.blocksEntry } },
            gateHits = nextRiskHits,
            failedChecks = nextFailed,
            unavailableHardChecks = nextUnavailable
        )
    }

    fun recordNoSetupMarket(): ScanGateDiagnostics = copy(noSetupMarkets = noSetupMarkets + 1)
    fun recordDataFailure(): ScanGateDiagnostics = copy(dataFailureMarkets = dataFailureMarkets + 1)

    fun topGateSummary(limit: Int = 10): String {
        if (limit <= 0) return "none"
        fun top(values: Map<String, Int>) = values.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit)
            .joinToString(" · ") { (label, count) -> "$label: $count" }
        val hardFailed = top(failedChecks)
        val unavailable = top(unavailableHardChecks)
        val risk = gateHits.entries
            .sortedWith(compareByDescending<Map.Entry<TradeIdeaRiskCode, Int>> { it.value }.thenBy { it.key.name })
            .take(limit)
            .joinToString(" · ") { (code, count) -> "${code.name.lowercase().replace('_', ' ')}: $count" }
        return buildList {
            add("evaluated plans: $evaluatedPlans · blocked by risk codes: $blockedPlans")
            if (hardFailed.isNotBlank()) add("failed hard gates (count per plan): $hardFailed")
            if (unavailable.isNotBlank()) add("unavailable hard-gate data (count per plan): $unavailable")
            if (risk.isNotBlank()) add("risk flags (count per plan): $risk")
            if (noSetupMarkets > 0) add("no technical setup formed: $noSetupMarkets markets")
            if (dataFailureMarkets > 0) add("market-data errors: $dataFailureMarkets markets")
            if (evaluatedPlans == 0 && noSetupMarkets == 0 && dataFailureMarkets == 0) {
                add("no rejection details recorded")
            }
        }.joinToString(" | ")
    }
}
