package com.pockettape

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Native Android Home-Screen Watchlist Widget for Solana Seeker.
 * Displays live CoinGecko-priced Solana majors & tokenized RWAs directly on the home screen.
 */
class PocketTapeWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        renderAll(context, appWidgetManager, appWidgetIds)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val feed = PocketTapeApi.fetchMarketFeed()
                    val lines = feed.watchlist.take(4).map { item ->
                        "${item.symbol}  ${Formatters.usd(item.priceUsd)}"
                    }
                    val ts = feed.timestamp.take(19).replace("T", " ") + " UTC"
                    PriceAlertStore(context).saveWidgetSnapshot(lines, "Updated $ts · CoinGecko API")
                    refreshWidgets(context)
                } catch (_: Throwable) {
                } finally {
                    pending.finish()
                }
            }
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.pockettape.ACTION_WIDGET_REFRESH"

        fun refreshWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, PocketTapeWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                renderAll(context, manager, ids)
            }
        }

        private fun renderAll(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val (lines, subtitle) = PriceAlertStore(context).readWidgetSnapshot()
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_pockettape)
                views.setTextViewText(R.id.widget_prices, lines)
                views.setTextViewText(R.id.widget_footer, subtitle)

                val openApp = PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(R.id.widget_root, openApp)

                val refreshIntent = Intent(context, PocketTapeWidgetProvider::class.java).apply {
                    action = ACTION_REFRESH
                }
                val refreshPi = PendingIntent.getBroadcast(
                    context,
                    1,
                    refreshIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                views.setOnClickPendingIntent(R.id.widget_refresh, refreshPi)

                manager.updateAppWidget(id, views)
            }
        }
    }
}
