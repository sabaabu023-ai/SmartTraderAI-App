package com.smarttraderai.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.Gravity
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.DecimalFormat
import java.util.concurrent.Executors
import kotlin.math.abs

data class Quote(val market: String, val symbol: String, val price: Double,
    val rsi: Double, val atr: Double, val signal: Int, val candle: Long,
    val closes: List<Double>, val at: Long) {
    val key get() = "$market:$symbol"
}
data class Tick(val price: Double, val event: Long, val received: Long)
data class Position(val key: String, val side: Int, val entry: Double,
    val qty: Double, val margin: Double, val fee: Double,
    val stop: Double, val target: Double)
class MainActivity : Activity() {
    private val bg = Color.rgb(11,18,30)
    private val surface = Color.rgb(25,38,55)
    private val gold = Color.rgb(245,193,77)
    private val green = Color.rgb(72,218,163)
    private val red = Color.rgb(255,119,130)
    private val muted = Color.rgb(175,190,210)
    private val fmt = DecimalFormat("#,##0.00")
    private val symbols = listOf("BTCUSDT","ETHUSDT","SOLUSDT")
    private val pool = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val quotes = linkedMapOf<String,Quote>()
    private val ticks = mutableMapOf<String,Tick>()
    private val graph = mutableMapOf<String,MutableList<Double>>()
    private val feeds = mutableMapOf<String,WebSocket>()
    private val feedSeen = mutableMapOf<String,Long>()
    private val retryAt = mutableMapOf<String,Long>()
    private val delays = mutableMapOf<String,Long>()
    private val markets = listOf("SPOT","FUTURES")
    private val client = OkHttpClient.Builder()
        .connectTimeout(15,TimeUnit.SECONDS)
        .readTimeout(0,TimeUnit.SECONDS)
        .pingInterval(30,TimeUnit.SECONDS)
        .build()
    private data class MarketViews(val price: TextView, val info: TextView,
        val chart: View, val caption: TextView, val buy: Button, val sell: Button?)
    private val marketViews = mutableMapOf<String,MarketViews>()
    private val pnlViews = mutableMapOf<String,TextView>()
    private val closeButtons = mutableMapOf<String,Button>()
    private var restStatus = "بانتظار تحليل الشموع"
    private val positions = linkedMapOf<String,Position>()
    private val last = mutableMapOf<String,Long>()
    private val history = mutableListOf<String>()
    private var cash = 1000.0
    private var realized = 0.0
    private var market = "SPOT"
    private var busy = false
    private var active = false
    private var auto = false
    private var generation = 0
    private val feeRate = 0.001
    private lateinit var page: LinearLayout
    private lateinit var summary: TextView
    private lateinit var status: TextView
    private lateinit var marketBox: LinearLayout
    private lateinit var positionsBox: LinearLayout
    private lateinit var historyBox: LinearLayout
    private lateinit var refresh: Button
    private lateinit var autoSwitch: Switch
    private val timer = object : Runnable {
        override fun run() {
            if (active) {
                load()
                handler.postDelayed(this, 60000)
            }
        }
    }
    private val uiTimer = object : Runnable {
        override fun run() {
            if (!active) return
            val now=SystemClock.elapsedRealtime()
            for(m in markets) {
                val ws=feeds[m]
                if(ws!=null && now-(feedSeen[m] ?: now)>30000L) failFeed(m,ws)
                if(!feeds.containsKey(m) && now >= (retryAt[m] ?: 0L)) connect(m)
                for(sym in symbols) {
                    val k="$m:$sym"
                    val t=ticks[k]
                    if(live(t)) {
                        val series=graph.getOrPut(k) { mutableListOf() }
                        series.add(t!!.price)
                        if(series.size>120) series.removeAt(0)
                    } else {
                        graph.remove(k)
                    }
                }
            }
            autoCycle()
            updateLiveViews()
            handler.postDelayed(this,1000L)
        }
    }
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun money(n: Double) = fmt.format(n)
    private fun signal(q: Quote) = when(q.signal) { 1 -> "شراء محتمل"; -1 -> "بيع محتمل"; else -> "انتظار" }
    private fun side(n: Int) = if(n == 1) "شراء" else "بيع على المكشوف"
    private fun live(t: Tick?) = t!=null && SystemClock.elapsedRealtime()-t.received in 0L..10000L &&
        System.currentTimeMillis()-t.event in -10000L..30000L
    private fun indicatorFresh(q: Quote?,t: Tick?): Boolean {
        if(q==null || !live(t)) return false
        return System.currentTimeMillis()-q.at in 0L..180000L &&
            q.candle == (t!!.event/900000L)*900000L-900000L
    }
    private fun mayOpen(k: String): Boolean = active && !riskBlocked() &&
        live(ticks[k]) && indicatorFresh(quotes[k],ticks[k])
    private fun riskBlocked() = realized <= -50.0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restore()
        window.statusBarColor = bg
        window.navigationBarColor = bg
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16),dp(16),dp(16),dp(20))
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(page)
        }
        scroll.setOnApplyWindowInsetsListener { v, i ->
            v.setPadding(i.systemWindowInsetLeft,i.systemWindowInsetTop,
                i.systemWindowInsetRight,i.systemWindowInsetBottom)
            i
        }
        setContentView(scroll)
        scroll.requestApplyInsets()
        val brand=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(0,dp(6),0,dp(12))
        }
        val logo=ImageView(this).apply {
            setImageResource(R.drawable.ic_smart_trader)
            contentDescription="شعار المتداول الذكي"
            scaleType=ImageView.ScaleType.FIT_CENTER
        }
        brand.addView(logo,LinearLayout.LayoutParams(dp(76),dp(76)))
        val brandText=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(10),0,dp(10),0)
        }
        brand.addView(brandText,LinearLayout.LayoutParams(0,-2,1f))
        label(brandText,"Smart Trader AI",23,gold,true)
        label(brandText,"المتداول الذكي • V3 • محاكاة فقط 1x",13,green,true)
        page.addView(brand)
        val balanceCard = card(page)
        label(balanceCard,"المحفظة الافتراضية",17,muted,true)
        summary = label(balanceCard,"",19,Color.WHITE,true)
        label(balanceCard,"الرصيد الابتدائي 1,000 USDT | رسوم محاكاة 0.1% لكل تنفيذ",13,muted)
        autoSwitch = Switch(this).apply {
            text = "فتح صفقات تجريبية آلياً"
            setTextColor(Color.WHITE)
            isChecked = false
            setOnCheckedChangeListener { _, checked ->
                auto = checked && !riskBlocked()
                if (checked && !auto) {
                    isChecked = false
                    note("الحد التراكمي للخسارة يمنع فتح الصفقات")
                }
                if (auto) autoCycle()
            }
        }
        page.addView(autoSwitch)
        val controls = LinearLayout(this)
        refresh = button("تحديث المؤشرات") { load() }
        controls.addView(refresh, weighted())
        controls.addView(button("إيقاف الآلي") { auto = false; autoSwitch.isChecked = false; note("تم إيقاف فتح الصفقات الآلية") },weighted())
        page.addView(controls)
        status = label(page,"بانتظار البيانات",13,muted)
        val tabs = LinearLayout(this)
        tabs.addView(button("فوري SPOT") { market="SPOT"; render() },weighted())
        tabs.addView(button("عقود FUTURES") { market="FUTURES"; render() },weighted())
        page.addView(tabs)
        marketBox = vertical(page)
        label(page,"الصفقات المفتوحة",20,Color.WHITE,true)
        positionsBox = vertical(page)
        label(page,"سجل المحاكاة",20,Color.WHITE,true)
        historyBox = vertical(page)
        page.addView(button("إعادة ضبط المحاكاة") {
            AlertDialog.Builder(this).setTitle("إعادة ضبط")
                .setMessage("حذف الصفقات والسجل وإعادة الرصيد إلى 1,000 USDT؟")
                .setNegativeButton("إلغاء",null)
                .setPositiveButton("إعادة ضبط") { _, _ ->
                    auto=false; autoSwitch.isChecked=false
                    generation++; positions.clear(); last.clear(); history.clear()
                    cash=1000.0; realized=0.0; save(); render()
                }.show()
        })
        label(page,"بيانات عامة من Binance، تطبيق مستقل للمحاكاة فقط. السعر والرسم يتحدثان أثناء فتح التطبيق، والمؤشرات من شموع مغلقة كل 15 دقيقة. لا توجد أوامر حقيقية، ولا تعمل المراقبة عند إغلاق التطبيق أو فقد البث.",13,muted)
        render()
    }
    override fun onStart() {
        super.onStart()
        active=true
        handler.removeCallbacks(timer)
        handler.removeCallbacks(uiTimer)
        for(m in markets) connect(m)
        handler.post(timer)
        handler.post(uiTimer)
    }
    override fun onStop() {
        active=false; auto=false
        autoSwitch.isChecked=false
        generation++
        handler.removeCallbacks(timer)
        handler.removeCallbacks(uiTimer)
        val oldFeeds=feeds.values.toList()
        feeds.clear()
        oldFeeds.forEach { it.cancel() }
        ticks.clear(); graph.clear(); feedSeen.clear(); retryAt.clear(); delays.clear()
        render()
        super.onStop()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pool.shutdownNow()
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
        super.onDestroy()
    }
    private fun vertical(parent: LinearLayout): LinearLayout = LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        parent.addView(this)
    }
    private fun card(parent: LinearLayout): LinearLayout = LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(14),dp(12),dp(14),dp(12))
        background=GradientDrawable().apply { setColor(surface); cornerRadius=dp(14).toFloat() }
        val p=LinearLayout.LayoutParams(-1,-2)
        p.setMargins(0,dp(6),0,dp(8)); parent.addView(this,p)
    }
    private fun label(parent: LinearLayout, value: String, size: Int=15,
                      color: Int=Color.WHITE, bold: Boolean=false): TextView = TextView(this).apply {
        text=value; textSize=size.toFloat(); setTextColor(color)
        gravity=Gravity.START
        if(bold) setTypeface(null,Typeface.BOLD)
        setPadding(0,dp(4),0,dp(4))
        parent.addView(this)
    }
    private fun button(value: String, action: () -> Unit): Button = Button(this).apply {
        text=value; isAllCaps=false
        setOnClickListener { action() }
    }
    private fun weighted()=LinearLayout.LayoutParams(0,-2,1f)
    private fun note(s: String)=Toast.makeText(this,s,Toast.LENGTH_SHORT).show()
    private fun connect(m: String) {
        if(!active || feeds.containsKey(m)) return
        val streams=symbols.joinToString("/") { it.lowercase(Locale.US)+"@miniTicker" }
        // Public market data only. Futures regular market streams use the routed /market path.
        val base=if(m=="SPOT") "wss://stream.binance.com:443/stream?streams="
                 else "wss://fstream.binance.com/market/stream?streams="
        feedSeen[m]=SystemClock.elapsedRealtime()
        val request=Request.Builder().url(base+streams).build()
        val listener=object: WebSocketListener() {
            override fun onOpen(webSocket: WebSocket,response: Response) {
                handler.post {
                    if(active && feeds[m]===webSocket) feedSeen[m]=SystemClock.elapsedRealtime()
                }
            }
            override fun onMessage(webSocket: WebSocket,text: String) {
                try {
                    val json=JSONObject(text)
                    val d=json.optJSONObject("data") ?: json
                    val symbol=d.getString("s")
                    val price=d.getDouble("c")
                    val event=d.getLong("E")
                    val tick=Tick(price,event,SystemClock.elapsedRealtime())
                    if(symbol !in symbols || !price.isFinite() || price<=0) return
                    handler.post {
                        if(active && feeds[m]===webSocket && live(tick)) {
                            val k="$m:$symbol"
                            val previous=ticks[k]
                            if(previous==null || tick.event>=previous.event) {
                                feedSeen[m]=SystemClock.elapsedRealtime()
                                delays[m]=2000L
                                ticks[k]=tick
                                checkStop(k,tick)
                            }
                        }
                    }
                } catch (_: Exception) { }
            }
            override fun onFailure(webSocket: WebSocket,t: Throwable,response: Response?) {
                handler.post { failFeed(m,webSocket) }
            }
            override fun onClosed(webSocket: WebSocket,code: Int,reason: String) {
                handler.post { failFeed(m,webSocket) }
            }
            override fun onClosing(webSocket: WebSocket,code: Int,reason: String) {
                webSocket.close(1000,null)
                handler.post { failFeed(m,webSocket) }
            }
        }
        feeds[m]=client.newWebSocket(request,listener)
    }
    private fun failFeed(m: String,ws: WebSocket) {
        if(feeds[m]!==ws) return
        feeds.remove(m)
        ws.cancel()
        for(sym in symbols) {
            ticks.remove("$m:$sym"); graph.remove("$m:$sym")
        }
        val delay=delays[m] ?: 2000L
        retryAt[m]=SystemClock.elapsedRealtime()+delay
        delays[m]=(delay*2).coerceAtMost(60000L)
    }
    private fun checkStop(k: String,t: Tick) {
        val p=positions[k] ?: return
        if(!live(t)) return
        val stopped=if(p.side==1) t.price<=p.stop else t.price>=p.stop
        val target=if(p.side==1) t.price>=p.target else t.price<=p.target
        if(stopped || target) {
            close(p,t,if(stopped) "وقف الخسارة" else "جني الأرباح")
            if(riskBlocked()) { auto=false; autoSwitch.isChecked=false }
            save(); render()
        }
    }
    private fun autoCycle() {
        if(!active || !auto) return
        if(riskBlocked()) { auto=false; autoSwitch.isChecked=false; return }
        // Do not start new simulated orders with missing or stale market/indicator data.
        val keys=markets.flatMap { m -> symbols.map { "$m:$it" } }
        if(!keys.all { mayOpen(it) }) {
            // Existing stops are still monitored for any symbol with a fresh live tick.
            return
        }
        var changed=false
        for(k in keys) {
            val q=quotes[k] ?: continue
            val p=positions[k] ?: continue
            val tick=ticks[k] ?: continue
            if(q.signal == -p.side) {
                close(p,tick,"انعكاس الإشارة")
                changed=true
            }
        }
        for(k in keys) {
            val q=quotes[k] ?: continue
            if(q.signal!=0 && !(q.market=="SPOT" && q.signal<0)) {
                val sizeBefore=positions.size
                open(k,q.signal,false)
                if(positions.size>sizeBefore) changed=true
            }
        }
        if(riskBlocked()) { auto=false; autoSwitch.isChecked=false }
        if(changed) { save(); render() }
    }
    private fun load() {
        if(busy || !active) return
        busy=true; refresh.isEnabled=false
        val token=generation
        restStatus="جارٍ تحليل الشموع..."
        pool.execute {
            val batch=mutableListOf<Quote>()
            for(m in markets) for(s in symbols) {
                try { batch.add(analyze(m,s)) }
                catch (_: Exception) { }
            }
            runOnUiThread {
                if(isDestroyed) return@runOnUiThread
                busy=false; refresh.isEnabled=true
                if(!active || generation!=token) {
                    if(active) load()
                    return@runOnUiThread
                }
                batch.forEach { quotes[it.key]=it }
                restStatus="تحليل الشموع: ${batch.size}/6"
                autoCycle()
                updateLiveViews()
            }
        }
    }
    private fun ema(v: List<Double>, n: Int): List<Double> {
        val a=2.0/(n+1)
        val out=mutableListOf(v.first())
        for(x in v.drop(1)) out.add(a*x+(1-a)*out.last())
        return out
    }
    private fun analyze(m: String,s: String): Quote {
        val endpoint=if(m=="SPOT") "https://data-api.binance.vision/api/v3/klines"
                     else "https://fapi.binance.com/fapi/v1/klines"
        val conn=URL("$endpoint?symbol=$s&interval=15m&limit=120").openConnection() as HttpURLConnection
        conn.connectTimeout=15000; conn.readTimeout=15000
        conn.setRequestProperty("User-Agent","SmartTraderAI-Android")
        val rows=try {
            if(conn.responseCode != 200) error("HTTP ${conn.responseCode}")
            JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
        require(rows.length()>=60)
        val now=System.currentTimeMillis()
        val closed=(0 until rows.length()).map { rows.getJSONArray(it) }
            .filter { it.getLong(6)<now }
        require(closed.size>=50)
        val c=closed.map { it.getDouble(4) }
        val h=closed.map { it.getDouble(2) }
        val l=closed.map { it.getDouble(3) }
        require((c+h+l).all { it.isFinite() && it>0 })
        val fast=ema(c,20); val slow=ema(c,50)
        val macd=ema(c,12).zip(ema(c,26)) { a,b -> a-b }
        val line=ema(macd,9)
        val changes=c.zipWithNext { a,b -> b-a }
        val gains=changes.map { maxOf(it,0.0) }
        val losses=changes.map { maxOf(-it,0.0) }
        var g=gains.take(14).average(); var d=losses.take(14).average()
        for(i in 14 until gains.size) { g=(13*g+gains[i])/14; d=(13*d+losses[i])/14 }
        val rsi=if(d==0.0) { if(g==0.0) 50.0 else 100.0 } else 100-100/(1+g/d)
        val atr=(1 until c.size).map { i ->
            maxOf(h[i]-l[i],abs(h[i]-c[i-1]),abs(l[i]-c[i-1]))
        }.takeLast(14).average()
        var score=(if(fast.last()>slow.last()) 1 else -1)+(if(macd.last()>line.last()) 1 else -1)
        if(rsi in 45.0..68.0 || rsi<30.0) score++ else if(rsi>75.0) score--
        val sig=if(score>=2) 1 else if(score<=-2) -1 else 0
        val current=rows.getJSONArray(rows.length()-1)
        val price=current.getDouble(4)
        require(price.isFinite() && price>0 && atr.isFinite() && atr>=0)
        val received=System.currentTimeMillis()
        require(received-current.getLong(0) in -60000L..960000L)
        return Quote(m,s,price,rsi,atr,sig,closed.last().getLong(0),c,received)
    }

    private fun open(k: String,direction: Int,manual: Boolean) {
        fun reject(s: String) { if(manual) note(s) }
        if(!mayOpen(k)) { reject("انتظر اتصال البث وتحليل الشموع"); return }
        val q=quotes[k] ?: return
        val price=ticks[k]?.price ?: return
        if(riskBlocked() || positions.size>=3 || positions.containsKey(k) ||
            last[k]==q.candle || cash<=0 || (q.market=="SPOT" && direction<0)) {
            reject("فتح الصفقة غير متاح: حد المخاطر أو صفقة مكررة"); return
        }
        val distance=maxOf(q.atr*1.5,price*.003)
        val qty=minOf(cash*.01/(distance+2*price*feeRate),cash*.10/price)
        val margin=qty*price; val fee=margin*feeRate
        val stop=price-direction*distance
        val target=price+direction*2*distance
        if(margin<5 || margin+fee>cash || stop<=0 || target<=0 || !qty.isFinite()) {
            reject("رصيد أو حجم غير مناسب"); return
        }
        cash-=margin+fee
        positions[k]=Position(k,direction,price,qty,margin,fee,stop,target)
        last[k]=q.candle
        log("فتح $k • ${side(direction)} • ${money(price)}")
        if(manual) { save(); render() }
    }
    private fun net(p: Position,price: Double) =
        (price-p.entry)*p.qty*p.side-p.fee-price*p.qty*feeRate
    private fun close(p: Position,t: Tick,reason: String) {
        if(!active || positions[p.key]!=p || !live(t)) return
        val pnl=net(p,t.price)
        cash+=p.margin+pnl+p.fee
        realized+=pnl
        positions.remove(p.key)
        last[p.key]=(t.event/900000L)*900000L-900000L
        log("إغلاق ${p.key} • ${money(pnl)} USDT • $reason")
    }
    private fun log(s: String) {
        history.add(java.text.SimpleDateFormat("MM/dd HH:mm",java.util.Locale.US).format(java.util.Date())+" | "+s)
        while(history.size>200) history.removeAt(0)
    }
    private fun updateLiveViews() {
        val available=positions.values.all { live(ticks[it.key]) }
        val equity=if(available) cash+positions.values.sumOf { p ->
            p.margin+net(p,ticks[p.key]!!.price)+p.fee
        } else null
        summary.text="المتاح: ${money(cash)} USDT\n" +
            "قيمة المحفظة: ${equity?.let { money(it) } ?: "غير متاحة"} USDT\n" +
            "الربح/الخسارة المحققة: ${money(realized)} USDT"
        summary.setTextColor(if(realized<0) red else Color.WHITE)
        val spot=symbols.count { live(ticks["SPOT:$it"]) }
        val future=symbols.count { live(ticks["FUTURES:$it"]) }
        status.text="بث Spot: $spot/3  |  Futures: $future/3\n" +
            (if(spot+future==6) "متصل مباشرة" else if(spot+future>0) "اتصال جزئي" else "بانتظار البث / إعادة الاتصال") +
            " • $restStatus" + (if(riskBlocked()) " • حد الخسارة" else "")
        status.setTextColor(if(spot+future==6) green else gold)
        for((k,v) in marketViews) {
            val tick=ticks[k]
            val q=quotes[k]
            val isLive=live(tick)
            v.price.text=if(isLive) "${money(tick!!.price)} USDT" else if(q!=null)
                "${money(q.price)} USDT (آخر قراءة)" else "بانتظار السعر"
            v.price.setTextColor(if(isLive) green else muted)
            val ready=indicatorFresh(q,tick)
            v.info.text=if(q!=null) "RSI: ${money(q.rsi)} | ATR: ${money(q.atr)}\n" +
                (if(ready) "الإشارة: ${signal(q)}" else "بانتظار بيانات محدثة") else "بانتظار تحليل الشموع"
            val direction=q?.signal ?: 0
            v.info.setTextColor(if(!ready) muted else if(direction>0) green else if(direction<0) red else muted)
            val series=graph[k]?.toList() ?: emptyList()
            val liveGraph=isLive && series.size>=2
            (v.chart as PriceChart).setSeries(if(liveGraph) series else q?.closes ?: emptyList())
            v.caption.text=if(liveGraph) "بث مباشر • آخر ${series.size} عينة (عينة/ثانية)"
                else if(q!=null) "شموع 15 دقيقة • بانتظار الرسم المباشر" else "لا توجد بيانات للرسم"
            val allowed=mayOpen(k) && !positions.containsKey(k) && positions.size<3 && last[k]!=q?.candle
            v.buy.isEnabled=allowed
            v.sell?.isEnabled=allowed
        }
        for((k,v) in pnlViews) {
            val p=positions[k] ?: continue
            val tick=ticks[k]
            if(live(tick)) {
                val amount=net(p,tick!!.price)
                v.text="صافي نتيجة تقديرية: ${money(amount)} USDT"
                v.setTextColor(if(amount>=0) green else red)
            } else {
                v.text="السعر غير متاح • التقييم مؤجل"
                v.setTextColor(muted)
            }
            closeButtons[k]?.isEnabled=active && live(tick)
        }
    }
    private fun render() {
        marketBox.removeAllViews(); marketViews.clear()
        label(marketBox,if(market=="SPOT") "السوق الفوري" else "العقود الآجلة • محاكاة 1x",19,gold,true)
        for(symbol in symbols) {
            val k="$market:$symbol"
            val c=card(marketBox)
            label(c,symbol,19,Color.WHITE,true)
            val price=label(c,"بانتظار السعر",25,gold,true)
            val info=label(c,"بانتظار تحليل الشموع",14,muted)
            val chart=PriceChart(emptyList())
            c.addView(chart,LinearLayout.LayoutParams(-1,dp(115)))
            val caption=label(c,"بانتظار الرسم المباشر",12,muted)
            val row=LinearLayout(this)
            val buy=button("شراء تجريبي") { open(k,1,true) }
            row.addView(buy,weighted())
            val sell=if(market=="FUTURES") button("بيع تجريبي") { open(k,-1,true) } else null
            if(sell!=null) row.addView(sell,weighted())
            c.addView(row)
            marketViews[k]=MarketViews(price,info,chart,caption,buy,sell)
        }
        positionsBox.removeAllViews(); pnlViews.clear(); closeButtons.clear()
        if(positions.isEmpty()) label(positionsBox,"لا توجد صفقات مفتوحة",14,muted)
        for(p in positions.values.toList()) {
            val c=card(positionsBox)
            label(c,"${p.key} • ${side(p.side)}",16,gold,true)
            label(c,"الدخول: ${money(p.entry)} | المبلغ: ${money(p.margin)} USDT")
            label(c,"وقف الخسارة: ${money(p.stop)} | الهدف: ${money(p.target)}")
            pnlViews[p.key]=label(c,"بانتظار السعر",15,muted)
            val closeButton=button("إغلاق تجريبي") {
                val t=ticks[p.key]
                if(!live(t)) note("انتظر اتصال البث المباشر")
                else {
                    close(p,t!!,"يدوي")
                    if(riskBlocked()) { auto=false; autoSwitch.isChecked=false }
                    save(); render()
                }
            }
            closeButtons[p.key]=closeButton
            c.addView(closeButton)
        }
        historyBox.removeAllViews()
        if(history.isEmpty()) label(historyBox,"لا توجد عمليات مسجلة",14,muted)
        history.takeLast(30).reversed().forEach { label(historyBox,it,13,muted) }
        updateLiveViews()
    }
    private fun save() {
        val root=JSONObject()
        root.put("cash",cash); root.put("realized",realized)
        val a=JSONArray()
        positions.values.forEach { p ->
            a.put(JSONObject().put("key",p.key).put("side",p.side).put("entry",p.entry)
                .put("qty",p.qty).put("margin",p.margin).put("fee",p.fee)
                .put("stop",p.stop).put("target",p.target))
        }
        val candles=JSONObject(); last.forEach { (k,v) -> candles.put(k,v) }
        root.put("positions",a); root.put("last",candles); root.put("history",JSONArray(history))
        getSharedPreferences("paper_v2",MODE_PRIVATE).edit().putString("state",root.toString()).apply()
    }
    private fun restore() {
        val raw=getSharedPreferences("paper_v2",MODE_PRIVATE).getString("state",null) ?: return
        try {
            val r=JSONObject(raw)
            cash=r.getDouble("cash"); realized=r.getDouble("realized")
            require(cash.isFinite() && realized.isFinite())
            val a=r.getJSONArray("positions")
            for(i in 0 until a.length()) {
                val p=a.getJSONObject(i)
                val x=Position(p.getString("key"),p.getInt("side"),p.getDouble("entry"),
                    p.getDouble("qty"),p.getDouble("margin"),p.getDouble("fee"),p.getDouble("stop"),p.getDouble("target"))
                require(x.side==1 || x.side==-1)
                positions[x.key]=x
            }
            val l=r.getJSONObject("last")
            l.keys().forEach { k -> last[k]=l.getLong(k) }
            val h=r.getJSONArray("history")
            for(i in 0 until h.length()) history.add(h.getString(i))
        } catch(e: Exception) {
            cash=1000.0; realized=0.0; positions.clear(); last.clear(); history.clear()
            log("تعذر قراءة سجل المحاكاة السابق؛ تمت إعادة الضبط")
        }
    }

    inner class PriceChart(private var values: List<Double>) : View(this@MainActivity) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        fun setSeries(next: List<Double>) {
            if(values!=next) { values=next.toList(); invalidate() }
        }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if(values.size<2) return
            val low=values.minOrNull() ?: return
            val high=values.maxOrNull() ?: return
            val spread=(high-low).coerceAtLeast(maxOf(high*0.00001,0.00000001))
            val bottom=(high+low-spread)/2
            val pad=dp(8).toFloat()
            val w=width-2*pad; val h=height-2*pad
            paint.color=Color.rgb(60,75,92); paint.strokeWidth=1f
            for(i in 0..4) {
                val y=pad+h*i/4
                canvas.drawLine(pad,y,width-pad,y,paint)
            }
            val path=Path()
            values.forEachIndexed { i,v ->
                val x=pad+w*i/(values.size-1)
                val y=pad+h*(1-(v-bottom)/spread).toFloat()
                if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
            }
            paint.color=green; paint.strokeWidth=dp(2).toFloat(); paint.style=Paint.Style.STROKE
            canvas.drawPath(path,paint)
            paint.style=Paint.Style.FILL
        }
    }
}
