package com.smarttraderai.app;

import android.os.SystemClock;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import org.json.*;

final class MarketFeed {
    static final String SPOT="SPOT", FUTURES="FUTURES";
    static final long FRESH=30000, STREAM_FRESH=12000;
    static final class Quote {
        final String key; final double price,change,volume; final long event,received; final boolean stream;
        Quote(String k,double p,double c,double v,long e,long r,boolean s){key=k;price=p;change=c;volume=v;event=e;received=r;stream=s;}
        boolean fresh(){return SystemClock.elapsedRealtime()-received<=FRESH&&event>0&&System.currentTimeMillis()-event<=FRESH;}
    }
    static final class Bars {
        final List<Indicators.Candle> candles; final Indicators values; final long received;
        Bars(List<Indicators.Candle> c){candles=Collections.unmodifiableList(new ArrayList<>(c));values=Indicators.calculate(c,System.currentTimeMillis());received=SystemClock.elapsedRealtime();}
    }
    static final class State {
        final String market; volatile String error=""; volatile long lastStream=0,lastRest=0,connectedAt=0;
        volatile Set<String> symbols=Collections.emptySet(); volatile WebSocket socket;
        volatile long lastDiscovery=0; int attempt=0;
        State(String market){this.market=market;}
        String status(){
            long now=SystemClock.elapsedRealtime();
            if(lastStream>0&&now-lastStream<=STREAM_FRESH)return "بث مباشر";
            if(lastRest>0&&now-lastRest<=FRESH)return "تحديث REST";
            return "غير متصل";
        }
    }
    private final OkHttpClient rest=new OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS).build();
    private final OkHttpClient ws=rest.newBuilder().callTimeout(0,TimeUnit.MILLISECONDS).readTimeout(0,TimeUnit.MILLISECONDS).pingInterval(20,TimeUnit.SECONDS).build();
    private final ScheduledExecutorService scheduler=Executors.newScheduledThreadPool(2);
    private final ExecutorService chartIO=Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<String,Quote> quotes=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,Bars> history=new ConcurrentHashMap<>();
    final State spot=new State(SPOT), futures=new State(FUTURES);
    private volatile boolean active,chartBusy=false;
    private volatile int generation;
    private final List<ScheduledFuture<?>> tasks=new ArrayList<>();
    private final Map<String,Long> chartAttempts=new ConcurrentHashMap<>();
    private final boolean fixture;
    MarketFeed(boolean fixture){this.fixture=fixture;}
    State state(String m){return SPOT.equals(m)?spot:futures;}
    Quote quote(String k){return quotes.get(k);}
    Bars bars(String k){return history.get(k);}
    List<Quote> available(String market){
        ArrayList<Quote> out=new ArrayList<>();
        for(String k:state(market).symbols){
            Quote q=quotes.get(k);out.add(q!=null?q:new Quote(k,Double.NaN,Double.NaN,Double.NaN,0,-FRESH-1,false));
        }
        return out;
    }
    boolean listed(String key){return state(key.startsWith(SPOT+":")?SPOT:FUTURES).symbols.contains(key);}
    Map<String,Double> prices(){Map<String,Double> out=new HashMap<>();for(Quote q:quotes.values())out.put(q.key,q.price);return out;}
    private String base(State s){return SPOT.equals(s.market)?"https://data-api.binance.vision/api/v3":"https://fapi.binance.com/fapi/v1";}
    private String websocket(State s){
        if(SPOT.equals(s.market))return s.attempt%2==1?"wss://data-stream.binance.vision/ws/!miniTicker@arr":"wss://stream.binance.com:443/ws/!miniTicker@arr";
        return "wss://fstream.binance.com/market/ws/!ticker@arr";
    }
    private String get(String url)throws IOException {
        try(Response r=rest.newCall(new Request.Builder().url(url).build()).execute()){
            if(!r.isSuccessful()||r.body()==null)throw new IOException("HTTP "+r.code());
            return r.body().string();
        }
    }
    synchronized void start(){
        if(active)return;
        active=true; final int g=++generation;
        if(fixture){seed();return;}
        for(State s:Arrays.asList(spot,futures)){
            s.lastStream=0;s.lastRest=0;s.connectedAt=0;
            tasks.add(scheduler.scheduleWithFixedDelay(()->tick(s,g),0,4,TimeUnit.SECONDS));
        }
    }
    synchronized void stop(){
        active=false;generation++;
        for(ScheduledFuture<?> t:tasks)t.cancel(true);tasks.clear();
        for(State s:Arrays.asList(spot,futures)){
            WebSocket socket=s.socket;s.socket=null;if(socket!=null)socket.cancel();
            s.lastStream=0;s.lastRest=0;s.connectedAt=0;
        }
        quotes.clear();rest.dispatcher().cancelAll();
    }
    void dispose(){stop();scheduler.shutdownNow();chartIO.shutdownNow();rest.connectionPool().evictAll();}
    private boolean valid(int g){return active&&g==generation;}
    private void tick(State s,int g){
        if(!valid(g))return;
        long now=SystemClock.elapsedRealtime();
        try{
            if(s.symbols.isEmpty()||now-s.lastDiscovery>600000){
                JSONObject o=new JSONObject(get(base(s)+"/exchangeInfo"));
                Set<String> symbols=new HashSet<>(); JSONArray arr=o.getJSONArray("symbols");
                for(int i=0;i<arr.length();i++){
                    JSONObject x=arr.getJSONObject(i);
                    if(!"USDT".equals(x.optString("quoteAsset"))||!"TRADING".equals(x.optString("status")))continue;
                    if(FUTURES.equals(s.market)&&!"PERPETUAL".equals(x.optString("contractType")))continue;
                    if(SPOT.equals(s.market)&&!x.optBoolean("isSpotTradingAllowed",true))continue;
                    String symbol=x.optString("symbol");if(symbol.matches("[\\p{L}\\p{N}]+USDT"))symbols.add(s.market+":"+symbol);
                }
                if(!valid(g))return;
                if(symbols.isEmpty())throw new IOException("لا توجد أزواج متاحة");
                s.symbols=Collections.unmodifiableSet(symbols);s.lastDiscovery=now;
            }
        }catch(Exception e){if(valid(g))s.error="قائمة الأزواج: "+e.getMessage();}
        if(!valid(g))return;
        now=SystemClock.elapsedRealtime();
        if(s.socket==null||now-Math.max(s.connectedAt,s.lastStream)>20000){
            synchronized(this){
                if(!valid(g))return;
                if(s.socket!=null)s.socket.cancel();
                s.socket=null;s.lastStream=0;s.connectedAt=now;s.attempt++;
                connect(s,g);
            }
        }
        boolean live=s.lastStream>0&&now-s.lastStream<STREAM_FRESH;
        long period=live?60000:12000;
        if(s.lastRest==0||now-s.lastRest>period){
            try{
                JSONArray arr=new JSONArray(get(base(s)+"/ticker/24hr"));
                if(!valid(g))return;
                int count=ingest(s,arr,false,now,g);
                if(count>0){s.lastRest=SystemClock.elapsedRealtime();if(!live)s.error="";}
                else s.error="لم تصل أسعار REST صالحة";
            }catch(Exception e){if(valid(g))s.error="REST: "+e.getMessage();}
        }
    }
    private void connect(State s,int g){
        s.socket=ws.newWebSocket(new Request.Builder().url(websocket(s)).build(),new WebSocketListener(){
            @Override public void onMessage(WebSocket socket,String body){
                if(!valid(g)||s.socket!=socket)return;
                try{
                    int n=ingest(s,new JSONArray(body),true,SystemClock.elapsedRealtime(),g);
                    if(n>0&&valid(g)&&s.socket==socket){s.lastStream=SystemClock.elapsedRealtime();s.error="";}
                }catch(Exception e){if(valid(g))s.error="صيغة البث: "+e.getMessage();}
            }
            @Override public void onFailure(WebSocket socket,Throwable t,Response r){lost(socket,r==null?t.getMessage():"HTTP "+r.code());}
            @Override public void onClosed(WebSocket socket,int code,String reason){lost(socket,"أغلق البث "+code);}
            private void lost(WebSocket socket,String error){
                synchronized(MarketFeed.this){
                    if(valid(g)&&s.socket==socket){s.socket=null;s.lastStream=0;s.error="بث: "+error;}
                }
            }
        });
    }
    static Quote parse(String market,JSONObject x,boolean stream,long received,long now){
        String symbol=x.optString(stream?"s":"symbol");
        if(!symbol.matches("[\\p{L}\\p{N}]+USDT"))return null;
        double price=x.optDouble(stream?"c":"lastPrice",Double.NaN);
        if(!PaperEngine.positive(price))return null;
        long event=x.optLong(stream?"E":"closeTime",0);
        if(event<=0||event<now-120000||event>now+60000)return null;
        double change=x.optDouble(stream?"P":"priceChangePercent",Double.NaN);
        if(!Double.isFinite(change)){
            double open=x.optDouble(stream?"o":"openPrice",Double.NaN);
            if(PaperEngine.positive(open))change=(price/open-1)*100;
        }
        double volume=x.optDouble(stream?"q":"quoteVolume",Double.NaN);
        return new Quote(market+":"+symbol,price,change,volume,event,received,stream);
    }
    private int ingest(State s,JSONArray arr,boolean stream,long received,int g){
        int count=0;long now=System.currentTimeMillis();
        for(int i=0;i<arr.length();i++){
            JSONObject x=arr.optJSONObject(i);if(x==null)continue;
            Quote q=parse(s.market,x,stream,received,now);if(q==null||!s.symbols.contains(q.key))continue;
            if(!valid(g))break;
            quotes.compute(q.key,(k,old)->!valid(g)?old:old==null||q.event>=old.event&&q.received>=old.received?q:old);
            if(q.fresh())count++;
        }
        return count;
    }
    void requestBars(String key){
        if(!active||fixture||chartBusy||!listed(key))return;
        long now=SystemClock.elapsedRealtime();
        if(now-chartAttempts.getOrDefault(key,-60000L)<30000)return;
        Bars b=history.get(key);
        if(b!=null&&now-b.received<60000)return;
        chartBusy=true;chartAttempts.put(key,now);int g=generation;
        chartIO.execute(()->{
            try{
                String[] parts=key.split(":");
                JSONArray rows=new JSONArray(get(base(state(parts[0]))+"/klines?symbol="+java.net.URLEncoder.encode(parts[1],"UTF-8")+"&interval=15m&limit=120"));
                List<Indicators.Candle> candles=new ArrayList<>();
                for(int i=0;i<rows.length();i++){
                    JSONArray a=rows.getJSONArray(i);
                    double o=a.getDouble(1),h=a.getDouble(2),l=a.getDouble(3),c=a.getDouble(4);
                    if(PaperEngine.positive(o)&&PaperEngine.positive(h)&&PaperEngine.positive(l)&&PaperEngine.positive(c)&&h>=Math.max(o,c)&&l<=Math.min(o,c))candles.add(new Indicators.Candle(a.getLong(0),o,h,l,c));
                }
                if(valid(g)&&!candles.isEmpty()) {
                    if(history.size()>40)history.clear();
                    history.put(key,new Bars(candles));
                }
            }catch(Exception e){if(valid(g))state(key.split(":")[0]).error="الشموع: "+e.getMessage();}
            finally{chartBusy=false;}
        });
    }
    private void seed(){
        long now=System.currentTimeMillis(), elapsed=SystemClock.elapsedRealtime();
        for(State s:Arrays.asList(spot,futures)){
            String k=s.market+":BTCUSDT";s.symbols=Collections.singleton(k);s.lastRest=elapsed;
            quotes.put(k,new Quote(k,100,2,1000000,now,elapsed,false));
            ArrayList<Indicators.Candle> candles=new ArrayList<>();
            long start=(now/Indicators.INTERVAL-119)*Indicators.INTERVAL;
            for(int i=0;i<120;i++){
                double p=95+i*.04+Math.sin(i*.4)*.5;
                candles.add(new Indicators.Candle(start+i*Indicators.INTERVAL,p,p+.3,p-.3,p+.1));
            }
            history.put(k,new Bars(candles));
        }
    }
}
