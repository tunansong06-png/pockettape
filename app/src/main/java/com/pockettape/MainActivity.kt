package com.pockettape

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.pockettape.ui.theme.PockettapeTheme
import com.solanamobile.seekerconnect.compose.SeekerConnectButton
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

private val BgDark = Color(0xFF070B14)
private val CardDark = Color(0xFF111827)
private val BorderDark = Color(0xFF1F2937)
private val SolanaMint = Color(0xFF14F195)
private val SolanaPurple = Color(0xFF9945FF)
private val TextPrimary = Color(0xFFF3F4F6)
private val TextMuted = Color(0xFF9CA3AF)
private val DangerRed = Color(0xFFF87171)
private val WarnAmber = Color(0xFFFBBF24)

class MainActivity : ComponentActivity() {
    private var activeViewModel: MainViewModel? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val qrScanLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val raw = res.data?.getStringExtra("SCAN_RESULT")
                ?: res.data?.dataString
            if (!raw.isNullOrBlank()) {
                activeViewModel?.openMintFromDeepLink(raw)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val initialMint = intent?.getStringExtra(PriceAlertReceiver.EXTRA_MINT)

        setContent {
            PockettapeTheme(darkTheme = true, dynamicColor = false) {
                val vm: MainViewModel = viewModel()
                activeViewModel = vm
                if (!initialMint.isNullOrBlank()) {
                    remember(initialMint) {
                        vm.openMintFromDeepLink(initialMint)
                        true
                    }
                }
                val state by vm.uiState.collectAsStateWithLifecycle()

                PocketTapeApp(
                    state = state,
                    onSelectTab = vm::selectTab,
                    onRefreshRadar = vm::refreshRadar,
                    onScanInputChanged = vm::updateScanInput,
                    onRunScan = { vm.scanMint(it) },
                    onLaunchQrScanner = { launchQrScanner(vm) },
                    onConnectWallet = { vm.connect(this) },
                    onDisconnectWallet = vm::disconnect,
                    onRefreshWallet = { vm.refreshWalletSummary() },
                    onSignRiskAttestation = { scan -> vm.signRiskAttestation(this, scan) },
                    onSignCustomMessage = { msg -> vm.signMessage(this, msg) },
                    onAddAlert = vm::addAlert,
                    onDeleteAlert = vm::deleteAlert,
                    onCheckAlertsNow = vm::checkAlertsNow,
                )
                SeekerConnectDialogs(vm.dialogs)
            }
        }
    }

    private fun launchQrScanner(vm: MainViewModel) {
        val zxingIntent = Intent("com.google.zxing.client.android.SCAN").apply {
            putExtra("SCAN_MODE", "QR_CODE_MODE")
        }
        val canHandle = zxingIntent.resolveActivity(packageManager) != null
        if (canHandle) {
            qrScanLauncher.launch(zxingIntent)
        } else {
            // Fallback: read Solana mint / URL from Android clipboard when no QR scanner app is present
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            val extracted = MintExtractor.extract(clipText)
            if (extracted != null) {
                vm.openMintFromDeepLink(extracted)
            } else {
                vm.updateScanInput("Copy a Solana mint or Solscan URL to clipboard, or tap a preset token below.")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PocketTapeApp(
    state: PocketTapeUiState,
    onSelectTab: (PocketTab) -> Unit,
    onRefreshRadar: () -> Unit,
    onScanInputChanged: (String) -> Unit,
    onRunScan: (String) -> Unit,
    onLaunchQrScanner: () -> Unit,
    onConnectWallet: () -> Unit,
    onDisconnectWallet: () -> Unit,
    onRefreshWallet: () -> Unit,
    onSignRiskAttestation: (TokenScanResult) -> Unit,
    onSignCustomMessage: (String) -> Unit,
    onAddAlert: (String, String, AlertDirection, Double) -> Unit,
    onDeleteAlert: (String) -> Unit,
    onCheckAlertsNow: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current

    Scaffold(
        containerColor = BgDark,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "PocketTape",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 20.sp,
                        )
                        Text(
                            text = "Solana Seeker · Powered by CoinGecko API",
                            color = SolanaMint,
                            fontSize = 11.sp,
                        )
                    }
                },
                actions = {
                    val badgeText = state.address?.let { Formatters.shortAddr(it) } ?: "Seeker"
                    Box(
                        modifier = Modifier
                            .padding(end = 12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (state.address != null) SolanaMint.copy(alpha = 0.16f) else CardDark)
                            .border(
                                1.dp,
                                if (state.address != null) SolanaMint else BorderDark,
                                RoundedCornerShape(999.dp),
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectTab(PocketTab.SEEKER)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = badgeText,
                            color = if (state.address != null) SolanaMint else TextMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgDark),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = CardDark) {
                PocketTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = state.activeTab == tab,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectTab(tab)
                        },
                        icon = {
                            Text(
                                text = when (tab) {
                                    PocketTab.RADAR -> "◉"
                                    PocketTab.SCAN -> "⌖"
                                    PocketTab.ALERTS -> "⚡"
                                    PocketTab.SEEKER -> "◈"
                                },
                                fontSize = 18.sp,
                                color = if (state.activeTab == tab) SolanaMint else TextMuted,
                            )
                        },
                        label = {
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                color = if (state.activeTab == tab) SolanaMint else TextMuted,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(BgDark),
        ) {
            when (state.activeTab) {
                PocketTab.RADAR -> RadarScreen(
                    state = state,
                    onRefresh = onRefreshRadar,
                    onInspectMint = onRunScan,
                )

                PocketTab.SCAN -> ScanScreen(
                    state = state,
                    onInputChanged = onScanInputChanged,
                    onScan = onRunScan,
                    onLaunchQrScanner = onLaunchQrScanner,
                    onConnectWallet = onConnectWallet,
                    onSignRiskAttestation = onSignRiskAttestation,
                    onQuickAlert = { scan ->
                        onAddAlert(scan.symbol, scan.mint, AlertDirection.BELOW, scan.priceUsd * 0.95)
                        onSelectTab(PocketTab.ALERTS)
                    },
                )

                PocketTab.ALERTS -> AlertsScreen(
                    state = state,
                    onAddAlert = onAddAlert,
                    onDeleteAlert = onDeleteAlert,
                    onCheckAlertsNow = onCheckAlertsNow,
                    onInspectMint = onRunScan,
                )

                PocketTab.SEEKER -> SeekerWalletScreen(
                    state = state,
                    onConnect = onConnectWallet,
                    onDisconnect = onDisconnectWallet,
                    onRefreshWallet = onRefreshWallet,
                    onSignCustomMessage = onSignCustomMessage,
                    onInspectMint = onRunScan,
                )
            }
        }
    }
}

@Composable
private fun RadarScreen(
    state: PocketTapeUiState,
    onRefresh: () -> Unit,
    onInspectMint: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Solana Majors & Tokenized RWA",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                    )
                    Text(
                        text = "Tap any token for live security & pool scan",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
                OutlinedButton(onClick = onRefresh, enabled = !state.isRadarLoading) {
                    Text(if (state.isRadarLoading) "Syncing…" else "Refresh", color = SolanaMint)
                }
            }
        }

        state.radarError?.let { err ->
            item {
                ErrorBanner(err)
            }
        }

        val watchlist = state.marketFeed?.watchlist.orEmpty()
        if (watchlist.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(watchlist) { item ->
                        Card(
                            modifier = Modifier
                                .width(156.dp)
                                .clickable { onInspectMint(item.mint) },
                            colors = CardDefaults.cardColors(containerColor = CardDark),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(item.symbol, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text(item.category, color = SolanaMint, fontSize = 10.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = Formatters.usd(item.priceUsd),
                                    color = TextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 16.sp,
                                )
                                Text(
                                    text = "Liq ${Formatters.usd(item.liquidityUsd)}",
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        } else if (state.isRadarLoading) {
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SolanaMint)
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Trending Long-Tail Solana Pools",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        }

        items(state.marketFeed?.trending.orEmpty()) { pool ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { if (pool.mint.isNotBlank()) onInspectMint(pool.mint) },
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = pool.poolName,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${pool.dex.uppercase()} · Liq ${Formatters.usd(pool.liquidityUsd)} · Vol ${Formatters.usd(pool.volume24hUsd)}",
                                color = TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = Formatters.usd(pool.priceUsd),
                                color = TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = Formatters.pct(pool.priceChange24h),
                                color = if (pool.priceChange24h >= 0) SolanaMint else DangerRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "24h Flow: ${pool.buys24h} buys / ${pool.sells24h} sells (${pool.buyRatioPct}% buy pressure)",
                        color = TextMuted,
                        fontSize = 11.sp,
                    )
                }
            }
        }

        item { AttributionFooter(state.marketFeed?.attribution ?: "Powered by CoinGecko API") }
    }
}

@Composable
private fun ScanScreen(
    state: PocketTapeUiState,
    onInputChanged: (String) -> Unit,
    onScan: (String) -> Unit,
    onLaunchQrScanner: () -> Unit,
    onConnectWallet: () -> Unit,
    onSignRiskAttestation: (TokenScanResult) -> Unit,
    onQuickAlert: (TokenScanResult) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "Scan Before You Buy",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            Text(
                text = "Scan a token QR code or paste any Solana mint / Solscan URL for instant CoinGecko liquidity + Solana Mainnet RPC authority checks.",
                color = TextMuted,
                fontSize = 12.sp,
            )
        }

        item {
            OutlinedTextField(
                value = state.scanInput,
                onValueChange = onInputChanged,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Solana Mint / URL / QR Payload") },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onScan(state.scanInput)
                    },
                    enabled = !state.isScanning,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = SolanaMint, contentColor = BgDark),
                ) {
                    Text(if (state.isScanning) "Scanning…" else "Scan Token", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = onLaunchQrScanner) {
                    Text("QR / Paste", color = TextPrimary)
                }
            }
        }

        item {
            val presets = listOf(
                "JUP" to "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
                "SOL" to "So11111111111111111111111111111111111111112",
                "BONK" to "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263",
                "USDY (RWA)" to "A1KLoBrKBde8Ty9qtNQUtq3C2ortoC3u7twggz7sEto6",
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { (label, mint) ->
                    Surface(
                        modifier = Modifier.clickable { onScan(mint) },
                        color = CardDark,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = label,
                            color = SolanaMint,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        state.scanError?.let { err -> item { ErrorBanner(err) } }

        state.scanResult?.let { scan ->
            item {
                val verdictColor = when {
                    scan.score >= 75 -> SolanaMint
                    scan.score >= 45 -> WarnAmber
                    else -> DangerRed
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${scan.symbol} · ${scan.name}",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                )
                                Text(
                                    text = Formatters.shortAddr(scan.mint),
                                    color = TextMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                )
                            }
                            Surface(
                                color = verdictColor.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text(
                                    text = "${scan.verdict} (${scan.score}/100)",
                                    color = verdictColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }

                        HorizontalDivider(color = BorderDark)

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MetricTile("Price", Formatters.usd(scan.priceUsd))
                            MetricTile("24h", Formatters.pct(scan.priceChange24h))
                            MetricTile("Top Liquidity", Formatters.usd(scan.topLiquidityUsd))
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            MetricTile(
                                "Mint Auth",
                                if (scan.mintRevoked) "Revoked ✓" else "ACTIVE ⚠",
                                if (scan.mintRevoked) SolanaMint else DangerRed,
                            )
                            MetricTile(
                                "Freeze Auth",
                                if (scan.freezeRevoked) "Revoked ✓" else "ACTIVE ⚠",
                                if (scan.freezeRevoked) SolanaMint else DangerRed,
                            )
                            MetricTile(
                                "Pool Age",
                                scan.poolAgeHours?.let {
                                    if (it >= 24) "${(it / 24).toInt()}d" else "${it.toInt()}h"
                                } ?: "N/A",
                            )
                        }

                        HorizontalDivider(color = BorderDark)

                        Text("Plain-Language Risk Findings", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        scan.flags.forEach { flag ->
                            Text("• $flag", color = TextMuted, fontSize = 12.sp)
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (state.address != null) {
                                Button(
                                    onClick = { onSignRiskAttestation(scan) },
                                    enabled = !state.isWalletBusy,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = SolanaPurple, contentColor = Color.White),
                                ) {
                                    Text("Sign Risk Receipt", fontSize = 12.sp)
                                }
                            } else {
                                Button(
                                    onClick = onConnectWallet,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = SolanaPurple, contentColor = Color.White),
                                ) {
                                    Text("Connect Seeker", fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(onClick = { onQuickAlert(scan) }) {
                                Text("-5% Alert", color = SolanaMint, fontSize = 12.sp)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val jupUrl = "https://jup.ag/swap/USDC-${scan.mint}"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(jupUrl)))
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Trade on Jupiter ↗", color = TextPrimary, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val shareText = "PocketTape Scan (${scan.symbol}): ${Formatters.usd(scan.priceUsd)} | " +
                                        "Verdict: ${scan.verdict} (${scan.score}/100) | Mint Revoked: ${scan.mintRevoked} | " +
                                        "https://solscan.io/token/${scan.mint}"
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(Intent.createChooser(send, "Share PocketTape Scan"))
                                },
                            ) {
                                Text("Share", color = TextMuted, fontSize = 12.sp)
                            }
                        }

                        state.walletMessage?.let { msg ->
                            Text(msg, color = SolanaMint, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (scan.pools.isNotEmpty()) {
                item {
                    Text("Top Solana DEX Pools (CoinGecko Onchain)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                items(scan.pools) { pool ->
                    Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pool.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("${pool.dex} · ${pool.buys24h}B / ${pool.sells24h}S (${pool.buyRatioPct}% buys)", color = TextMuted, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("Liq ${Formatters.usd(pool.liquidityUsd)}", color = SolanaMint, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("Vol ${Formatters.usd(pool.volume24hUsd)}", color = TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            item { AttributionFooter(scan.attribution) }
        }
    }
}

@Composable
private fun AlertsScreen(
    state: PocketTapeUiState,
    onAddAlert: (String, String, AlertDirection, Double) -> Unit,
    onDeleteAlert: (String) -> Unit,
    onCheckAlertsNow: () -> Unit,
    onInspectMint: (String) -> Unit,
) {
    var symbol by remember { mutableStateOf("SOL") }
    var mint by remember { mutableStateOf("So11111111111111111111111111111111111111112") }
    var targetText by remember { mutableStateOf("150.0") }
    var direction by remember { mutableStateOf(AlertDirection.ABOVE) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Native Price Alerts", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Evaluated locally & fired as real Android notifications", color = TextMuted, fontSize = 12.sp)
                }
                Button(
                    onClick = onCheckAlertsNow,
                    enabled = !state.isCheckingAlerts,
                    colors = ButtonDefaults.buttonColors(containerColor = SolanaMint, contentColor = BgDark),
                ) {
                    Text(if (state.isCheckingAlerts) "Checking…" else "Check Now", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
        }

        state.alertStatusMessage?.let { msg ->
            item {
                Surface(color = SolanaMint.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
                    Text(msg, color = SolanaMint, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Create Alert", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = symbol,
                            onValueChange = { symbol = it },
                            label = { Text("Symbol") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = targetText,
                            onValueChange = { targetText = it },
                            label = { Text("Target USD") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = mint,
                        onValueChange = { mint = it },
                        label = { Text("Solana Mint Address") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AlertDirection.entries.forEach { dir ->
                            val selected = direction == dir
                            OutlinedButton(
                                onClick = { direction = dir },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(
                                    text = if (selected) "✓ ${dir.label}" else dir.label,
                                    color = if (selected) SolanaMint else TextMuted,
                                )
                            }
                        }
                        Button(
                            onClick = {
                                val parsed = targetText.toDoubleOrNull() ?: 0.0
                                onAddAlert(symbol, mint, direction, parsed)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SolanaPurple),
                        ) {
                            Text("Add")
                        }
                    }
                }
            }
        }

        items(state.alerts, key = { it.id }) { alert ->
            Card(
                modifier = Modifier.fillMaxWidth().clickable { onInspectMint(alert.mint) },
                colors = CardDefaults.cardColors(containerColor = CardDark),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${alert.symbol} ${alert.direction.label} ${Formatters.usd(alert.targetPriceUsd)}",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = alert.lastTriggeredPriceUsd?.let { "Triggered @ ${Formatters.usd(it)}" }
                                ?: "Watching ${Formatters.shortAddr(alert.mint)}",
                            color = if (alert.lastTriggeredPriceUsd != null) SolanaMint else TextMuted,
                            fontSize = 11.sp,
                        )
                    }
                    OutlinedButton(onClick = { onDeleteAlert(alert.id) }) {
                        Text("Remove", color = DangerRed, fontSize = 11.sp)
                    }
                }
            }
        }

        item { AttributionFooter("Powered by CoinGecko API") }
    }
}

@Composable
private fun SeekerWalletScreen(
    state: PocketTapeUiState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onRefreshWallet: () -> Unit,
    onSignCustomMessage: (String) -> Unit,
    onInspectMint: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Solana Seeker Connect (MWA 2.0)", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (state.address == null) {
                        Text(
                            text = "Connect Seed Vault, Phantom, Solflare, or Solana Mobile Fake Wallet to verify your Seeker Genesis Token (SGT), view live CoinGecko-priced holdings, and sign token risk receipts.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                        SeekerConnectButton(onClick = onConnect, enabled = !state.isWalletBusy)
                    } else {
                        Text(
                            text = "Connected: ${Formatters.shortAddr(state.address)}",
                            color = SolanaMint,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val hasSgt = state.walletSummary?.hasSeekerGenesisToken == true
                        Surface(
                            color = if (hasSgt) SolanaMint.copy(alpha = 0.16f) else SolanaPurple.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (hasSgt) "✓ Seeker Genesis Token (SGT) Verified" else "Standard Solana Wallet (SGT Not Detected)",
                                color = if (hasSgt) SolanaMint else TextPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onSignCustomMessage("PocketTape Seeker Verification · ${state.address} · Powered by CoinGecko API")
                                },
                                enabled = !state.isWalletBusy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = SolanaPurple),
                            ) {
                                Text("Sign Message")
                            }
                            OutlinedButton(onClick = onRefreshWallet, enabled = !state.isWalletSummaryLoading) {
                                Text("Sync", color = SolanaMint)
                            }
                            OutlinedButton(onClick = onDisconnect, enabled = !state.isWalletBusy) {
                                Text("Disconnect", color = DangerRed)
                            }
                        }
                    }
                    state.walletMessage?.let { msg ->
                        Text(msg, color = SolanaMint, fontSize = 12.sp)
                    }
                }
            }
        }

        state.walletSummary?.let { summary ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Live Portfolio Value", color = TextMuted, fontSize = 12.sp)
                        Text(
                            text = Formatters.usd(summary.totalValueUsd),
                            color = TextPrimary,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            text = "${summary.solBalance} SOL @ ${Formatters.usd(summary.solPriceUsd)}",
                            color = SolanaMint,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
            items(summary.holdings) { h ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onInspectMint(h.mint) },
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text(h.symbol, color = TextPrimary, fontWeight = FontWeight.Bold)
                            Text("${h.amount} · ${Formatters.shortAddr(h.mint)}", color = TextMuted, fontSize = 11.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Formatters.usd(h.valueUsd), color = SolanaMint, fontWeight = FontWeight.SemiBold)
                            Text(Formatters.usd(h.priceUsd), color = TextMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardDark), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Home-Screen Watchlist Widget", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(
                        text = "Long-press your Seeker home screen → Widgets → PocketTape Solana Watchlist to pin live CoinGecko SOL/JUP/JTO/USDY prices with 1-tap refresh.",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        item { AttributionFooter("Market pricing powered by CoinGecko API · Zero API keys in APK") }
    }
}

@Composable
private fun MetricTile(label: String, value: String, valueColor: Color = TextPrimary) {
    Column {
        Text(label, color = TextMuted, fontSize = 11.sp)
        Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Surface(color = DangerRed.copy(alpha = 0.14f), shape = RoundedCornerShape(10.dp)) {
        Text(message, color = DangerRed, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
    }
}

@Composable
private fun AttributionFooter(text: String) {
    Text(
        text = text,
        color = TextMuted,
        fontSize = 11.sp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
    )
}
