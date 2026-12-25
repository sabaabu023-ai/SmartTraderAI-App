package com.smarttraderai.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import java.net.HttpURLConnection
import java.net.URL
import java.text.DecimalFormat
import java.util.concurrent.Executors
import org.json.JSONArray

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private val symbols = listOf("BTCUSDT", "ETHUSDT", "SOLUSDT")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 24, 18, 24)
            setBackgroundColor(Color.rgb(12, 19, 32))
        }

        val title = TextView(this).apply {
            text = "Smart Trader AI"
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }

        val subtitle = TextView(this).apply {
            text = "مراقبة الأسواق والإشارات التجريبية"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, 8, 0, 18)
        }

        status = TextView(this).apply {
            text = "جاهز"
            textSize = 14f
            setTextColor(Color.rgb(100, 210, 160))
            gravity = Gravity.CENTER
        }

        val refresh = Button(this).apply {
            text = "تحديث الأسعار والإشارات"
            setOnClickListener { loadMarkets() }
        }

        results = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(subtitle)
            addView(status)
            addView(refresh)
            addView(results)
        }
        scroll.addView(content)
        page.addView(scroll)
        setContentView(page)

        loadMarkets()
    }

    private fun loadMarkets() {
        status.text = "جارٍ جلب بيانات Binance..."
        results.removeAllViews()

        executor.execute {
            for (market in listOf("SPOT", "FUTURES")) {
                for (symbol in symbols) {
                    try {
                        val result = analyze(market, symbol)
                        runOnUiThread { addResult(result) }
                    } catch (e: Exception) {
                        runOnUiThread {
                            addResult("$market | $symbol\nتعذر جلب البيانات: ${e.message}")
                        }
                    }
                }
            }
            runOnUiThread {
                status.text = "اكتمل التحديث — وضع تجريبي فقط"
            }
        }
    }

    private fun addResult(message: String) {
        val card = TextView(this).apply {
            text = message
            textSize = 16f
            setTextColor(Color.WHITE)
            textDirection = android.view.View.TEXT_DIRECTION_LOCALE
            setPadding(18, 18, 18, 18)
            background = GradientDrawable().apply {
                setColor(Color.rgb(29, 42, 61))
                cornerRadius = 18f
            }
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(0, 10, 0, 4)
        results.addView(card, params)
    }

    private fun fetch(market: String, symbol: String): JSONArray {
        val endpoint = if (market == "SPOT")
            "https://data-api.binance.vision/api/v3/klines"
        else
            "https://fapi.binance.com/fapi/v1/klines"

        val url = URL("$endpoint?symbol=$symbol&interval=15m&limit=120")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 15000
        connection.setRequestProperty("User-Agent", "SmartTraderAI-Android")

        try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            return JSONArray(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val output = mutableListOf(values.first())
        for (value in values.drop(1)) {
            output.add(alpha * value + (1 - alpha) * output.last())
        }
        return output
    }

    private fun analyze(market: String, symbol: String): String {
        val rows = fetch(market, symbol)
        if (rows.length() < 60) error("بيانات غير كافية")

        val closed = (0 until rows.length() - 1).map {
            rows.getJSONArray(it)
        }

        val closes = closed.map { it.getString(4).toDouble() }
        val highs = closed.map { it.getString(2).toDouble() }
        val lows = closed.map { it.getString(3).toDouble() }

        val fast = ema(closes, 20)
        val slow = ema(closes, 50)
        val macd = ema(closes, 12).zip(ema(closes, 26)) {
            a, b -> a - b
        }
        val signalLine = ema(macd, 9)

        val changes = closes.zipWithNext { a, b -> b - a }
        val gains = changes.map { maxOf(it, 0.0) }
        val losses = changes.map { maxOf(-it, 0.0) }

        var avgGain = gains.take(14).average()
        var avgLoss = losses.take(14).average()

        for (i in 14 until gains.size) {
            avgGain = (13 * avgGain + gains[i]) / 14
            avgLoss = (13 * avgLoss + losses[i]) / 14
        }

        val rsi = if (avgLoss == 0.0) {
            if (avgGain == 0.0) 50.0 else 100.0
        } else {
            100 - 100 / (1 + avgGain / avgLoss)
        }

        val trueRanges = (1 until closes.size).map { i ->
            maxOf(
                highs[i] - lows[i],
                kotlin.math.abs(highs[i] - closes[i - 1]),
                kotlin.math.abs(lows[i] - closes[i - 1])
            )
        }
        val atr = trueRanges.takeLast(14).average()

        var score = 0
        score += if (fast.last() > slow.last()) 1 else -1
        score += if (macd.last() > signalLine.last()) 1 else -1

        if (rsi in 45.0..68.0 || rsi < 30.0) score++
        else if (rsi > 75.0) score--

        val signal = when {
            score >= 2 -> "شراء محتمل"
            score <= -2 -> "بيع محتمل"
            else -> "انتظار"
        }

        val price = rows.getJSONArray(rows.length() - 1)
            .getString(4).toDouble()

        val format = DecimalFormat("#,##0.00")
        return "$market  |  $symbol\n" +
            "السعر: ${format.format(price)} USDT\n" +
            "RSI: ${"%.1f".format(rsi)}\n" +
            "ATR: ${format.format(atr)}\n" +
            "الإشارة: $signal\n" +
            "تنبيه: إشارة تحليلية تجريبية فقط"
    }
}
