package com.smarttraderai.app;

import android.os.SystemClock;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import okhttp3.*;
import org.json.*;

final class MarketFeed {
    static final String SPOT="SPOT", FUTURES="FUTURES";
    static final long FRESH=30000, STREAM_FRESH=12000;
    static final class Quote {
        final String key; final double price,change,volume; final long event,received; final boolean stream;
        Quote(String k,double p,double c,double v,long e,long r,boolean s){key=k;price=p;change=c;volume=v;event=e;received=r;stream=s;}
        long receivedAge(){return SystemClock.elapsedRealtime()-received;}
        long sourceAge(){return System.currentTimeMillis()-event;}
        boolean fresh(){return MarketIntelligence.quoteFresh(price,event,receivedAge(),System.currentTimeMillis());}
    }
    static final class Bars {
        final List<Indicators.Candle> candles; final Indicators values; final long received;
        Bars(List<Indicators.Candle> c,String frame){candles=Collections.unmodifiableList(new ArrayList<>(c));values=Indicators.calculate(c,System.currentTimeMillis(),Indicators.interval(frame));received=SystemClock.elapsedRealtime();}
    }
    static final class State {
        final String market; volatile String error=""; volatile long lastStream=0,lastRest=0,connectedAt=0;
        volatile Set<String> symbols=Collections.emptySet(); volatile WebSocket socket;
        volatile long lastDiscovery=0,lastRestAttempt=0,blockedUntil=0,scanPauseUntil=0; volatile String scanError=""; int attempt=0;
        volatile long lastRestDuration=-1,lastStreamLag=-1,lastScanDuration=-1;
        final AtomicLong requests=new AtomicLong(),errors=new AtomicLong(),bodyBytes=new AtomicLong(),scanFull=new AtomicLong(),scanDelta=new AtomicLong();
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
    private final ScheduledExecutorService scanner=Executors.newScheduledThreadPool(2);
    private final ConcurrentHashMap<String,Indicators> primary=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,Long> scanAttempts=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,String> scanStates=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,List<Indicators.Candle>> scanWindows=new ConcurrentHashMap<>();
    volatile boolean scanEnabled=true,eco=false;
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
    Bars bars(String k){return bars(k,"15m");}
    Bars bars(String k,String frame){return history.get(k+"|"+frame);}
    Indicators analysis(String k,String frame){
        Bars b=bars(k,frame);Indicators detail=b==null?null:b.values;
        Indicators core=frame.equals("15m")?primary.get(k):null;
        return detail==null?core:core==null||detail.candle>core.candle||detail.candle==core.candle&&detail.sampleCount>=core.sampleCount?detail:core;
    }
    Indicators analysis(String k){return analysis(k,"15m");}
    boolean checked(String k){return scanAttempts.containsKey(k)||primary.containsKey(k);}
    String scanStatus(String k){return scanStates.getOrDefault(k,"WAITING");}
    long scanAge(String k){Long a=scanAttempts.get(k);return a==null?-1:SystemClock.elapsedRealtime()-a;}
    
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
        State s=url.startsWith("https://fapi.binance.com")?futures:spot;
        if(SystemClock.elapsedRealtime()<s.blockedUntil)throw new IOException("انتظار حد الطلبات");
        s.requests.incrementAndGet();
        try(Response r=rest.newCall(new Request.Builder().url(url).build()).execute()){
            if(r.code()==429||r.code()==418||r.code()==451||r.code()==403){
                long delay=r.code()==418?900000:r.code()==429?120000:300000;
                try{delay=Math.max(delay,Long.parseLong(r.header("Retry-After","0"))*1000);}catch(Exception ignored){}
                s.blockedUntil=Math.max(s.blockedUntil,SystemClock.elapsedRealtime()+delay);
            }
            if(!r.isSuccessful()||r.body()==null)throw new IOException("HTTP "+r.code());
            String body=r.body().string();s.bodyBytes.addAndGet(body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);return body;
        }catch(IOException e){s.errors.incrementAndGet();throw e;}
    }
    synchronized void start(){
        if(active)return;
        active=true; final int g=++generation;
        if(fixture){seed();return;}
        for(State s:Arrays.asList(spot,futures)){
            s.lastStream=0;s.lastRest=0;s.lastRestAttempt=0;s.connectedAt=0;
            tasks.add(scheduler.scheduleWithFixedDelay(()->tick(s,g),0,4,TimeUnit.SECONDS));
            tasks.add(scanner.scheduleWithFixedDelay(()->scan(s,g),1000,1200,TimeUnit.MILLISECONDS));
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
    void dispose(){stop();scheduler.shutdownNow();scanner.shutdownNow();chartIO.shutdownNow();rest.connectionPool().evictAll();}
    private boolean valid(int g){return active&&g==generation;}
    private void tick(State s,int g){
        if(!valid(g))return;
        long now=SystemClock.elapsedRealtime();
        if(now<s.blockedUntil)return;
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
                primary.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
                scanAttempts.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
                scanStates.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
                scanWindows.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
                quotes.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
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
        long period=live?18000:12000;
        if(s.lastRestAttempt==0||now-s.lastRestAttempt>=period){
            s.lastRestAttempt=now;
            try{
                long started=SystemClock.elapsedRealtime();
                JSONArray arr=new JSONArray(get(base(s)+"/ticker/24hr"));s.lastRestDuration=SystemClock.elapsedRealtime()-started;
                if(!valid(g))return;
                int count=ingest(s,arr,false,SystemClock.elapsedRealtime(),g);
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
        if(event<=0||(stream&&event<now-120000)||event>now+60000)return null;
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
            quotes.compute(q.key,(k,old)->!valid(g)?old:old==null||q.event>old.event||q.event==old.event&&q.received>=old.received&&(q.stream||!old.stream)?q:old);
            if(q.fresh()){count++;if(stream)s.lastStreamLag=now-q.event;}
        }
        return count;
    }
    private List<Indicators.Candle> fetchCandles(String key,String frame,int limit)throws Exception{
        String[] parts=key.split(":");Indicators.interval(frame);
        JSONArray rows=new JSONArray(get(base(state(parts[0]))+"/klines?symbol="+java.net.URLEncoder.encode(parts[1],"UTF-8")+"&interval="+frame+"&limit="+limit));
        ArrayList<Indicators.Candle> candles=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONArray a=rows.getJSONArray(i);
            double o=a.getDouble(1),h=a.getDouble(2),l=a.getDouble(3),c=a.getDouble(4),volume=a.optDouble(5,Double.NaN);
            if(PaperEngine.positive(o)&&PaperEngine.positive(h)&&PaperEngine.positive(l)&&PaperEngine.positive(c)&&h>=Math.max(o,c)&&l<=Math.min(o,c))candles.add(new Indicators.Candle(a.getLong(0),o,h,l,c,volume));
        }
        return candles;
    }
    private void putPrimary(String key,Indicators value){
        if(value!=null)primary.compute(key,(k,old)->old==null||value.candle>old.candle||value.candle==old.candle&&value.sampleCount>=old.sampleCount?value:old);
    }
    private void scan(State s,int g){
        if(!valid(g)||!scanEnabled||s.symbols.isEmpty())return;
        long now=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
        if(now<s.blockedUntil||now<s.scanPauseUntil)return;
        String best=null;long oldest=Long.MAX_VALUE;double volume=-1;
        // Oldest attempt first; among unvisited pairs, highest quote volume first.
        for(String k:s.symbols){
            long prev=scanAttempts.getOrDefault(k,-1L);Indicators v=analysis(k);
            if(MarketIntelligence.current(v,wall))continue;
            long retry=scanStatus(k).equals("ERROR")||scanStatus(k).equals("INSUFFICIENT")?180000:25000;
            if(prev>=0&&now-prev<retry)continue;
            Quote q=quotes.get(k);double vol=q!=null&&Double.isFinite(q.volume)?q.volume:0;
            if(best==null||prev<oldest||prev==oldest&&vol>volume){best=k;oldest=prev;volume=vol;}
        }
        if(best==null)return;
        scanAttempts.put(best,now);scanStates.put(best,"LOADING");
        s.scanPauseUntil=now+(eco?4000:0);
        long started=SystemClock.elapsedRealtime();
        try{
            List<Indicators.Candle> prior=scanWindows.get(best),candles=null;
            if(ScanWindow.canRefresh(prior,wall,Indicators.INTERVAL)){
                s.scanDelta.incrementAndGet();
                candles=ScanWindow.merge(prior,fetchCandles(best,"15m",ScanWindow.DELTA),System.currentTimeMillis(),Indicators.INTERVAL);
            }
            if(candles==null){
                s.scanFull.incrementAndGet();
                candles=ScanWindow.merge(null,fetchCandles(best,"15m",ScanWindow.LIMIT),System.currentTimeMillis(),Indicators.INTERVAL);
            }
            Indicators v=candles==null?null:Indicators.calculate(candles,System.currentTimeMillis());
            if(valid(g)){
                if(candles!=null&&v!=null){
                    if(scanWindows.size()>=1600&&!scanWindows.containsKey(best)){
                        Iterator<String> it=scanWindows.keySet().iterator();if(it.hasNext())scanWindows.remove(it.next());
                    }
                    scanWindows.put(best,candles);putPrimary(best,v);
                }
                scanStates.put(best,v==null?"INSUFFICIENT":"COMPLETE");s.scanError="";s.lastScanDuration=SystemClock.elapsedRealtime()-started;
            }
        }catch(Exception e){
            if(valid(g)){scanStates.put(best,"ERROR");s.scanPauseUntil=SystemClock.elapsedRealtime()+15000;s.scanError="الماسح: "+e.getMessage();}
        }
    }
    void requestBars(String key){requestBars(key,"15m");}
    synchronized void requestBars(String key,String frame){
        if(!active||fixture||chartBusy||!listed(key))return;
        String id=key+"|"+frame;
        long now=SystemClock.elapsedRealtime();
        if(now-chartAttempts.getOrDefault(id,-60000L)<25000)return;
        Bars b=history.get(id);
        if(b!=null&&now-b.received<60000&&b.values!=null&&MarketIntelligence.current(b.values,System.currentTimeMillis()))return;
        if(now<state(key.split(":")[0]).blockedUntil)return;
        chartBusy=true;chartAttempts.put(id,now);int g=generation;
        chartIO.execute(()->{
            try{
                List<Indicators.Candle> candles=fetchCandles(key,frame,240);
                if(valid(g)&&!candles.isEmpty()) {
                    Bars bars=new Bars(candles,frame);
                    if(history.size()>=32&&!history.containsKey(id)){
                        String least=null;long time=Long.MAX_VALUE;
                        for(Map.Entry<String,Bars> x:history.entrySet())if(x.getValue().received<time){time=x.getValue().received;least=x.getKey();}
                        if(least!=null)history.remove(least);
                    }
                    history.put(id,bars);
                    if(frame.equals("15m")){scanAttempts.put(key,SystemClock.elapsedRealtime());putPrimary(key,bars.values);scanStates.put(key,bars.values==null?"INSUFFICIENT":"COMPLETE");}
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
            for(String frame:Arrays.asList("1m","5m","15m","30m","1h","4h","1d")){
                ArrayList<Indicators.Candle> candles=new ArrayList<>();
                long period=Indicators.interval(frame),start=(now/period-239)*period;
                for(int i=0;i<240;i++){
                    double p=90+i*.04+Math.sin(i*.4)*.5;
                    candles.add(new Indicators.Candle(start+i*period,p,p+.3,p-.3,p+.1,100+i));
                }
                Bars b=new Bars(candles,frame);history.put(k+"|"+frame,b);
                if(frame.equals("15m")){putPrimary(k,b.values);scanAttempts.put(k,elapsed);scanStates.put(k,"COMPLETE");}
            }
        }
    }
}
