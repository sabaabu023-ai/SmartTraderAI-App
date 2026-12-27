package com.smarttraderai.app;

import java.util.*;

/** Transparent paper-only policy. All thresholds are experimental rules, not probabilities. */
final class MarketIntelligence {
    static final long PRICE_MAX_AGE=30000, CLOCK_TOLERANCE=5000;
    static final double MIN_VOLUME=1_000_000;
    enum Regime {
        UNKNOWN("عينة غير كافية"), STRONG_UP("اتجاه صاعد"), STRONG_DOWN("اتجاه هابط"),
        RANGE("عرضي / مختلط"), VOLATILE("تذبذب مرتفع");
        final String label;Regime(String l){label=l;}
    }
    enum Status {
        MISSING("بيانات غير كافية"), STALE("بيانات قديمة"), WATCH("مراقبة"),
        WAIT("انتظار"), BLOCKED("إشارة موقوفة"), READY("جاهز للمحاكاة");
        final String label;Status(String l){label=l;}
    }
    static boolean quoteFresh(double price,long event,long receivedAge,long now){
        if(!PaperEngine.positive(price)||event<=0||receivedAge<0||receivedAge>PRICE_MAX_AGE)return false;
        long age=now-event;return age>=-CLOCK_TOLERANCE&&age<=PRICE_MAX_AGE;
    }
    static boolean current(Indicators v,long now){
        return v!=null&&v.period>0&&v.candle==Math.floorDiv(now,v.period)*v.period-v.period;
    }
    static final class Pulse {
        final Regime regime;final int total,sample,up,down,flat,volatileCount;final double avgAtrPercent;
        final long at;
        Pulse(Regime r,int total,int sample,int up,int down,int flat,int vol,double atr,long at){
            regime=r;this.total=total;this.sample=sample;this.up=up;this.down=down;this.flat=flat;
            volatileCount=vol;avgAtrPercent=atr;this.at=at;
        }
        int coverage(){return total==0?0:(int)Math.round(sample*100.0/total);}
        boolean valid(long now){return now>=at&&now-at<=10000&&regime!=Regime.UNKNOWN;}
    }
    static final class PulseBuilder {
        int total,sample,up,down,flat,vol;double atrSum;
        void add(Indicators i,boolean freshQuote,long now){
            total++;
            if(!freshQuote||!current(i,now)||!PaperEngine.positive(i.close)||!Double.isFinite(i.atr)||i.atr<0||!Double.isFinite(i.adx))return;
            sample++;double atr=i.atr/i.close*100;atrSum+=atr;if(atr>=4)vol++;
            int t=i.adx>=18?SmartSignal.sign(i.ema21-i.slow,i.close*.0001):0;
            if(t>0)up++;else if(t<0)down++;else flat++;
        }
        Pulse finish(long now){
            int required=Math.min(total,Math.max(20,(int)Math.ceil(total*.20)));
            Regime r=Regime.UNKNOWN;
            if(total>0&&sample>=required){
                if(vol*4>=sample)r=Regime.VOLATILE;
                else if(up>=sample*.55)r=Regime.STRONG_UP;
                else if(down>=sample*.55)r=Regime.STRONG_DOWN;
                else r=Regime.RANGE;
            }
            return new Pulse(r,total,sample,up,down,flat,vol,sample>0?atrSum/sample:Double.NaN,now);
        }
    }
    static final class Candidate {
        final Status status;final int direction,strength,risk;final double volatility,drift,volume;
        final long candle;final String reason,riskReasons;
        Candidate(Status s,int dir,int strength,int risk,double volatility,double drift,double volume,long candle,String reason,String riskReasons){
            status=s;direction=dir;this.strength=strength;this.risk=risk;this.volatility=volatility;this.drift=drift;this.volume=volume;this.candle=candle;this.reason=reason;this.riskReasons=riskReasons;
        }
        boolean watchable(){return status==Status.WATCH&&direction!=0;}
        double rank(){
            if(watchable())return 10000+strength*10-risk*2+Math.min(20,Math.log10(Math.max(1,volume))*2);
            if(status==Status.READY)return 20000+strength*10-risk*2;
            if(risk>=0&&status!=Status.MISSING&&status!=Status.STALE)return strength-risk*.5;
            return Double.NaN;
        }
        String riskLabel(){return risk<0?"غير محسوب":risk>=65?"مرتفع":risk>=35?"متوسط":"أقل نسبياً";}
        String strengthLabel(){return direction==0?"غير حاسم":strength>=80?(direction>0?"صعود قوي فنياً":"هبوط قوي فنياً"):(direction>0?"صعود متوسط":"هبوط متوسط");}
    }
    static Candidate candidate(Indicators i,double price,double volume,boolean fresh,boolean spot,long now){
        if(i==null||!PaperEngine.positive(price))return new Candidate(Status.MISSING,0,-1,-1,Double.NaN,Double.NaN,volume,i==null?0:i.candle,"لم تكتمل بيانات الشموع أو السعر.","—");
        SmartSignal signal=i.assessment;
        if(!fresh||!current(i,now))return new Candidate(Status.STALE,signal.direction,signal.score,-1,Double.NaN,Double.NaN,volume,i.candle,"السعر أو آخر شمعة مغلقة غير حديثة.","—");
        if(!PaperEngine.positive(i.atr)||!PaperEngine.positive(i.close)||!Double.isFinite(volume)||volume<0||!Double.isFinite(i.volumeRatio)||!Double.isFinite(i.adx))
            return new Candidate(Status.MISSING,signal.direction,signal.score,-1,Double.NaN,Double.NaN,volume,i.candle,"حجم التداول أو التذبذب غير متاح.","—");
        double atr=100*i.atr/i.close,drift=Math.abs(price-i.close)/i.atr;
        int vRisk=atr>=4?50:atr>=2.5?35:atr>=1.2?20:8;
        int volumeRisk=volume<MIN_VOLUME?35:volume<5_000_000?15:0;
        int activityRisk=i.volumeRatio<.6?25:i.volumeRatio<1?10:0;
        int driftRisk=drift>=2?30:drift>=1?15:0;
        int nearRisk=(signal.direction>0&&i.resistance>price&&i.resistance-price<i.atr)||(signal.direction<0&&i.support<price&&price-i.support<i.atr)?12:0;
        int risk=Math.min(100,vRisk+volumeRisk+activityRisk+driftRisk+nearRisk);
        String riskText="تذبذب "+vRisk+" • حجم 24س "+volumeRisk+" • نشاط "+activityRisk+" • ابتعاد السعر "+driftRisk+" • مستوى قريب "+nearRisk;
        Status status;String reason;
        if(volume<MIN_VOLUME){status=Status.BLOCKED;reason="حجم 24 ساعة أقل من حد المحاكاة (مليون USDT).";}
        else if(drift>=2){status=Status.BLOCKED;reason="ابتعد السعر عن إغلاق شمعة الإشارة بمقدار ATR×2 أو أكثر.";}
        else if(risk>=65||atr>=4){status=Status.BLOCKED;reason="تذبذب أو مؤشر مخاطر فني مرتفع.";}
        else if(signal.direction==0){status=Status.WAIT;reason=signal.caution;}
        else if(spot&&signal.direction<0){status=Status.WAIT;reason="ميل هابط للتحليل فقط؛ لا بيع على المكشوف في Spot.";}
        else if(signal.score<80){status=Status.WAIT;reason="توافق المؤشرات أقل من 80/100.";}
        else {status=Status.WATCH;reason="مرشح 15د؛ ينتظر توافق الأطر وحالة السوق.";}
        return new Candidate(status,signal.direction,signal.score,risk,atr,drift,volume,i.candle,reason,riskText);
    }
    static final class Decision {
        final Status status;final Candidate candidate;final int aligned;final String reason;
        Decision(Status s,Candidate c,int n,String r){status=s;candidate=c;aligned=n;reason=r;}
        int direction(){return status==Status.READY?candidate.direction:0;}
    }
    static Decision decide(Indicators five,Indicators fifteen,Indicators hour,double price,double volume,boolean fresh,boolean spot,Pulse pulse,long now){
        Candidate c=candidate(fifteen,price,volume,fresh,spot,now);
        int aligned=0;for(Indicators i:Arrays.asList(five,fifteen,hour))if(current(i,now)&&c.direction!=0&&i.assessment.direction==c.direction)aligned++;
        if(!c.watchable())return new Decision(c.status,c,aligned,c.reason);
        if(five==null||hour==null||fifteen.period!=Indicators.INTERVAL||five.period!=Indicators.interval("5m")||hour.period!=Indicators.interval("1h"))return new Decision(Status.WATCH,c,aligned,"بانتظار شموع 5د وساعة.");
        if(!current(five,now)||!current(hour,now))return new Decision(Status.WATCH,c,aligned,"بانتظار أحدث شمعة مغلقة لكل إطار.");
        if(aligned!=3)return new Decision(Status.WAIT,c,aligned,"تعارض أو حياد بين الأطر الثلاثة.");
        if(pulse==null||!pulse.valid(now))return new Decision(Status.WATCH,c,aligned,"لا توجد عينة سوق كافية وحديثة.");
        if(pulse.regime==Regime.VOLATILE)return new Decision(Status.BLOCKED,c,aligned,"تذبذب السوق مرتفع.");
        if(pulse.regime==Regime.RANGE)return new Decision(Status.WAIT,c,aligned,"السوق عرضي؛ استراتيجية الاتجاه تنتظر.");
        if(c.direction>0&&pulse.regime!=Regime.STRONG_UP||c.direction<0&&pulse.regime!=Regime.STRONG_DOWN)
            return new Decision(Status.WAIT,c,aligned,"اتجاه الفرصة مخالف لحالة السوق.");
        return new Decision(Status.READY,c,aligned,"توافق 3/3 وحالة السوق وحدود البيانات والمخاطر الفنية.");
    }
}
