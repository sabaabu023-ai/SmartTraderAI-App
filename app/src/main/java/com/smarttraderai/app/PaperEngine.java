package com.smarttraderai.app;

import java.util.*;

/** In-memory paper ledger; all operations run on the UI thread. Amounts are virtual USDT. */
public final class PaperEngine {
    public static final double INITIAL = 1000, FEE = 0.001, SLIPPAGE = 0.0005;
    static final double DAILY_LIMIT=20, WEEKLY_LIMIT=50;
    long riskDay=Long.MIN_VALUE,riskWeek=Long.MIN_VALUE;
    double dailyNet,weeklyNet;
    public static final int MAX_POSITIONS = 5;
    double cash = INITIAL, realized = 0, fees = 0;
    final LinkedHashMap<String, Position> positions = new LinkedHashMap<>();
    final ArrayList<Trade> trades = new ArrayList<>();
    final HashMap<String, Long> lastEntryCandle = new HashMap<>();

    public static final class Position {
        final String key; final boolean shortSide;
        final double entry, quantity, margin, entryFee, stop, target;
        final long time;
        Position(String key, boolean shortSide, double entry, double quantity, double margin,
                 double entryFee, double stop, double target, long time) {
            this.key=key; this.shortSide=shortSide; this.entry=entry; this.quantity=quantity;
            this.margin=margin; this.entryFee=entryFee; this.stop=stop; this.target=target; this.time=time;
        }
        double gross(double price) { return (shortSide ? entry-price : price-entry)*quantity; }
        double net(double price) { double fill=exitFill(price,shortSide); return Math.max(-margin, gross(fill)-fill*quantity*FEE)-entryFee; }
    }
    public static final class Trade {
        final String key, reason; final boolean shortSide;
        final double entry, exit, net, fee; final long time;
        Trade(String key, String reason, boolean shortSide, double entry, double exit, double net, double fee, long time) {
            this.key=key; this.reason=reason; this.shortSide=shortSide; this.entry=entry;
            this.exit=exit; this.net=net; this.fee=fee; this.time=time;
        }
    }
    static boolean positive(double n) { return !Double.isNaN(n) && !Double.isInfinite(n) && n>0; }
    static double entryFill(double quote,boolean shortSide){return quote*(shortSide?1-SLIPPAGE:1+SLIPPAGE);}
    static double exitFill(double quote,boolean shortSide){return quote*(shortSide?1+SLIPPAGE:1-SLIPPAGE);}
    static long day(long now){return Math.floorDiv(now,86400000L);}
    static long week(long now){return Math.floorDiv(day(now)+3,7);}
    boolean rollRisk(long now){
        long d=day(now),w=week(now);
        if(d<riskDay||w<riskWeek)return false;
        if(d!=riskDay){riskDay=d;dailyNet=0;}
        if(w!=riskWeek){riskWeek=w;weeklyNet=0;}
        return true;
    }
    String riskBlock(long now){
        if(!rollRisk(now))return "توقيت الجهاز متراجع؛ التداول الورقي محظور";
        if(dailyNet<=-DAILY_LIMIT)return "بلغت الخسارة المحققة اليومية حد المحاكاة";
        if(weeklyNet<=-WEEKLY_LIMIT)return "بلغت الخسارة المحققة الأسبوعية حد المحاكاة";
        return null;
    }
    void recordRisk(double net,long now){
        // Risk accounting must not reset if the wall clock moves backward.
        rollRisk(now);dailyNet+=net;weeklyNet+=net;
    }
    String open(String key, boolean shortSide, double price, double requested, double distance,
                double equity, long candle, long now) {
        if (key==null || !(key.startsWith("SPOT:")||key.startsWith("FUTURES:"))) return "سوق غير صالح";
        if (shortSide && key.startsWith("SPOT:")) return "البيع على المكشوف للعقود فقط";
        if (!positive(price)||!positive(requested)||!positive(distance)||distance>=price||!positive(equity)) return "مدخلات غير صالحة";
        String blocked=riskBlock(now);if(blocked!=null)return blocked;
        price=entryFill(price,shortSide);
        if(!positive(price)||distance>=price)return "سعر تنفيذ غير صالح";
        if (positions.containsKey(key)) return "توجد صفقة مفتوحة لهذا الزوج";
        if (positions.size()>=MAX_POSITIONS) return "الحد الأقصى خمس صفقات";
        if (candle>0 && lastEntryCandle.getOrDefault(key,0L)>=candle) return "تمت المحاولة في هذه الشمعة";
        // 10% of virtual equity in a position; at most 1% estimated loss including fees.
        double perUnitRisk=distance+SLIPPAGE*(price+distance)+FEE*(2*price+distance)*(1+SLIPPAGE);
        double amount=Math.min(requested, Math.min(equity*.10, equity*.01*price/perUnitRisk));
        amount=Math.min(amount, cash/(1+FEE));
        double stop=shortSide?price+distance:price-distance;
        double target=shortSide?price-2*distance:price+2*distance;
        if (!positive(amount)||amount<5||!positive(target)||!positive(stop)) return "الرصيد أو حجم الصفقة أقل من الحد التجريبي";
        double fee=amount*FEE;
        cash=Math.max(0,cash-amount-fee); fees+=fee;
        positions.put(key,new Position(key,shortSide,price,amount/price,amount,fee,stop,target,now));
        if (candle>0) lastEntryCandle.put(key,candle);
        return null;
    }
    Trade close(String key, double price, String reason, long now) {
        Position p=positions.get(key);
        if (p==null||!positive(price)) return null;
        price=exitFill(price,p.shortSide);
        if(!positive(price))return null;
        double gross=p.gross(price);
        double exitFee=Math.min(price*p.quantity*FEE, Math.max(0,p.margin+gross));
        // Isolated 1x model: margin is the maximum payable loss, no debt.
        double returned=Math.max(0,p.margin+gross-exitFee);
        double net=returned-p.margin-p.entryFee;
        cash+=returned; realized+=net; fees+=exitFee;recordRisk(net,now);
        positions.remove(key);
        Trade t=new Trade(key,reason,p.shortSide,p.entry,price,net,p.entryFee+exitFee,now);
        trades.add(t);
        if (trades.size()>250) trades.remove(0);
        return t;
    }
    String exitReason(Position p,double price) {
        if (!positive(price)) return null;
        if (p.shortSide?price>=p.stop:price<=p.stop) return "وقف خسارة";
        if (p.shortSide?price<=p.target:price>=p.target) return "جني أرباح";
        return null;
    }
    double locked(){ double x=0; for(Position p:positions.values()) x+=p.margin; return x; }
    /** A single valuation snapshot. The caller passes only fresh quotes. Missing marks use entry
     * price as a provisional value and are exposed explicitly, never used for new fills. */
    static final class Valuation {
        final double cash,locked,markedGross,estimatedExitFee,openEntryFees,equity,adjustment;
        final int missing,positions;
        Valuation(double cash,double locked,double markedGross,double estimatedExitFee,double openEntryFees,int missing,int positions){
            this.cash=cash;this.locked=locked;this.markedGross=markedGross;this.estimatedExitFee=estimatedExitFee;this.openEntryFees=openEntryFees;
            adjustment=markedGross-estimatedExitFee;equity=cash+locked+adjustment;this.missing=missing;this.positions=positions;
        }
        boolean complete(){return missing==0;}
    }
    Valuation valuation(Map<String,Double> prices){
        double locked=0,gross=0,exit=0,entries=0;int missing=0;
        for(Position p:positions.values()){
            Double observed=prices.get(p.key);
            double mark;
            if(observed==null||!positive(observed)){mark=p.entry;missing++;}
            else mark=observed;
            locked+=p.margin;entries+=p.entryFee;
            mark=exitFill(mark,p.shortSide);
            double value=Math.max(0,p.margin+p.gross(mark));
            gross+=value-p.margin;exit+=Math.min(mark*p.quantity*FEE,value);
        }
        return new Valuation(cash,locked,gross,exit,entries,missing,positions.size());
    }
    double equity(Map<String,Double> prices){return valuation(prices).equity;}
}
