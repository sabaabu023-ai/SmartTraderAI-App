package com.smarttraderai.app

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.*
import android.view.*
import android.widget.*
import android.graphics.drawable.GradientDrawable
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.Locale
import kotlin.math.abs

data class Quote(val price:Double,val change:Double,val time:Long)
data class Trade(val market:String,val symbol:String,val side:String,val entry:Double,val qty:Double,val stop:Double,val target:Double)

class MainActivity:Activity(){
    private val bg=0xff0b111b.toInt()
    private val panel=0xff142235.toInt()
    private val gold=0xffe5bd72.toInt()
    private val green=0xff45d6b0.toInt()
    private val red=0xffed6c7c.toInt()
    private val muted=0xffa4b5c9.toInt()
    private val main=Handler(Looper.getMainLooper())
    private val io=Executors.newSingleThreadExecutor()
    private val client=OkHttpClient.Builder().pingInterval(20,TimeUnit.SECONDS).build()
    private val sockets=mutableListOf<WebSocket>()
    private val quotes=mutableMapOf<String,Quote>()
    private val series=mutableMapOf<String,MutableList<Double>>()
    private val indicators=mutableMapOf<String,Pair<Double,Double>>()
    private val trades=mutableListOf<Trade>()
    private val history=mutableListOf<String>()
    private val names=listOf("BTCUSDT","ETHUSDT","SOLUSDT")
    private lateinit var root:LinearLayout
    private lateinit var content:LinearLayout
    private lateinit var chart:ChartView
    private lateinit var priceText:TextView
    private lateinit var wallet:TextView
    private lateinit var state:TextView
    private var market="SPOT"
    private var symbol="BTCUSDT"
    private var tab=0
    private var cash=1000.0
    private var realized=0.0
    private var auto=false
    private var running=false
    private var generation=0
    private val prefs by lazy{getSharedPreferences("paper_v31",MODE_PRIVATE)}
    private fun key(m:String,s:String)="$m:$s"
    private fun f(v:Double)=String.format(Locale.US,"%,.2f",v)
    private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);loadState();buildShell();navigate(0);loadHistory()}
    override fun onStart(){super.onStart();running=true;connect()}
    override fun onStop(){running=false;generation++;sockets.forEach{it.cancel()};sockets.clear();super.onStop()}
    override fun onDestroy(){client.dispatcher.cancelAll();io.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy()}
    private fun saveState(){val a=JSONArray();trades.forEach{a.put(JSONObject().put("m",it.market).put("s",it.symbol).put("d",it.side).put("e",it.entry).put("q",it.qty).put("sl",it.stop).put("tp",it.target))};val h=JSONArray();history.forEach{h.put(it)};prefs.edit().putFloat("cash",cash.toFloat()).putFloat("real",realized.toFloat()).putString("trades",a.toString()).putString("history",h.toString()).apply()}
    private fun loadState(){cash=prefs.getFloat("cash",1000f).toDouble();realized=prefs.getFloat("real",0f).toDouble();try{val a=JSONArray(prefs.getString("trades","[]"));for(i in 0 until a.length()){val o=a.getJSONObject(i);trades.add(Trade(o.getString("m"),o.getString("s"),o.getString("d"),o.getDouble("e"),o.getDouble("q"),o.getDouble("sl"),o.getDouble("tp")))}}catch(_:Exception){};try{val h=JSONArray(prefs.getString("history","[]"));for(i in 0 until h.length())history.add(h.getString(i))}catch(_:Exception){}}
    private fun shape(c:Int,r:Int=16)=GradientDrawable().apply{setColor(c);cornerRadius=dp(r).toFloat()}
    private fun text(s:String,z:Int,c:Int=Color.WHITE,b:Boolean=false)=TextView(this).apply{text=s;textSize=z.toFloat();setTextColor(c);if(b)setTypeface(null,Typeface.BOLD)}
    private fun box()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(15),dp(14),dp(15),dp(14));background=shape(panel)}
    private fun add(p:LinearLayout,v:View,t:Int=8){p.addView(v,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(t)})}
    private fun button(s:String,c:Int=panel,a:()->Unit)=TextView(this).apply{text=s;textSize=15f;gravity=Gravity.CENTER;setTextColor(Color.WHITE);setPadding(dp(10),dp(14),dp(10),dp(14));background=shape(c,10);setOnClickListener{a()}}
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun rb(r:LinearLayout,s:String,c:Int,a:()->Unit){r.addView(button(s,c,a),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(3),0,dp(3),0)})}
    private fun label(p:LinearLayout,s:String,z:Int=14,c:Int=muted){add(p,text(s,z,c),5)}
    private fun msg(s:String){Toast.makeText(this,s,Toast.LENGTH_SHORT).show()}
    private fun buildShell(){root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(bg);setPadding(dp(14),dp(20),dp(14),dp(10))};setContentView(root);val h=row();h.addView(ImageView(this).apply{setImageResource(R.drawable.ic_logo)},LinearLayout.LayoutParams(dp(44),dp(44)));val b=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL};b.addView(text("SMART TRADER AI",20,gold,true));b.addView(text("المتداول الذكي • محاكاة فقط",11,muted));h.addView(b,LinearLayout.LayoutParams(0,-2,1f).apply{leftMargin=dp(8)});state=text("● اتصال",12,muted);h.addView(state);add(root,h,0);val scroll=ScrollView(this);content=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(0,dp(10),0,dp(10))};scroll.addView(content);root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));val nav=row();listOf("الرئيسية","الأسواق","التداول","الصفقات","الإعدادات").forEachIndexed{i,s->nav.addView(text(s,12,muted,true).apply{gravity=Gravity.CENTER;setPadding(0,dp(14),0,dp(8));setOnClickListener{navigate(i)}},LinearLayout.LayoutParams(0,-2,1f))};add(root,nav,0)}
    private fun navigate(n:Int){tab=n;content.removeAllViews();when(n){0->home();1->markets();2->trading();3->positions();4->settings()}}
    private fun pnl(t:Trade,p:Double)=(if(t.side=="BUY")p-t.entry else t.entry-p)*t.qty
    private fun equity()=cash+trades.sumOf{t->quotes[key(t.market,t.symbol)]?.let{pnl(t,it.price)}?:0.0}
    private fun available()=(cash-trades.sumOf{it.entry*it.qty}).coerceAtLeast(0.0)
    private fun home(){val w=box();wallet=text("",24,gold,true);add(w,wallet);add(content,w);val c=box();label(c,"السعر المباشر • BTC / USDT");priceText=text("—",29,Color.WHITE,true);add(c,priceText);chart=ChartView();add(c,chart);val b=row();rb(b,"الأسواق",panel){navigate(1)};rb(b,"التداول",0xff16876d.toInt()){navigate(2)};add(c,b);add(content,c);val a=box();label(a,"التداول الآلي التجريبي",17,gold);add(a,button(if(auto)"إيقاف الآلي" else "تشغيل الآلي"){auto=!auto;navigate(0)});label(a,"أثناء فتح التطبيق فقط • لا أوامر حقيقية",12);add(content,a);updateLive()}
    private fun markets(){val r=row();rb(r,"Spot",if(market=="SPOT")gold else panel){market="SPOT";navigate(1)};rb(r,"Futures 1x",if(market=="FUTURES")gold else panel){market="FUTURES";navigate(1)};add(content,r);names.forEach{s->val q=quotes[key(market,s)];val c=box();label(c,s,18,gold);label(c,q?.let{f(it.price)+" USDT  |  "+f(it.change)+"%"}?:"بانتظار السعر",18,if((q?.change?:0.0)>=0)green else red);add(c,button("فتح الرسم"){symbol=s;navigate(2)});add(content,c)};add(content,button("تحديث التحليل"){loadHistory();msg("جارٍ تحديث البيانات")})}
    private fun trading(){val r=row();rb(r,"Spot",panel){market="SPOT";navigate(2)};rb(r,"Futures 1x",panel){market="FUTURES";navigate(2)};add(content,r);val c=box();label(c,"$market • $symbol",20,gold);val q=quotes[key(market,symbol)];priceText=text(q?.let{f(it.price)+" USDT"}?:"بانتظار البث",25,Color.WHITE);add(c,priceText);chart=ChartView();add(c,chart);val ind=indicators[key(market,symbol)];label(c,ind?.let{"RSI ${f(it.first)} | ATR ${f(it.second)}"}?:"جارٍ حساب المؤشرات");val b=row();rb(b,"شراء تجريبي",0xff16876d.toInt()){openTrade("BUY")};if(market=="FUTURES")rb(b,"بيع تجريبي",0xffa63b4c.toInt()){openTrade("SELL")};add(c,b);add(content,c);names.forEach{s->add(content,button(s,if(s==symbol)0xff314762.toInt() else panel){symbol=s;navigate(2)})}}
    private fun positions(){val w=box();label(w,"قيمة المحفظة: ${f(equity())} USDT",22,gold);label(w,"المحقق: ${f(realized)} USDT");add(content,w);if(trades.isEmpty())label(content,"لا توجد صفقات مفتوحة");trades.toList().forEach{t->val c=box();label(c,"${t.market} • ${t.symbol} • ${t.side}",17,gold);val p=quotes[key(t.market,t.symbol)]?.price?:t.entry;label(c,"الدخول ${f(t.entry)} | الحالي ${f(p)}");label(c,"النتيجة ${f(pnl(t,p))} USDT",17,if(pnl(t,p)>=0)green else red);label(c,"وقف ${f(t.stop)} | هدف ${f(t.target)}");add(c,button("إغلاق تجريبي",0xffa63b4c.toInt()){if(fresh(t.market,t.symbol)){closeTrade(t,p,"يدوي");navigate(3)}else msg("السعر غير محدث")});add(content,c)};val h=box();label(h,"سجل الصفقات",20,gold);history.takeLast(30).reversed().forEach{label(h,it,12)};add(content,h)}
    private fun settings(){val c=box();label(c,"الإعدادات وإدارة المخاطر",22,gold);listOf("الرصيد الابتدائي: 1000 USDT","الرافعة الافتراضية: 1x","الحد الأقصى لكل صفقة: 20% من المتاح","مخاطرة مستهدفة: 1%","وقف الخسارة: 1.5 × ATR","جني الأرباح: 3 × ATR","لا توجد مفاتيح API أو تداول حقيقي").forEach{label(c,it)};add(content,c)}
    private fun fresh(m:String,s:String)=quotes[key(m,s)]?.let{System.currentTimeMillis()-it.time<15000}==true
    private fun openTrade(side:String){val q=quotes[key(market,symbol)];val atr=indicators[key(market,symbol)]?.second;if(q==null||atr==null||!fresh(market,symbol)||atr<=0){msg("انتظر بيانات حديثة وتحليلاً صالحاً");return};if(trades.any{it.market==market&&it.symbol==symbol}){msg("توجد صفقة مفتوحة");return};val av=available();val d=atr*1.5;val qty=minOf(av*0.01/d,av*0.20/q.price);if(qty<=0||d>=q.price){msg("لا يمكن فتح الصفقة");return};val dir=if(side=="BUY")1 else -1;trades.add(Trade(market,symbol,side,q.price,qty,q.price-dir*d,q.price+dir*atr*3));history.add("فتح $symbol $side عند ${f(q.price)}");saveState();msg("تم فتح صفقة ورقية")}
    private fun closeTrade(t:Trade,p:Double,reason:String){val gain=pnl(t,p);cash+=gain;realized+=gain;trades.remove(t);history.add("إغلاق ${t.symbol}: ${f(gain)} USDT • $reason");saveState()}
    private fun monitor(){trades.toList().forEach{t->val q=quotes[key(t.market,t.symbol)]?:return@forEach;if(!fresh(t.market,t.symbol))return@forEach;val stop=if(t.side=="BUY")q.price<=t.stop else q.price>=t.stop;val target=if(t.side=="BUY")q.price>=t.target else q.price<=t.target;if(stop||target)closeTrade(t,q.price,if(stop)"وقف الخسارة" else "جني الأرباح")}}
    private fun connect(){generation++;val g=generation;sockets.forEach{it.cancel()};sockets.clear();listOf("SPOT" to "wss://stream.binance.com:9443/stream?streams=","FUTURES" to "wss://fstream.binance.com/stream?streams=").forEach{(m,base)->val url=base+names.joinToString("/"){it.lowercase(Locale.US)+"@ticker"};val listener=object:WebSocketListener(){override fun onOpen(webSocket:WebSocket,response:Response){main.post{if(g==generation)state.text="● بث مباشر"}};override fun onMessage(webSocket:WebSocket,text:String){try{val o=JSONObject(text).getJSONObject("data");val s=o.getString("s");val p=o.getString("c").toDouble();val ch=o.getString("P").toDouble();main.post{if(g==generation&&running&&p.isFinite()&&p>0){val k=key(m,s);quotes[k]=Quote(p,ch,System.currentTimeMillis());val a=series.getOrPut(k){mutableListOf()};a.add(p);if(a.size>160)a.removeAt(0);monitor();if(auto)openAuto(m,s);updateLive()}}}catch(_:Exception){}};override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){main.post{if(g==generation&&running){state.text="● إعادة الاتصال";main.postDelayed({if(g==generation&&running)connect()},5000)}}};override fun onClosed(webSocket:WebSocket,code:Int,reason:String){main.post{if(g==generation&&running){state.text="● إعادة الاتصال";main.postDelayed({if(g==generation&&running)connect()},5000)}}}};sockets.add(client.newWebSocket(Request.Builder().url(url).build(),listener))}}
    private fun openAuto(m:String,s:String){if(trades.any{it.market==m&&it.symbol==s})return;val q=quotes[key(m,s)]?:return;val ind=indicators[key(m,s)]?:return;if(ind.first !in 45.0..60.0)return;val d=ind.second*1.5;val av=available();if(d<=0||d>=q.price||av<=0)return;val qty=minOf(av*0.01/d,av*0.20/q.price);if(qty<=0)return;trades.add(Trade(m,s,"BUY",q.price,qty,q.price-d,q.price+ind.second*3));history.add("فتح آلي $s عند ${f(q.price)}");saveState()}
    private fun updateLive(){if(tab==0&&::priceText.isInitialized){quotes[key("SPOT","BTCUSDT")]?.let{priceText.text=f(it.price)+" USDT"};wallet.text="قيمة المحفظة: ${f(equity())} USDT\nالمتاح: ${f(available())} USDT\nالمحقق: ${f(realized)} USDT";chart.invalidate()};if(tab==2&&::chart.isInitialized){quotes[key(market,symbol)]?.let{priceText.text=f(it.price)+" USDT"};chart.invalidate()}}
    private fun loadHistory(){io.execute{for(m in listOf("SPOT","FUTURES"))for(s in names){try{val base=if(m=="SPOT")"https://data-api.binance.vision/api/v3/klines" else "https://fapi.binance.com/fapi/v1/klines";val req=Request.Builder().url("$base?symbol=$s&interval=15m&limit=120").build();client.newCall(req).execute().use{resp->if(!resp.isSuccessful)throw Exception("HTTP");val a=JSONArray(resp.body!!.string());val closes=mutableListOf<Double>();val highs=mutableListOf<Double>();val lows=mutableListOf<Double>();for(i in 0 until a.length()-1){val r=a.getJSONArray(i);closes.add(r.getString(4).toDouble());highs.add(r.getString(2).toDouble());lows.add(r.getString(3).toDouble())};val changes=closes.zipWithNext{a,b->b-a}.takeLast(14);val gain=changes.map{maxOf(it,0.0)}.average();val loss=changes.map{maxOf(-it,0.0)}.average();val rsi=if(loss==0.0){if(gain==0.0)50.0 else 100.0}else 100-100/(1+gain/loss);val atr=(1 until closes.size).map{i->maxOf(highs[i]-lows[i],abs(highs[i]-closes[i-1]),abs(lows[i]-closes[i-1]))}.takeLast(14).average();main.post{val k=key(m,s);indicators[k]=rsi to atr;if(series[k].isNullOrEmpty())series[k]=closes.toMutableList();if(tab==2&&m==market&&s==symbol)navigate(2);if(tab==1&&m==market)navigate(1)}}}catch(_:Exception){}}}}
    inner class ChartView:View(this@MainActivity){private val paint=Paint(Paint.ANTI_ALIAS_FLAG);override fun onMeasure(w:Int,h:Int){setMeasuredDimension(MeasureSpec.getSize(w),dp(150))};override fun onDraw(c:Canvas){super.onDraw(c);val k=if(tab==0)key("SPOT","BTCUSDT")else key(market,symbol);val a=series[k]?:return;if(a.size<2)return;val lo=a.minOrNull()?:return;val hi=a.maxOrNull()?:return;val range=(hi-lo).coerceAtLeast(0.000001);paint.color=0xff304256.toInt();paint.strokeWidth=dp(1).toFloat();for(i in 1..3)c.drawLine(0f,height*i/4f,width.toFloat(),height*i/4f,paint);val path=Path();a.forEachIndexed{i,v->val x=i.toFloat()/(a.size-1)*width;val y=height-((v-lo)/range*height).toFloat();if(i==0)path.moveTo(x,y)else path.lineTo(x,y)};paint.color=green;paint.strokeWidth=dp(2).toFloat();paint.style=Paint.Style.STROKE;c.drawPath(path,paint);paint.style=Paint.Style.FILL}}
}
