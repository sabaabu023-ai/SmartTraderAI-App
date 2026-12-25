package com.smarttraderai.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun money(n: Double) = fmt.format(n)
    private fun signal(q: Quote) = when(q.signal) { 1 -> "شراء محتمل"; -1 -> "بيع محتمل"; else -> "انتظار" }
    private fun side(n: Int) = if(n == 1) "شراء" else "بيع على المكشوف"
    private fun fresh(q: Quote?) = q != null && System.currentTimeMillis()-q.at in 0L..120000L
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
        label(page,"Smart Trader AI",27,gold,true)
        label(page,"المتداول الذكي  •  محاكاة فقط  •  1x",14,green,true)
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
                if (auto) load()
            }
        }
        page.addView(autoSwitch)
        val controls = LinearLayout(this)
        refresh = button("تحديث الآن") { load() }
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
        label(page,"لا يوجد اتصال بحساب Binance أو تنفيذ حقيقي. الأسعار والإشارات للتجربة فقط. التحديث الآلي يعمل أثناء ظهور التطبيق؛ وقف الخسارة ليس مضموناً بين التحديثات.",13,muted)
        render()
    }
    override fun onStart() {
        super.onStart()
        active=true
        handler.removeCallbacks(timer)
        handler.post(timer)
    }
    override fun onStop() {
        active=false; auto=false
        autoSwitch.isChecked=false
        generation++
        handler.removeCallbacks(timer)
        super.onStop()
    }
    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pool.shutdownNow()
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
    private fun load() {
        if(busy || !active) return
        busy=true; refresh.isEnabled=false
        val token=generation
        status.text="جارٍ تحديث بيانات Binance..."
        pool.execute {
            val batch=mutableListOf<Quote>()
            val failures=mutableListOf<String>()
            for(m in listOf("SPOT","FUTURES")) for(s in symbols) {
                try { batch.add(analyze(m,s)) }
                catch(e: Exception) { failures.add("$m $s") }
            }
            runOnUiThread {
                if(isDestroyed) return@runOnUiThread
                busy=false; refresh.isEnabled=true
                if(!active || generation != token) return@runOnUiThread
                quotes.clear()
                batch.forEach { quotes[it.key]=it }
                batch.forEach { q ->
                    val p=positions[q.key] ?: return@forEach
                    if(!fresh(q)) return@forEach
                    val stopped=if(p.side==1) q.price<=p.stop else q.price>=p.stop
                    val target=if(p.side==1) q.price>=p.target else q.price<=p.target
                    if(stopped || target) close(p,q,if(stopped) "وقف الخسارة" else "جني الأرباح")
                    else if(auto && q.signal == -p.side) close(p,q,"انعكاس الإشارة")
                }
                if(riskBlocked()) { auto=false; autoSwitch.isChecked=false }
                if(auto && failures.isEmpty()) batch.forEach { q ->
                    if(q.signal!=0 && !(q.market=="SPOT" && q.signal<0) &&
                        !positions.containsKey(q.key) && last[q.key]!=q.candle) {
                        open(q,q.signal,false)
                    }
                }
                save(); render()
                status.text="تحديث: ${batch.size}/6 | " +
                    (if(failures.isEmpty()) "تم بنجاح" else "بيانات غير متاحة: "+failures.joinToString("، ")) +
                    (if(riskBlocked()) " | توقف فتح الصفقات عند حد الخسارة" else "")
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
        val closed=(0 until rows.length()-1).map { rows.getJSONArray(it) }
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
        val now=System.currentTimeMillis()
        require(now-current.getLong(0) in -60000L..960000L)
        return Quote(m,s,price,rsi,atr,sig,closed.last().getLong(0),c,now)
    }

    private fun open(q: Quote, direction: Int, manual: Boolean) {
        fun reject(s: String) { if(manual) note(s) }
        if(!fresh(q) || quotes[q.key]!=q || busy) { reject("حدّث البيانات أولاً"); return }
        if(riskBlocked() || positions.size>=3 || positions.containsKey(q.key) ||
            last[q.key]==q.candle || cash<=0 || (q.market=="SPOT" && direction<0)) {
            reject("فتح الصفقة غير متاح: حد المخاطر أو صفقة مكررة"); return
        }
        val distance=maxOf(q.atr*1.5,q.price*.003)
        val qty=minOf(cash*.01/(distance+2*q.price*feeRate),cash*.10/q.price)
        val margin=qty*q.price; val fee=margin*feeRate
        val stop=q.price-direction*distance
        val target=q.price+direction*2*distance
        if(margin<5 || margin+fee>cash || stop<=0 || target<=0 || !qty.isFinite()) {
            reject("رصيد أو حجم غير مناسب"); return
        }
        cash-=margin+fee
        positions[q.key]=Position(q.key,direction,q.price,qty,margin,fee,stop,target)
        last[q.key]=q.candle
        log("فتح ${q.key} • ${side(direction)} • ${money(q.price)}")
        if(manual) { save(); render() }
    }
    private fun net(p: Position, price: Double) =
        (price-p.entry)*p.qty*p.side-p.fee-price*p.qty*feeRate
    private fun close(p: Position,q: Quote,reason: String) {
        if(positions[p.key]!=p || !fresh(q)) return
        val pnl=net(p,q.price)
        cash+=p.margin+pnl+p.fee
        realized+=pnl
        positions.remove(p.key)
        last[p.key]=q.candle
        log("إغلاق ${p.key} • ${money(pnl)} USDT • $reason")
    }
    private fun log(s: String) {
        history.add(java.text.SimpleDateFormat("MM/dd HH:mm",java.util.Locale.US).format(java.util.Date())+" | "+s)
        while(history.size>200) history.removeAt(0)
    }
    private fun render() {
        val available=positions.values.all { fresh(quotes[it.key]) }
        val equity=if(available) cash+positions.values.sumOf { p ->
            p.margin+net(p,quotes[p.key]!!.price)+p.fee
        } else null
        summary.text="المتاح: ${money(cash)} USDT\n" +
            "قيمة المحفظة: ${equity?.let { money(it) } ?: "غير متاحة"} USDT\n" +
            "الربح/الخسارة المحققة: ${money(realized)} USDT"
        summary.setTextColor(if(realized<0) red else Color.WHITE)
        marketBox.removeAllViews()
        label(marketBox,if(market=="SPOT") "السوق الفوري" else "العقود الآجلة • محاكاة 1x",19,gold,true)
        if(quotes.values.none { it.market==market }) label(marketBox,"لا توجد بيانات. اضغط تحديث.",14,muted)
        for(q in quotes.values.filter { it.market==market }) {
            val c=card(marketBox)
            label(c,q.symbol,19,Color.WHITE,true)
            label(c,"${money(q.price)} USDT",25,gold,true)
            label(c,"الإشارة: ${signal(q)} | RSI: ${money(q.rsi)} | ATR: ${money(q.atr)}",14,
                if(q.signal>0) green else if(q.signal<0) red else muted)
            c.addView(PriceChart(q.closes),LinearLayout.LayoutParams(-1,dp(115)))
            label(c,"شموع 15 دقيقة مغلقة • آخر ${q.closes.size} شمعة",12,muted)
            val row=LinearLayout(this)
            row.addView(button("شراء تجريبي") { open(q,1,true) },weighted())
            if(q.market=="FUTURES") row.addView(button("بيع تجريبي") { open(q,-1,true) },weighted())
            c.addView(row)
        }
        positionsBox.removeAllViews()
        if(positions.isEmpty()) label(positionsBox,"لا توجد صفقات مفتوحة",14,muted)
        for(p in positions.values.toList()) {
            val c=card(positionsBox); val q=quotes[p.key]
            label(c,"${p.key} • ${side(p.side)}",16,gold,true)
            label(c,"الدخول: ${money(p.entry)} | المبلغ: ${money(p.margin)} USDT")
            label(c,"وقف الخسارة: ${money(p.stop)} | الهدف: ${money(p.target)}")
            label(c,if(fresh(q)) "صافي نتيجة تقديرية: ${money(net(p,q!!.price))} USDT" else "السعر غير متاح أو قديم")
            c.addView(button("إغلاق تجريبي") {
                val current=quotes[p.key]
                if(!fresh(current) || busy) note("حدّث الأسعار أولاً")
                else {
                    close(p,current!!,"يدوي")
                    if(riskBlocked()) { auto=false; autoSwitch.isChecked=false }
                    save(); render()
                }
            })
        }
        historyBox.removeAllViews()
        if(history.isEmpty()) label(historyBox,"لا توجد عمليات مسجلة",14,muted)
        history.takeLast(30).reversed().forEach { label(historyBox,it,13,muted) }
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

    inner class PriceChart(private val values: List<Double>) : View(this@MainActivity) {
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if(values.size<2) return
            val low=values.minOrNull() ?: return
            val high=values.maxOrNull() ?: return
            val spread=(high-low).coerceAtLeast(0.00000001)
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
                val y=pad+h*(1-(v-low)/spread).toFloat()
                if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
            }
            paint.color=green; paint.strokeWidth=dp(2).toFloat(); paint.style=Paint.Style.STROKE
            canvas.drawPath(path,paint)
            paint.style=Paint.Style.FILL
        }
    }
}
