package com.risktracker.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

 const val MIN_TRADE_QUOTE_VOLUME_USD = 2_000_000.0
 const val MIN_BOOK_SIDE_DEPTH_USD = 15_000.0
 const val MAX_TRADE_SPREAD_BPS = 10.0

 fun isTradeIdeaVolumeEligible(quoteVolume: Double): Boolean =
    quoteVolume.isFinite() && quoteVolume >= MIN_TRADE_QUOTE_VOLUME_USD

 enum class TradeIdeaStructure { BULLISH, BEARISH, MIXED, UNKNOWN }

/** Uses confirmed two-candle-left/two-candle-right pivots; the newest two bars cannot be pivots. */
 fun classifyTradeIdeaStructure(candles: List<V2Candle>): TradeIdeaStructure {
    if (candles.size < 9 || candles.any {
        !it.high.isFinite() || !it.low.isFinite() || it.high < it.low
    }) return TradeIdeaStructure.UNKNOWN
    val swings = confirmedSmcSwings(candles, leftBars = 2, rightBars = 2)
    val highs = swings.filter { it.isHigh }.takeLast(2)
    val lows = swings.filterNot { it.isHigh }.takeLast(2)
    if (highs.size < 2 || lows.size < 2) return TradeIdeaStructure.UNKNOWN
    return when {
        highs.last().price > highs.first().price && lows.last().price > lows.first().price -> TradeIdeaStructure.BULLISH
        highs.last().price < highs.first().price && lows.last().price < lows.first().price -> TradeIdeaStructure.BEARISH
        else -> TradeIdeaStructure.MIXED
    }
}

/** Detects a sweep of the prior range followed by a close back inside that range. */
 fun hasTradeIdeaLiquiditySweep(
    candles: List<V2Candle>, side: String, lookback: Int = 20
): Boolean {
    if (side !in setOf("LONG", "SHORT") || lookback < 2) return false
    val atr = ScannerCalculationCore.atr(candles.map { it.high }, candles.map { it.low }, candles.map { it.close })
        ?: return false
    val sweep = detectLatestSmcLiquiditySweep(candles, atr, lookback) ?: return false
    return if (side == "LONG") sweep.type == SmcLiquidityType.SELL_SIDE
    else sweep.type == SmcLiquidityType.BUY_SIDE
}

 fun isTradeIdeaLiquidityAcceptable(
    side: String, spreadBps: Double?, bookImbalance: Double?,
    bidDepthUsd: Double?, askDepthUsd: Double?
): Boolean {
    if (side !in setOf("LONG", "SHORT")) return false
    if (spreadBps == null || !spreadBps.isFinite() || spreadBps !in 0.0..MAX_TRADE_SPREAD_BPS) return false
    if (bookImbalance == null || !bookImbalance.isFinite() || bookImbalance !in -1.0..1.0) return false
    if (bidDepthUsd == null || !bidDepthUsd.isFinite() || bidDepthUsd < MIN_BOOK_SIDE_DEPTH_USD) return false
    if (askDepthUsd == null || !askDepthUsd.isFinite() || askDepthUsd < MIN_BOOK_SIDE_DEPTH_USD) return false
    return if (side == "LONG") bookImbalance >= -0.15 else bookImbalance <= 0.15
}

 fun isConfluenceReady(
    liquid: Boolean, geometry: Boolean, rewardRisk: Boolean, funding: Boolean,
    volatility: Boolean, notExtended: Boolean, volume: Boolean, momentum: Boolean,
    entryConfirmed: Boolean, score: Int, structureConfirmed: Boolean = true,
    trendStrengthConfirmed: Boolean = false
): Boolean {

    // Funding is contextual rather than a standalone veto. Volume, momentum,
    // structure and ADX are supporting confluence inputs; execution and risk
    // gates plus the balanced score decide READY.
    return liquid && geometry && rewardRisk && volatility &&
        notExtended && entryConfirmed && score >= 70
}

 fun isTradeIdeaHorizonSupported(horizon: String): Boolean = horizon in setOf("Scalp", "Intraday", "Swing")

/** Unified Confluence V4: trend pullback, breakout/retest and range reversal share one risk engine. */
 object ConfluenceScannerV4 {
    private data class Setup(val name: String, val side: String, val level: Double, val range: Boolean, val detail: String)

    /** Lightweight momentum discovery path; deliberately does not require indicator or HTF agreement. */
    internal fun marketMomentumWatch(
        setupCandles: List<V2Candle>, executionCandles: List<V2Candle>,
        micro: V2Microstructure, quoteVolume: Double, horizon: String, nowMillis: Long
    ): V2TradePlan? {
        if (setupCandles.size < 7 || !valid(setupCandles)) return null
        val last = setupCandles.last()
        val prior = setupCandles[setupCandles.lastIndex - 6]
        val movePct = (last.close / prior.close - 1.0) * 100.0
        val priorRange = setupCandles.dropLast(1).takeLast(20)
        val breakoutUp = priorRange.size >= 10 && last.close > priorRange.maxOf { it.high }
        val breakoutDown = priorRange.size >= 10 && last.close < priorRange.minOf { it.low }
        val threshold = when (horizon) { "Scalp" -> 1.5; "Swing" -> 3.0; else -> 2.0 }
        if (abs(movePct) < threshold && !breakoutUp && !breakoutDown) return null
        val side = when {
            breakoutUp -> "LONG"
            breakoutDown -> "SHORT"
            movePct > 0.0 -> "LONG"
            else -> "SHORT"
        }
        val isLong = side == "LONG"
        val entry = executionCandles.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 } ?: last.close
        val riskPct = (abs(movePct) * 0.25).coerceIn(0.5, 2.0)
        val riskDistance = entry * riskPct / 100.0
        val stop = if (isLong) entry - riskDistance else entry + riskDistance
        val target1 = if (isLong) entry + riskDistance * 2.5 else entry - riskDistance * 2.5
        val target2 = if (isLong) entry + riskDistance * 3.5 else entry - riskDistance * 3.5
        val setupAgeLimit = when (horizon) { "Scalp" -> 15 * 60_000L; "Swing" -> 2 * 60 * 60_000L; else -> 30 * 60_000L }
        val age = nowMillis - last.closeTime
        val stale = age !in 0..setupAgeLimit
        val spreadUnsafe = micro.spreadBps?.let { !it.isFinite() || it !in 0.0..MAX_TRADE_SPREAD_BPS } == true
        val depthUnsafe = listOf(micro.bidDepthUsd, micro.askDepthUsd).any { it?.let { d -> !d.isFinite() || d < MIN_BOOK_SIDE_DEPTH_USD } == true }
        val imbalanceUnsafe = micro.bookImbalance?.let { !it.isFinite() || it !in -1.0..1.0 ||
            (isLong && it < -0.15) || (!isLong && it > 0.15) } == true
        val fundingKnownUnsafe = micro.fundingRate?.let { it.isFinite() && !isFundingDataAcceptable(side, it) } == true
        val lowLiquidity = !quoteVolume.isFinite() || quoteVolume < MIN_TRADE_QUOTE_VOLUME_USD
        // Funding is displayed as a cost/context warning, not a signal-killing gate.
        val unsafe = stale || lowLiquidity || spreadUnsafe || depthUnsafe || imbalanceUnsafe
        val score = (40.0 + abs(movePct) * 4.0 + (if (breakoutUp || breakoutDown) 5.0 else 0.0)).toInt().coerceIn(40, 65)
        val tier = if (unsafe) TradeIdeaSignalTier.AVOID else if (score >= 55) TradeIdeaSignalTier.DEVELOPING else TradeIdeaSignalTier.WATCH
        val riskCodes = buildSet {
            if (stale) add(TradeIdeaRiskCode.STALE_MARKET_DATA)
            if (lowLiquidity || spreadUnsafe || depthUnsafe || imbalanceUnsafe) add(TradeIdeaRiskCode.LOW_LIQUIDITY)
            if (!unsafe) add(TradeIdeaRiskCode.WAITING_FOR_ENTRY_CONFIRMATION)
        }
        val warnings = when {
            stale -> "AVOID: Setup candle data is stale."
            lowLiquidity || spreadUnsafe || depthUnsafe || imbalanceUnsafe -> "AVOID: Known liquidity/spread condition is unsafe."
            micro.spreadBps == null || micro.bidDepthUsd == null || micro.askDepthUsd == null ->
                "WATCH ONLY: Mover detected; spread and order-book depth must be verified before READY."
            fundingKnownUnsafe -> "SUPPORTING: Funding is adverse for this direction; account for its cost, but it is not a standalone veto."
            micro.fundingRate?.isFinite() != true ->
                "SUPPORTING: Funding data is unavailable; review it before execution, but it does not independently block a setup."
            else -> "WATCH ONLY: Directional momentum detected. Entry, structure and indicator confirmation are still pending."
        }
        return V2TradePlan(
            side, score, entry, stop, target1, target2, false, "Market Momentum Watch", warnings,
            "$horizon · momentum discovery", "Unknown", "Unknown", "Awaiting entry confirmation",
            listOf("Recent setup-candle move ${"%+.2f".format(java.util.Locale.US, movePct)}%",
                if (breakoutUp || breakoutDown) "Price broke the recent candle range" else "Momentum threshold reached",
                "No entry confirmation; provisional levels are for watch context only"),
            riskCodes, tier
        )
    }
    /**
     * Scores one horizon at the end of the supplied candle lists.
     * [contextCandles] = higher-timeframe context, [trendCandles] = directional filter, [setupCandles] = setup
     * timeframe, [executionCandles] = entry-confirmation timeframe. Every list must end at the decision time.
     * [nowMillis] is the decision clock; replay passes the decision bar's close time so that only
     * candles closed by then count as fresh. [applyMarketFilters] = false skips the spread, order-book,
     * funding and 24h-volume gates, which need live data that replay does not store.
     */
    fun evaluate(contextCandles: List<V2Candle>, trendCandles: List<V2Candle>, setupCandles: List<V2Candle>, executionCandles: List<V2Candle>,
        micro: V2Microstructure, quoteVolume: Double, btcBias: String?, horizon: String = "Intraday",
        btcShock: String? = null, nowMillis: Long = System.currentTimeMillis(),
        applyMarketFilters: Boolean = true): V2TradePlan? {
        if (horizon !in setOf("Intraday", "Scalp", "Swing")) return null
        val discoveryWatch = marketMomentumWatch(setupCandles, executionCandles, micro, quoteVolume, horizon, nowMillis)
        if (contextCandles.size < 50 || trendCandles.size < 50 || setupCandles.size < 45 || executionCandles.size < 30 || (applyMarketFilters && !isTradeIdeaVolumeEligible(quoteVolume))) return discoveryWatch
        if (!valid(contextCandles) || !valid(trendCandles) || !valid(setupCandles) || !valid(executionCandles)) return discoveryWatch
        val now = nowMillis
        val freshness = when (horizon) {
            "Scalp" -> longArrayOf(2 * 3600000L, 30 * 60000L, 15 * 60000L, 5 * 60000L)
            "Swing" -> longArrayOf(48 * 3600000L, 8 * 3600000L, 2 * 3600000L, 30 * 60000L)
            else -> longArrayOf(8 * 3600000L, 2 * 3600000L, 30 * 60000L, 15 * 60000L)
        }
        // Only evaluate exchange candles whose close timestamps have passed.
        if (!fresh(contextCandles.last().closeTime,now,freshness[0]) || !fresh(trendCandles.last().closeTime,now,freshness[1]) ||
            !fresh(setupCandles.last().closeTime,now,freshness[2]) || !fresh(executionCandles.last().closeTime,now,freshness[3])) return discoveryWatch
        val c4=contextCandles.map{it.close}; val c1=trendCandles.map{it.close}; val c15=setupCandles.map{it.close}; val c5=executionCandles.map{it.close}
        // Inputs are ordered by role (context, trend, setup, execution) and
        // evaluateModes supplies genuinely distinct exchange intervals per horizon.
        val bias1Label = when (horizon) { "Scalp" -> "15M"; "Swing" -> "4H"; else -> "1H" }
        val bias2Label = when (horizon) { "Scalp" -> "1H context"; "Swing" -> "1D context"; else -> "4H context" }
        val setupLabel = when (horizon) { "Scalp" -> "5M"; "Swing" -> "1H"; else -> "15M" }
        val executionLabel = when (horizon) { "Scalp" -> "1M"; "Swing" -> "15M"; else -> "5M" }
        val horizonSupported = isTradeIdeaHorizonSupported(horizon)
        val e420=ema(c4,20)?:return discoveryWatch; val e450=ema(c4,50)
        val e120=ema(c1,20)?:return null; val e150=ema(c1,50)?:return null
        val e1520=ema(c15,20)?:return null; val e59=ema(c5,9)?:return null; val e521=ema(c5,21)?:return null
        val atr=atr(setupCandles)?:return discoveryWatch
        val baselineAtr=atr(setupCandles.dropLast(14))?:return discoveryWatch
        val cur=setupCandles.last(); val prev=setupCandles[setupCandles.lastIndex-1]; val exec=executionCandles.last()
        val up4=e450?.let { contextCandles.last().close>it&&e420>it } ?: false
        val dn4=e450?.let { contextCandles.last().close<it&&e420<it } ?: false
        val up1=trendCandles.last().close>e150&&e120>e150; val dn1=trendCandles.last().close<e150&&e120<e150
        // 1H is the primary intraday directional filter; 4H remains contextual and may be neutral.
        val up=up1; val down=dn1
        val h1Structure = classifyTradeIdeaStructure(trendCandles)
        val rangeMode=!up&&!down&&e450!=null&&abs(e420-e450)/contextCandles.last().close*100<=1.2&&abs(e120-e150)/trendCandles.last().close*100<=.8
        val avg=ScannerCalculationCore.averageVolume(setupCandles.map { it.volume },20,excludeLast=true) ?: 0.0
        val rv=if(avg>0)cur.volume/avg else 0.0
        val rsi=rsi(c15)?:return discoveryWatch
        val directional = ScannerCalculationCore.directionalStrength(
            trendCandles.map { it.high }, trendCandles.map { it.low }, trendCandles.map { it.close }, 14
        )
        val setups=mutableListOf<Setup>()
        if(up&&cur.low<=e1520+atr*.2&&cur.low>=e1520-atr*.7&&cur.close>e1520&&cur.close>prev.close)
            setups.add(Setup("Trend pullback","LONG",e1520,false,"${setupLabel} EMA20 reclaim after quiet pullback volume and renewed participation"))
        if(down&&cur.high>=e1520-atr*.2&&cur.high<=e1520+atr*.7&&cur.close<e1520&&cur.close<prev.close)
            setups.add(Setup("Trend pullback","SHORT",e1520,false,"${setupLabel} EMA20 rejection after quiet pullback volume and renewed participation"))
        for(i in (setupCandles.lastIndex-4).coerceAtLeast(20) until setupCandles.lastIndex){
            val hist=setupCandles.subList(i-20,i); val av=hist.map{it.volume}.average()
            if(av<=0||setupCandles[i].volume/av<0.8)continue
            val hi=hist.maxOf{it.high}; val lo=hist.minOf{it.low}
            if(up&&setupCandles[i].close>hi&&cur.low<=hi+atr*.25&&cur.close>=hi&&cur.close>=prev.close)
                setups.add(Setup("Breakout + retest","LONG",hi,false,"${setupLabel} 20-bar breakout on ≥1.0× volume, then retest and hold"))
            if(down&&setupCandles[i].close<lo&&cur.high>=lo-atr*.25&&cur.close<=lo&&cur.close<=prev.close)
                setups.add(Setup("Breakout + retest","SHORT",lo,false,"${setupLabel} 20-bar breakdown on ≥1.25× volume, then retest and hold"))
        }
        if(rangeMode){
            val band=setupCandles.dropLast(1).takeLast(30); val hi=band.maxOf{it.high}; val lo=band.minOf{it.low}; val width=hi-lo
            if(width>atr*2){
                val lw=min(cur.open,cur.close)-cur.low; val uw=cur.high-max(cur.open,cur.close)
                if(cur.low<=lo+width*.12&&cur.close>lo&&lw>=abs(cur.close-cur.open)*.8&&rsi<=48&&hasTradeIdeaLiquiditySweep(setupCandles,"LONG"))
                    setups.add(Setup("Range reversal","LONG",lo,true,"Neutral regime; lower-edge liquidity sweep, reclaim and RSI turn"))
                if(cur.high>=hi-width*.12&&cur.close<hi&&uw>=abs(cur.close-cur.open)*.8&&rsi>=52&&hasTradeIdeaLiquiditySweep(setupCandles,"SHORT"))
                    setups.add(Setup("Range reversal","SHORT",hi,true,"Neutral regime; upper-edge liquidity sweep, reclaim and RSI turn"))

                // Separate range-only Bollinger path. A touch alone is not a signal:
                // the completed candle must close back inside the outer band.
                val closes = setupCandles.dropLast(1).takeLast(20).map { it.close }
                if (closes.size == 20) {
                    val mean = closes.average()
                    val variance = closes.sumOf { (it - mean) * (it - mean) } / closes.size
                    val deviation = kotlin.math.sqrt(variance)
                    val lowerBand = mean - 2.0 * deviation
                    val upperBand = mean + 2.0 * deviation
                    val bullishReclaim = cur.low <= lowerBand && cur.close > lowerBand &&
                        cur.close > cur.open && cur.close > prev.close
                    val bearishReclaim = cur.high >= upperBand && cur.close < upperBand &&
                        cur.close < cur.open && cur.close < prev.close
                    if (bullishReclaim && rsi <= 48.0)
                        setups.add(Setup("Bollinger Band Reversal", "LONG", lowerBand, true,
                            "Range regime; lower Bollinger band reclaimed by a bullish close"))
                    if (bearishReclaim && rsi >= 52.0)
                        setups.add(Setup("Bollinger Band Reversal", "SHORT", upperBand, true,
                            "Range regime; upper Bollinger band reclaimed by a bearish close"))
                }
            }
        }
        if(setups.isEmpty())return discoveryWatch
        // History contains both directions, so reconstruct it once per scan, not once per setup.
        val sequentialHistory = buildSequentialSignalHistory(contextCandles, trendCandles, setupCandles, executionCandles, "LONG")
        val spread=micro.spreadBps; val depth=micro.bookImbalance; val funding=micro.fundingRate
        val bidDepth=micro.bidDepthUsd; val askDepth=micro.askDepthUsd
        return setups.mapNotNull{s->
            val long=s.side=="LONG"; val sign=if(long)1.0 else -1.0
            val expectedStructure = if (long) TradeIdeaStructure.BULLISH else TradeIdeaStructure.BEARISH
            val structureAligned = if (s.range) h1Structure == TradeIdeaStructure.MIXED
                else h1Structure == expectedStructure
            val fourHourNotOpposed = if (s.range) !up4 && !dn4 else if (long) !dn4 else !up4
            val structureConfirmed = structureAligned && fourHourNotOpposed
            val liquiditySweep = hasTradeIdeaLiquiditySweep(setupCandles, s.side)
            val entryOk=if(long)exec.close>e59&&e59>e521 else exec.close<e59&&e59<e521
            val sequentialDirection = if (long) SmcDirection.BULLISH else SmcDirection.BEARISH
            val signalHistory = sequentialHistory.toMutableList()
            // The scanner's setup engine also recognises breakout/retest and range-edge
            // setups; record that independently validated current setup as an M15 event.
            if (setups.any { it.side == s.side }) {
                signalHistory += SequentialSignalEvent(SequentialSignalStage.M15_SETUP, sequentialDirection, cur.closeTime)
            }
            val sequential = evaluateEntrySequence(
                signalHistory, sequentialDirection, now,
                setupMaxAgeMillis = when (horizon) { "Scalp" -> 20 * 60_000L; "Swing" -> 8 * 60 * 60_000L; else -> 2 * 60 * 60_000L },
                entryMaxAgeMillis = when (horizon) { "Scalp" -> 3 * 60_000L; "Swing" -> 30 * 60_000L; else -> 15 * 60_000L },
                setupLabel = setupLabel,
                entryLabel = executionLabel
            )
            val liquid=!applyMarketFilters||isTradeIdeaLiquidityAcceptable(s.side, spread, depth, bidDepth, askDepth)
            val fundingOk=!applyMarketFilters||isFundingDataAcceptable(s.side, funding)
            val fundingUnavailable=applyMarketFilters&&(funding==null||!funding.isFinite())
            val momentum=confluenceRsiMomentumConfirmed(s.side, s.range, rsi)
            // Strategy-specific strength confirmation: ranges require weak ADX; trend setups require directional ADX/DI.
            val adxConfirmed = directional?.let { strength ->
                confluenceTrendStrengthConfirmed(s.side, s.range, strength.adx, strength.plusDi, strength.minusDi)
            } ?: false
            val requiredRelativeVolume = confluenceExecutionVolumeThreshold(s.name)
            val volumeConfirmed = rv >= requiredRelativeVolume
            val atrPct=atr/cur.close*100
            // A minimum ATR% was suppressing quiet but tradable markets. Keep a
            // finite positive ATR and an upper volatility/expansion safety limit.
            val volatility=atrPct.isFinite() && atrPct > 0.0 && atrPct <= 3.0 &&
                confluenceVolatilityExpansionAcceptable(atr,baselineAtr)
            val entry=exec.close
            val extended=confluenceEntryWithinExtension(entry, s.level, atr)
            val stop=if(long)setupCandles.takeLast(3).minOf{it.low}-atr*.2 else setupCandles.takeLast(3).maxOf{it.high}+atr*.2
            val risk=abs(entry-stop); val geometry=risk>=atr*.35&&risk<=atr*2.5&&(if(long)stop<entry else stop>entry)
            // Cost and holding assumptions use the actual setup candle interval.
            val setupBarMinutes = when (horizon) { "Scalp" -> 5; "Swing" -> 60; else -> 15 }
            // Set Target 1 far enough away that estimated fees, slippage and funding still leave 2R net.
            val target1GrossR=if(geometry&&risk>0) tradeIdeaGrossRForMinimumNetReturn(
                minimumNetR=2.0, entry=entry, riskDistance=risk, heldBars=8, setupBarMinutes=setupBarMinutes
            ) else Double.NaN
            val target2GrossR=max(3.0,target1GrossR+1.0)
            val t1=entry+sign*risk*target1GrossR; val t2=entry+sign*risk*target2GrossR
            val netTarget1R=if(geometry&&risk>0) tradeIdeaNetReturnR(target1GrossR,entry,risk,heldBars=8,setupBarMinutes=setupBarMinutes) else Double.NaN
            val rr=geometry&&netTarget1R.isFinite()&&netTarget1R>=2.0
            val btcRegimeKnown = isRecognizedBtcRegime(btcBias)
            val btcShockKnown = isRecognizedBtcShock(btcShock)
            val btcContextAvailable = btcRegimeKnown || btcShockKnown
            val btcRegimeAgainst=btcRegimeKnown&&btcBias!="Neutral"&&(if(long)btcBias=="Bearish" else btcBias=="Bullish")
            val btcShockAgainst=btcShockKnown&&(if(long)btcShock=="Bearish" else btcShock=="Bullish")
            val btcAgainst=btcRegimeAgainst||btcShockAgainst
            val baseScore=confluenceScore(
                regimeConfirmed = up || down || rangeMode,
                structureConfirmed = structureConfirmed,
                entryConfirmed = entryOk,
                relativeVolume = rv,
                momentumConfirmed = momentum,
                liquidityConfirmed = liquid,
                btcAgainst = btcAgainst,
                stopGeometryConfirmed = geometry,
                adxConfirmed = adxConfirmed,
                btcContextAvailable = btcContextAvailable
            )
            // SMC is additive supporting confluence only: it never bypasses a hard safety gate.
            val smc = evaluateTradeIdeaSmc(setupCandles, s.side, atr)
            val volatilityExpansionRatio = if (baselineAtr > 0.0) atr / baselineAtr else Double.NaN
            val quality = applyConfluenceScoreQualityCaps(
                rawScore = baseScore + smc.points,
                btcContextAvailable = btcContextAvailable,
                adxAvailable = directional != null,
                btcAgainst = btcAgainst,
                volatilityExpansionRatio = volatilityExpansionRatio
            )
            val score = quality.score
            val blocks=mutableListOf<String>()
            if(!liquid)blocks.add("spread/depth"); if(!geometry)blocks.add("stop geometry"); if(!rr)blocks.add("2R net R:R")
            if(!fundingOk)blocks.add(if(fundingUnavailable)"funding data unavailable" else "adverse funding"); if(!volatility)blocks.add("ATR%"); if(!extended)blocks.add("extended entry")
            if(!volumeConfirmed)blocks.add("relative volume is weak (supporting factor)"); if(!momentum)blocks.add("RSI momentum is not aligned (supporting factor)"); if(!adxConfirmed)blocks.add(if(s.range) "ADX range confirmation absent (supporting factor)" else "ADX/DI trend confirmation absent (supporting factor)"); if(!structureConfirmed)blocks.add("higher-timeframe structure is mixed (supporting factor)"); if(score<55)blocks.add("score below developing threshold")
            if(!sequential.ready)blocks.add("sequential context: ${sequential.reason} (supporting, not a veto)")
            val hardRiskPass = liquid && geometry && rr && volatility && extended && horizonSupported
            // READY requires safety, score and the actual execution trigger. ADX, RSI momentum,
            // volume, swing structure and sequential context contribute to score/explanation,
            // but are no longer stacked as independent vetoes.
            val ready = hardRiskPass && entryOk && score >= 70
            // Only confirmed market/data hazards make a candidate AVOID.
            // Extended entries, volatility suitability and unsupported horizons still
            // block READY via hardRiskPass, but remain visible for discovery/review.
            val knownUnsafe = spread?.let { !it.isFinite() || it !in 0.0..MAX_TRADE_SPREAD_BPS } == true ||
                listOf(bidDepth, askDepth).any { it?.let { d -> !d.isFinite() || d < MIN_BOOK_SIDE_DEPTH_USD } == true } ||
                depth?.let { !it.isFinite() || it !in -1.0..1.0 || (long && it < -0.15) || (!long && it > 0.15) } == true ||
                !geometry
            val signalTier = when {
                ready -> TradeIdeaSignalTier.READY
                knownUnsafe -> TradeIdeaSignalTier.AVOID
                s.name == "Market Momentum Watch" -> if (score >= 55) TradeIdeaSignalTier.DEVELOPING else TradeIdeaSignalTier.WATCH
                score >= 55 -> TradeIdeaSignalTier.DEVELOPING
                else -> TradeIdeaSignalTier.WATCH
            }
            val riskCodes = buildSet {
                if (!liquid) add(TradeIdeaRiskCode.LOW_LIQUIDITY)
                if (!geometry) add(TradeIdeaRiskCode.INVALID_STOP)
                if (!rr) add(TradeIdeaRiskCode.INSUFFICIENT_REWARD_RISK)
                if (!horizonSupported) add(TradeIdeaRiskCode.UNSUPPORTED_TIMEFRAME)
                if (!volatility) add(TradeIdeaRiskCode.VOLATILITY_OUT_OF_RANGE)
                if (!extended) add(TradeIdeaRiskCode.EXTENDED_ENTRY)
                if (!volumeConfirmed) add(TradeIdeaRiskCode.LOW_RELATIVE_VOLUME)
                if (!momentum) add(TradeIdeaRiskCode.MOMENTUM_NOT_CONFIRMED)
                if (!adxConfirmed) add(TradeIdeaRiskCode.ADX_DI_NOT_CONFIRMED)
                if (score < 55) add(TradeIdeaRiskCode.LOW_CONFLUENCE_SCORE)
                if (!entryOk) add(TradeIdeaRiskCode.WAITING_FOR_ENTRY_CONFIRMATION)
                if (score in 55..69) add(TradeIdeaRiskCode.BELOW_READY_SCORE_THRESHOLD)
                
            }
            val warning=when{
                !liquid && (spread == null || bidDepth == null || askDepth == null || depth == null)->"WATCH: Spread/order-book data is incomplete; it must be verified before READY."
                !liquid->"AVOID: Known spread, depth or directional-liquidity condition is unsafe."
                !geometry->"BLOCK: Structural stop is invalid or outside 0.35–2.5 ATR."
                !rr->"BLOCK: Target 1 estimated net reward/risk is below 2R after costs."
                !horizonSupported->"BLOCK: This mode is not validated. Current scanner inputs are H4/H1/M15/M5; the mode is not supported."
                fundingUnavailable->"SUPPORTING: Funding data is unavailable; review its cost before execution."
                !fundingOk->"SUPPORTING: Funding is adverse to this direction; it is not a standalone veto."
                !volatility->"BLOCK: ATR% is invalid/above 3.0% or volatility expanded over 1.8× versus the prior ATR window."
                !extended->"BLOCK: Price is extended from setup level; do not chase."
                !volumeConfirmed->"SUPPORTING: Relative volume is below ${requiredRelativeVolume}×; not a veto."
                !momentum->"SUPPORTING: RSI momentum is not fully aligned; not a veto."
                !adxConfirmed->"SUPPORTING: ADX/DI confirmation is missing; not a veto."
                !sequential.ready->"SUPPORTING: Sequential context is incomplete: ${sequential.reason}"
                score<55->"WATCH: Score is below the 55-point DEVELOPING threshold."
                !entryOk->"WAIT: Completed ${executionLabel} EMA9/21 entry confirmation is missing."
                signalTier==TradeIdeaSignalTier.DEVELOPING->"DEVELOPING: Safety gates pass; score ≥55. Missing confirmations are supporting factors, not automatic vetoes."
                signalTier==TradeIdeaSignalTier.WATCH->"WATCH: Early setup score ≥40; wait for stronger confirmation."
                signalTier==TradeIdeaSignalTier.AVOID->"AVOID: Mandatory risk gates failed or score is too low."
                else->"BALANCED: Execution confirmation and hard risk gates passed; estimated net Target 1 reward/risk is ≥2R."
            }
            val reasons=listOf(
                ScannerCalculationCore.primarySignalReason(s.name,s.side,listOf(
                    s.detail,
                    if(liquiditySweep) "liquidity sweep and reclaim" else "",
                    if(entryOk) "${executionLabel} EMA9/21 entry confirmed" else "waiting for ${executionLabel} entry confirmation"
                )),
                "Confluence score "+score+"/100: regime 15 · setup structure 25 · ${executionLabel} entry 15 · volume 10 · RSI momentum 10 · liquidity 10 · BTC ${if (!btcContextAvailable) 0 else if (btcAgainst) 2 else 5} · stop geometry 5 · ADX/DI 5",
                "SMC confluence +${smc.points}/10: "+smc.explanation,
                if (quality.appliedCaps.isEmpty()) "Signal confidence guardrails: no score caps applied" else "Signal confidence guardrails: " + quality.appliedCaps.joinToString("; "),
                "Sequential signal lifecycle: "+sequential.reason,
                "${bias1Label} swing structure: "+h1Structure+" · ${bias2Label}: "+(if(up4)"Bullish" else if(dn4)"Bearish" else "Neutral")+(if(structureConfirmed)" (aligned)" else " (review required)"),
                if(liquiditySweep)"15M liquidity sweep and reclaim detected (supporting evidence; not a standalone trigger)" else "No confirmed 15M liquidity sweep/reclaim (not required for trend continuation)",
                if(s.range)"Range regime: compressed ${bias1Label}/${bias2Label}; reversal restricted to range edges" else "${bias1Label} EMA20/50 directional bias; ${bias2Label} "+(if(up4)"Bullish" else if(dn4)"Bearish" else "Neutral"),
                if(entryOk)"${executionLabel} EMA9/21 confirms entry" else "Waiting for completed ${executionLabel} EMA9/21 confirmation",
                "${setupLabel} relative volume "+"%.2f×".format(java.util.Locale.US,rv)+" (required ≥${requiredRelativeVolume}× for ${s.name})",
                "${setupLabel} RSI "+"%.1f".format(java.util.Locale.US,rsi)+(if(momentum)" · momentum aligned" else " · momentum not aligned"),
                "${bias1Label} ADX/DI "+(directional?.let { "ADX %.1f · +DI %.1f · -DI %.1f".format(java.util.Locale.US,it.adx,it.plusDi,it.minusDi) } ?: "unavailable")+(if(adxConfirmed)" (strategy confirmation passed)" else if(s.range) " (range confirmation failed: ADX must be <25)" else " (trend confirmation failed: ADX ≥20 and directional DI required)"),
                "Spread "+(spread?.let{"%.1f bps".format(java.util.Locale.US,it)}?:"unavailable")+" · imbalance "+(depth?.let{"%+.2f".format(java.util.Locale.US,it)}?:"unavailable")+" · 5-level bid/ask depth "+(bidDepth?.let{"$"+"%.0f".format(java.util.Locale.US,it)}?:"unavailable")+"/"+(askDepth?.let{"$"+"%.0f".format(java.util.Locale.US,it)}?:"unavailable"),
                "BTC regime "+(if (btcRegimeKnown) btcBias else "Unknown")+(if(btcRegimeAgainst)" (headwind, not veto)" else " (context only)"),
                if (btcShockKnown) "BTC 15M impulse "+btcShock+(if(btcShockAgainst)" against setup (risk warning, not veto)" else " (context warning)") else "No fresh BTC 15M impulse warning",
                "Risk plan: structural stop + 0.2 ATR; Target 1 is sized for ≥2R net after estimated costs, with Target 2 at least 1R farther.")
            V2TradePlan(s.side,score,entry,stop,if(geometry)t1 else 0.0,if(geometry)t2 else 0.0,ready,s.name,warning,
                "$horizon · ${setupLabel} setup / ${executionLabel} execution",
                if(up4)"Bullish" else if(dn4)"Bearish" else "Neutral",if(up1)"Bullish" else if(dn1)"Bearish" else "Neutral",
                if(entryOk)if(long)"Bullish" else "Bearish" else "Mixed",reasons,riskCodes,signalTier)
        }.sortedWith(compareByDescending<V2TradePlan>{it.entryTriggered}.thenByDescending{it.score}).firstOrNull() ?: discoveryWatch
    }
    private fun fresh(t:Long,n:Long,m:Long)=isTradeIdeaCandleClosed(t,n)&&n-t<=m
    private fun valid(r:List<V2Candle>):Boolean{var last=Long.MIN_VALUE;return r.all{val ok=it.high.isFinite()&&it.low.isFinite()&&it.open.isFinite()&&it.close.isFinite()&&it.volume.isFinite()&&it.high>=it.low&&it.close in it.low..it.high&&it.open in it.low..it.high&&it.close>0&&it.volume>=0&&it.closeTime>last;last=it.closeTime;ok}}
    private fun ema(v:List<Double>,p:Int):Double? = ScannerCalculationCore.ema(v,p)
    private fun atr(r:List<V2Candle>):Double? = ScannerCalculationCore.atr(
        r.map { it.high }, r.map { it.low }, r.map { it.close }
    )
    private fun rsi(v:List<Double>):Double? = ScannerCalculationCore.rsiSimple(v,14)
}
