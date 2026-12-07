package com.pockettape

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PriceAlertStore(context: Context) {
    private val prefs = context.getSharedPreferences("pockettape_alerts", Context.MODE_PRIVATE)

    fun loadAlerts(): List<PriceAlert> {
        val raw = prefs.getString(KEY_ALERTS, null) ?: return defaultAlerts()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val dir = if (o.optString("direction") == AlertDirection.BELOW.name) {
                        AlertDirection.BELOW
                    } else {
                        AlertDirection.ABOVE
                    }
                    val lastPrice = if (o.has("lastTriggeredPriceUsd") && !o.isNull("lastTriggeredPriceUsd")) {
                        o.optDouble("lastTriggeredPriceUsd")
                    } else null
                    add(
                        PriceAlert(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            symbol = o.optString("symbol", "SOL"),
                            mint = o.optString("mint", ""),
                            direction = dir,
                            targetPriceUsd = o.optDouble("targetPriceUsd", 0.0),
                            lastTriggeredPriceUsd = lastPrice,
                        )
                    )
                }
            }
        }.getOrElse { defaultAlerts() }
    }

    fun saveAlerts(alerts: List<PriceAlert>) {
        val arr = JSONArray()
        for (a in alerts) {
            val o = JSONObject().apply {
                put("id", a.id)
                put("symbol", a.symbol)
                put("mint", a.mint)
                put("direction", a.direction.name)
                put("targetPriceUsd", a.targetPriceUsd)
                if (a.lastTriggeredPriceUsd != null) {
                    put("lastTriggeredPriceUsd", a.lastTriggeredPriceUsd)
                }
            }
            arr.put(o)
        }
        prefs.edit().putString(KEY_ALERTS, arr.toString()).apply()
    }

    fun saveWidgetSnapshot(lines: List<String>, updatedAt: String) {
        prefs.edit()
            .putString(KEY_WIDGET_LINES, lines.joinToString("\n"))
            .putString(KEY_WIDGET_TIME, updatedAt)
            .apply()
    }

    fun readWidgetSnapshot(): Pair<String, String> {
        val lines = prefs.getString(KEY_WIDGET_LINES, "SOL · Tap refresh\nJUP · Powered by CoinGecko API") ?: ""
        val time = prefs.getString(KEY_WIDGET_TIME, "Tap to sync live CoinGecko prices") ?: ""
        return lines to time
    }

    private fun defaultAlerts(): List<PriceAlert> = listOf(
        PriceAlert(
            id = "default-sol-breakout",
            symbol = "SOL",
            mint = "So11111111111111111111111111111111111111112",
            direction = AlertDirection.ABOVE,
            targetPriceUsd = 100.0,
        ),
        PriceAlert(
            id = "default-jup-dip",
            symbol = "JUP",
            mint = "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN",
            direction = AlertDirection.BELOW,
            targetPriceUsd = 0.25,
        ),
    )

    companion object {
        private const val KEY_ALERTS = "alerts_json"
        private const val KEY_WIDGET_LINES = "widget_lines"
        private const val KEY_WIDGET_TIME = "widget_time"
    }
}
