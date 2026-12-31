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
        final String key; final double price,change,volume; final long event,received; final boolean stream; final String source;
        Quote(String k,double p,double c,double v,long e,long r,boolean s){this(k,p,c,v,e,r,s,s?"بث":"REST عام");}
        Quote(String k,double p,double c,double v,long e,long r,boolean s,String source){key=k;price=p;change=c;volume=v;event=e;received=r;stream=s;this.source=source;}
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
        volatile long lastDiscovery=0,lastRestAttempt=0,blockedUntil=0,scanPauseUntil=0,nextConnectAt=0; volatile String scanError=""; int attempt=0,connectFailures=0;
        final ScanPlanner planner=new ScanPlanner(); final ScanCycle cycle=new ScanCycle(); int scanFailures=0; volatile long lastScanSuccess=0;
        volatile long lastRestDuration=-1,lastRestAttemptDuration=-1,lastStreamLag=-1,lastScanDuration=-1,nextBulk=0;
        volatile long lastCycleCheck=-10000; volatile int bulkFailures=0; volatile String priorityError="",lastFailure="";
        final AtomicLong priorityRequests=new AtomicLong(),priorityHits=new AtomicLong(),priorityFailures=new AtomicLong(),deltaHits=new AtomicLong(),timeouts=new AtomicLong();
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
    private final ScheduledExecutorService priorityIO=Executors.newScheduledThreadPool(2);
    private volatile List<String> priorityKeys=Collections.emptyList();
    private final ConcurrentHashMap<String,Long> priorityAttempts=new ConcurrentHashMap<>();
    private final ExecutorService chartIO=Executors.newSingleThreadExecutor();
    private final ScheduledExecutorService scanner=Executors.newScheduledThreadPool(4);
    private final ConcurrentHashMap<String,Indicators> primary=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,List<Indicators.Candle>> scanWindows=new ConcurrentHashMap<>();
    volatile boolean scanEnabled=true,eco=false,historicalBusy=false;
    private final ConcurrentHashMap<String,Quote> quotes=new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String,Bars> history=new ConcurrentHashMap<>();
    final State spot=new State(SPOT), futures=new State(FUTURES);
    private volatile boolean active,chartBusy=false;
    private volatile int generation;
    private final List<ScheduledFuture<?>> tasks=new ArrayList<>();
    private final Map<String,Long> chartAttempts=new ConcurrentHashMap<>();
    private final boolean fixture;
    MarketFeed(boolean fixture){this.fixture=fixture;}
    void setPriority(Collection<String> open,String selected){
        LinkedHashSet<String> keys=new LinkedHashSet<>(open);if(selected!=null)keys.add(selected);
        priorityKeys=Collections.unmodifiableList(new ArrayList<>(keys));
        priorityAttempts.keySet().retainAll(keys);
    }
    private void priorityTick(State s,int g){
        if(!valid(g)||SystemClock.elapsedRealtime()<s.blockedUntil)return;
        long elapsed=SystemClock.elapsedRealtime();
        String key=null;long oldest=Long.MAX_VALUE;
        for(String k:priorityKeys){
            if(!k.startsWith(s.market+":")||!listed(k))continue;
            Quote q=quote(k);long attempt=priorityAttempts.getOrDefault(k,-60000L);
            if(DataQuality.needsPriority(q!=null&&q.fresh(),q==null?Long.MAX_VALUE:Math.max(q.receivedAge(),q.sourceAge()),elapsed-attempt)&&attempt<oldest){key=k;oldest=attempt;}
        }
        if(key==null)return;
        priorityAttempts.put(key,elapsed);s.priorityRequests.incrementAndGet();
        try{
            if(fixture)return;
            String url=base(s)+"/ticker/24hr?symbol="+java.net.URLEncoder.encode(key.substring(key.indexOf(':')+1),"UTF-8")+(SPOT.equals(s.market)?"&type=MINI":"");
            JSONObject x=new JSONObject(get(url));long now=System.currentTimeMillis();
            Quote parsed=parse(s.market,x,false,SystemClock.elapsedRealtime(),now);
            if(!valid(g))return;
            if(parsed==null||!key.equals(parsed.key)||!parsed.fresh())throw new IOException("سعر الزوج غير حديث أو غير مطابق");
            Quote q=new Quote(parsed.key,parsed.price,parsed.change,parsed.volume,parsed.event,parsed.received,false,"REST للزوج");
            mergeQuote(q,g);s.priorityHits.incrementAndGet();s.priorityError="";
        }catch(Exception e){if(valid(g)){s.priorityFailures.incrementAndGet();s.priorityError=DataQuality.failure(e)+" • "+e.getMessage();}}
    }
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
    String scanStatus(String k){return stateForKey(k).planner.status(k).name();}
    private State stateForKey(String key){return state(key.startsWith(SPOT+":")?SPOT:FUTURES);}
    long scanAge(String k){long a=stateForKey(k).planner.last(k);return a<0?-1:SystemClock.elapsedRealtime()-a;}
    String scanState(State s){
        if(!scanEnabled)return "متوقف مؤقتاً";
        if(historicalBusy)return "توقف مؤقت: المختبر التاريخي";
        if(s.symbols.isEmpty())return "بانتظار قائمة الأزواج";
        long now=SystemClock.elapsedRealtime(),delay=Math.max(s.blockedUntil,s.scanPauseUntil)-now;
        if(delay>0)return "إعادة المحاولة خلال "+((delay+999)/1000)+" ث";
        if(s.planner.active()>0)return "يحلل الآن • "+s.planner.active();
        return "يعمل • ينتظر دوره أو الشمعة التالية";
    }
    
    List<Quote> available(String market){
        ArrayList<Quote> out=new ArrayList<>();
        for(String k:state(market).symbols){
            Quote q=quotes.get(k);out.add(q!=null?q:new Quote(k,Double.NaN,Double.NaN,Double.NaN,0,-FRESH-1,false));
        }
        return out;
    }
    boolean listed(String key){return state(key.startsWith(SPOT+":")?SPOT:FUTURES).symbols.contains(key);}
    Map<String,Double> prices(){Map<String,Double> out=new HashMap<>();for(Quote q:quotes.values())if(q.fresh())out.put(q.key,q.price);return out;}
    private String base(State s){return SPOT.equals(s.market)?"https://data-api.binance.vision/api/v3":"https://fapi.binance.com/fapi/v1";}
    private String websocket(State s){
        if(SPOT.equals(s.market))return s.attempt%2==1?"wss://data-stream.binance.vision/ws/!miniTicker@arr":"wss://stream.binance.com:443/ws/!miniTicker@arr";
        return "wss://fstream.binance.com/market/ws/!ticker@arr";
    }
    static final class HistoryControl implements BacktestHistory.Check {
        private volatile boolean cancelled;private Call call;
        synchronized void attach(Call c)throws IOException{if(cancelled){c.cancel();throw new IOException("تم إلغاء الاختبار");}call=c;}
        synchronized void detach(Call c){if(call==c)call=null;}
        synchronized void cancel(){cancelled=true;if(call!=null)call.cancel();}
        public void check()throws IOException{if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("تم إلغاء الاختبار");}
    }
    private String get(String url)throws IOException {return get(url,null);}
    private String get(String url,HistoryControl history)throws IOException {
        State s=url.startsWith("https://fapi.binance.com")?futures:spot;
        if(SystemClock.elapsedRealtime()<s.blockedUntil)throw new IOException("انتظار حد الطلبات");
        if(history!=null)history.check();
        s.requests.incrementAndGet();
        Call call=rest.newCall(new Request.Builder().url(url).build());
        if(history!=null)history.attach(call);
        try(Response r=call.execute()){
            if(r.code()==429||r.code()==418||r.code()==451||r.code()==403){
                long delay=r.code()==418?900000:r.code()==429?120000:300000;
                try{delay=Math.max(delay,Long.parseLong(r.header("Retry-After","0"))*1000);}catch(Exception ignored){}
                synchronized(s){s.blockedUntil=Math.max(s.blockedUntil,SystemClock.elapsedRealtime()+delay);}
            }
            if(!r.isSuccessful()||r.body()==null)throw new IOException("HTTP "+r.code());
            String body=r.body().string();s.bodyBytes.addAndGet(body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);return body;
        }catch(IOException e){if(!call.isCanceled()){s.errors.incrementAndGet();s.lastFailure=DataQuality.failure(e);if(e instanceof java.net.SocketTimeoutException||e instanceof java.io.InterruptedIOException)s.timeouts.incrementAndGet();}throw e;}finally{if(history!=null)history.detach(call);}
    }
    BacktestHistory.Data historical(BacktestHistory.Spec spec,BacktestHistory.Progress progress,HistoryControl control)throws Exception{
        State state=stateForKey(spec.key);
        return BacktestHistory.load(spec,new BacktestHistory.Source(){
            public long serverTime()throws Exception{
                control.check();return fixture?System.currentTimeMillis():new JSONObject(get(base(state)+"/time",control)).getLong("serverTime");
            }
            public List<Indicators.Candle> page(long start,int count,long period)throws Exception{
                control.check();
                if(fixture)return BacktestHistory.synthetic(start,count,period);
                if(!active)throw new IOException("افتح التطبيق أثناء الاختبار.");
                // Bounded sequential page; even while scanner is paused, honor shared exchange cooldowns.
                Thread.sleep(450);control.check();
                long end=start+count*period-1;
                String symbol=java.net.URLEncoder.encode(spec.key.substring(spec.key.indexOf(':')+1),"UTF-8");
                String url=base(state)+"/klines?symbol="+symbol+"&interval="+spec.frame+"&startTime="+start+"&endTime="+end+"&limit="+count;
                JSONArray rows=new JSONArray(get(url,control));
                ArrayList<Indicators.Candle> out=new ArrayList<>();
                for(int i=0;i<rows.length();i++){
                    JSONArray a=rows.getJSONArray(i);long t=a.getLong(0);
                    if(a.getLong(6)!=t+period-1)throw new IOException("وقت إغلاق شمعة غير مطابق.");
                    out.add(new Indicators.Candle(t,a.getDouble(1),a.getDouble(2),a.getDouble(3),a.getDouble(4),a.getDouble(5)));
                }
                return out;
            }
        },progress,control);
    }
    synchronized void start(){
        if(active)return;
        active=true; final int g=++generation;
        if(fixture)seed();
        for(State s:Arrays.asList(spot,futures)){
            s.lastStream=0;s.lastRest=0;s.lastRestAttempt=0;s.nextBulk=0;s.connectedAt=0;
            if(!fixture){
                tasks.add(scheduler.scheduleWithFixedDelay(()->safeTick(s,g),0,4,TimeUnit.SECONDS));
                tasks.add(priorityIO.scheduleWithFixedDelay(()->{try{priorityTick(s,g);}catch(RuntimeException e){if(valid(g))s.priorityError=e.getMessage();}},1,2,TimeUnit.SECONDS));
            }
            else{
                s.lastRest=SystemClock.elapsedRealtime();
                tasks.add(scheduler.scheduleWithFixedDelay(()->{
                    if(!valid(g))return;
                    long now=System.currentTimeMillis(),received=SystemClock.elapsedRealtime();
                    for(String key:s.symbols)quotes.put(key,new Quote(key,100,2,10000000,now,received,false));
                    s.lastRest=received;
                },1,2,TimeUnit.SECONDS));
            }
            tasks.add(scanner.scheduleWithFixedDelay(()->safeScan(s,g),300,350,TimeUnit.MILLISECONDS));
            tasks.add(scanner.scheduleWithFixedDelay(()->safeScan(s,g),750,350,TimeUnit.MILLISECONDS));
        }
    }
    synchronized void stop(){
        active=false;generation++;
        for(ScheduledFuture<?> t:tasks)t.cancel(true);tasks.clear();
        for(State s:Arrays.asList(spot,futures)){
            WebSocket socket=s.socket;s.socket=null;if(socket!=null)socket.cancel();
            s.lastStream=0;s.lastRest=0;s.connectedAt=0;s.planner.cancel();
        }
        quotes.clear();priorityAttempts.clear();rest.dispatcher().cancelAll();
    }
    void dispose(){stop();scheduler.shutdownNow();priorityIO.shutdownNow();scanner.shutdownNow();chartIO.shutdownNow();rest.connectionPool().evictAll();}
    private boolean valid(int g){return active&&g==generation;}
    private void safeTick(State s,int g){try{tick(s,g);}catch(RuntimeException e){if(valid(g))s.error="الاتصال: "+e.getMessage();}}
    private void tick(State s,int g){
        if(!valid(g))return;
        long now=SystemClock.elapsedRealtime();
        if(now<s.blockedUntil)return;
        try{
            if(s.symbols.isEmpty()||now-s.lastDiscovery>600000){
                JSONObject o=new JSONObject(get(base(s)+"/exchangeInfo"+(SPOT.equals(s.market)?"?permissions=SPOT&showPermissionSets=false":"")));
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
                s.planner.retain(symbols);
                scanWindows.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
                quotes.keySet().removeIf(k->k.startsWith(s.market+":")&&!symbols.contains(k));
            }
        }catch(Exception e){if(valid(g))s.error="قائمة الأزواج: "+e.getMessage();}
        if(!valid(g))return;
        now=SystemClock.elapsedRealtime();
        if((s.socket==null&&now>=s.nextConnectAt)||(s.socket!=null&&now-Math.max(s.connectedAt,s.lastStream)>20000)){
            synchronized(this){
                if(!valid(g))return;
                if(s.socket!=null){
                    s.socket.cancel();
                    s.socket=null;
                    s.lastStream=0;
                    s.connectFailures=Math.min(7,s.connectFailures+1);
                    s.nextConnectAt=now+DataQuality.reconnectDelay(s.connectFailures);
                }
                if(s.socket==null&&now>=s.nextConnectAt){
                    s.connectedAt=now;
                    s.attempt++;
                    connect(s,g);
                }
            }
        }
        boolean live=s.lastStream>0&&now-s.lastStream<STREAM_FRESH;
        if(s.lastRestAttempt==0||now>=s.nextBulk){
            s.lastRestAttempt=now;long started=now;
            try{
                JSONArray arr=new JSONArray(get(base(s)+"/ticker/24hr"+(SPOT.equals(s.market)?"?type=MINI":"")));
                if(!valid(g))return;
                int count=ingest(s,arr,false,SystemClock.elapsedRealtime(),g);
                if(count>0){s.lastRest=SystemClock.elapsedRealtime();s.lastRestDuration=s.lastRest-started;s.bulkFailures=0;if(!live)s.error="";}
                else throw new IOException("لم تصل أسعار REST حديثة");
            }catch(Exception e){if(valid(g)){s.bulkFailures=Math.min(8,s.bulkFailures+1);s.error="REST عام: "+DataQuality.failure(e)+" • "+e.getMessage();}}
            finally{if(valid(g)){
                long done=SystemClock.elapsedRealtime();s.lastRestAttemptDuration=done-started;
                int fresh=0;for(String k:s.symbols){Quote q=quote(k);if(q!=null&&q.fresh())fresh++;}
                s.nextBulk=done+DataQuality.nextBulkDelay(live,fresh,s.symbols.size(),s.bulkFailures);
            }}
        }
    }
    private void connect(State s,int g){
        s.socket=ws.newWebSocket(new Request.Builder().url(websocket(s)).build(),new WebSocketListener(){
            @Override public void onOpen(WebSocket socket,Response response){
                synchronized(MarketFeed.this){
                    if(valid(g)&&s.socket==socket){s.connectFailures=0;s.nextConnectAt=0;s.error="";}
                }
            }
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
                    if(valid(g)&&s.socket==socket){s.socket=null;s.lastStream=0;s.connectFailures=Math.min(7,s.connectFailures+1);s.nextConnectAt=SystemClock.elapsedRealtime()+DataQuality.reconnectDelay(s.connectFailures);s.error="بث: "+error+" • إعادة المحاولة تدريجياً";}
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
        if(!DataQuality.plausibleEvent(event,now))return null;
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
            mergeQuote(q,g);
            if(q.fresh()){count++;if(stream)s.lastStreamLag=now-q.event;}
        }
        return count;
    }
    private void mergeQuote(Quote q,int g){
        quotes.compute(q.key,(k,old)->!valid(g)?old:old==null||q.event>old.event||q.event==old.event&&q.received>=old.received&&(q.stream||!old.stream)?q:old);
    }
    private List<Indicators.Candle> fetchCandles(String key,String frame,int limit)throws Exception{
        String[] parts=key.split(":");long period=Indicators.interval(frame);
        if(fixture)return fixtureCandles(frame,limit);
        JSONArray rows=new JSONArray(get(base(state(parts[0]))+"/klines?symbol="+java.net.URLEncoder.encode(parts[1],"UTF-8")+"&interval="+frame+"&limit="+limit));
        ArrayList<Indicators.Candle> candles=new ArrayList<>();
        for(int i=0;i<rows.length();i++){
            JSONArray a=rows.getJSONArray(i);
            double o=a.getDouble(1),h=a.getDouble(2),l=a.getDouble(3),c=a.getDouble(4),volume=a.optDouble(5,Double.NaN);
            Indicators.Candle candle=new Indicators.Candle(a.getLong(0),o,h,l,c,volume);
            if(!DataQuality.candle(candle,a.getLong(6),period,candles.isEmpty()?0:candles.get(candles.size()-1).time))throw new IOException("شموع غير متصلة أو غير صالحة");
            candles.add(candle);
        }
        return candles;
    }
    private void putPrimary(String key,Indicators value){
        if(value!=null)primary.compute(key,(k,old)->old==null||value.candle>old.candle||value.candle==old.candle&&value.sampleCount>=old.sampleCount?value:old);
    }
    private void safeScan(State s,int g){
        // An unexpected runtime error must not permanently cancel the periodic task.
        try{scan(s,g);}catch(RuntimeException e){if(valid(g)){s.scanError="جدولة المسح: "+e.getMessage();s.scanPauseUntil=SystemClock.elapsedRealtime()+5000;}}
    }
    private void scan(State s,int g){
        if(!valid(g)||s.symbols.isEmpty())return;
        long tick=SystemClock.elapsedRealtime();
        if(tick-s.lastCycleCheck>=1000){
            synchronized(s){
                if(tick-s.lastCycleCheck>=1000){
                    s.lastCycleCheck=tick;long wall=System.currentTimeMillis();Set<String> keys=s.symbols;
                    HashSet<String> current=new HashSet<>();
                    for(String k:keys)if(MarketIntelligence.current(analysis(k),wall))current.add(k);
                    s.cycle.observe(Math.floorDiv(wall,Indicators.INTERVAL)*Indicators.INTERVAL-Indicators.INTERVAL,keys,current);
                }
            }
        }
        if(!scanEnabled||historicalBusy)return;
        long now=SystemClock.elapsedRealtime(),wall=System.currentTimeMillis();
        if(now<s.blockedUntil||now<s.scanPauseUntil||!s.planner.canReserve(now,eco))return;
        ArrayList<ScanPlanner.Choice> choices=new ArrayList<>();
        for(String k:s.symbols){
            Quote q=quotes.get(k);
            choices.add(new ScanPlanner.Choice(k,MarketIntelligence.current(analysis(k),wall),q==null?0:q.volume));
        }
        ScanPlanner.Claim job;
        synchronized(s){
            if(!valid(g)||!scanEnabled||historicalBusy||SystemClock.elapsedRealtime()<Math.max(s.blockedUntil,s.scanPauseUntil))return;
            job=s.planner.reserve(choices,SystemClock.elapsedRealtime(),eco);
        }
        if(job==null)return;
        String key=job.key;long started=SystemClock.elapsedRealtime();
        long epoch=Math.floorDiv(wall,Indicators.INTERVAL)*Indicators.INTERVAL-Indicators.INTERVAL;
        ScanPlanner.Result result=ScanPlanner.Result.WAITING;
        try{
            if(!valid(g)||!scanEnabled||historicalBusy)return;
            List<Indicators.Candle> prior=scanWindows.get(key),candles=null;
            if(ScanWindow.canRefresh(prior,wall,Indicators.INTERVAL)){
                s.scanDelta.incrementAndGet();
                candles=ScanWindow.merge(prior,fetchCandles(key,"15m",ScanWindow.DELTA),System.currentTimeMillis(),Indicators.INTERVAL);
                if(candles!=null)s.deltaHits.incrementAndGet();
            }
            if(candles==null){
                if(!valid(g)||!scanEnabled||historicalBusy)return;
                s.scanFull.incrementAndGet();
                candles=ScanWindow.merge(null,fetchCandles(key,"15m",ScanWindow.LIMIT),System.currentTimeMillis(),Indicators.INTERVAL);
            }
            long checkedAt=System.currentTimeMillis();
            Indicators v=candles==null?null:Indicators.calculate(candles,checkedAt);
            if(!valid(g)||!s.symbols.contains(key))return;
            if(candles!=null&&v!=null){
                if(scanWindows.size()>=1600&&!scanWindows.containsKey(key)){
                    Iterator<String> it=scanWindows.keySet().iterator();if(it.hasNext())scanWindows.remove(it.next());
                }
                scanWindows.put(key,candles);putPrimary(key,v);
            }
            result=v==null?ScanPlanner.Result.INSUFFICIENT:MarketIntelligence.current(v,checkedAt)?ScanPlanner.Result.COMPLETE:ScanPlanner.Result.STALE;
            synchronized(s){
                s.scanFailures=0;s.scanError="";s.lastScanDuration=SystemClock.elapsedRealtime()-started;
                if(result==ScanPlanner.Result.COMPLETE)s.lastScanSuccess=SystemClock.elapsedRealtime();
            }
        }catch(Exception e){
            result=ScanPlanner.Result.ERROR;
            if(valid(g)){
                synchronized(s){
                    // A single failed pair gets its own retry; only repeated failures slow the whole market.
                    s.scanFailures=Math.min(8,s.scanFailures+1);
                    if(s.scanFailures>=3)s.scanPauseUntil=Math.max(s.scanPauseUntil,SystemClock.elapsedRealtime()+Math.min(30000,3000L*(s.scanFailures-2)));
                    s.scanError="آخر خطأ في الشموع: "+key.substring(key.indexOf(':')+1)+" • "+e.getMessage();
                }
            }
        }finally{
            s.planner.finish(job,result,SystemClock.elapsedRealtime());
            if(valid(g)&&result!=ScanPlanner.Result.WAITING)s.cycle.finish(epoch,key,result==ScanPlanner.Result.COMPLETE);
        }
    }
    void requestBars(String key){requestBars(key,"15m");}
    synchronized void requestBars(String key,String frame){
        if(!active||historicalBusy||chartBusy||!listed(key))return;
        String id=key+"|"+frame;
        long now=SystemClock.elapsedRealtime();
        Bars b=history.get(id);
        boolean current=b!=null&&MarketIntelligence.current(b.values,System.currentTimeMillis());
        if(now-chartAttempts.getOrDefault(id,-60000L)<(current?25000:5000))return;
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
                    if(frame.equals("15m")){
                        putPrimary(key,bars.values);
                        List<Indicators.Candle> window=ScanWindow.merge(null,candles,System.currentTimeMillis(),Indicators.INTERVAL);
                        if(window!=null)scanWindows.compute(key,(k,old)->old==null||window.get(window.size()-1).time>=old.get(old.size()-1).time?window:old);
                    }
                }
            }catch(Exception e){if(valid(g))state(key.split(":")[0]).error="الشموع: "+e.getMessage();}
            finally{chartBusy=false;}
        });
    }
    private List<Indicators.Candle> fixtureCandles(String frame,int count){
        long now=System.currentTimeMillis(),period=Indicators.interval(frame),start=(now/period-count+1)*period;
        ArrayList<Indicators.Candle> candles=new ArrayList<>();
        for(int i=0;i<count;i++){
            long index=start/period+i;
            double p=90+Math.floorMod(index,240)*.04+Math.sin(Math.floorMod(index,60)*.4)*.5;
            candles.add(new Indicators.Candle(start+i*period,p,p+.3,Math.min(p-.3,p+.1),p+.1,100+Math.floorMod(index,240)));
        }
        return candles;
    }
    private void seed(){
        long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        for(State s:Arrays.asList(spot,futures)){
            String k=s.market+":BTCUSDT";
            Set<String> symbols=new HashSet<>(Arrays.asList(k,s.market+":ETHUSDT",s.market+":SOLUSDT"));
            s.symbols=Collections.unmodifiableSet(symbols);s.lastRest=elapsed;
            for(String key:symbols)quotes.put(key,new Quote(key,100,2,10000000,now,elapsed,false));
            for(String frame:Arrays.asList("1m","5m","15m","30m","1h","4h","1d")){
                // The other pairs enter the real scan scheduler, using synthetic candles.
                Bars b=new Bars(fixtureCandles(frame,240),frame);history.put(k+"|"+frame,b);
                if(frame.equals("15m"))putPrimary(k,b.values);
            }
        }
    }
}
