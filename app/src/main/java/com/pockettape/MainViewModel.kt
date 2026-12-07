package com.pockettape

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.funkatronics.encoders.Base58
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class PocketTapeUiState(
    val activeTab: PocketTab = PocketTab.RADAR,
    // Seeker Connect / MWA wallet state
    val address: String? = null,
    val isWalletBusy: Boolean = false,
    val walletMessage: String? = null,
    val walletSummary: WalletSummary? = null,
    val isWalletSummaryLoading: Boolean = false,
    // Live CoinGecko Radar state
    val marketFeed: MarketFeed? = null,
    val isRadarLoading: Boolean = false,
    val radarError: String? = null,
    // Scan Before You Buy state
    val scanInput: String = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
    val scanResult: TokenScanResult? = null,
    val isScanning: Boolean = false,
    val scanError: String? = null,
    // On-device Price Alerts state
    val alerts: List<PriceAlert> = emptyList(),
    val alertStatusMessage: String? = null,
    val isCheckingAlerts: Boolean = false,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    val dialogs = SeekerConnectDialogState()
    private val alertStore = PriceAlertStore(application)

    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity("PocketTape", PocketTapeApi.BASE_URL, "favicon.ico"),
            chain = "solana:mainnet",
        ),
        MwaSeekerLink(application),
        SharedPreferencesAuthorizationCache(application),
        dialogs,
    )

    private val _uiState = MutableStateFlow(
        PocketTapeUiState(alerts = alertStore.loadAlerts())
    )
    val uiState: StateFlow<PocketTapeUiState> = _uiState.asStateFlow()

    init {
        PriceAlertReceiver.ensureChannel(application)
        PriceAlertReceiver.schedulePeriodicChecks(application)

        seekerConnect.authorization
            .onEach { authorization ->
                val pubkey = authorization?.accounts?.first()?.address
                _uiState.update { it.copy(address = pubkey) }
                if (pubkey != null) {
                    refreshWalletSummary(pubkey)
                } else {
                    _uiState.update { it.copy(walletSummary = null) }
                }
            }
            .launchIn(viewModelScope)

        viewModelScope.launch { seekerConnect.restore() }
        refreshRadar()
        scanMint("JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", switchToScanTab = false)
    }

    fun selectTab(tab: PocketTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun updateScanInput(input: String) {
        _uiState.update { it.copy(scanInput = input, scanError = null) }
    }

    fun openMintFromDeepLink(rawMint: String) {
        val extracted = MintExtractor.extract(rawMint) ?: return
        _uiState.update { it.copy(activeTab = PocketTab.SCAN, scanInput = extracted) }
        scanMint(extracted)
    }

    fun refreshRadar() = viewModelScope.launch {
        _uiState.update { it.copy(isRadarLoading = true, radarError = null) }
        try {
            val feed = PocketTapeApi.fetchMarketFeed()
            _uiState.update { it.copy(marketFeed = feed, isRadarLoading = false) }
            // Sync native Android Home-Screen Watchlist Widget with latest CoinGecko prices
            val widgetLines = feed.watchlist.take(4).map { item ->
                "${item.symbol}  ${Formatters.usd(item.priceUsd)}"
            }
            val ts = feed.timestamp.take(19).replace("T", " ") + " UTC"
            alertStore.saveWidgetSnapshot(widgetLines, "Updated $ts · CoinGecko API")
            PocketTapeWidgetProvider.refreshWidgets(getApplication())
        } catch (e: Throwable) {
            _uiState.update {
                it.copy(
                    isRadarLoading = false,
                    radarError = "Failed to load CoinGecko feed: ${e.message ?: "Network error"}",
                )
            }
        }
    }

    fun scanMint(rawInput: String = _uiState.value.scanInput, switchToScanTab: Boolean = true) = viewModelScope.launch {
        val mint = MintExtractor.extract(rawInput)
        if (mint == null) {
            _uiState.update {
                it.copy(scanError = "Paste a valid Solana mint address, Solscan/DexScreener URL, or Solana Pay QR payload.")
            }
            return@launch
        }
        _uiState.update {
            it.copy(
                activeTab = if (switchToScanTab) PocketTab.SCAN else it.activeTab,
                scanInput = mint,
                isScanning = true,
                scanError = null,
            )
        }
        try {
            val result = PocketTapeApi.scanToken(mint)
            _uiState.update { it.copy(scanResult = result, isScanning = false) }
        } catch (e: Throwable) {
            _uiState.update {
                it.copy(
                    isScanning = false,
                    scanError = "Scan failed: ${e.message ?: "Upstream error"}",
                )
            }
        }
    }

    fun addAlert(symbol: String, mint: String, direction: AlertDirection, targetPriceUsd: Double) {
        if (targetPriceUsd <= 0.0) {
            _uiState.update { it.copy(alertStatusMessage = "Enter a target USD price > 0.") }
            return
        }
        val cleanMint = MintExtractor.extract(mint) ?: mint.trim()
        val newAlert = PriceAlert(
            id = UUID.randomUUID().toString(),
            symbol = symbol.ifBlank { cleanMint.take(5) }.uppercase(),
            mint = cleanMint,
            direction = direction,
            targetPriceUsd = targetPriceUsd,
        )
        val updated = listOf(newAlert) + _uiState.value.alerts
        alertStore.saveAlerts(updated)
        _uiState.update {
            it.copy(
                alerts = updated,
                alertStatusMessage = "Alert saved: ${newAlert.symbol} ${direction.label} ${Formatters.usd(targetPriceUsd)}",
            )
        }
    }

    fun deleteAlert(id: String) {
        val updated = _uiState.value.alerts.filterNot { it.id == id }
        alertStore.saveAlerts(updated)
        _uiState.update { it.copy(alerts = updated, alertStatusMessage = "Alert removed.") }
    }

    fun checkAlertsNow() = viewModelScope.launch {
        _uiState.update { it.copy(isCheckingAlerts = true, alertStatusMessage = null) }
        try {
            val triggered = PriceAlertReceiver.checkAndNotify(getApplication())
            val reloaded = alertStore.loadAlerts()
            val msg = if (triggered.isEmpty()) {
                "Checked ${reloaded.size} alerts against live CoinGecko prices — none crossed yet."
            } else {
                "Triggered ${triggered.size} Android alert(s): " +
                    triggered.joinToString { "${it.first.symbol} @ ${Formatters.usd(it.second)}" }
            }
            _uiState.update { it.copy(alerts = reloaded, isCheckingAlerts = false, alertStatusMessage = msg) }
        } catch (e: Throwable) {
            _uiState.update {
                it.copy(
                    isCheckingAlerts = false,
                    alertStatusMessage = "Alert check error: ${e.message}",
                )
            }
        }
    }

    fun refreshWalletSummary(pubkey: String = _uiState.value.address.orEmpty()) = viewModelScope.launch {
        if (pubkey.isBlank()) return@launch
        _uiState.update { it.copy(isWalletSummaryLoading = true) }
        try {
            val summary = PocketTapeApi.fetchWalletSummary(pubkey)
            _uiState.update { it.copy(walletSummary = summary, isWalletSummaryLoading = false) }
        } catch (e: Throwable) {
            _uiState.update {
                it.copy(
                    isWalletSummaryLoading = false,
                    walletMessage = "Portfolio sync error: ${e.message}",
                )
            }
        }
    }

    fun connect(host: ComponentActivity) = host.lifecycleScope.launch {
        performWallet {
            seekerConnect.connect(host)
            "Seeker wallet connected via Mobile Wallet Adapter."
        }
    }

    fun signRiskAttestation(host: ComponentActivity, scan: TokenScanResult) = host.lifecycleScope.launch {
        val payload = buildString {
            append("PocketTape Risk Attestation\n")
            append("Token: ${scan.symbol} (${scan.mint})\n")
            append("CoinGecko Price: ${Formatters.usd(scan.priceUsd)}\n")
            append("Top Pool Liquidity: ${Formatters.usd(scan.topLiquidityUsd)}\n")
            append("Mint Revoked: ${scan.mintRevoked} | Freeze Revoked: ${scan.freezeRevoked}\n")
            append("Verdict: ${scan.verdict} (${scan.score}/100)\n")
            append("Timestamp: ${scan.timestamp}")
        }
        signMessage(host, payload)
    }

    fun signMessage(host: ComponentActivity, message: String) = host.lifecycleScope.launch {
        performWallet {
            val address = _uiState.value.address
                ?: return@performWallet "Connect your Seeker wallet first to sign."
            val signature = seekerConnect
                .signMessages(host, listOf(address), listOf(message.encodeToByteArray()))
                .single()
            "Signed! Base58 sig: ${Base58.encodeToString(signature).take(24)}…"
        }
    }

    fun disconnect() = viewModelScope.launch {
        performWallet {
            seekerConnect.disconnect()
            "Disconnected wallet."
        }
    }

    private suspend fun performWallet(action: suspend () -> String?) {
        _uiState.update { it.copy(isWalletBusy = true, walletMessage = null) }
        try {
            val message = action()
            _uiState.update { it.copy(walletMessage = message) }
        } catch (e: SeekerConnectException) {
            _uiState.update { it.copy(walletMessage = "Seeker Connect: ${e.code}") }
        } catch (e: Throwable) {
            _uiState.update { it.copy(walletMessage = "Wallet error: ${e.message}") }
        } finally {
            _uiState.update { it.copy(isWalletBusy = false) }
        }
    }
}
