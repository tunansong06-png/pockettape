package com.pockettape

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Native Android BroadcastReceiver that evaluates CoinGecko live token prices
 * in the background and dispatches real system notifications with 1-tap deep links
 * straight into PocketTape's Scan / Trade screen.
 */
class PriceAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                checkAndNotify(context)
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "pockettape_price_alerts"
        const val EXTRA_MINT = "extra_mint"
        private const val ACTION_CHECK_ALERTS = "com.pockettape.ACTION_CHECK_ALERTS"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Solana Price & Liquidity Alerts",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Real-time CoinGecko Solana token price triggers from PocketTape"
                }
                nm.createNotificationChannel(channel)
            }
        }

        fun schedulePeriodicChecks(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val intent = Intent(context, PriceAlertReceiver::class.java).apply {
                action = ACTION_CHECK_ALERTS
            }
            val pi = PendingIntent.getBroadcast(
                context,
                401,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                pi,
            )
        }

        suspend fun checkAndNotify(context: Context): List<Pair<PriceAlert, Double>> {
            ensureChannel(context)
            val store = PriceAlertStore(context)
            val alerts = store.loadAlerts()
            if (alerts.isEmpty()) return emptyList()

            val feed = PocketTapeApi.fetchMarketFeed()
            val priceByMint = buildMap {
                feed.watchlist.forEach { put(it.mint, it.priceUsd) }
                feed.trending.forEach { put(it.mint, it.priceUsd) }
            }.toMutableMap()

            val triggered = mutableListOf<Pair<PriceAlert, Double>>()
            val updatedAlerts = alerts.map { alert ->
                var livePrice = priceByMint[alert.mint] ?: 0.0
                if (livePrice <= 0.0 && alert.mint.isNotBlank()) {
                    livePrice = runCatching { PocketTapeApi.scanToken(alert.mint).priceUsd }.getOrDefault(0.0)
                    priceByMint[alert.mint] = livePrice
                }
                if (AlertEvaluator.isTriggered(alert, livePrice)) {
                    triggered.add(alert to livePrice)
                    dispatchNotification(context, alert, livePrice)
                    alert.copy(lastTriggeredPriceUsd = livePrice)
                } else {
                    alert
                }
            }
            store.saveAlerts(updatedAlerts)
            return triggered
        }

        fun dispatchNotification(context: Context, alert: PriceAlert, livePriceUsd: Double) {
            ensureChannel(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_MINT, alert.mint)
            }
            val pi = PendingIntent.getActivity(
                context,
                alert.id.hashCode(),
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val title = "${alert.symbol} ${alert.direction.label} ${Formatters.usd(alert.targetPriceUsd)}"
            val body = "Live CoinGecko price: ${Formatters.usd(livePriceUsd)} · Tap to inspect pools & sign on Seeker"
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            runCatching { nm.notify(alert.id.hashCode(), notif) }
        }
    }
}
