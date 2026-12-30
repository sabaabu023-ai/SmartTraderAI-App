package com.smarttraderai.app;

import android.app.*;
import android.os.*;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.net.Uri;
import java.io.*;
import java.util.concurrent.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.SimpleDateFormat;

public class TradingActivity extends Activity {
    static final int BG=0xff0a111b,PANEL=0xff142131,EDGE=0xff25384b,GOLD=0xffe5bd72,GREEN=0xff45d6b0,RED=0xfff17b89,TEXT=0xfff2f5fa,MUTED=0xffa4b5c9;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private MarketFeed feed; private PaperEngine ledger; private SharedPreferences prefs;
    private boolean running,auto,storeFault,fixture;
    private DecisionJournal journal;
    private MarketIntelligence.Pulse spotPulse,futuresPulse;
    private long pulseAt=-10000,lastWatch=-30000,lastDecision=0,lastJournalRender=-1;
    private List<String> monitored=new ArrayList<>();
    private String market=MarketFeed.SPOT,selected="SPOT:BTCUSDT",query="",sort="volume",frame="15m";
    private boolean onlyFavorites=false;private final Set<String> favorites=new HashSet<>();
    private int tab=0,rotation=0;private long lastList=0,lastAuto=0;
    private LinearLayout root,body,nav; private TextView connectivity,equity,cash,profit,marketCount,summary,selectedPrice,metrics,autoLabel,diagnostics,statusTrade;
    private TextView analysisSummary,signalTitle,signalReasons,multiFrame,scenario,performance,priceSource;
    private TextView riskInfo,decisionInfo,pulseSpotView,pulseFuturesView,feedMetrics,journalText;
    private TextView walletBreakdown,scanSpot,scanFutures,scanToggle,scanMode,engineState,engineRisk,enginePositions,engineSpot,engineFutures,engineDecision;
    private ProgressBar scanSpotBar,scanFuturesBar,strengthBar,riskBar;
    private static final int LAB_TAB=7,ENGINE_TAB=8,EXPORT_REPORT=74,EXPORT_LEDGER=75;
    private static final int[] NAV_IDS={0,1,2,LAB_TAB,3,4};
    private final ExecutorService labExecutor=Executors.newSingleThreadExecutor();
    private MarketFeed.HistoryControl labControl;
    private BacktestEngine.Report labReport,reportForExport;
    private boolean labBusy;private String ledgerForExport;
    private String labMarket="SPOT",labSymbol="BTCUSDT",labFrame="15m",labFee="0.10",labSlip="0.05",labMessage="اختر زوجاً وابدأ الاختبار.";
    private int labDays=7,labPercent=0;
    private TextView labStatusView,labRunButton,labCancelButton,labHomeStatus;
    private ProgressBar labProgressView;
    private LinearLayout labForm,labResults;
    private static final int LAB_BLUE=0xff75a9ff,LAB_PURPLE=0xffc5a3ff;
    private final ArrayList<TextView> topRows=new ArrayList<>();
    private long lastAnalysisRefresh=-3000;
    private TextView[] tabs;private ListView marketList;private QuoteAdapter adapter;private CandleChart chart;private EditText amount;
    private final Runnable pulse=new Runnable(){@Override public void run(){if(!running)return;cycle();handler.postDelayed(this,feed.eco?1500:1000);}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        fixture=(getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0&&getIntent().getBooleanExtra("smoke_fixture",false);
        prefs=getSharedPreferences(fixture?"smarttrader_v4_fixture":"smarttrader_v4",MODE_PRIVATE);
        try{ledger=LedgerStore.load(prefs);}catch(Exception e){ledger=new PaperEngine();storeFault=true;}
        favorites.addAll(prefs.getStringSet("favorites",Collections.emptySet()));
        journal=JournalStore.load(prefs);feed=new MarketFeed(fixture);feed.scanEnabled=prefs.getBoolean("scanEnabled",true);feed.eco=prefs.getBoolean("eco",false);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        root=column();root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);root.setBackgroundColor(BG);root.setPadding(dp(14),dp(10),dp(14),dp(8));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(dp(14),Math.max(dp(10),insets.getSystemWindowInsetTop()+dp(6)),dp(14),Math.max(dp(8),insets.getSystemWindowInsetBottom()+dp(4)));
            return insets.consumeSystemWindowInsets();
        });
        LinearLayout header=row();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_logo);
        header.addView(logo,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout brand=column();brand.addView(label("Smart Trader AI",20,GOLD,true));brand.addView(label("V4.5 PRO  •  محاكاة فقط",11,MUTED,false));
        header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        connectivity=label("جاري الاتصال",11,MUTED,true);header.addView(connectivity);
        root.addView(header);
        if(fixture)add(root,label("اختبار • بيانات اصطناعية",12,GOLD,true),6);
        body=column();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        nav=row();tabs=new TextView[NAV_IDS.length];String[] names={"الرئيسية","الأسواق","التحليل","المختبر","الصفقات","الإعدادات"};
        for(int i=0;i<names.length;i++){final int index=NAV_IDS[i];tabs[i]=button(names[i],()->show(index));tabs[i].setMinHeight(dp(48));tabs[i].setMaxLines(2);tabs[i].setPadding(dp(2),dp(7),dp(2),dp(7));tabs[i].setTextSize(10.5f);nav.addView(tabs[i],new LinearLayout.LayoutParams(0,-1,1));}
        LinearLayout.LayoutParams navParams=new LinearLayout.LayoutParams(-1,dp(54));navParams.topMargin=dp(6);root.addView(nav,navParams);setContentView(root);show(0);
    }
    @Override protected void onStart(){super.onStart();running=true;feed.start();handler.removeCallbacks(pulse);handler.post(pulse);}
    @Override protected void onStop(){if(auto){journal.event("—","إيقاف الآلي","مغادرة التطبيق؛ تم إيقاف المحاكاة التلقائية.",-1,-1,0,System.currentTimeMillis());JournalStore.save(prefs,journal);}running=false;auto=false;if(labBusy)cancelLab(false);handler.removeCallbacks(pulse);feed.stop();super.onStop();}
    @Override protected void onDestroy(){if(labBusy)cancelLab(false);labExecutor.shutdownNow();feed.dispose();super.onDestroy();}
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String t,float size,int color,boolean bold){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.RIGHT);v.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private TextView button(String text,Runnable action){TextView v=label(text,12,TEXT,true);v.setGravity(Gravity.CENTER);v.setPadding(dp(6),dp(9),dp(6),dp(9));v.setBackground(shape(PANEL,10));v.setOnClickListener(w->action.run());v.setFocusable(true);return v;}
    private void add(LinearLayout parent,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);parent.addView(v,p);}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column();c.setPadding(dp(14),dp(13),dp(14),dp(13));c.setBackground(shape(PANEL,16));add(parent,c,10);return c;}
    private void heading(LinearLayout c,String name){add(c,label(name,17,TEXT,true),10);}
    private LinearLayout scroll(){ScrollView s=new ScrollView(this);s.setFillViewport(true);s.setClipToPadding(false);s.setPadding(0,0,0,dp(12));LinearLayout c=column();s.addView(c);body.addView(s,new LinearLayout.LayoutParams(-1,0,1));return c;}
    private void pair(LinearLayout p,String a,Runnable left,String b,Runnable right){LinearLayout r=row();r.addView(button(a,left),new LinearLayout.LayoutParams(0,-2,1));View space=new View(this);r.addView(space,new LinearLayout.LayoutParams(dp(6),1));r.addView(button(b,right),new LinearLayout.LayoutParams(0,-2,1));add(p,r,7);}
    private ProgressBar meter(LinearLayout parent,int color){
        ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        p.setMax(100);p.setProgressTintList(android.content.res.ColorStateList.valueOf(color));
        p.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(EDGE));
        add(parent,p,4);return p;
    }
    private String money(double x){return Double.isFinite(x)?String.format(Locale.US,"%,.2f",x):"—";}
    private String price(double x){if(!Double.isFinite(x))return "—";return String.format(Locale.US,x>=100?"%,.2f":x>=1?"%.4f":x>=.001?"%.6f":"%.10f",x);}
    private String sym(String key){return key.substring(key.indexOf(':')+1);}
    private String marketName(String key){return key.startsWith("SPOT:")?"Spot":"Futures 1x";}
    private void show(int index){
        tab=index;body.removeAllViews();equity=cash=profit=marketCount=summary=selectedPrice=metrics=autoLabel=diagnostics=statusTrade=null;
        adapter=null;marketList=null;chart=null;amount=null;analysisSummary=signalTitle=signalReasons=multiFrame=scenario=performance=priceSource=null;topRows.clear();lastAnalysisRefresh=-3000;riskInfo=decisionInfo=pulseSpotView=pulseFuturesView=feedMetrics=journalText=null;walletBreakdown=scanSpot=scanFutures=scanToggle=scanMode=null;scanSpotBar=scanFuturesBar=strengthBar=riskBar=null;lastJournalRender=-1;
        engineState=engineRisk=enginePositions=engineSpot=engineFutures=engineDecision=null;labStatusView=labRunButton=labCancelButton=labHomeStatus=null;labProgressView=null;labResults=labForm=null;
        for(int i=0;i<tabs.length;i++){boolean active=NAV_IDS[i]==(index==5||index==ENGINE_TAB?0:index==6?4:index);tabs[i].setTextColor(active?BG:MUTED);tabs[i].setBackground(shape(active?GOLD:PANEL,10));}
        if(index==0)home();else if(index==1)markets();else if(index==2)tradePage();else if(index==3)positions();else if(index==5)pulsePage();else if(index==6)journalPage();else if(index==LAB_TAB)labPage();else if(index==ENGINE_TAB)enginePage();else settings();
        refresh();
    }
    private void home(){
        LinearLayout c=scroll();
        LinearLayout hero=card(c);hero.setBackground(shape(0xff1c2e3e,18));
        add(hero,label("مركز المحرك • V4.5 PRO",20,GOLD,true),0);
        engineState=label("",13,TEXT,true);add(hero,engineState,5);
        TextView openEngine=button("مركز المحرك والمخاطر",()->show(ENGINE_TAB));openEngine.setBackground(shape(GOLD,10));openEngine.setTextColor(BG);add(hero,openEngine,8);
        add(hero,label("مختبر الاستراتيجيات • مقارنة 3 قواعد ومرجع",14,TEXT,true),8);
        labHomeStatus=label("",12,MUTED,false);add(hero,labHomeStatus,5);
        TextView openLab=button("فتح المختبر التاريخي",()->show(LAB_TAB));openLab.setBackground(shape(EDGE,10));openLab.setTextColor(TEXT);add(hero,openLab,9);
        LinearLayout wallet=card(c);
        add(wallet,label("قيمة المحفظة الافتراضية (تقديرية)",13,MUTED,false),0);
        equity=label("—",29,GOLD,true);add(wallet,equity,5);
        cash=label("",13,TEXT,false);profit=label("",13,GREEN,true);add(wallet,cash,6);walletBreakdown=label("",12,MUTED,false);add(wallet,walletBreakdown,5);add(wallet,profit,4);
        heading(c,"نبض السوق • ذكاء القرار");
        LinearLayout scan=card(c);analysisSummary=label("جارٍ تحليل الشموع...",14,TEXT,true);add(scan,analysisSummary,0);
        scannerControls(scan);
        scanSpot=label("",12,TEXT,false);add(scan,scanSpot,8);scanSpotBar=meter(scan,GREEN);
        scanFutures=label("",12,TEXT,false);add(scan,scanFutures,8);scanFuturesBar=meter(scan,GOLD);
        add(scan,label("التغطية تقيس الشموع المغلقة الحديثة؛ تُعاد تدريجياً كل 15 دقيقة.",11,MUTED,false),6);
        pair(scan,"نبض السوق",()->show(5),"فتح ماسح السوق",()->{sort="signal";onlyFavorites=false;query="";show(1);});
        heading(c,"أفضل 10 مرشحات فنية • 15د");
        LinearLayout leaders=card(c);
        for(int i=0;i<10;i++){
            TextView t=label("",13,TEXT,true);t.setPadding(dp(5),dp(8),dp(5),dp(8));
            t.setVisibility(View.GONE);t.setOnClickListener(v->{Object k=v.getTag();if(k instanceof String){selected=(String)k;market=selected.startsWith("SPOT:")?"SPOT":"FUTURES";frame="15m";show(2);}});
            topRows.add(t);add(leaders,t,2);
        }
        heading(c,"حالة الأسواق");
        LinearLayout s=card(c);marketCount=label("",14,TEXT,true);add(s,marketCount,0);
        add(s,button("استعراض جميع الأزواج",()->show(1)),10);
        heading(c,"نظرة سريعة");
        LinearLayout t=card(c);summary=label("",14,MUTED,false);add(t,summary,0);
        add(t,button("فتح الرسم والتحليل الورقي",()->show(2)),8);
        LinearLayout a=card(c);autoLabel=label("",14,GOLD,true);add(a,autoLabel,0);
        pair(a,"إدارة التداول الآلي",()->show(4),"سجل القرارات",()->show(6));
        add(c,label("الأسعار من بيانات السوق العامة. لا يتم إرسال أي أمر تداول حقيقي.",12,MUTED,false),10);
    }
    private void markets(){
        pair(body,market.equals("SPOT")?"✓ Spot":"Spot",()->switchMarket("SPOT"),market.equals("FUTURES")?"✓ Futures 1x":"Futures 1x",()->switchMarket("FUTURES"));
        EditText search=new EditText(this);search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setTextSize(14);search.setSingleLine(true);search.setHint("ابحث عن زوج، مثال BTC");search.setBackground(shape(PANEL,10));search.setPadding(dp(12),dp(8),dp(12),dp(8));search.setText(query);add(body,search,8);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString().trim().toUpperCase(Locale.US);updateList(true);}public void afterTextChanged(Editable e){}});
        LinearLayout filter=row();
        String[] labels={"الحجم","الصعود","الهبوط","المفضلة"};String[] values={"volume","gain","loss","fav"};
        for(int i=0;i<values.length;i++){final String value=values[i];filter.addView(button(labels[i],()->{if(value.equals("fav"))onlyFavorites=!onlyFavorites;else{sort=value;onlyFavorites=false;}updateList(true);}),new LinearLayout.LayoutParams(0,-2,1));}add(body,filter,6);
        LinearLayout signals=row();
        String[] sn={"التوافق","صاعد فني","هابط فني","الكل"};String[] sv={"signal","bull","bear","volume"};
        for(int i=0;i<sv.length;i++){final String f=sv[i];signals.addView(button(sn[i],()->{sort=f;onlyFavorites=false;updateList(true);}),new LinearLayout.LayoutParams(0,-2,1));}add(body,signals,5);
        marketCount=label("",12,MUTED,false);add(body,marketCount,8);
        marketList=new ListView(this);marketList.setDivider(new android.graphics.drawable.ColorDrawable(BG));marketList.setDividerHeight(dp(2));marketList.setCacheColorHint(BG);
        adapter=new QuoteAdapter();marketList.setAdapter(adapter);body.addView(marketList,new LinearLayout.LayoutParams(-1,0,1));
        marketList.setOnItemClickListener((p,v,pos,id)->{selected=adapter.items.get(pos).key;frame="15m";show(2);});
        updateList(true);
    }
    private void switchMarket(String m){market=m;selected=m+":BTCUSDT";query="";show(1);}
    private MarketIntelligence.Candidate candidate(String key){
        MarketFeed.Quote q=feed.quote(key);return candidate(key,q,System.currentTimeMillis());
    }
    private MarketIntelligence.Candidate candidate(String key,MarketFeed.Quote q,long now){
        return MarketIntelligence.candidate(feed.analysis(key),q==null?Double.NaN:q.price,q==null?Double.NaN:q.volume,q!=null&&q.fresh(),key.startsWith("SPOT:"),now);
    }
    private MarketIntelligence.Decision decision(String key){
        MarketFeed.Quote q=feed.quote(key);long now=System.currentTimeMillis();
        return MarketIntelligence.decide(feed.analysis(key,"5m"),feed.analysis(key),feed.analysis(key,"1h"),q==null?Double.NaN:q.price,q==null?Double.NaN:q.volume,q!=null&&q.fresh(),key.startsWith("SPOT:"),key.startsWith("SPOT:")?spotPulse:futuresPulse,now);
    }
    private double metric(MarketFeed.Quote q,MarketIntelligence.Candidate c){
        if(sort.equals("signal")||sort.equals("bull")||sort.equals("bear")){
            if(sort.equals("bull")&&c.direction!=1||sort.equals("bear")&&c.direction!=-1)return Double.NaN;
            return c.rank();
        }
        return sort.equals("volume")?q.volume:q.change;
    }
    private void updateList(boolean force){
        if(adapter==null)return;
        long now=SystemClock.elapsedRealtime();if(!force&&now-lastList<3000)return;lastList=now;
        List<MarketFeed.Quote> all=feed.available(market);
        ArrayList<MarketFeed.Quote> items=new ArrayList<>();HashMap<String,Double> metricsSnapshot=new HashMap<>();long wall=System.currentTimeMillis();
        for(MarketFeed.Quote q:all)if(sym(q.key).contains(query)&&(!onlyFavorites||favorites.contains(q.key))){
            double value=metric(q,(sort.equals("signal")||sort.equals("bull")||sort.equals("bear"))?candidate(q.key,q,wall):null);
            if((sort.equals("bull")||sort.equals("bear"))&&!Double.isFinite(value))continue;
            metricsSnapshot.put(q.key,value);items.add(q);
        }
        
        Collections.sort(items,(a,b)->{double x=metricsSnapshot.get(a.key),y=metricsSnapshot.get(b.key);if(!Double.isFinite(x))return Double.isFinite(y)?1:a.key.compareTo(b.key);if(!Double.isFinite(y))return -1;int cmp=sort.equals("loss")?Double.compare(x,y):Double.compare(y,x);return cmp==0?a.key.compareTo(b.key):cmp;});
        int first=marketList.getFirstVisiblePosition(),top=marketList.getChildCount()>0?marketList.getChildAt(0).getTop():0;
        String anchor=first<adapter.items.size()?adapter.items.get(first).key:null;
        adapter.items=items;adapter.notifyDataSetChanged();
        if(!force&&anchor!=null){for(int i=0;i<items.size();i++)if(items.get(i).key.equals(anchor)){marketList.setSelectionFromTop(i,top);break;}}
        int fresh=0,analyzed=0;for(MarketFeed.Quote q:all){if(q.fresh())fresh++;Indicators v=feed.analysis(q.key);if(MarketIntelligence.current(v,System.currentTimeMillis()))analyzed++;}
        marketCount.setText("الأزواج "+all.size()+"  •  أسعار حديثة "+fresh+"  •  تحليل حديث "+analyzed+"\nالمعروض "+items.size()+(onlyFavorites?"  •  المفضلة":""));
    }
    class QuoteAdapter extends BaseAdapter {
        List<MarketFeed.Quote> items=new ArrayList<>();
        public int getCount(){return items.size();}public Object getItem(int p){return items.get(p);}public long getItemId(int p){return items.get(p).key.hashCode();}
        public boolean hasStableIds(){return true;}
        public View getView(int p,View convert,android.view.ViewGroup parent){
            LinearLayout r;if(convert==null){r=row();r.setPadding(dp(12),dp(12),dp(12),dp(12));r.setBackground(shape(PANEL,10));LinearLayout names=column();names.addView(label("",15,TEXT,true));names.addView(label("",11,MUTED,false));r.addView(names,new LinearLayout.LayoutParams(0,-2,1));LinearLayout nums=column();nums.addView(label("",15,TEXT,true));nums.addView(label("",12,MUTED,false));r.addView(nums,new LinearLayout.LayoutParams(0,-2,1));}else r=(LinearLayout)convert;
            MarketFeed.Quote q=items.get(p);LinearLayout a=(LinearLayout)r.getChildAt(0),b=(LinearLayout)r.getChildAt(1);
            ((TextView)a.getChildAt(0)).setText(sym(q.key)+(favorites.contains(q.key)?" ★":""));
            MarketIntelligence.Candidate c=candidate(q.key,q,System.currentTimeMillis());
            String freshness=q.fresh()?q.source:Double.isFinite(q.price)?"سعر قديم":"بانتظار السعر";
            TextView detail=(TextView)a.getChildAt(1);
            String scan=feed.scanStatus(q.key);
            String status=c.status==MarketIntelligence.Status.MISSING?(scan.equals("LOADING")?"جارٍ التحليل":scan.equals("ERROR")?"تعذر التحليل • إعادة محاولة":scan.equals("INSUFFICIENT")?"شموع غير كافية":"بانتظار التحليل"):c.status.label;
            detail.setText(freshness+" • "+status+(c.strength>=0?" | "+c.strength+"/100":"")+(c.risk>=0?" • مخاطر "+c.risk:""));
            detail.setTextColor(c.status!=MarketIntelligence.Status.WATCH?MUTED:c.direction>0?GREEN:RED);
            ((TextView)b.getChildAt(0)).setText(price(q.price));TextView change=(TextView)b.getChildAt(1);change.setText(Double.isFinite(q.change)?money(q.change)+"%":"—");
            change.setTextColor(!q.fresh()||!Double.isFinite(q.change)?MUTED:q.change>=0?GREEN:RED);return r;
        }
    }
    private void tradePage(){
        LinearLayout c=scroll();LinearLayout head=card(c);add(head,label(sym(selected)+"  •  "+marketName(selected),19,GOLD,true),0);
        pair(head,"تغيير الزوج",()->show(1),favorites.contains(selected)?"إزالة المفضلة":"إضافة للمفضلة",()->{if(!favorites.add(selected))favorites.remove(selected);prefs.edit().putStringSet("favorites",new HashSet<>(favorites)).apply();show(2);});
        selectedPrice=label("—",28,TEXT,true);add(head,selectedPrice,5);
        priceSource=label("",11,MUTED,false);add(head,priceSource,3);
        LinearLayout frames=row();
        for(String f:Arrays.asList("1m","5m","15m","30m","1h","4h","1d")){TextView b=button(f,()->{frame=f;show(2);});if(f.equals(frame)){b.setTextColor(BG);b.setBackground(shape(GOLD,8));}frames.addView(b,new LinearLayout.LayoutParams(0,-2,1));}add(head,frames,6);
        chart=new CandleChart();head.addView(chart,new LinearLayout.LayoutParams(-1,dp(200)));
        add(head,button("اختبار هذا الزوج تاريخياً",()->{
            if(!labBusy){labMarket=selected.startsWith("SPOT:")?"SPOT":"FUTURES";labSymbol=sym(selected);if(Arrays.asList("15m","1h","4h").contains(frame))labFrame=frame;}
            show(LAB_TAB);
        }),6);
        heading(c,"نتيجة التحليل الفني");
        LinearLayout report=card(c);
        signalTitle=label("بانتظار الشموع",20,GOLD,true);add(report,signalTitle,0);
        decisionInfo=label("",15,GOLD,true);add(report,decisionInfo,6);
        add(report,label("توافق المؤشرات • 15 دقيقة",12,MUTED,false),8);strengthBar=meter(report,GOLD);
        add(report,label("المخاطر الفنية • 15 دقيقة",12,MUTED,false),6);riskBar=meter(report,GREEN);
        riskInfo=label("",13,TEXT,false);add(report,riskInfo,6);
        multiFrame=label("5m / 15m / 1h: بانتظار التحليل",13,MUTED,false);add(report,multiFrame,7);
        metrics=label("المؤشرات: بانتظار الشموع",13,TEXT,false);add(report,metrics,8);
        signalReasons=label("",13,MUTED,false);add(report,signalReasons,10);
        scenario=label("",13,GOLD,false);add(report,scenario,9);
        add(report,label("درجة التوافق ودرجة المخاطر الفنية ليستا احتمال ربح أو خسارة. القرار الآلي يعتمد 15د والأطر الثلاثة.",11,MUTED,false),8);
        LinearLayout order=card(c);add(order,label("صفقة ورقية • 1x",16,TEXT,true),0);
        amount=new EditText(this);amount.setText("25");amount.setTextColor(TEXT);amount.setHintTextColor(MUTED);amount.setHint("قيمة الصفقة USDT");amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);amount.setSingleLine();add(order,amount,7);
        if(selected.startsWith("FUTURES:"))pair(order,"شراء Long",()->openManual(false),"بيع Short",()->openManual(true));
        else add(order,button("شراء Spot ورقي",()->openManual(false)),7);
        add(order,button("إغلاق الصفقة المحددة",()->closeManual(selected)),6);
        statusTrade=label("لا يوجد تنفيذ حقيقي",12,MUTED,false);add(order,statusTrade,6);
        add(order,label("القيمة قد تُخفض تلقائياً حسب حدود المحاكاة. وقف وجني أرباح يُراقبان أثناء فتح التطبيق.",12,MUTED,false),8);
        feed.requestBars(selected,frame);
    }
    private void openManual(boolean shortSide){
        double n;try{n=Double.parseDouble(amount.getText().toString());}catch(Exception e){manualReject("أدخل قيمة صالحة");return;}
        MarketFeed.Quote q=feed.quote(selected);if(q==null||!q.fresh()||!feed.listed(selected)){manualReject("لا يوجد سعر حديث؛ لا يمكن فتح صفقة");return;}
        if(storeFault){manualReject("تعذر حفظ المحفظة؛ راجع الإعدادات");return;}
        Indicators v=feed.analysis(selected);
        if(!MarketIntelligence.current(v,System.currentTimeMillis())||!PaperEngine.positive(v.atr)){manualReject("انتظر أحدث شمعة 15د مغلقة");return;}
        PaperEngine.Valuation value=walletValue();
        if(!value.complete()){manualReject("انتظر أسعاراً حديثة لجميع المراكز المفتوحة");return;}
        String err=ledger.open(selected,shortSide,q.price,n,Math.max(q.price*.005,2*v.atr),value.equity,0,System.currentTimeMillis());
        if(err==null){save();recordEvent(selected,"فتح يدوي ورقي",shortSide?"Short بإرادة المستخدم":"Long بإرادة المستخدم");note("تم فتح صفقة ورقية");}else manualReject(err);
        refresh();
    }
    private void closeManual(String key){
        if(storeFault){note("تعذر حفظ المحفظة");return;}
        MarketFeed.Quote q=feed.quote(key);if(q==null||!q.fresh()){note("السعر غير حديث");return;}
        PaperEngine.Trade closed=ledger.close(key,q.price,"إغلاق يدوي",System.currentTimeMillis());if(closed==null){note("لا توجد صفقة مفتوحة");return;}
        save();recordEvent(key,"إغلاق يدوي ورقي","صافي "+money(closed.net)+" USDT");note("أغلقت الصفقة الورقية");if(tab==3)show(3);else refresh();
    }
    private void positions(){
        LinearLayout c=scroll();LinearLayout stats=card(c);add(stats,label("الأداء • آخر 250 صفقة محفوظة",16,GOLD,true),0);
        performance=label("",13,TEXT,false);add(stats,performance,6);
        add(stats,button("حفظ سجل الصفقات CSV",()->exportLedger()),7);
        heading(c,"الصفقات المفتوحة ("+ledger.positions.size()+")");
        if(ledger.positions.isEmpty())add(c,label("لا توجد صفقات",14,MUTED,false),10);
        for(PaperEngine.Position p:ledger.positions.values()){
            LinearLayout card=card(c);add(card,label(sym(p.key)+" • "+marketName(p.key)+(p.shortSide?" • Short":" • Long"),15,GOLD,true),0);
            TextView pnl=label("",16,TEXT,true);pnl.setTag(p.key);add(card,pnl,5);
            add(card,label("دخول "+price(p.entry)+"  •  حجم "+money(p.margin)+"\nوقف "+price(p.stop)+"  •  هدف "+price(p.target)+"\nفتح "+p.openedBy+" • "+utc(p.time)+" UTC",13,MUTED,false),5);
            add(card,button("إغلاق ورقي",()->closeManual(p.key)),7);
        }
        heading(c,"السجل ("+ledger.trades.size()+")");
        if(ledger.trades.isEmpty())add(c,label("لا يوجد سجل بعد",14,MUTED,false),8);
        for(int i=ledger.trades.size()-1;i>=Math.max(0,ledger.trades.size()-50);i--){
            PaperEngine.Trade t=ledger.trades.get(i);LinearLayout card=card(c);add(card,label(sym(t.key)+" • "+t.reason+"  "+money(t.net)+" USDT",14,t.net>=0?GREEN:RED,true),0);
            add(card,label(marketName(t.key)+(t.shortSide?" Short":" Long")+"  |  "+price(t.entry)+" → "+price(t.exit)+"\nالرسوم "+money(t.fee)+"  •  "+new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US).format(new Date(t.time)),11,MUTED,false),4);
        }
    }
    private void settings(){
        LinearLayout c=scroll();heading(c,"التداول التلقائي التجريبي");
        LinearLayout a=card(c);autoLabel=label("",16,GOLD,true);add(a,autoLabel,0);
        add(a,button("تشغيل / إيقاف المحاكاة الآلية",()->{
            if(auto){auto=false;recordEvent("—","إيقاف الآلي","أوقف المستخدم الفتح التلقائي؛ المراكز الورقية المفتوحة تبقى تحت المراقبة.");refresh();return;}
            if(storeFault){note("تعذر حفظ المحفظة");return;}
            if(labBusy){note("انتظر انتهاء الاختبار التاريخي");return;}
            if(!feed.scanEnabled){note("استأنف ماسح السوق أولاً");return;}
            new AlertDialog.Builder(this).setTitle("تشغيل ورقي فقط؟").setMessage("تُراقب أفضل ثلاثة مرشحات في كل سوق والزوج المختار. يتطلب الفتح الآلي توافق الأطر الثلاثة، ودرجة 80 على 15د، وبيانات حديثة وحالة سوق متوافقة ومؤشر مخاطر ضمن الحدود. يتوقف عند مغادرة التطبيق.").setNegativeButton("إلغاء",null).setPositiveButton("تشغيل ورقي",(d,w)->{auto=running;if(auto)recordEvent("—","تشغيل الآلي","تم تفعيل المحاكاة الورقية بشرط تحقق قواعد المحرك.");refresh();}).show();
        }),7);
        add(a,label("حد أقصى 5 صفقات • 10% من قيمة المحفظة للصفقة • 35% تعرض إجمالي • مخاطرة تقديرية حتى 1% لكل صفقة • رسوم افتراضية 0.1% لكل جانب • 1x.",12,MUTED,false),7);
        add(a,button("سجل القرارات",()->show(6)),7);
        add(a,button("مركز المحرك والمخاطر",()->show(ENGINE_TAB)),7);
        heading(c,"ماسح السوق");
        LinearLayout scanner=card(c);
        scannerControls(scanner);
        TextView ecoToggle=label(feed.eco?"وضع التوفير: يعمل":"وضع التوفير: متوقف",13,GOLD,true);add(scanner,ecoToggle,8);
        add(scanner,button("تبديل وضع التوفير",()->{feed.eco=!feed.eco;prefs.edit().putBoolean("eco",feed.eco).apply();ecoToggle.setText(feed.eco?"وضع التوفير: يعمل":"وضع التوفير: متوقف");}),5);
        add(scanner,label("يحمّل شموع 15د كاملة أول مرة ثم الشموع الجديدة فقط عند الإمكان. وضع التوفير يبطئ المسح والواجهة ولا يخفف قواعد حداثة السعر.",12,MUTED,false),6);
        heading(c,"تشخيص الاتصال");LinearLayout d=card(c);diagnostics=label("",13,TEXT,false);add(d,diagnostics,0);
        add(d,button("إعادة الاتصال",()->{feed.stop();feed.start();refresh();}),8);
        heading(c,"محفظة الاختبار");
        LinearLayout w=card(c);add(w,label(storeFault?"تعذر قراءة أو حفظ السجل. المعاملات معطلة حتى إعادة ضبطه.":"رصيد اختبار V4.5 مستقل، يبدأ بـ 1000 USDT.",13,MUTED,false),0);
        add(w,button("إعادة ضبط المحفظة",()->new AlertDialog.Builder(this).setTitle("حذف السجل التجريبي؟").setMessage("سيتم حذف صفقات V4.5 وسجل القرارات وإعادة الرصيد الافتراضي إلى 1000 USDT.").setNegativeButton("إلغاء",null).setPositiveButton("إعادة ضبط",(dia,which)->{auto=false;ledger=new PaperEngine();journal=new DecisionJournal();JournalStore.save(prefs,journal);storeFault=false;save();show(4);}).show()),8);
        add(c,label("محاكاة تعليمية فقط. لا توجد مفاتيح API أو أوامر حقيقية. الفجوات والانقطاع والتمويل والانزلاق السعري غير ممثلة بالكامل.",12,MUTED,false),12);
    }
    private void enginePage(){
        LinearLayout c=scroll();heading(c,"مركز المحرك والمخاطر");
        LinearLayout a=card(c);add(a,label("حالة التنفيذ الورقي • 1x",17,GOLD,true),0);
        engineState=label("",14,TEXT,true);add(a,engineState,6);
        enginePositions=label("",12,MUTED,false);add(a,enginePositions,6);
        engineDecision=label("",13,TEXT,false);add(a,engineDecision,8);
        pair(a,"إعدادات الآلي",()->show(4),"الصفقات",()->show(3));
        LinearLayout r=card(c);add(r,label("حماية المحفظة",17,GOLD,true),0);
        engineRisk=label("",14,TEXT,false);add(r,engineRisk,8);
        add(r,label("ميزانية خسائر يومية (% من رأس المال الابتدائي) • تعاد عند 00:00 UTC",12,MUTED,false),8);
        LinearLayout choices=row();
        for(int n:new int[]{1,2,3,5}){
            TextView b=button(n+"%",()->{
                ledger.dailyLimitPercent=n;save();refresh();
                note("حد الخسائر اليومية "+n+"%");
            });
            choices.addView(b,new LinearLayout.LayoutParams(0,-2,1));
        }
        add(r,choices,5);
        add(r,label("يحتسب الخسائر الصافية للصفقات المغلقة دون مقاصة الأرباح، ويحجز تقدير مخاطرة المراكز المفتوحة. يمنع فتح مراكز جديدة عند نفاد الميزانية؛ لا يلغي الوقف أو الإغلاق. الفجوات قد تتجاوز الحد.",11,MUTED,false),8);
        LinearLayout s=card(c);add(s,label("Spot • جودة وتغطية",16,GREEN,true),0);
        engineSpot=label("",12,TEXT,false);add(s,engineSpot,8);
        LinearLayout f=card(c);add(f,label("Futures 1x • جودة وتغطية",16,LAB_BLUE,true),0);
        engineFutures=label("",12,TEXT,false);add(f,engineFutures,8);
        add(c,button("سجل القرارات",()->show(6)),9);
        add(c,label("الأسعار القديمة تبقى للعرض فقط. لا يرسل التطبيق أوامر حقيقية. مراقبة الوقف تجريبية أثناء فتح التطبيق واتصال البيانات.",12,MUTED,false),7);
    }
    private String previousCycle(MarketFeed.State s){
        ScanCycle.Snapshot a=s.cycle.snapshot(),p=s.cycle.previous(),done=s.cycle.completed();
        return "دورة الشمعة: "+(a.candle<0?"—":utc(a.candle+Indicators.INTERVAL)+" UTC")+"\nحديث "+a.current+" / "+a.total+" • تمت محاولة "+a.attempted+" • تعذر "+a.failed+
            "\nالدورة السابقة: "+(p==null?"—":p.current+"/"+p.total+" حديث • "+(p.complete()?"اكتملت":"لم تكتمل"))+
            "\nآخر دورة مكتملة: "+(done==null?"لم تكتمل دورة بعد":utc(done.candle+Indicators.INTERVAL)+" UTC • "+done.current+"/"+done.total);
    }
    private String engineStatus(){
        if(storeFault)return "خطأ تخزين • التنفيذ الورقي متوقف";
        if(labBusy)return "المختبر يعمل • الفتح الآلي مؤجل";
        if(!feed.scanEnabled)return "المسح متوقف • لا فتح آلي";
        PaperEngine.Valuation v=walletValue();
        if(!v.complete())return "انتظار سعر حديث للمراكز • لا فتح جديد";
        String block=ledger.entryBlock(v.equity,System.currentTimeMillis());
        if(block!=null)return block;
        return auto?"الفتح الآلي مفعل • يتحقق من الشروط":"الفتح الآلي متوقف • يدوي فقط";
    }
    private void refreshEngine(){
        if(engineState==null)return;
        engineState.setText(engineStatus());
        if(enginePositions==null)return;
        PaperEngine.Valuation value=walletValue();
        enginePositions.setText("مراقبة الوقف والهدف: "+(storeFault?"متوقفة بسبب خطأ التخزين":"تعمل أثناء فتح التطبيق")+"\nأسعار حديثة للمراكز "+(value.positions-value.missing)+" / "+value.positions+" • أولوية مستقلة عن المسح والمختبر");
        MarketIntelligence.Decision d=decision(selected);
        engineDecision.setText("الزوج المختار "+sym(selected)+" • "+marketName(selected)+"\n"+d.status.label+" • "+d.reason+"\nالتوافق "+d.aligned+"/3 • هذه حالة التحليل لا تأكيد فتح صفقة.");
        ledger.rollDay(System.currentTimeMillis());
        engineRisk.setText("الرصيد التقديري "+money(value.equity)+" USDT\nالتعرض المحجوز "+money(value.locked)+" / "+money(value.equity*PaperEngine.PORTFOLIO_EXPOSURE)+" USDT"+
                "\nالخسائر المغلقة اليوم "+money(ledger.dailyLoss)+" / "+money(ledger.dailyLimit())+" USDT ("+ledger.dailyLimitPercent+"%)\nمخاطرة الوقف المقدرة للمراكز "+money(ledger.reservedRisk())+"\nميزانية تقديرية متبقية "+money(ledger.remainingRisk())+" USDT");
        engineSpot.setText(feedLine(feed.spot)+previousCycle(feed.spot)+"\n"+latencyLine(feed.spot));
        engineFutures.setText(feedLine(feed.futures)+previousCycle(feed.futures)+"\n"+latencyLine(feed.futures));
    }
    private void pulsePage(){
        LinearLayout c=scroll();heading(c,"نبض السوق");
        LinearLayout a=card(c);add(a,label("Spot • 15 دقيقة",16,GOLD,true),0);pulseSpotView=label("",14,TEXT,false);add(a,pulseSpotView,6);
        LinearLayout b=card(c);add(b,label("Futures 1x • 15 دقيقة",16,GOLD,true),0);pulseFuturesView=label("",14,TEXT,false);add(b,pulseFuturesView,6);
        LinearLayout status=card(c);scannerControls(status);
        scanSpot=label("",12,TEXT,false);add(status,scanSpot,8);scanSpotBar=meter(status,GREEN);
        scanFutures=label("",12,TEXT,false);add(status,scanFutures,8);scanFuturesBar=meter(status,GOLD);
        LinearLayout d=card(c);add(d,label("جودة الاتصال والبيانات",16,GOLD,true),0);feedMetrics=label("",12,MUTED,false);add(d,feedMetrics,6);
        add(c,label("التصنيف لكل سوق مستقل بحسب عينة الشموع والأسعار الحديثة. لا يصنف السوق قبل بلوغ 20% من الأزواج و20 زوجاً على الأقل، أو جميع الأزواج إذا كان العدد أقل.",12,MUTED,false),8);
        add(c,button("فتح ماسح الفرص",()->{sort="signal";show(1);}),8);
    }
    private void scannerControls(LinearLayout c){
        scanMode=label("",12,GOLD,true);add(c,scanMode,4);
        scanToggle=button(feed.scanEnabled?"إيقاف المسح مؤقتاً":"استئناف المسح",()->{
            feed.scanEnabled=!feed.scanEnabled;
            prefs.edit().putBoolean("scanEnabled",feed.scanEnabled).apply();
            if(!feed.scanEnabled&&auto){auto=false;recordEvent("—","إيقاف الآلي","أوقف المستخدم مسح السوق؛ يستمر رصد المراكز المفتوحة.");}
            pulseAt=-10000;lastAnalysisRefresh=-3000;refresh();
        });add(c,scanToggle,7);
    }
    private PaperEngine.Valuation walletValue(){
        Map<String,Double> marks=new HashMap<>();
        for(String key:ledger.positions.keySet()){MarketFeed.Quote q=feed.quote(key);if(q!=null&&q.fresh())marks.put(key,q.price);}
        return ledger.valuation(marks);
    }
    private String signedMoney(double x){return (x>0?"+":"")+money(x);}
    private void journalPage(){
        LinearLayout c=scroll();heading(c,"سجل القرارات");
        LinearLayout a=card(c);add(a,label("آخر 150 حدثاً محفوظاً • عرض آخر 50",13,GOLD,true),0);
        journalText=label("",13,TEXT,false);add(a,journalText,8);
        add(c,label("يسجل تغير حالة الزوج المختار والمحرك الآلي وفتح/إغلاق الصفقات؛ ليس سجلاً لجميع نبضات الأسعار.",12,MUTED,false),8);
    }
    private void recordEvent(String key,String action,String reason){
        MarketIntelligence.Candidate c=key.contains(":")?candidate(key):null;
        journal.event(key,action,reason,c==null?-1:c.strength,c==null?-1:c.risk,c==null?0:c.candle,System.currentTimeMillis());
        if(!JournalStore.save(prefs,journal)){auto=false;Toast.makeText(this,"تعذر حفظ سجل القرارات؛ توقف الآلي",Toast.LENGTH_SHORT).show();}
    }
    private void manualReject(String reason){recordEvent(selected,"رفض فتح يدوي",reason);note(reason);}
    private void ensurePulse(boolean force){
        long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        if(!force&&elapsed-pulseAt<(feed.eco?5000:3000))return;pulseAt=elapsed;
        MarketIntelligence.PulseBuilder a=new MarketIntelligence.PulseBuilder(),b=new MarketIntelligence.PulseBuilder();
        for(MarketFeed.Quote q:feed.available("SPOT"))a.add(feed.analysis(q.key),q.fresh(),now);
        for(MarketFeed.Quote q:feed.available("FUTURES"))b.add(feed.analysis(q.key),q.fresh(),now);
        spotPulse=a.finish(now);futuresPulse=b.finish(now);
    }
    private String pulseLine(MarketIntelligence.Pulse p){
        if(p==null)return "بانتظار بيانات السوق";
        return p.regime.label+"\nعينة حديثة "+p.sample+"/"+p.total+" • تغطية "+p.coverage()+"%\nصاعد "+p.up+" | هابط "+p.down+" | عرضي "+p.flat+
            "\nعالية التذبذب "+p.volatileCount+" • متوسط ATR% "+money(p.avgAtrPercent);
    }
    private String ms(long n){return n<0?"—":n+" ms";}
    private String latencyLine(MarketFeed.State s){
        return s.market+"\nآخر محاولة أسعار عامة "+ms(s.lastRestAttemptDuration)+" • آخر نجاح "+ms(s.lastRestDuration)+"\nفرق توقيت البث "+ms(s.lastStreamLag)+" • زمن آخر تحليل "+ms(s.lastScanDuration)+
            "\nطلبات REST "+s.requests.get()+" • أخطاء "+s.errors.get()+" • حمولة مفكوكة "+money(s.bodyBytes.get()/1048576.0)+" MB\nمسح كامل "+s.scanFull.get()+" • تحديث جزئي "+s.scanDelta.get()+"\nآخر نجاح للماسح: "+(s.lastScanSuccess==0?"—":((SystemClock.elapsedRealtime()-s.lastScanSuccess)/1000)+" ث مضت");
    }
    private void refreshJournal(){
        if(journalText==null)return;
        int n=journal.entries.size();long signature=n==0?0:journal.entries.get(n-1).time;
        if(signature==lastJournalRender)return;lastJournalRender=signature;
        StringBuilder out=new StringBuilder();
        for(int i=n-1;i>=Math.max(0,n-50);i--){DecisionJournal.Entry e=journal.entries.get(i);out.append(stamp(e.time)).append(" • ").append(e.key).append("\n").append(e.action).append(": ").append(e.reason);
            if(e.strength>=0)out.append("\nتوافق ").append(e.strength).append("/100");if(e.risk>=0)out.append(" • مخاطر ").append(e.risk).append("/100");out.append("\n──────────\n");}
        journalText.setText(n==0?"لا توجد قرارات مسجلة بعد":out.toString());
    }
    private void note(String t){if(statusTrade!=null)statusTrade.setText(t);Toast.makeText(this,t,Toast.LENGTH_SHORT).show();}
    private void save(){if(!LedgerStore.save(prefs,ledger)){storeFault=true;auto=false;note("تعذر حفظ السجل؛ تم إيقاف المحاكاة");}}
    private String feedLine(MarketFeed.State s){
        int fresh=0,known=0;for(MarketFeed.Quote q:feed.available(s.market)){if(q.fresh())fresh++;if(Double.isFinite(q.price))known++;}
        return (s.market.equals("SPOT")?"Spot":"Futures 1x")+": "+s.status()+" • "+fresh+" حديث / "+known+" معروف / "+s.symbols.size()+"\n"+(s.error.isEmpty()?"":s.error+"\n")+(s.scanError.isEmpty()?"":s.scanError+"\n");
    }
    private List<String> watch(){
        long now=SystemClock.elapsedRealtime();
        if(now-lastWatch<20000&&!monitored.isEmpty()&&monitored.get(0).equals(selected))return monitored;
        lastWatch=now;
        LinkedHashSet<String> keys=new LinkedHashSet<>();keys.add(selected);
        for(String m:Arrays.asList("SPOT","FUTURES")){
            ArrayList<MarketFeed.Quote> list=new ArrayList<>(feed.available(m));HashMap<String,Double> rank=new HashMap<>();
            list.removeIf(q->!q.fresh()||!Double.isFinite(q.volume));
            long wall=System.currentTimeMillis();
            for(MarketFeed.Quote q:list){MarketIntelligence.Candidate c=candidate(q.key,q,wall);double r=c.rank();rank.put(q.key,c.watchable()&&Double.isFinite(r)?r:Math.min(10,Math.log10(Math.max(1,q.volume))));}
            list.sort((a,b)->{int k=Double.compare(rank.get(b.key),rank.get(a.key));return k!=0?k:a.key.compareTo(b.key);});
            for(int i=0;i<Math.min(3,list.size());i++)keys.add(list.get(i).key);
        }
        monitored=new ArrayList<>(keys);return monitored;
    }
    private void cycle(){
        boolean changed=false,journalChanged=false;
        feed.setPriority(ledger.positions.keySet(),selected);
        long priorDay=ledger.riskDay;ledger.rollDay(System.currentTimeMillis());if(priorDay!=ledger.riskDay&&!storeFault){save();}
        ensurePulse(false);
        // Refresh selected frame first; other frames and watchlist are loaded in turn.
        if(tab==2){feed.requestBars(selected,frame);feed.requestBars(selected,"5m");feed.requestBars(selected,"15m");feed.requestBars(selected,"1h");}
        if(!storeFault){
            for(PaperEngine.Position p:new ArrayList<>(ledger.positions.values())){
                MarketFeed.Quote q=feed.quote(p.key);if(q==null||!q.fresh())continue;
                String reason=ledger.exitReason(p,q.price);
                if(reason!=null){PaperEngine.Trade t=ledger.close(p.key,q.price,reason,System.currentTimeMillis());if(t!=null){recordEvent(p.key,"إغلاق آلي ورقي",reason+" • "+money(t.net)+" USDT");changed=true;}}
            }
            if(auto&&feed.scanEnabled&&!labBusy){
                List<String> keys=watch();
                if(!keys.isEmpty()){
                    int step=(rotation++ & Integer.MAX_VALUE)%(keys.size()*3);
                    feed.requestBars(keys.get(step/3),Arrays.asList("5m","15m","1h").get(step%3));
                }
                long now=SystemClock.elapsedRealtime();
                if(now-lastAuto>=5000){lastAuto=now;ensurePulse(true);
                    for(String key:keys){
                        if(ledger.positions.containsKey(key))continue;
                        MarketIntelligence.Decision d=decision(key);
                        if(d.direction()==0||!feed.listed(key)||!auto){journalChanged|=journal.observe(key,d,System.currentTimeMillis());continue;}
                        MarketFeed.Quote q=feed.quote(key);Indicators v=feed.analysis(key);
                        // Evaluate the exact immutable quote/indicator snapshots used for the paper fill.
                        if(q==null||v==null)continue;
                        long wall=System.currentTimeMillis();
                        d=MarketIntelligence.decide(feed.analysis(key,"5m"),v,feed.analysis(key,"1h"),q.price,q.volume,q.fresh(),key.startsWith("SPOT:"),key.startsWith("SPOT:")?spotPulse:futuresPulse,wall);
                        int dir=d.direction();if(dir==0){journalChanged|=journal.observe(key,d,System.currentTimeMillis());continue;}
                        if(ledger.lastEntryCandle.getOrDefault(key,-1L)>=v.candle)continue;
                        PaperEngine.Valuation value=walletValue();
                        String err=!value.complete()?"تقييم بعض المراكز غير حديث":ledger.open(key,dir<0,q.price,25,Math.max(q.price*.005,v.atr*2),value.equity,v.candle,System.currentTimeMillis());
                        if(err==null){journalChanged|=journal.observe(key,d,System.currentTimeMillis());changed=true;recordEvent(key,"فتح آلي ورقي",d.reason);}
                        else journalChanged|=journal.observe(key,new MarketIntelligence.Decision(MarketIntelligence.Status.BLOCKED,d.candidate,d.aligned,"ضوابط المحفظة: "+err),System.currentTimeMillis());
                    }
                }
            }
        }
        if(tab==2&&!auto&&SystemClock.elapsedRealtime()-lastDecision>=5000){lastDecision=SystemClock.elapsedRealtime();journalChanged|=journal.observe(selected,decision(selected),System.currentTimeMillis());}
        if(journalChanged&&!JournalStore.save(prefs,journal)){auto=false;note("تعذر حفظ سجل القرارات؛ توقف الآلي");}
        if(changed){save();if(tab==3){show(3);return;}}
        refresh();
    }
    private void refresh(){
        ensurePulse(false);
        String a=feed.spot.status(),b=feed.futures.status();
        connectivity.setText(a.equals("بث مباشر")&&b.equals("بث مباشر")?"● مباشر":a.equals("غير متصل")&&b.equals("غير متصل")?"● انتظار":"● جزئي / REST");connectivity.setTextColor(a.equals("غير متصل")&&b.equals("غير متصل")?MUTED:GREEN);
        if(equity!=null){
            PaperEngine.Valuation v=walletValue();
            equity.setText(money(v.equity)+" USDT");cash.setText("متاح "+money(v.cash)+"  |  محجوز "+money(v.locked));
            walletBreakdown.setText("أثر تقييم المراكز "+signedMoney(v.adjustment)+" USDT\nتغير القيمة "+signedMoney(v.markedGross)+" • رسوم إغلاق تقديرية "+money(v.estimatedExitFee)+
                (v.missing>0?"\nتقدير مؤقت بسعر الدخول: "+v.missing+" من "+v.positions+" مراكز بلا سعر حديث":""));
            walletBreakdown.setTextColor(v.complete()?MUTED:GOLD);
            profit.setText("صافي محقق بعد الرسوم "+signedMoney(ledger.realized)+"\nإجمالي رسوم مدفوعة "+money(ledger.fees));profit.setTextColor(ledger.realized>=0?GREEN:RED);
        }
        if(marketCount!=null&&tab==0)marketCount.setText(feedLine(feed.spot)+feedLine(feed.futures));
        if(summary!=null){MarketFeed.Quote q=feed.quote(selected);summary.setText(sym(selected)+"  •  "+marketName(selected)+"\n"+(q==null?"بانتظار السعر":price(q.price)+" USDT"+(q.fresh()?"":" • قديم")));}
        if(autoLabel!=null)autoLabel.setText(auto?"الآلي: قيد التشغيل (ورقي)":"الآلي: متوقف");
        if(diagnostics!=null)diagnostics.setText(feedLine(feed.spot)+feedLine(feed.futures)+"\n"+latencyLine(feed.spot)+"\n"+latencyLine(feed.futures)+"\n"+(storeFault?"خطأ في تخزين المحفظة":"تخزين المحفظة جاهز"));
        if(pulseSpotView!=null)pulseSpotView.setText(pulseLine(spotPulse));if(pulseFuturesView!=null)pulseFuturesView.setText(pulseLine(futuresPulse));
        if(feedMetrics!=null)feedMetrics.setText(latencyLine(feed.spot)+"\n\n"+latencyLine(feed.futures)+"\nفرق توقيت الحدث تقريب يعتمد على ساعة الجهاز؛ وحمولة REST ليست استهلاك الشبكة الفعلي.");
        refreshJournal();
        if(adapter!=null)updateList(false);
        refreshEngine();
        if(labHomeStatus!=null)labHomeStatus.setText(labBusy?"يعمل الآن • "+labPercent+"%":labReport!=null?"آخر تقرير: "+labReport.data.spec.key+" • "+labReport.data.spec.days+" يوم":"اختبر بيانات سابقة قبل تقييم الإشارات.");
        if(scanToggle!=null){
            scanToggle.setText(feed.scanEnabled?"إيقاف المسح مؤقتاً":"استئناف المسح");
            scanToggle.setBackground(shape(feed.scanEnabled?PANEL:GOLD,10));scanToggle.setTextColor(feed.scanEnabled?TEXT:BG);
            scanMode.setText(feed.scanEnabled?(feed.historicalBusy?"المسح مؤجل أثناء الاختبار التاريخي":feed.eco?"المسح يعمل • وضع التوفير":"المسح يعمل • تلقائي"):"تم إيقاف المسح مؤقتاً؛ اضغط للاستئناف");
        }
        if((analysisSummary!=null||scanSpot!=null)&&SystemClock.elapsedRealtime()-lastAnalysisRefresh>=2000){lastAnalysisRefresh=SystemClock.elapsedRealtime();refreshScanner();}
        if(selectedPrice!=null){
            MarketFeed.Quote q=feed.quote(selected);
            selectedPrice.setText(q==null?"—":price(q.price)+" USDT");
            priceSource.setText(q==null?"بانتظار السعر":(q.fresh()?"حديث":q.sourceAge() < -MarketIntelligence.CLOCK_TOLERANCE?"توقيت غير متوافق":"قديم")+" • "+q.source+" • "+stamp(q.event)+" | آخر استقبال "+Math.max(0,q.receivedAge()/1000)+"ث");
            Indicators i=feed.analysis(selected,frame);
            MarketIntelligence.Decision d=decision(selected);MarketIntelligence.Candidate k=d.candidate;
            multiFrame.setText("5m: "+frameStatus("5m")+"  |  15m: "+frameStatus("15m")+"  |  1h: "+frameStatus("1h")+" • توافق "+d.aligned+"/3");
            decisionInfo.setText("قرار آلي 15د: "+d.status.label+"\n"+d.reason+(!feed.scanEnabled?"\nالمسح موقوف؛ الفتح الآلي معطل.":""));decisionInfo.setTextColor(d.status==MarketIntelligence.Status.READY?GREEN:d.status==MarketIntelligence.Status.BLOCKED?RED:GOLD);
            strengthBar.setProgress(Math.max(0,k.strength));riskBar.setProgress(Math.max(0,k.risk));
            riskBar.setProgressTintList(android.content.res.ColorStateList.valueOf(k.risk>=65?RED:k.risk>=35?GOLD:GREEN));
            riskInfo.setText("التوافق الفني: "+(k.strength<0?"غير محسوب":k.strength+"/100")+"\nالمخاطر الفنية: "+(k.risk<0?"غير محسوبة":k.risk+"/100")+" ("+k.riskLabel()+")\n"+(k.risk<0?"":k.riskReasons+"\nATR% "+money(k.volatility)+" • ابتعاد "+money(k.drift)+" ATR\nحجم 24 ساعة "+money(k.volume)+" USDT"));
            if(i==null){
                signalTitle.setText("بانتظار بيانات "+frame);signalTitle.setTextColor(MUTED);
                metrics.setText("تُحسب المؤشرات بعد توفر 60 شمعة مغلقة متصلة على الأقل.");
                signalReasons.setText("");scenario.setText("");
            }else{
                SmartSignal result=SmartSignal.evaluate(i);boolean current=MarketIntelligence.current(i,System.currentTimeMillis()),usable=current&&q!=null&&q.fresh();
                signalTitle.setText(usable?frame+" • "+result.label()+" • توافق "+result.score+"/100":"تحليل سابق • غير قابل للتنفيذ");
                signalTitle.setTextColor(!usable||result.direction==0?MUTED:result.direction>0?GREEN:RED);
                metrics.setText("آخر شمعة مغلقة: "+stamp(i.candle+i.period)+" • "+frame+" • "+i.sampleCount+" شمعة"+
                    "\n\nالزخم والاتجاه\nRSI: "+money(i.rsi)+"  •  ADX: "+money(i.adx)+"\nMACD: "+price(i.macd)+"\nخط الإشارة: "+price(i.signal)+
                    "\n\nالمتوسطات المتحركة\nEMA9: "+price(i.ema9)+"\nEMA21: "+price(i.ema21)+"\nEMA50: "+price(i.slow)+"\nEMA200: "+price(i.ema200)+
                    "\n\nمستويات السعر\nالدعم: "+price(i.support)+"\nالمقاومة: "+price(i.resistance)+"\nATR: "+price(i.atr)+"\nالحجم / متوسط 20: "+money(i.volumeRatio)+"×\nBollinger: "+price(i.bollLow)+" — "+price(i.bollHigh)+"\nVWAP 20: "+price(i.vwap));
                signalReasons.setText("أسباب التقييم (نقاط اتجاهية):\n"+result.explanation+"\nتنبيه: "+result.caution);
                int dir=d.direction();
                Indicators core=feed.analysis(selected);
                if(feed.scanEnabled&&usable&&dir!=0&&core!=null&&PaperEngine.positive(core.atr)&&!(dir<0&&selected.startsWith("SPOT:"))){
                    double distance=Math.max(q.price*.005,2*core.atr);
                    double stop=q.price-dir*distance,target=q.price+dir*2*distance;
                    scenario.setText(stop>0&&target>0?"سيناريو محاكاة متعدد الأطر ("+(dir>0?"Long":"Short")+")\nدخول افتراضي "+price(q.price)+"\nوقف "+price(stop)+" • هدف "+price(target):"لا سيناريو صالح");
                }else scenario.setText("لا يوجد فتح آلي: "+(!feed.scanEnabled?"الماسح متوقف":d.reason));
            }
            chart.invalidate();
        }
        if(performance!=null)refreshPerformance();
        if(tab==3)refreshPositionLabels(body);
    }
    private String stamp(long time){return time>0?new SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(time)):"—";}
    private String frameStatus(String f){
        Indicators v=feed.analysis(selected,f);
        if(!MarketIntelligence.current(v,System.currentTimeMillis()))return "—";
        SmartSignal x=SmartSignal.evaluate(v);return x.label()+" "+x.score;
    }
    private void labPage(){
        LinearLayout c=scroll();heading(c,"مختبر الاستراتيجيات • Backtesting");
        add(c,label("قارن ثلاث استراتيجيات على بيانات الشموع التاريخية من السوق العام دون أي صفقة حقيقية.",13,MUTED,false),6);
        labForm=card(c);add(labForm,label("إعداد الاختبار",17,GOLD,true),0);
        add(labForm,label("السوق",12,MUTED,false),8);
        Spinner marketSpinner=labSpinner(labForm,new String[]{"Spot","Futures 1x"},labMarket.equals("SPOT")?0:1,i->labMarket=i==0?"SPOT":"FUTURES");
        labInput(labForm,"زوج التداول • USDT",labSymbol,false,x->labSymbol=x);
        LinearLayout options=row();LinearLayout left=column(),right=column();
        options.addView(left,new LinearLayout.LayoutParams(0,-2,1));options.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        add(left,label("الإطار الزمني",12,MUTED,false),4);add(right,label("الفترة",12,MUTED,false),4);
        String[] frames={"15m","1h","4h"};String[] periods={"7 أيام","30 يوماً","90 يوماً"};
        labSpinner(left,frames,Math.max(0,Arrays.asList(frames).indexOf(labFrame)),i->labFrame=frames[i]);
        labSpinner(right,periods,labDays==90?2:labDays==30?1:0,i->labDays=new int[]{7,30,90}[i]);add(labForm,options,8);
        LinearLayout cost=row();LinearLayout feesBox=column(),slipBox=column();
        cost.addView(feesBox,new LinearLayout.LayoutParams(0,-2,1));cost.addView(slipBox,new LinearLayout.LayoutParams(0,-2,1));
        labInput(feesBox,"الرسوم % لكل جانب",labFee,true,x->labFee=x);
        labInput(slipBox,"الانزلاق % لكل جانب",labSlip,true,x->labSlip=x);add(labForm,cost,5);
        add(labForm,label("رأس مال ثابت 1000 USDT • مركز واحد • 10% حد حجم المركز • مخاطرة تقديرية 1% • 1x",12,MUTED,false),8);
        add(labForm,label("فترة 90 يوماً متاحة مع 1h أو 4h. المعلمات افتراضات اختبار وليست رسوم حسابك الفعلية.",11,MUTED,false),6);
        LinearLayout control=card(c);
        labRunButton=button("بدء الاختبار التاريخي",()->runLab());add(control,labRunButton,0);
        labCancelButton=button("إلغاء الاختبار",()->cancelLab(true));add(control,labCancelButton,6);
        labProgressView=meter(control,GREEN);labStatusView=label("",13,TEXT,true);add(control,labStatusView,6);
        labResults=column();add(c,labResults,1);
        labUpdateViews();renderLabReport();
        add(c,label("اختبار على إطار واحد من كل استراتيجية؛ لا يحاكي توافق الأطر الثلاثة ونبض السوق في المحرك الآلي. لا يشمل التمويل أو دفتر الأوامر أو السيولة الدقيقة أو التصفية الحقيقية. أثناء الاختبار يتوقف المسح مؤقتاً، ويتطلب الفتح الآلي إعادة تشغيله يدوياً. نتائج الماضي لا تضمن الأداء مستقبلاً.",12,MUTED,false),12);
    }
    private Spinner labSpinner(LinearLayout parent,String[] values,int initial,java.util.function.IntConsumer change){
        Spinner spinner=new Spinner(this);
        ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,values){
            @Override public View getView(int p,View v,android.view.ViewGroup group){
                TextView t=(TextView)super.getView(p,v,group);t.setTextColor(TEXT);t.setTextSize(15);t.setPadding(dp(8),dp(8),dp(8),dp(8));return t;
            }
            @Override public View getDropDownView(int p,View v,android.view.ViewGroup group){
                TextView t=(TextView)super.getDropDownView(p,v,group);t.setTextColor(TEXT);t.setBackgroundColor(PANEL);return t;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);spinner.setAdapter(a);spinner.setBackground(shape(BG,8));spinner.setSelection(initial);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){change.accept(pos);}
            public void onNothingSelected(AdapterView<?> p){}
        });
        add(parent,spinner,5);return spinner;
    }
    private void labInput(LinearLayout p,String name,String value,boolean numeric,java.util.function.Consumer<String> change){
        add(p,label(name,12,MUTED,false),6);
        EditText e=new EditText(this);e.setSingleLine(true);e.setTextColor(TEXT);e.setTextSize(15);e.setPadding(dp(10),dp(8),dp(10),dp(8));e.setBackground(shape(BG,8));
        e.setInputType(numeric?android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL:android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        e.setText(value);e.setTextDirection(View.TEXT_DIRECTION_LTR);
        e.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){change.accept(s.toString());}public void afterTextChanged(Editable x){}});
        add(p,e,4);
    }
    private double decimal(String raw){
        StringBuilder b=new StringBuilder();
        for(char c:raw.trim().toCharArray()){int d=Character.digit(c,10);if(d>=0)b.append(d);else if(c==','||c=='٫')b.append('.');else b.append(c);}
        return Double.parseDouble(b.toString());
    }
    private void enableTree(View view,boolean enabled){
        view.setEnabled(enabled);
        if(view instanceof ViewGroup){ViewGroup v=(ViewGroup)view;for(int i=0;i<v.getChildCount();i++)enableTree(v.getChildAt(i),enabled);}
    }
    private void labUpdateViews(){
        refreshEngine();
        if(labHomeStatus!=null)labHomeStatus.setText(labBusy?"يعمل الآن • "+labPercent+"%":labReport!=null?"آخر تقرير داخل الجلسة جاهز":"اختبر بيانات سابقة وقارن الأداء.");
        if(labStatusView==null)return;
        labStatusView.setText(labMessage);labStatusView.setTextColor(labReport!=null?GREEN:TEXT);
        labProgressView.setProgress(labPercent);
        labRunButton.setEnabled(!labBusy);labRunButton.setBackground(shape(labBusy?EDGE:GOLD,10));labRunButton.setTextColor(labBusy?MUTED:BG);
        labCancelButton.setVisibility(labBusy?View.VISIBLE:View.GONE);
        if(labForm!=null)enableTree(labForm,!labBusy);
    }
    private void runLab(){
        if(labBusy)return;
        BacktestHistory.Spec spec;
        try{spec=new BacktestHistory.Spec(labMarket+":"+labSymbol.trim().toUpperCase(Locale.ROOT),labFrame,labDays,decimal(labFee)/100,decimal(labSlip)/100);}
        catch(Exception e){labMessage=e instanceof NumberFormatException?"أدخل رسوماً وانزلاقاً رقميين.":e.getMessage();labUpdateViews();return;}
        if(auto){auto=false;recordEvent("—","إيقاف الآلي","بدأ اختبار تاريخي مستقل؛ أوقف الفتح الآلي.");}
        final MarketFeed.HistoryControl control=new MarketFeed.HistoryControl();labControl=control;labBusy=true;feed.historicalBusy=true;labReport=null;labPercent=0;
        labMessage="جاري جلب الشموع المغلقة... أوقف المسح والفتح الآلي مؤقتاً أثناء التحميل.";labUpdateViews();renderLabReport();
        labExecutor.execute(()->{
            try{
                BacktestHistory.Data data=feed.historical(spec,(done,total)->postLab(control,done*55/total,"تحميل الشموع "+done+" / "+total),control);
                BacktestEngine.Report r=BacktestEngine.evaluate(data,(done,total)->postLab(control,55+done*40/total,"حساب المؤشرات دون بيانات مستقبلية..."),control);
                control.check();runOnUiThread(()->finishLab(control,r,null));
            }catch(Exception e){runOnUiThread(()->finishLab(control,null,e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()));}
        });
    }
    private void postLab(MarketFeed.HistoryControl token,int percent,String message){
        runOnUiThread(()->{if(labControl!=token||!labBusy)return;if(percent==labPercent&&message.equals(labMessage))return;labPercent=percent;labMessage=message;labUpdateViews();});
    }
    private void finishLab(MarketFeed.HistoryControl token,BacktestEngine.Report report,String error){
        if(labControl!=token||!labBusy)return;
        labControl=null;labBusy=false;feed.historicalBusy=false;labReport=report;labPercent=report==null?0:100;
        labMessage=report==null?"تعذر الاختبار: "+error:"اكتمل الاختبار التاريخي";
        labUpdateViews();renderLabReport();
    }
    private void cancelLab(boolean visible){
        if(!labBusy)return;
        MarketFeed.HistoryControl token=labControl;labControl=null;labBusy=false;feed.historicalBusy=false;
        if(token!=null)token.cancel();labMessage="تم إلغاء الاختبار؛ لا توجد نتائج جزئية.";labPercent=0;
        if(visible){labUpdateViews();renderLabReport();}
    }
    private String utc(long time){
        SimpleDateFormat fmt=new SimpleDateFormat("yyyy-MM-dd HH:mm",Locale.US);fmt.setTimeZone(TimeZone.getTimeZone("UTC"));return fmt.format(new Date(time));
    }
    private String pct(double x){return Double.isFinite(x)?money(x)+"%":"—";}
    private String verdict(double x){return (x>0?"+":"")+money(x)+"%";}
    private void renderLabReport(){
        if(labResults==null)return;
        labResults.removeAllViews();
        BacktestEngine.Report r=labReport;if(r==null)return;
        BacktestHistory.Spec s=r.data.spec;
        LinearLayout meta=card(labResults);add(meta,label("تقرير الأداء التاريخي",19,GOLD,true),0);
        add(meta,label(sym(s.key)+" • "+marketName(s.key)+" • "+s.frame+" • "+s.days+" يوم",15,TEXT,true),5);
        add(meta,label((fixture?"بيانات اختبار اصطناعية":"المصدر: بيانات Binance العامة")+"\nمن "+utc(r.data.start)+" UTC\nإلى "+utc(r.data.end)+" UTC (نهاية حصرية)\n"+s.count+" شمعة اختبار + "+BacktestHistory.WARMUP+" شمعة تمهيد\nرسوم "+pct(s.fee*100)+" • انزلاق "+pct(s.slip*100)+" لكل جانب",12,MUTED,false),5);
        LinearLayout plot=card(labResults);add(plot,label("منحنيات رأس المال • USDT",16,TEXT,true),0);
        add(plot,label("التوافق الفني",12,GREEN,true),3);add(plot,label("اتجاه EMA21/50",12,LAB_BLUE,true),2);add(plot,label("اختراق نطاق 20 شمعة",12,LAB_PURPLE,true),2);add(plot,label("احتفاظ مرجعي بـ 10% من رأس المال",12,GOLD,true),2);
        plot.addView(new EquityChart(r),new LinearLayout.LayoutParams(-1,dp(220)));
        add(plot,label("القيم بعد تقدير تكلفة الإغلاق عند كل شمعة. التراجع محسوب من إغلاقات الشموع، لا من الحركة داخلها.",11,MUTED,false),4);
        resultCard(labResults,r.consensus,GREEN);resultCard(labResults,r.trend,LAB_BLUE);resultCard(labResults,r.breakout,LAB_PURPLE);
        LinearLayout hold=card(labResults);add(hold,label("مرجع المقارنة • احتفاظ 10%",16,GOLD,true),0);
        add(hold,label("العائد "+verdict(r.hold.returnPct)+" • القيمة "+money(r.hold.finalBalance)+" USDT\nأقصى تراجع "+pct(r.hold.maxDrawdown)+"\nشراء افتراضي في أول افتتاح، دون وقف، ثم بيع في نهاية الاختبار؛ الباقي نقد افتراضي.",13,TEXT,false),6);
        LinearLayout test=card(labResults);add(test,label("اختبار الثبات عبر الزمن",16,TEXT,true),0);
        add(test,label("فصل زمني: "+utc(r.split)+" UTC\nأول 70% وآخر 30% يعاد تشغيلهما منفصلين برصيد 1000 وبنفس القواعد، دون تحسين المعلمات.",12,MUTED,false),4);
        add(test,label("التوافق الفني: "+verdict(r.consensus.early.returnPct)+" | "+verdict(r.consensus.late.returnPct)+"\nاتجاه EMA: "+verdict(r.trend.early.returnPct)+" | "+verdict(r.trend.late.returnPct)+"\nاختراق النطاق: "+verdict(r.breakout.early.returnPct)+" | "+verdict(r.breakout.late.returnPct),14,TEXT,true),8);
        tradeCards(labResults,r.consensus.full);tradeCards(labResults,r.trend.full);tradeCards(labResults,r.breakout.full);
        add(labResults,button("حفظ التقرير CSV",()->exportLab()),10);
        add(labResults,label("يمكن الاحتفاظ بالنتائج عبر حفظ CSV؛ التقرير داخل التطبيق متاح خلال الجلسة الحالية. هذه محاكاة تاريخية وليست توصية بشراء أو بيع.",12,MUTED,false),6);
    }
    private void resultCard(LinearLayout parent,BacktestEngine.Comparison c,int tint){
        BacktestEngine.Result x=c.full;LinearLayout box=card(parent);
        add(box,label(x.name,16,tint,true),0);add(box,label(money(x.finalBalance)+" USDT",25,TEXT,true),4);
        add(box,label("صافي العائد "+verdict(x.returnPct)+" • صافي "+signedMoney(x.net)+" USDT",14,x.net>=0?GREEN:RED,true),2);
        add(box,label("أقصى تراجع "+pct(x.maxDrawdown)+"\nالصفقات "+x.trades.size()+" • رابحة "+x.wins+" • خاسرة "+x.losses+"\nنسبة الربح "+pct(x.winRate)+" • معامل الربح "+money(x.profitFactor)+"\nرسوم "+money(x.fees)+" • تكلفة انزلاق تقديرية "+money(x.slippage)+" USDT\nالوقت في مركز "+pct(x.exposure),13,TEXT,false),8);
        add(box,label("تدقيق التكاليف: إجمالي قبل التكلفة "+signedMoney(x.grossBeforeCosts)+" − رسوم "+money(x.fees)+" − انزلاق "+money(x.slippage)+" + تعديل سقف الهامش "+money(x.capAdjustment)+"\nفرق المطابقة "+money(x.reconciliation)+" USDT",12,Math.abs(x.reconciliation)<1e-6?MUTED:RED,false),6);
        if(x.trades.isEmpty())add(box,label("لا توجد صفقات وفق الشروط في الفترة؛ عدم الخسارة لا يعني نجاح الاستراتيجية.",12,GOLD,false),5);
    }
    private String exitName(String reason){
        switch(reason){case "gap_stop":return "فجوة وقف";case "gap_target":return "فجوة هدف";case "ambiguous_stop":return "وقف (وصل الهدف أيضاً)";case "stop":return "وقف الخسارة";case "target":return "جني الأرباح";case "opposite_signal":return "اتجاه معاكس";default:return "نهاية الاختبار";}
    }
    private void tradeCards(LinearLayout parent,BacktestEngine.Result result){
        LinearLayout box=card(parent);add(box,label("سجل "+result.name+" • آخر 20",16,GOLD,true),0);
        if(result.trades.isEmpty())add(box,label("لا صفقات",13,MUTED,false),4);
        for(int i=result.trades.size()-1;i>=Math.max(0,result.trades.size()-20);i--){
            BacktestEngine.Trade t=result.trades.get(i);add(box,label((t.direction>0?"Long":"Short")+" • "+exitName(t.reason)+" • "+signedMoney(t.net)+" USDT",13,t.net>=0?GREEN:RED,true),8);
            add(box,label("دخول "+price(t.entry)+" • "+utc(t.entryTime)+"\nخروج "+price(t.exit)+" • "+utc(t.exitTime)+" UTC",11,MUTED,false),2);
        }
    }
    private String csv(String v){return "\""+v.replace("\"","\"\"")+"\"";}
    private void exportLedger(){
        StringBuilder b=new StringBuilder("paper_ledger,1\nsource,"+(fixture?"synthetic_fixture":"Binance_public_quotes")+"\nwallet_cash_usdt,"+ledger.cash+"\nrealized_usdt,"+ledger.realized+"\nfees_usdt,"+ledger.fees+"\n");
        b.append("market_symbol,side,entry,exit,net_usdt,fees_usdt,exit_utc_ms,reason\n");
        for(PaperEngine.Trade t:ledger.trades)b.append(csv(t.key)).append(',').append(t.shortSide?"Short":"Long").append(',').append(t.entry).append(',').append(t.exit).append(',').append(t.net).append(',').append(t.fee).append(',').append(t.time).append(',').append(csv(t.reason)).append('\n');
        b.append("\nopen_market_symbol,side,entry,margin_usdt,stop,target,entry_utc_ms,opened_by\n");
        for(PaperEngine.Position p:ledger.positions.values())b.append(csv(p.key)).append(',').append(p.shortSide?"Short":"Long").append(',').append(p.entry).append(',').append(p.margin).append(',').append(p.stop).append(',').append(p.target).append(',').append(p.time).append(',').append(csv(p.openedBy)).append('\n');
        ledgerForExport=b.toString();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE,"SmartTraderAI-paper-ledger.csv");
        try{startActivityForResult(i,EXPORT_LEDGER);}catch(ActivityNotFoundException e){ledgerForExport=null;note("لا يوجد تطبيق لحفظ الملفات.");}
    }
    private void exportLab(){
        if(labReport==null)return;reportForExport=labReport;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv").putExtra(Intent.EXTRA_TITLE,"SmartTraderAI-backtest-"+labReport.data.spec.key.replace(':','-')+"-"+labReport.data.spec.days+"d.csv");
        try{startActivityForResult(i,EXPORT_REPORT);}catch(ActivityNotFoundException e){note("لا يوجد تطبيق لحفظ الملفات.");reportForExport=null;}
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode==EXPORT_LEDGER){
            String snapshot=ledgerForExport;ledgerForExport=null;
            if(resultCode==RESULT_OK&&data!=null&&data.getData()!=null&&snapshot!=null){
                Uri uri=data.getData();
                labExecutor.execute(()->{
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                        if(out==null)throw new IOException("تعذر فتح الملف");
                        out.write(snapshot.getBytes(java.nio.charset.StandardCharsets.UTF_8));runOnUiThread(()->note("تم حفظ سجل الصفقات"));
                    }catch(Exception e){runOnUiThread(()->note("تعذر حفظ السجل: "+e.getMessage()));}
                });
            }
            return;
        }
        if(requestCode!=EXPORT_REPORT)return;
        BacktestEngine.Report r=reportForExport;reportForExport=null;
        if(resultCode!=RESULT_OK||data==null||data.getData()==null||r==null)return;
        Uri uri=data.getData();
        labExecutor.execute(()->{
            try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){
                if(out==null)throw new IOException("تعذر فتح الملف");
                try(Writer w=new OutputStreamWriter(out,java.nio.charset.StandardCharsets.UTF_8)){r.writeCsv(w,fixture);}
                runOnUiThread(()->note("تم حفظ التقرير"));
            }catch(Exception e){runOnUiThread(()->note("تعذر حفظ التقرير: "+e.getMessage()));}
        });
    }
    class EquityChart extends View{
        final BacktestEngine.Report report;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        EquityChart(BacktestEngine.Report report){super(TradingActivity.this);this.report=report;setContentDescription("منحنى رأس المال للاستراتيجيات الثلاث والاحتفاظ المرجعي");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float w=getWidth(),h=getHeight(),left=dp(65),right=w-dp(8),top=dp(20),bottom=h-dp(24);if(right<=left||bottom<=top)return;
            double[][] series={report.consensus.full.curve,report.trend.full.curve,report.breakout.full.curve,report.hold.curve};int[] colors={GREEN,LAB_BLUE,LAB_PURPLE,GOLD};
            double lo=BacktestEngine.CAPITAL,hi=lo;
            for(double[] line:series)for(double y:line){lo=Math.min(lo,y);hi=Math.max(hi,y);}
            double pad=Math.max(.2,(hi-lo)*.08);lo-=pad;hi+=pad;
            p.setTextSize(dp(10));p.setTextAlign(Paint.Align.RIGHT);
            for(int j=0;j<=4;j++){float y=top+(bottom-top)*j/4;p.setColor(EDGE);p.setStrokeWidth(dp(1));c.drawLine(left,y,right,y,p);p.setColor(MUTED);c.drawText(money(hi-(hi-lo)*j/4),left-dp(4),y+dp(4),p);}
            int count=series[0].length;
            float reference=bottom-(float)((BacktestEngine.CAPITAL-lo)/(hi-lo))*(bottom-top);p.setColor(MUTED);p.setStrokeWidth(dp(1));c.drawLine(left,reference,right,reference,p);
            for(int k=0;k<series.length;k++){
                Path path=new Path();for(int i=0;i<count;i++){float x=left+(right-left)*i/(count-1),y=bottom-(float)((series[k][i]-lo)/(hi-lo))*(bottom-top);if(i==0)path.moveTo(x,y);else path.lineTo(x,y);}
                p.setColor(colors[k]);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.5f));c.drawPath(path,p);p.setStyle(Paint.Style.FILL);
            }
            p.setColor(MUTED);p.setTextAlign(Paint.Align.LEFT);c.drawText("البداية",left,bottom+dp(17),p);p.setTextAlign(Paint.Align.RIGHT);c.drawText("النهاية",right,bottom+dp(17),p);
        }
    }

    private static final class ScanStats{
        int total,current,usable,cached,loading,waiting,errors,insufficient,old;
        int percent(){return total==0?0:100*current/total;}
    }
    private ScanStats scanStats(String market,long now,List<String> ranked,Map<String,MarketIntelligence.Candidate> scores){
        ScanStats v=new ScanStats();
        for(MarketFeed.Quote q:feed.available(market)){
            v.total++;Indicators i=feed.analysis(q.key);if(i!=null)v.cached++;
            if(MarketIntelligence.current(i,now)){
                v.current++;
                if(q.fresh()){
                    v.usable++;
                    if(ranked!=null){MarketIntelligence.Candidate c=candidate(q.key,q,now);if(c.watchable()){ranked.add(q.key);scores.put(q.key,c);}}
                }
            }else{
                String status=feed.scanStatus(q.key);
                if(status.equals("LOADING"))v.loading++;
                else if(status.equals("ERROR"))v.errors++;
                else if(status.equals("INSUFFICIENT"))v.insufficient++;
                else if(i!=null)v.old++;
                else v.waiting++;
            }
        }
        return v;
    }
    private String scanLine(String name,MarketFeed.State state,ScanStats x){
        return name+" • "+feed.scanState(state)+"\nتحليل حديث "+x.current+" / "+x.total+" ("+x.percent()+"%) • سعر وتحليل حديثان "+x.usable+
            "\nجارٍ "+x.loading+" • انتظار "+x.waiting+" • سابق "+x.old+" • ناقص "+x.insufficient+" • خطأ "+x.errors+
            "\nتحليل محفوظ في الذاكرة "+x.cached+" / "+x.total;
    }
    private void refreshScanner(){
        ArrayList<String> ranked=analysisSummary==null?null:new ArrayList<>();
        HashMap<String,MarketIntelligence.Candidate> scores=new HashMap<>();
        long now=System.currentTimeMillis();
        ScanStats a=scanStats("SPOT",now,ranked,scores),b=scanStats("FUTURES",now,ranked,scores);
        if(scanSpot!=null){
            scanSpot.setText(scanLine("Spot",feed.spot,a));scanSpotBar.setProgress(a.percent());
            scanFutures.setText(scanLine("Futures 1x",feed.futures,b));scanFuturesBar.setProgress(b.percent());
        }
        if(analysisSummary==null)return;
        int total=a.total+b.total,current=a.current+b.current;
        analysisSummary.setText("تحليل حديث "+current+" / "+total+" • "+(total==0?0:100*current/total)+"%"+
            "\nمرشحات 15د: "+ranked.size()+" • صالحة البيانات: "+(a.usable+b.usable));
        ranked.sort((x,y)->{int n=Double.compare(scores.get(y).rank(),scores.get(x).rank());return n!=0?n:x.compareTo(y);});
        for(int i=0;i<topRows.size();i++){
            TextView t=topRows.get(i);
            if(i<ranked.size()){
                String key=ranked.get(i);MarketIntelligence.Candidate c=scores.get(key);MarketFeed.Quote q=feed.quote(key);
                t.setVisibility(View.VISIBLE);t.setTag(key);t.setText(sym(key)+" • "+marketName(key)+"\n"+c.strengthLabel()+" "+c.strength+"/100 | مخاطر "+c.risk+"/100 | "+price(q==null?Double.NaN:q.price));
                t.setTextColor(c.direction>0?GREEN:RED);
            }else if(i==0&&ranked.isEmpty()){t.setVisibility(View.VISIBLE);t.setTag(null);t.setText("لا توجد مرشحات حديثة مستوفية للشروط");t.setTextColor(MUTED);}
            else{t.setVisibility(View.GONE);t.setTag(null);}
        }
    }
    private void refreshPerformance(){
        int wins=0,losses=0;double gains=0,loss=0;
        for(PaperEngine.Trade t:ledger.trades){if(t.net>0){wins++;gains+=t.net;}else if(t.net<0){losses++;loss-=t.net;}}
        int n=ledger.trades.size();
        performance.setText("الصفقات المغلقة "+n+" • رابحة "+wins+" • خاسرة "+losses+
            "\nنسبة الصفقات الرابحة "+(n==0?"—":money(100.0*wins/n)+"%")+" • صافي محقق "+money(ledger.realized)+" USDT"+
            "\nرسوم "+money(ledger.fees)+" • معامل الربح "+(loss>0?money(gains/loss):"—"));
    }
    private void refreshPositionLabels(View v){
        if(v instanceof TextView&&v.getTag() instanceof String){
            String k=(String)v.getTag();PaperEngine.Position p=ledger.positions.get(k);
            if(p!=null){
                MarketFeed.Quote q=feed.quote(k);TextView t=(TextView)v;
                boolean ok=q!=null&&q.fresh();
                t.setText(ok?"صافي تقديري "+money(p.net(q.price))+" USDT\nسعر "+price(q.price)+" • "+q.source+" • منذ "+Math.max(0,q.sourceAge()/1000)+"ث\nالوقف والهدف تحت المراقبة":"بانتظار سعر حديث • أولوية تحديث\nلا تنفيذ للوقف على سعر قديم، وآخر سعر "+(q==null?"—":price(q.price)));
                t.setTextColor(!ok?MUTED:p.net(q.price)>=0?GREEN:RED);
            }
        }else if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)refreshPositionLabels(g.getChildAt(i));}
    }
    class CandleChart extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        CandleChart(){super(TradingActivity.this);setContentDescription("رسم شموع "+frame);}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
            p.setColor(EDGE);p.setStrokeWidth(dp(1));for(int i=1;i<=4;i++)c.drawLine(dp(3),h*i/5,w-dp(3),h*i/5,p);
            MarketFeed.Bars b=feed.bars(selected,frame);if(b==null||b.candles.isEmpty()){p.setColor(MUTED);p.setTextSize(dp(13));p.setTextAlign(Paint.Align.CENTER);c.drawText("بانتظار بيانات الرسم",w/2,h/2,p);return;}
            List<Indicators.Candle> bars=new ArrayList<>(b.candles.subList(Math.max(0,b.candles.size()-40),b.candles.size()));
            MarketFeed.Quote q=feed.quote(selected);
            Indicators.Candle last=bars.get(bars.size()-1);
            // Only adjust the actual forming candle, never alter closed candles or synthesize historical OHLC.
            if(q!=null&&q.fresh()&&last.time==Math.floorDiv(System.currentTimeMillis(),Indicators.interval(frame))*Indicators.interval(frame)&&q.event>=last.time&&q.event<last.time+Indicators.interval(frame))bars.set(bars.size()-1,new Indicators.Candle(last.time,last.open,Math.max(last.high,q.price),Math.min(last.low,q.price),q.price,last.volume));
            double lo=Double.MAX_VALUE,hi=0;for(Indicators.Candle x:bars){lo=Math.min(lo,x.low);hi=Math.max(hi,x.high);}
            if(q!=null&&q.fresh()){hi=Math.max(hi,q.price);lo=Math.min(lo,q.price);}
            if(hi<=lo){hi=lo*1.001;lo*=.999;} double range=hi-lo;float top=dp(18),bottom=h-dp(22),step=(w-dp(8))/bars.size();
            for(int i=0;i<bars.size();i++){Indicators.Candle x=bars.get(i);float xx=dp(4)+step*(i+.5f);float o=bottom-(float)((x.open-lo)/range)*(bottom-top),cl=bottom-(float)((x.close-lo)/range)*(bottom-top);
                p.setColor(x.close>=x.open?GREEN:RED);p.setStrokeWidth(dp(1));c.drawLine(xx,bottom-(float)((x.high-lo)/range)*(bottom-top),xx,bottom-(float)((x.low-lo)/range)*(bottom-top),p);
                c.drawRect(xx-step*.28f,Math.min(o,cl),xx+step*.28f,Math.max(Math.min(o,cl)+1,Math.max(o,cl)),p);
            }
            if(q!=null&&q.fresh()){
                float y=bottom-(float)((q.price-lo)/range)*(bottom-top);p.setColor(GOLD);p.setStrokeWidth(dp(1));c.drawLine(dp(4),y,w-dp(4),y,p);
                p.setTextSize(dp(10));p.setTextAlign(Paint.Align.RIGHT);c.drawText(price(q.price),w-dp(4),Math.max(top+dp(11),y-dp(3)),p);
            }
            p.setTextSize(dp(10));p.setColor(MUTED);p.setTextAlign(Paint.Align.LEFT);c.drawText(price(hi),dp(2),dp(12),p);c.drawText(price(lo),dp(2),h-dp(4),p);
            p.setTextAlign(Paint.Align.RIGHT);c.drawText(frame+" • "+(q!=null&&q.fresh()?"سعر حديث":"آخر شموع"),w-dp(2),h-dp(4),p);
        }
    }
}
