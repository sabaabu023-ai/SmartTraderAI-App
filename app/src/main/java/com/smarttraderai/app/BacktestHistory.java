package com.smarttraderai.app;
import java.util.*;

/** Exact closed historical window, including 240 prior candles. No silently repaired gaps. */
final class BacktestHistory {
    static final int WARMUP=240, PAGE=400, MAX_TEST=3000;
    static final long DAY=86400000L;
    interface Source {
        long serverTime() throws Exception;
        List<Indicators.Candle> page(long start,int count,long period) throws Exception;
    }
    interface Progress {void update(int completed,int total);}
    interface Check {void check() throws Exception;}
    static final class Spec{
        final String key,frame;final int days,count;final long period;final double fee,slip;
        Spec(String key,String frame,int days,double fee,double slip){
            if(key==null||!key.matches("(SPOT|FUTURES):[\\p{L}\\p{N}]{1,28}USDT"))throw new IllegalArgumentException("أدخل زوج USDT صحيحاً، مثل BTCUSDT.");
            if(!Arrays.asList("15m","1h","4h").contains(frame))throw new IllegalArgumentException("إطار غير مدعوم.");
            if(days!=7&&days!=30&&days!=90)throw new IllegalArgumentException("اختر 7 أو 30 أو 90 يوماً.");
            if(!Double.isFinite(fee)||fee<0||fee>.01||!Double.isFinite(slip)||slip<0||slip>.02)throw new IllegalArgumentException("الرسوم من 0 إلى 1% والانزلاق من 0 إلى 2% لكل جانب.");
            this.key=key;this.frame=frame;this.days=days;this.fee=fee;this.slip=slip;
            period=Indicators.interval(frame);count=(int)(days*DAY/period);
            if(count>MAX_TEST)throw new IllegalArgumentException("لفترة 90 يوماً اختر 1h أو 4h؛ الحد 3000 شمعة اختبار.");
        }
        boolean spot(){return key.startsWith("SPOT:");}
    }
    static final class Data{
        final Spec spec;final List<Indicators.Candle> bars;final long start,end;
        Data(Spec spec,List<Indicators.Candle> bars,long start,long end){this.spec=spec;this.bars=Collections.unmodifiableList(new ArrayList<>(bars));this.start=start;this.end=end;}
    }
    static boolean valid(Indicators.Candle c,long expected){
        return c!=null&&c.time==expected&&PaperEngine.positive(c.open)&&PaperEngine.positive(c.close)&&PaperEngine.positive(c.high)&&PaperEngine.positive(c.low)&&c.high>=Math.max(c.open,c.close)&&c.low<=Math.min(c.open,c.close)&&Double.isFinite(c.volume)&&c.volume>=0;
    }
    static Data load(Spec spec,Source source,Progress progress,Check check)throws Exception{
        check.check();long clock=source.serverTime();
        if(clock<DAY*365)throw new IllegalArgumentException("وقت المنصة غير صالح.");
        long end=Math.floorDiv(clock,spec.period)*spec.period,start=end-spec.count*spec.period,first=start-WARMUP*spec.period;
        int total=WARMUP+spec.count;
        ArrayList<Indicators.Candle> all=new ArrayList<>(total);progress.update(0,total);
        while(all.size()<total){
            check.check();long expected=first+all.size()*spec.period;
            int n=Math.min(PAGE,total-all.size());
            List<Indicators.Candle> rows=source.page(expected,n,spec.period);check.check();
            if(rows==null||rows.size()!=n)throw new IllegalArgumentException("تاريخ غير مكتمل: وصلت "+(rows==null?0:rows.size())+" من "+n+" شمعة في صفحة. جرّب مدة أقصر أو زوجاً أقدم.");
            for(int i=0;i<n;i++){
                Indicators.Candle c=rows.get(i);
                if(!valid(c,expected+i*spec.period)||c.time+spec.period>end)throw new IllegalArgumentException("فجوة أو شمعة غير صالحة في التاريخ؛ لم يتم إجراء اختبار جزئي.");
                all.add(c);
            }
            progress.update(all.size(),total);
        }
        return new Data(spec,all,start,end);
    }
    /** Offline deterministic fixture only, never used as a fallback for real data. */
    static List<Indicators.Candle> synthetic(long first,int n,long period){
        ArrayList<Indicators.Candle> out=new ArrayList<>();
        for(int j=0;j<n;j++){
            long k=Math.floorDiv(first,period)+j;
            double a=100+5*Math.sin(k*.025)+.7*Math.sin(k*.12);
            double b=100+5*Math.sin((k+1)*.025)+.7*Math.sin((k+1)*.12);
            out.add(new Indicators.Candle(first+j*period,a,Math.max(a,b)+.15,Math.min(a,b)-.15,b,1000+100*Math.cos(k*.05)));
        }
        return out;
    }
}
