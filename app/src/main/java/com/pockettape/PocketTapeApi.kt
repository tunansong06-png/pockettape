package com.pockettape

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/**
 * Zero-API-key HTTP client for PocketTape.
 * Routes through our Cloudflare Edge Proxy (which holds optional server-side CoinGecko credentials
 * and performs Solana Mainnet RPC authority + Seeker Genesis Token checks), with automatic
 * device-IP fallback to CoinGecko's keyless public Onchain API (GeckoTerminal v2) so live prices
 * and DEX pools always render reliably without bundling any API key inside the APK.
 */
object PocketTapeApi {
    const val BASE_URL = "https://pockettape-api.pages.dev"
    private const val GECKO_PUBLIC = "https://api.geckoterminal.com/api/v2"

    private val FEATURED_MINTS = listOf(
        Triple("SOL", "Wrapped SOL", "So11111111111111111111111111111111111111112") to "Major",
        Triple("JUP", "Jupiter", "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN") to "DeFi",
        Triple("JTO", "Jito", "jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL") to "Staking",
        Triple("PYTH", "Pyth Network", "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3") to "Oracle",
        Triple("RAY", "Raydium", "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R") to "DEX",
        Triple("BONK", "Bonk", "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263") to "Meme",
        Triple("USDY", "Ondo US Dollar Yield (RWA)", "A1KLoBrKBde8Ty9qtNQUtq3C2ortoC3u7twggz7sEto6") to "RWA",
    )

    suspend fun fetchMarketFeed(): MarketFeed = withContext(Dispatchers.IO) {
        val proxyFeed = runCatching {
            PocketTapeParsers.parseMarketFeed(getJson("$BASE_URL/api/trending"))
        }.getOrNull()

        val proxyHasPrices = proxyFeed != null &&
            proxyFeed.watchlist.any { it.priceUsd > 0.0 } &&
            proxyFeed.trending.isNotEmpty()
        if (proxyHasPrices) return@withContext proxyFeed!!

        // Fallback to keyless public CoinGecko Onchain (GeckoTerminal) from device IP
        val mintCsv = FEATURED_MINTS.joinToString(",") { it.first.third }
        val multiJson = runCatching {
            JSONObject(getJson("$GECKO_PUBLIC/networks/solana/tokens/multi/$mintCsv"))
        }.getOrNull()
        val trendJson = runCatching {
            JSONObject(getJson("$GECKO_PUBLIC/networks/solana/trending_pools?page=1"))
        }.getOrNull()

        val liveMap = mutableMapOf<String, Triple<Double, Double, Double>>()
        val dataArr = multiJson?.optJSONArray("data") ?: JSONArray()
        for (i in 0 until dataArr.length()) {
            val a = dataArr.getJSONObject(i).optJSONObject("attributes") ?: continue
            val addr = a.optString("address", "")
            val price = a.optString("price_usd", "0").toDoubleOrNull() ?: 0.0
            val vol = a.optJSONObject("volume_usd")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0
            val liq = a.optString("total_reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
            if (addr.isNotBlank()) liveMap[addr] = Triple(price, vol, liq)
        }

        val watchlist = FEATURED_MINTS.map { (info, cat) ->
            val (price, vol, liq) = liveMap[info.third] ?: Triple(0.0, 0.0, 0.0)
            WatchlistItem(
                symbol = info.first,
                name = info.second,
                mint = info.third,
                category = cat,
                priceUsd = price,
                volume24hUsd = vol,
                liquidityUsd = liq,
            )
        }

        val trending = mutableListOf<TrendingPool>()
        val trArr = trendJson?.optJSONArray("data") ?: JSONArray()
        for (i in 0 until minOf(12, trArr.length())) {
            val p = trArr.getJSONObject(i)
            val a = p.optJSONObject("attributes") ?: continue
            val baseId = p.optJSONObject("relationships")
                ?.optJSONObject("base_token")
                ?.optJSONObject("data")
                ?.optString("id", "")
                .orEmpty()
            val dex = p.optJSONObject("relationships")
                ?.optJSONObject("dex")
                ?.optJSONObject("data")
                ?.optString("id", "solana")
                .orEmpty()
            val h24Tx = a.optJSONObject("transactions")?.optJSONObject("h24")
            trending.add(
                TrendingPool(
                    poolName = a.optString("name", "Solana Pool"),
                    mint = baseId.removePrefix("solana_"),
                    dex = dex,
                    priceUsd = a.optString("base_token_price_usd", "0").toDoubleOrNull() ?: 0.0,
                    priceChange24h = a.optJSONObject("price_change_percentage")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0,
                    liquidityUsd = a.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0,
                    volume24hUsd = a.optJSONObject("volume_usd")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0,
                    buys24h = h24Tx?.optInt("buys", 0) ?: 0,
                    sells24h = h24Tx?.optInt("sells", 0) ?: 0,
                )
            )
        }

        MarketFeed(
            attribution = "Market & DEX pool data powered by CoinGecko API",
            timestamp = Instant.now().toString(),
            watchlist = watchlist,
            trending = trending,
        )
    }

    suspend fun scanToken(mint: String): TokenScanResult = withContext(Dispatchers.IO) {
        val cleanMint = mint.trim()
        val encoded = URLEncoder.encode(cleanMint, "UTF-8")
        val proxyScan = runCatching {
            PocketTapeParsers.parseTokenScan(getJson("$BASE_URL/api/token?mint=$encoded"))
        }.getOrNull()

        if (proxyScan != null && proxyScan.priceUsd > 0.0 && proxyScan.pools.isNotEmpty()) {
            return@withContext proxyScan
        }

        // Enrich live Solana RPC security flags from proxy with direct CoinGecko Onchain token & pool data
        val geckoRoot = JSONObject(getJson("$GECKO_PUBLIC/networks/solana/tokens/$encoded?include=top_pools"))
        val attrs = geckoRoot.optJSONObject("data")?.optJSONObject("attributes") ?: JSONObject()
        val included = geckoRoot.optJSONArray("included") ?: JSONArray()

        val pools = mutableListOf<PoolInfo>()
        var oldestCreatedAt: String? = null
        for (i in 0 until included.length()) {
            val item = included.getJSONObject(i)
            if (item.optString("type") != "pool") continue
            val a = item.optJSONObject("attributes") ?: continue
            val h24Tx = a.optJSONObject("transactions")?.optJSONObject("h24")
            val buys = h24Tx?.optInt("buys", 0) ?: 0
            val sells = h24Tx?.optInt("sells", 0) ?: 0
            val total = buys + sells
            if (oldestCreatedAt == null) {
                oldestCreatedAt = a.optString("pool_created_at", "").takeIf { it.isNotBlank() }
            }
            pools.add(
                PoolInfo(
                    address = a.optString("address", ""),
                    name = a.optString("name", "Solana Pool"),
                    dex = item.optJSONObject("relationships")?.optJSONObject("dex")?.optJSONObject("data")?.optString("id", "solana") ?: "solana",
                    liquidityUsd = a.optString("reserve_in_usd", "0").toDoubleOrNull() ?: 0.0,
                    volume24hUsd = a.optJSONObject("volume_usd")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0,
                    priceChange24h = a.optJSONObject("price_change_percentage")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0,
                    buys24h = buys,
                    sells24h = sells,
                    buyRatioPct = if (total > 0) ((buys * 100.0) / total).toInt() else 50,
                )
            )
            if (pools.size >= 5) break
        }

        val priceUsd = attrs.optString("price_usd", "0").toDoubleOrNull() ?: 0.0
        val fdvUsd = attrs.optString("fdv_usd", "0").toDoubleOrNull() ?: 0.0
        val vol24h = attrs.optJSONObject("volume_usd")?.optString("h24", "0")?.toDoubleOrNull() ?: 0.0
        val totalReserve = attrs.optString("total_reserve_in_usd", "0").toDoubleOrNull() ?: 0.0
        val topLiq = maxOf(totalReserve, pools.maxOfOrNull { it.liquidityUsd } ?: 0.0)
        val change24h = pools.firstOrNull()?.priceChange24h ?: 0.0
        val ageHours = oldestCreatedAt?.let { ts ->
            runCatching {
                val ms = Instant.now().toEpochMilli() - Instant.parse(ts).toEpochMilli()
                maxOf(0.0, ms / 3_600_000.0)
            }.getOrNull()
        }

        var mintRevoked = proxyScan?.mintRevoked ?: false
        var freezeRevoked = proxyScan?.freezeRevoked ?: false
        var decimals = proxyScan?.decimals ?: 0
        var supplyUi = proxyScan?.supplyUi ?: 0.0
        if (proxyScan == null || (decimals == 0 && supplyUi == 0.0)) {
            runCatching {
                val rpcPayload = """{"jsonrpc":"2.0","id":1,"method":"getAccountInfo","params":["$cleanMint",{"encoding":"jsonParsed"}]}"""
                val rpcJson = JSONObject(postJson("https://solana-rpc.publicnode.com", rpcPayload))
                val info = rpcJson.optJSONObject("result")
                    ?.optJSONObject("value")
                    ?.optJSONObject("data")
                    ?.optJSONObject("parsed")
                    ?.optJSONObject("info")
                if (info != null) {
                    mintRevoked = info.isNull("mintAuthority")
                    freezeRevoked = info.isNull("freezeAuthority")
                    decimals = info.optInt("decimals", 0)
                    val rawSup = info.optString("supply", "0").toDoubleOrNull() ?: 0.0
                    supplyUi = if (decimals > 0) rawSup / Math.pow(10.0, decimals.toDouble()) else rawSup
                }
            }
        }
        var score = 100
        val flags = mutableListOf<String>()
        if (mintRevoked) {
            flags.add("Mint authority revoked on Solana mainnet")
        } else {
            score -= 30
            flags.add("Mint authority active or unverified (supply inflation risk)")
        }
        if (freezeRevoked) {
            flags.add("Freeze authority revoked")
        } else {
            score -= 25
            flags.add("Freeze authority active or unverified")
        }
        when {
            topLiq < 10_000.0 -> {
                score -= 30
                flags.add("Thin DEX liquidity (${Formatters.usd(topLiq)} < $10K)")
            }
            topLiq < 100_000.0 -> {
                score -= 12
                flags.add("Moderate DEX liquidity (${Formatters.usd(topLiq)})")
            }
            else -> flags.add("Deep Solana DEX liquidity (${Formatters.usd(topLiq)})")
        }
        if (ageHours != null && ageHours < 24.0) {
            score -= 15
            flags.add("Young pool (${ageHours.toInt()}h old)")
        }
        pools.firstOrNull()?.let { tp ->
            if (tp.sells24h > tp.buys24h * 1.6 && tp.sells24h > 20) {
                score -= 10
                flags.add("Heavy 24h sell pressure (${tp.buys24h} buys vs ${tp.sells24h} sells)")
            }
        }
        score = score.coerceIn(0, 100)
        val verdict = when {
            score >= 75 -> "LOW RISK"
            score >= 45 -> "CAUTION"
            else -> "HIGH RISK"
        }

        TokenScanResult(
            attribution = "Market & pool data powered by CoinGecko API; authority state verified live on Solana Mainnet RPC",
            timestamp = Instant.now().toString(),
            mint = cleanMint,
            name = attrs.optString("name", proxyScan?.name ?: "Solana Token"),
            symbol = attrs.optString("symbol", proxyScan?.symbol ?: cleanMint.take(5)),
            priceUsd = priceUsd,
            priceChange24h = change24h,
            fdvUsd = fdvUsd,
            volume24hUsd = vol24h,
            topLiquidityUsd = topLiq,
            poolAgeHours = ageHours,
            mintRevoked = mintRevoked,
            freezeRevoked = freezeRevoked,
            decimals = decimals,
            supplyUi = supplyUi,
            score = score,
            verdict = verdict,
            flags = flags,
            pools = pools,
        )
    }

    suspend fun fetchWalletSummary(address: String): WalletSummary = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(address.trim(), "UTF-8")
        val summary = PocketTapeParsers.parseWalletSummary(getJson("$BASE_URL/api/wallet-summary?address=$encoded"))
        if (summary.solPriceUsd > 0.0) return@withContext summary

        // Enrich wallet holdings with keyless public CoinGecko Onchain prices if edge IP was rate-limited
        val mints = summary.holdings.map { it.mint }.distinct().take(15)
        if (mints.isEmpty()) return@withContext summary
        val priceRoot = runCatching {
            JSONObject(getJson("$GECKO_PUBLIC/simple/networks/solana/token_price/${mints.joinToString(",")}"))
        }.getOrNull()
        val prices = priceRoot?.optJSONObject("data")?.optJSONObject("attributes")?.optJSONObject("token_prices")
            ?: return@withContext summary

        val enriched = summary.holdings.map { h ->
            val p = prices.optString(h.mint, "0").toDoubleOrNull() ?: h.priceUsd
            h.copy(priceUsd = p, valueUsd = h.amount * p)
        }.sortedByDescending { it.valueUsd }
        val solPrice = prices.optString("So11111111111111111111111111111111111111112", "0").toDoubleOrNull() ?: summary.solPriceUsd
        summary.copy(
            solPriceUsd = solPrice,
            totalValueUsd = enriched.sumOf { it.valueUsd },
            holdings = enriched,
        )
    }

    internal fun postJson(urlString: String, payload: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "PocketTape-Android/1.0")
        }
        return try {
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { s ->
                BufferedReader(InputStreamReader(s)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("HTTP $code: ${body.take(160)}")
            body
        } finally {
            conn.disconnect()
        }
    }

    internal fun getJson(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty(
                "Accept",
                if (urlString.contains("geckoterminal")) "application/json;version=20230302" else "application/json",
            )
            setRequestProperty("User-Agent", "PocketTape-Android/1.0")
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { s ->
                BufferedReader(InputStreamReader(s)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${body.take(180)}")
            }
            body
        } finally {
            conn.disconnect()
        }
    }
}
