package com.pockettape

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class PocketTab(val label: String) {
    RADAR("Radar"),
    SCAN("Scan"),
    ALERTS("Alerts"),
    SEEKER("Seeker"),
}

enum class AlertDirection(val label: String) {
    ABOVE("Above"),
    BELOW("Below"),
}

data class WatchlistItem(
    val symbol: String,
    val name: String,
    val mint: String,
    val category: String,
    val priceUsd: Double,
    val volume24hUsd: Double,
    val liquidityUsd: Double,
)

data class TrendingPool(
    val poolName: String,
    val mint: String,
    val dex: String,
    val priceUsd: Double,
    val priceChange24h: Double,
    val liquidityUsd: Double,
    val volume24hUsd: Double,
    val buys24h: Int,
    val sells24h: Int,
) {
    val buyRatioPct: Int
        get() {
            val total = buys24h + sells24h
            return if (total > 0) ((buys24h * 100.0) / total).toInt() else 50
        }
}

data class MarketFeed(
    val attribution: String,
    val timestamp: String,
    val watchlist: List<WatchlistItem>,
    val trending: List<TrendingPool>,
)

data class PoolInfo(
    val address: String,
    val name: String,
    val dex: String,
    val liquidityUsd: Double,
    val volume24hUsd: Double,
    val priceChange24h: Double,
    val buys24h: Int,
    val sells24h: Int,
    val buyRatioPct: Int,
)

data class TokenScanResult(
    val attribution: String,
    val timestamp: String,
    val mint: String,
    val name: String,
    val symbol: String,
    val priceUsd: Double,
    val priceChange24h: Double,
    val fdvUsd: Double,
    val volume24hUsd: Double,
    val topLiquidityUsd: Double,
    val poolAgeHours: Double?,
    val mintRevoked: Boolean,
    val freezeRevoked: Boolean,
    val decimals: Int,
    val supplyUi: Double,
    val score: Int,
    val verdict: String,
    val flags: List<String>,
    val pools: List<PoolInfo>,
)

data class WalletHolding(
    val symbol: String,
    val mint: String,
    val amount: Double,
    val priceUsd: Double,
    val valueUsd: Double,
)

data class WalletSummary(
    val attribution: String,
    val timestamp: String,
    val address: String,
    val solBalance: Double,
    val solPriceUsd: Double,
    val totalValueUsd: Double,
    val hasSeekerGenesisToken: Boolean,
    val holdings: List<WalletHolding>,
)

data class PriceAlert(
    val id: String,
    val symbol: String,
    val mint: String,
    val direction: AlertDirection,
    val targetPriceUsd: Double,
    val lastTriggeredPriceUsd: Double? = null,
)

object MintExtractor {
    private val BASE58_MINT_REGEX = Regex("[1-9A-HJ-NP-Za-km-z]{32,44}")
    private val SOLANA_PAY_SPL_REGEX = Regex("spl-token=([1-9A-HJ-NP-Za-km-z]{32,44})")

    /**
     * Extracts a valid Solana Base58 mint address from raw text, QR payloads
     * (`solana:<addr>?spl-token=<mint>`), Solscan URLs, DexScreener URLs, or Jupiter URLs.
     */
    fun extract(rawInput: String): String? {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return null

        // Prioritize explicit spl-token query parameter in Solana Pay QR payloads
        SOLANA_PAY_SPL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        // Strip known URL path prefixes and search for a Base58 token segment
        val segments = trimmed.split("/", "?", "&", "=", ":", " ", "\n", "\t")
        val candidate = segments.lastOrNull { seg ->
            seg.length in 32..44 && BASE58_MINT_REGEX.matches(seg)
        }
        if (candidate != null) return candidate

        return BASE58_MINT_REGEX.find(trimmed)?.value
    }
}

object AlertEvaluator {
    fun isTriggered(alert: PriceAlert, livePriceUsd: Double): Boolean {
        if (livePriceUsd <= 0.0) return false
        return when (alert.direction) {
            AlertDirection.ABOVE -> livePriceUsd >= alert.targetPriceUsd
            AlertDirection.BELOW -> livePriceUsd <= alert.targetPriceUsd
        }
    }
}

object Formatters {
    fun usd(value: Double): String {
        if (value <= 0.0) return "$0.00"
        return when {
            value >= 1_000_000_000.0 -> String.format(Locale.US, "$%.2fB", value / 1_000_000_000.0)
            value >= 1_000_000.0 -> String.format(Locale.US, "$%.2fM", value / 1_000_000.0)
            value >= 10_000.0 -> String.format(Locale.US, "$%.1fK", value / 1_000.0)
            value >= 1.0 -> String.format(Locale.US, "$%.2f", value)
            value >= 0.01 -> String.format(Locale.US, "$%.4f", value)
            else -> String.format(Locale.US, "$%.7f", value)
        }
    }

    fun pct(value: Double): String {
        val sign = if (value >= 0.0) "+" else ""
        return String.format(Locale.US, "%s%.2f%%", sign, value)
    }

    fun shortAddr(addr: String): String {
        return if (addr.length <= 12) addr else "${addr.take(5)}…${addr.takeLast(5)}"
    }
}

object PocketTapeParsers {
    fun parseMarketFeed(jsonText: String): MarketFeed {
        val root = JSONObject(jsonText)
        val watchlist = mutableListOf<WatchlistItem>()
        val wlArr = root.optJSONArray("watchlist") ?: JSONArray()
        for (i in 0 until wlArr.length()) {
            val o = wlArr.getJSONObject(i)
            watchlist.add(
                WatchlistItem(
                    symbol = o.optString("symbol", "SOL"),
                    name = o.optString("name", ""),
                    mint = o.optString("mint", ""),
                    category = o.optString("category", "Solana"),
                    priceUsd = o.optDouble("priceUsd", 0.0),
                    volume24hUsd = o.optDouble("volume24hUsd", 0.0),
                    liquidityUsd = o.optDouble("liquidityUsd", 0.0),
                )
            )
        }

        val trending = mutableListOf<TrendingPool>()
        val trArr = root.optJSONArray("trending") ?: JSONArray()
        for (i in 0 until trArr.length()) {
            val o = trArr.getJSONObject(i)
            trending.add(
                TrendingPool(
                    poolName = o.optString("poolName", "Pool"),
                    mint = o.optString("mint", ""),
                    dex = o.optString("dex", "solana"),
                    priceUsd = o.optDouble("priceUsd", 0.0),
                    priceChange24h = o.optDouble("priceChange24h", 0.0),
                    liquidityUsd = o.optDouble("liquidityUsd", 0.0),
                    volume24hUsd = o.optDouble("volume24hUsd", 0.0),
                    buys24h = o.optInt("buys24h", 0),
                    sells24h = o.optInt("sells24h", 0),
                )
            )
        }

        return MarketFeed(
            attribution = root.optString("attribution", "Powered by CoinGecko API"),
            timestamp = root.optString("timestamp", ""),
            watchlist = watchlist,
            trending = trending,
        )
    }

    fun parseTokenScan(jsonText: String): TokenScanResult {
        val root = JSONObject(jsonText)
        val tok = root.optJSONObject("token") ?: JSONObject()
        val sec = root.optJSONObject("security") ?: JSONObject()
        val assess = root.optJSONObject("assessment") ?: JSONObject()

        val flags = mutableListOf<String>()
        val flagsArr = assess.optJSONArray("flags") ?: JSONArray()
        for (i in 0 until flagsArr.length()) {
            flags.add(flagsArr.optString(i))
        }

        val pools = mutableListOf<PoolInfo>()
        val poolsArr = root.optJSONArray("pools") ?: JSONArray()
        for (i in 0 until poolsArr.length()) {
            val p = poolsArr.getJSONObject(i)
            pools.add(
                PoolInfo(
                    address = p.optString("address", ""),
                    name = p.optString("name", "Pool"),
                    dex = p.optString("dex", "solana"),
                    liquidityUsd = p.optDouble("liquidityUsd", 0.0),
                    volume24hUsd = p.optDouble("volume24hUsd", 0.0),
                    priceChange24h = p.optDouble("priceChange24h", 0.0),
                    buys24h = p.optInt("buys24h", 0),
                    sells24h = p.optInt("sells24h", 0),
                    buyRatioPct = p.optInt("buyRatioPct", 50),
                )
            )
        }

        val ageObj = root.opt("poolAgeHours")
        val poolAge = if (ageObj is Number) ageObj.toDouble() else null

        return TokenScanResult(
            attribution = root.optString("attribution", "Powered by CoinGecko API"),
            timestamp = root.optString("timestamp", ""),
            mint = tok.optString("mint", ""),
            name = tok.optString("name", "Unknown Token"),
            symbol = tok.optString("symbol", "TOKEN"),
            priceUsd = tok.optDouble("priceUsd", 0.0),
            priceChange24h = tok.optDouble("priceChange24h", 0.0),
            fdvUsd = tok.optDouble("fdvUsd", 0.0),
            volume24hUsd = tok.optDouble("volume24hUsd", 0.0),
            topLiquidityUsd = root.optDouble("topLiquidityUsd", 0.0),
            poolAgeHours = poolAge,
            mintRevoked = sec.optBoolean("mintRevoked", false),
            freezeRevoked = sec.optBoolean("freezeRevoked", false),
            decimals = sec.optInt("decimals", 0),
            supplyUi = sec.optDouble("supplyUi", 0.0),
            score = assess.optInt("score", 50),
            verdict = assess.optString("verdict", "CAUTION"),
            flags = flags,
            pools = pools,
        )
    }

    fun parseWalletSummary(jsonText: String): WalletSummary {
        val root = JSONObject(jsonText)
        val holdings = mutableListOf<WalletHolding>()
        val hArr = root.optJSONArray("holdings") ?: JSONArray()
        for (i in 0 until hArr.length()) {
            val h = hArr.getJSONObject(i)
            holdings.add(
                WalletHolding(
                    symbol = h.optString("symbol", "SPL"),
                    mint = h.optString("mint", ""),
                    amount = h.optDouble("amount", 0.0),
                    priceUsd = h.optDouble("priceUsd", 0.0),
                    valueUsd = h.optDouble("valueUsd", 0.0),
                )
            )
        }
        return WalletSummary(
            attribution = root.optString("attribution", "Powered by CoinGecko API"),
            timestamp = root.optString("timestamp", ""),
            address = root.optString("address", ""),
            solBalance = root.optDouble("solBalance", 0.0),
            solPriceUsd = root.optDouble("solPriceUsd", 0.0),
            totalValueUsd = root.optDouble("totalValueUsd", 0.0),
            hasSeekerGenesisToken = root.optBoolean("hasSeekerGenesisToken", false),
            holdings = holdings,
        )
    }
}
