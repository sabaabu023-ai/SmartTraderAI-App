package com.smarttraderai.app;

import android.app.*;
import android.os.*;
import android.content.SharedPreferences;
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
    private String market=MarketFeed.SPOT,selected="SPOT:BTCUSDT",query="",sort="volume";
    private boolean onlyFavorites=false;private final Set<String> favorites=new HashSet<>();
    private int tab=0,rotation=0;private long lastList=0,lastAuto=0;
    private LinearLayout root,body,nav; private TextView connectivity,equity,cash,profit,marketCount,summary,selectedPrice,metrics,autoLabel,diagnostics,statusTrade;
    private TextView[] tabs;private ListView marketList;private QuoteAdapter adapter;private CandleChart chart;private EditText amount;
    private final Runnable pulse=new Runnable(){@Override public void run(){if(!running)return;cycle();handler.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        fixture=(getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0&&getIntent().getBooleanExtra("smoke_fixture",false);
        prefs=getSharedPreferences(fixture?"smarttrader_v4_fixture":"smarttrader_v4",MODE_PRIVATE);
        try{ledger=LedgerStore.load(prefs);}catch(Exception e){ledger=new PaperEngine();storeFault=true;}
        favorites.addAll(prefs.getStringSet("favorites",Collections.emptySet()));
        feed=new MarketFeed(fixture);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        root=column();root.setBackgroundColor(BG);root.setPadding(dp(14),dp(10),dp(14),dp(8));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(dp(14),Math.max(dp(10),insets.getSystemWindowInsetTop()+dp(6)),dp(14),Math.max(dp(8),insets.getSystemWindowInsetBottom()+dp(4)));
            return insets.consumeSystemWindowInsets();
        });
        LinearLayout header=row();ImageView logo=new ImageView(this);logo.setImageResource(R.drawable.ic_logo);
        header.addView(logo,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout brand=column();brand.addView(label("Smart Trader AI",20,GOLD,true));brand.addView(label("V4 BETA  •  محاكاة فقط",11,MUTED,false));
        header.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        connectivity=label("جاري الاتصال",11,MUTED,true);header.addView(connectivity);
        root.addView(header);
        if(fixture)add(root,label("اختبار • بيانات اصطناعية",12,GOLD,true),6);
        body=column();root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        nav=row();tabs=new TextView[5];String[] names={"الرئيسية","الأسواق","التداول","الصفقات","الإعدادات"};
        for(int i=0;i<names.length;i++){final int index=i;tabs[i]=button(names[i],()->show(index));nav.addView(tabs[i],new LinearLayout.LayoutParams(0,dp(48),1));}
        add(root,nav,5);setContentView(root);show(0);
    }
    @Override protected void onStart(){super.onStart();running=true;feed.start();handler.removeCallbacks(pulse);handler.post(pulse);}
    @Override protected void onStop(){running=false;auto=false;handler.removeCallbacks(pulse);feed.stop();super.onStop();}
    @Override protected void onDestroy(){feed.dispose();super.onDestroy();}
    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String t,float size,int color,boolean bold){TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);v.setGravity(Gravity.END);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private TextView button(String text,Runnable action){TextView v=label(text,12,TEXT,true);v.setGravity(Gravity.CENTER);v.setPadding(dp(6),dp(9),dp(6),dp(9));v.setBackground(shape(PANEL,10));v.setOnClickListener(w->action.run());v.setFocusable(true);return v;}
    private void add(LinearLayout parent,View v,int margin){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(margin);parent.addView(v,p);}
    private LinearLayout card(LinearLayout parent){LinearLayout c=column();c.setPadding(dp(14),dp(13),dp(14),dp(13));c.setBackground(shape(PANEL,16));add(parent,c,10);return c;}
    private void heading(LinearLayout c,String name){add(c,label(name,17,TEXT,true),10);}
    private LinearLayout scroll(){ScrollView s=new ScrollView(this);s.setFillViewport(true);LinearLayout c=column();s.addView(c);body.addView(s,new LinearLayout.LayoutParams(-1,0,1));return c;}
    private void pair(LinearLayout p,String a,Runnable left,String b,Runnable right){LinearLayout r=row();r.addView(button(a,left),new LinearLayout.LayoutParams(0,-2,1));View space=new View(this);r.addView(space,new LinearLayout.LayoutParams(dp(6),1));r.addView(button(b,right),new LinearLayout.LayoutParams(0,-2,1));add(p,r,7);}
    private String money(double x){return Double.isFinite(x)?String.format(Locale.US,"%,.2f",x):"—";}
    private String price(double x){if(!Double.isFinite(x))return "—";return String.format(Locale.US,x>=100?"%,.2f":x>=1?"%.4f":x>=.001?"%.6f":"%.10f",x);}
    private String sym(String key){return key.substring(key.indexOf(':')+1);}
    private String marketName(String key){return key.startsWith("SPOT:")?"Spot":"Futures 1x";}
    private void show(int index){
        tab=index;body.removeAllViews();equity=cash=profit=marketCount=summary=selectedPrice=metrics=autoLabel=diagnostics=statusTrade=null;
        adapter=null;marketList=null;chart=null;amount=null;
        for(int i=0;i<tabs.length;i++){tabs[i].setTextColor(i==index?BG:MUTED);tabs[i].setBackground(shape(i==index?GOLD:PANEL,10));}
        if(index==0)home();else if(index==1)markets();else if(index==2)tradePage();else if(index==3)positions();else settings();
        refresh();
    }
    private void home(){
        LinearLayout c=scroll();LinearLayout wallet=card(c);
        add(wallet,label("قيمة المحفظة الافتراضية (تقديرية)",13,MUTED,false),0);
        equity=label("—",34,GOLD,true);add(wallet,equity,5);
        cash=label("",13,TEXT,false);profit=label("",13,GREEN,true);add(wallet,cash,6);add(wallet,profit,4);
        heading(c,"حالة الأسواق");
        LinearLayout s=card(c);marketCount=label("",14,TEXT,true);add(s,marketCount,0);
        add(s,button("استعراض جميع الأزواج",()->show(1)),10);
        heading(c,"نظرة سريعة");
        LinearLayout t=card(c);summary=label("",14,MUTED,false);add(t,summary,0);
        add(t,button("فتح الرسم والتداول الورقي",()->show(2)),8);
        LinearLayout a=card(c);autoLabel=label("",14,GOLD,true);add(a,autoLabel,0);
        add(a,button("إدارة التداول الآلي",()->show(4)),8);
        add(c,label("الأسعار من بيانات السوق العامة. لا يتم إرسال أي أمر تداول حقيقي.",12,MUTED,false),10);
    }
    private void markets(){
        pair(body,market.equals("SPOT")?"✓ Spot":"Spot",()->switchMarket("SPOT"),market.equals("FUTURES")?"✓ Futures 1x":"Futures 1x",()->switchMarket("FUTURES"));
        EditText search=new EditText(this);search.setTextColor(TEXT);search.setHintTextColor(MUTED);search.setTextSize(14);search.setSingleLine(true);search.setHint("ابحث عن زوج، مثال BTC");search.setBackground(shape(PANEL,10));search.setPadding(dp(12),dp(8),dp(12),dp(8));search.setText(query);add(body,search,8);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){query=s.toString().trim().toUpperCase(Locale.US);updateList(true);}public void afterTextChanged(Editable e){}});
        LinearLayout filter=row();
        String[] labels={"الحجم","الصعود","الهبوط","المفضلة"};String[] values={"volume","gain","loss","fav"};
        for(int i=0;i<values.length;i++){final String value=values[i];filter.addView(button(labels[i],()->{if(value.equals("fav"))onlyFavorites=!onlyFavorites;else{sort=value;onlyFavorites=false;}updateList(true);}),new LinearLayout.LayoutParams(0,-2,1));}add(body,filter,6);
        marketCount=label("",12,MUTED,false);add(body,marketCount,8);
        marketList=new ListView(this);marketList.setDivider(new android.graphics.drawable.ColorDrawable(BG));marketList.setDividerHeight(dp(2));marketList.setCacheColorHint(BG);
        adapter=new QuoteAdapter();marketList.setAdapter(adapter);body.addView(marketList,new LinearLayout.LayoutParams(-1,0,1));
        marketList.setOnItemClickListener((p,v,pos,id)->{selected=adapter.items.get(pos).key;show(2);});
        updateList(true);
    }
    private void switchMarket(String m){market=m;selected=m+":BTCUSDT";query="";show(1);}
    private double metric(MarketFeed.Quote q){return sort.equals("volume")?q.volume:q.change;}
    private void updateList(boolean force){
        if(adapter==null)return;
        long now=SystemClock.elapsedRealtime();if(!force&&now-lastList<3000)return;lastList=now;
        List<MarketFeed.Quote> all=feed.available(market);
        ArrayList<MarketFeed.Quote> items=new ArrayList<>();
        for(MarketFeed.Quote q:all)if(sym(q.key).contains(query)&&(!onlyFavorites||favorites.contains(q.key)))items.add(q);
        Collections.sort(items,(a,b)->{double x=metric(a),y=metric(b);if(!Double.isFinite(x))return Double.isFinite(y)?1:a.key.compareTo(b.key);if(!Double.isFinite(y))return -1;int cmp=sort.equals("loss")?Double.compare(x,y):Double.compare(y,x);return cmp==0?a.key.compareTo(b.key):cmp;});
        int first=marketList.getFirstVisiblePosition(),top=marketList.getChildCount()>0?marketList.getChildAt(0).getTop():0;
        String anchor=first<adapter.items.size()?adapter.items.get(first).key:null;
        adapter.items=items;adapter.notifyDataSetChanged();
        if(!force&&anchor!=null){for(int i=0;i<items.size();i++)if(items.get(i).key.equals(anchor)){marketList.setSelectionFromTop(i,top);break;}}
        int fresh=0;for(MarketFeed.Quote q:all)if(q.fresh())fresh++;
        marketCount.setText("المتاح "+all.size()+"  •  أسعار حديثة "+fresh+"  •  المعروض "+items.size()+(onlyFavorites?"  •  المفضلة":""));
    }
    class QuoteAdapter extends BaseAdapter {
        List<MarketFeed.Quote> items=new ArrayList<>();
        public int getCount(){return items.size();}public Object getItem(int p){return items.get(p);}public long getItemId(int p){return items.get(p).key.hashCode();}
        public boolean hasStableIds(){return true;}
        public View getView(int p,View convert,android.view.ViewGroup parent){
            LinearLayout r;if(convert==null){r=row();r.setPadding(dp(12),dp(12),dp(12),dp(12));r.setBackground(shape(PANEL,10));LinearLayout names=column();names.addView(label("",15,TEXT,true));names.addView(label("",11,MUTED,false));r.addView(names,new LinearLayout.LayoutParams(0,-2,1));LinearLayout nums=column();nums.addView(label("",15,TEXT,true));nums.addView(label("",12,MUTED,false));r.addView(nums,new LinearLayout.LayoutParams(0,-2,1));}else r=(LinearLayout)convert;
            MarketFeed.Quote q=items.get(p);LinearLayout a=(LinearLayout)r.getChildAt(0),b=(LinearLayout)r.getChildAt(1);
            ((TextView)a.getChildAt(0)).setText(sym(q.key)+(favorites.contains(q.key)?" ★":""));
            ((TextView)a.getChildAt(1)).setText(q.fresh()?(q.stream?"بث":"REST"):Double.isFinite(q.price)?"قديم":"بانتظار السعر");
            ((TextView)b.getChildAt(0)).setText(price(q.price));TextView change=(TextView)b.getChildAt(1);change.setText(Double.isFinite(q.change)?money(q.change)+"%":"—");
            change.setTextColor(!q.fresh()||!Double.isFinite(q.change)?MUTED:q.change>=0?GREEN:RED);return r;
        }
    }
    private void tradePage(){
        LinearLayout c=scroll();LinearLayout head=card(c);add(head,label(sym(selected)+"  •  "+marketName(selected),19,GOLD,true),0);
        pair(head,"تغيير الزوج",()->show(1),favorites.contains(selected)?"إزالة المفضلة":"إضافة للمفضلة",()->{if(!favorites.add(selected))favorites.remove(selected);prefs.edit().putStringSet("favorites",new HashSet<>(favorites)).apply();show(2);});
        selectedPrice=label("—",30,TEXT,true);add(head,selectedPrice,5);
        chart=new CandleChart();head.addView(chart,new LinearLayout.LayoutParams(-1,dp(200)));
        metrics=label("المؤشرات: بانتظار الشموع",13,MUTED,false);add(head,metrics,6);
        LinearLayout order=card(c);add(order,label("صفقة ورقية • 1x",16,TEXT,true),0);
        amount=new EditText(this);amount.setText("25");amount.setTextColor(TEXT);amount.setHintTextColor(MUTED);amount.setHint("قيمة الصفقة USDT");amount.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);amount.setSingleLine();add(order,amount,7);
        if(selected.startsWith("FUTURES:"))pair(order,"شراء Long",()->openManual(false),"بيع Short",()->openManual(true));
        else add(order,button("شراء Spot ورقي",()->openManual(false)),7);
        add(order,button("إغلاق الصفقة المحددة",()->closeManual(selected)),6);
        statusTrade=label("لا يوجد تنفيذ حقيقي",12,MUTED,false);add(order,statusTrade,6);
        add(order,label("القيمة قد تُخفض تلقائياً حسب حدود المحاكاة. وقف وجني أرباح يُراقبان أثناء فتح التطبيق.",12,MUTED,false),8);
        feed.requestBars(selected);
    }
    private void openManual(boolean shortSide){
        double n;try{n=Double.parseDouble(amount.getText().toString());}catch(Exception e){note("أدخل قيمة صالحة");return;}
        MarketFeed.Quote q=feed.quote(selected);if(q==null||!q.fresh()||!feed.listed(selected)){note("لا يوجد سعر حديث؛ لا يمكن فتح صفقة");return;}
        if(storeFault){note("تعذر حفظ المحفظة؛ راجع الإعدادات");return;}
        MarketFeed.Bars bars=feed.bars(selected);Indicators v=bars==null?null:bars.values;
        if(v==null||!v.fresh(System.currentTimeMillis())||!PaperEngine.positive(v.atr)){note("انتظر تحميل المؤشرات");return;}
        String err=ledger.open(selected,shortSide,q.price,n,Math.max(q.price*.005,2*v.atr),ledger.equity(feed.prices()),0,System.currentTimeMillis());
        if(err==null){save();note("تم فتح صفقة ورقية");}else note(err);
        refresh();
    }
    private void closeManual(String key){
        if(storeFault){note("تعذر حفظ المحفظة");return;}
        MarketFeed.Quote q=feed.quote(key);if(q==null||!q.fresh()){note("السعر غير حديث");return;}
        if(ledger.close(key,q.price,"إغلاق يدوي",System.currentTimeMillis())==null){note("لا توجد صفقة مفتوحة");return;}
        save();note("أغلقت الصفقة الورقية");if(tab==3)show(3);else refresh();
    }
    private void positions(){
        LinearLayout c=scroll();heading(c,"الصفقات المفتوحة ("+ledger.positions.size()+")");
        if(ledger.positions.isEmpty())add(c,label("لا توجد صفقات",14,MUTED,false),10);
        for(PaperEngine.Position p:ledger.positions.values()){
            LinearLayout card=card(c);add(card,label(sym(p.key)+" • "+marketName(p.key)+(p.shortSide?" • Short":" • Long"),15,GOLD,true),0);
            TextView pnl=label("",16,TEXT,true);pnl.setTag(p.key);add(card,pnl,5);
            add(card,label("دخول "+price(p.entry)+"  •  حجم "+money(p.margin)+"\nوقف "+price(p.stop)+"  •  هدف "+price(p.target),13,MUTED,false),5);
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
            if(auto){auto=false;refresh();return;}
            if(storeFault){note("تعذر حفظ المحفظة");return;}
            new AlertDialog.Builder(this).setTitle("تشغيل ورقي فقط؟").setMessage("تُراقب أعلى ثلاثة أزواج حسب الحجم في كل سوق. قواعد مؤشرات فنية تجريبية، وليست ذكاءً اصطناعياً مدرباً. يتوقف عند مغادرة التطبيق.").setNegativeButton("إلغاء",null).setPositiveButton("تشغيل ورقي",(d,w)->{auto=running;refresh();}).show();
        }),7);
        add(a,label("حد أقصى 5 صفقات • 10% من قيمة المحفظة للصفقة • مخاطرة تقديرية حتى 1% لكل صفقة • رسوم افتراضية 0.1% لكل جانب • لا توجد رافعة إضافية.",12,MUTED,false),7);
        heading(c,"تشخيص الاتصال");LinearLayout d=card(c);diagnostics=label("",13,TEXT,false);add(d,diagnostics,0);
        add(d,button("إعادة الاتصال",()->{feed.stop();feed.start();refresh();}),8);
        heading(c,"محفظة الاختبار");
        LinearLayout w=card(c);add(w,label(storeFault?"تعذر قراءة أو حفظ السجل. المعاملات معطلة حتى إعادة ضبطه.":"رصيد مستقل عن V3.2، يبدأ بـ 1000 USDT.",13,MUTED,false),0);
        add(w,button("إعادة ضبط المحفظة",()->new AlertDialog.Builder(this).setTitle("حذف السجل التجريبي؟").setMessage("سيتم حذف صفقات V4 وإعادة الرصيد الافتراضي إلى 1000 USDT.").setNegativeButton("إلغاء",null).setPositiveButton("إعادة ضبط",(dia,which)->{auto=false;ledger=new PaperEngine();storeFault=false;save();show(4);}).show()),8);
        add(c,label("محاكاة تعليمية فقط. لا توجد مفاتيح API أو أوامر حقيقية. الفجوات والانقطاع والتمويل والانزلاق السعري غير ممثلة بالكامل.",12,MUTED,false),12);
    }
    private void note(String t){if(statusTrade!=null)statusTrade.setText(t);Toast.makeText(this,t,Toast.LENGTH_SHORT).show();}
    private void save(){if(!LedgerStore.save(prefs,ledger)){storeFault=true;auto=false;note("تعذر حفظ السجل؛ تم إيقاف المحاكاة");}}
    private String feedLine(MarketFeed.State s){
        int fresh=0;for(MarketFeed.Quote q:feed.available(s.market))if(q.fresh())fresh++;
        return (s.market.equals("SPOT")?"Spot":"Futures 1x")+": "+s.status()+" • "+fresh+"/"+s.symbols.size()+"\n"+(s.error.isEmpty()?"":s.error+"\n");
    }
    private List<String> watch(){
        LinkedHashSet<String> keys=new LinkedHashSet<>();keys.add(selected);
        for(String m:Arrays.asList("SPOT","FUTURES")){
            ArrayList<MarketFeed.Quote> list=new ArrayList<>(feed.available(m));
            list.removeIf(q->!q.fresh()||!Double.isFinite(q.volume));
            list.sort((a,b)->Double.compare(b.volume,a.volume));
            for(int i=0;i<Math.min(3,list.size());i++)keys.add(list.get(i).key);
        }
        return new ArrayList<>(keys);
    }
    private void cycle(){
        boolean changed=false;
        if(!storeFault){
            for(PaperEngine.Position p:new ArrayList<>(ledger.positions.values())){
                MarketFeed.Quote q=feed.quote(p.key);if(q==null||!q.fresh())continue;
                String reason=ledger.exitReason(p,q.price);
                if(reason!=null){ledger.close(p.key,q.price,reason,System.currentTimeMillis());changed=true;}
            }
            if(auto){List<String> keys=watch();
                if(!keys.isEmpty())feed.requestBars(keys.get((rotation++ & Integer.MAX_VALUE)%keys.size()));
                long now=SystemClock.elapsedRealtime();
                if(now-lastAuto>=5000){lastAuto=now;for(String key:keys){
                    MarketFeed.Quote q=feed.quote(key);MarketFeed.Bars b=feed.bars(key);
                    if(q==null||!q.fresh()||!feed.listed(key)||b==null||b.values==null||!b.values.fresh(System.currentTimeMillis()))continue;
                    Indicators v=b.values;int dir=v.direction();
                    if(dir==0||dir<0&&key.startsWith("SPOT:")||!PaperEngine.positive(v.atr))continue;
                    if(ledger.open(key,dir<0,q.price,25,Math.max(q.price*.005,v.atr*2),ledger.equity(feed.prices()),v.candle,System.currentTimeMillis())==null)changed=true;
                }}
            }
        }
        if(changed){save();if(tab==3){show(3);return;}}
        if(tab==2&&!auto)feed.requestBars(selected);
        refresh();
    }
    private void refresh(){
        String a=feed.spot.status(),b=feed.futures.status();
        connectivity.setText(a.equals("بث مباشر")&&b.equals("بث مباشر")?"● مباشر":a.equals("غير متصل")&&b.equals("غير متصل")?"● انتظار":"● جزئي / REST");connectivity.setTextColor(a.equals("غير متصل")&&b.equals("غير متصل")?MUTED:GREEN);
        if(equity!=null){equity.setText(money(ledger.equity(feed.prices()))+" USDT");cash.setText("متاح "+money(ledger.cash)+"  |  محجوز "+money(ledger.locked()));profit.setText("محقق "+money(ledger.realized)+"  |  رسوم "+money(ledger.fees));profit.setTextColor(ledger.realized>=0?GREEN:RED);}
        if(marketCount!=null&&tab==0)marketCount.setText(feedLine(feed.spot)+feedLine(feed.futures));
        if(summary!=null){MarketFeed.Quote q=feed.quote(selected);summary.setText(sym(selected)+"  •  "+marketName(selected)+"\n"+(q==null?"بانتظار السعر":price(q.price)+" USDT"+(q.fresh()?"":" • قديم")));}
        if(autoLabel!=null)autoLabel.setText(auto?"الآلي: قيد التشغيل (ورقي)":"الآلي: متوقف");
        if(diagnostics!=null)diagnostics.setText(feedLine(feed.spot)+feedLine(feed.futures)+"\nالبث الاحتياطي: REST؛ تُمنع الصفقات بسعر قديم.\n"+(storeFault?"خطأ في تخزين المحفظة":"تخزين المحفظة جاهز"));
        if(adapter!=null)updateList(false);
        if(selectedPrice!=null){
            MarketFeed.Quote q=feed.quote(selected);MarketFeed.Bars b1=feed.bars(selected);
            selectedPrice.setText(q==null?"—":price(q.price)+" USDT"+(q.fresh()?"":" • قديم"));
            Indicators i=b1==null?null:b1.values;
            metrics.setText(i==null||!i.fresh(System.currentTimeMillis())?"بانتظار شموع 15د مغلقة":String.format(Locale.US,"RSI %.1f  |  ATR %s\nEMA20 %s  |  EMA50 %s\nMACD %s / %s\n%s",i.rsi,price(i.atr),price(i.fast),price(i.slow),price(i.macd),price(i.signal),i.direction()>0?"ميل صاعد":i.direction()<0?"ميل هابط":"انتظار"));
            chart.invalidate();
        }
        if(tab==3)refreshPositionLabels(body);
    }
    private void refreshPositionLabels(View v){
        if(v instanceof TextView&&v.getTag() instanceof String){
            String k=(String)v.getTag();PaperEngine.Position p=ledger.positions.get(k);
            if(p!=null){MarketFeed.Quote q=feed.quote(k);TextView t=(TextView)v;t.setText(q!=null&&q.fresh()?"صافي تقديري "+money(p.net(q.price))+" USDT":"بانتظار سعر حديث");t.setTextColor(q==null||!q.fresh()?MUTED:p.net(q.price)>=0?GREEN:RED);}
        }else if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)refreshPositionLabels(g.getChildAt(i));}
    }
    class CandleChart extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        CandleChart(){super(TradingActivity.this);setContentDescription("رسم شموع 15 دقيقة");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
            p.setColor(EDGE);p.setStrokeWidth(dp(1));for(int i=1;i<=4;i++)c.drawLine(dp(3),h*i/5,w-dp(3),h*i/5,p);
            MarketFeed.Bars b=feed.bars(selected);if(b==null||b.candles.isEmpty()){p.setColor(MUTED);p.setTextSize(dp(13));p.setTextAlign(Paint.Align.CENTER);c.drawText("بانتظار بيانات الرسم",w/2,h/2,p);return;}
            List<Indicators.Candle> bars=new ArrayList<>(b.candles.subList(Math.max(0,b.candles.size()-40),b.candles.size()));
            MarketFeed.Quote q=feed.quote(selected);
            Indicators.Candle last=bars.get(bars.size()-1);
            // Only adjust the actual forming candle, never alter closed candles or synthesize historical OHLC.
            if(q!=null&&q.fresh()&&q.event>=last.time&&q.event<last.time+Indicators.INTERVAL)bars.set(bars.size()-1,new Indicators.Candle(last.time,last.open,Math.max(last.high,q.price),Math.min(last.low,q.price),q.price));
            double lo=Double.MAX_VALUE,hi=0;for(Indicators.Candle x:bars){lo=Math.min(lo,x.low);hi=Math.max(hi,x.high);}
            if(hi<=lo){hi=lo*1.001;lo*=.999;} double range=hi-lo;float top=dp(18),bottom=h-dp(22),step=(w-dp(8))/bars.size();
            for(int i=0;i<bars.size();i++){Indicators.Candle x=bars.get(i);float xx=dp(4)+step*(i+.5f);float o=bottom-(float)((x.open-lo)/range)*(bottom-top),cl=bottom-(float)((x.close-lo)/range)*(bottom-top);
                p.setColor(x.close>=x.open?GREEN:RED);p.setStrokeWidth(dp(1));c.drawLine(xx,bottom-(float)((x.high-lo)/range)*(bottom-top),xx,bottom-(float)((x.low-lo)/range)*(bottom-top),p);
                c.drawRect(xx-step*.28f,Math.min(o,cl),xx+step*.28f,Math.max(Math.min(o,cl)+1,Math.max(o,cl)),p);
            }
            p.setTextSize(dp(10));p.setColor(MUTED);p.setTextAlign(Paint.Align.LEFT);c.drawText(price(hi),dp(2),dp(12),p);c.drawText(price(lo),dp(2),h-dp(4),p);
            p.setTextAlign(Paint.Align.RIGHT);c.drawText("15m • "+(q!=null&&q.fresh()?"سعر حديث":"آخر شموع"),w-dp(2),h-dp(4),p);
        }
    }
}
