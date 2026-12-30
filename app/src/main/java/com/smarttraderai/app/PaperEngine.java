package com.smarttraderai.app;

import java.util.*;

/** In-memory paper ledger; all operations run on the UI thread. Amounts are virtual USDT. */
public final class PaperEngine {
    public static final double INITIAL = 1000, FEE = 0.001;
    public static final int MAX_POSITIONS = 5;
    static final double PORTFOLIO_EXPOSURE=.35;
    static final long DAY=86400000L;
    long riskDay=-1;
    double dailyLoss=0;
    int dailyLimitPercent=3;
    void rollDay(long now){long d=Math.floorDiv(now,DAY);if(d>riskDay){riskDay=d;dailyLoss=0;}}
    double dailyLimit(){return INITIAL*dailyLimitPercent/100.0;}
    double reservedRisk(){
        double x=0;for(Position p:positions.values())x+=Math.abs(p.stop-p.entry)*p.quantity+p.entryFee+p.stop*p.quantity*FEE;
        return x;
    }
    double remainingRisk(){return Math.max(0,dailyLimit()-dailyLoss-reservedRisk());}
    String entryBlock(double equity,long now){
        rollDay(now);
        if(Math.floorDiv(now,DAY)<riskDay)return "تاريخ الجهاز سابق؛ تحقق من الساعة";
        if(dailyLoss>=dailyLimit())return "توقف المخاطر اليومي: بلغ مجموع الخسائر المغلقة الحد";
        if(remainingRisk()<=0)return "لا يوجد احتياطي مخاطرة يومي لمركز جديد";
        if(!positive(equity)||equity*PORTFOLIO_EXPOSURE-locked()<5)return "بلغ التعرض الإجمالي حد المحفظة";
        if(positions.size()>=MAX_POSITIONS)return "الحد الأقصى خمس صفقات";
        return null;
    }
    double cash = INITIAL, realized = 0, fees = 0;
    final LinkedHashMap<String, Position> positions = new LinkedHashMap<>();
    final ArrayList<Trade> trades = new ArrayList<>();
    final HashMap<String, Long> lastEntryCandle = new HashMap<>();

    public static final class Position {
        final String key; final boolean shortSide;
        final double entry, quantity, margin, entryFee, stop, target;
        final long time; final String openedBy;
        Position(String key, boolean shortSide, double entry, double quantity, double margin,
                 double entryFee, double stop, double target, long time) {
            this(key,shortSide,entry,quantity,margin,entryFee,stop,target,time,"يدوي");
        }
        Position(String key,boolean shortSide,double entry,double quantity,double margin,double entryFee,double stop,double target,long time,String openedBy){
            this.openedBy=openedBy;
            this.key=key; this.shortSide=shortSide; this.entry=entry; this.quantity=quantity;
            this.margin=margin; this.entryFee=entryFee; this.stop=stop; this.target=target; this.time=time;
        }
        double gross(double price) { return (shortSide ? entry-price : price-entry)*quantity; }
        double net(double price) { return Math.max(-margin, gross(price)-price*quantity*FEE)-entryFee; }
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
    String open(String key, boolean shortSide, double price, double requested, double distance,
                double equity, long candle, long now) {
        return open(key,shortSide,price,requested,distance,equity,candle,now,candle>0?"آلي":"يدوي");
    }
    String open(String key, boolean shortSide,double price,double requested,double distance,double equity,long candle,long now,String openedBy) {
        if (key==null || !(key.startsWith("SPOT:")||key.startsWith("FUTURES:"))) return "سوق غير صالح";
        if (shortSide && key.startsWith("SPOT:")) return "البيع على المكشوف للعقود فقط";
        if (!positive(price)||!positive(requested)||!positive(distance)||distance>=price||!positive(equity)) return "مدخلات غير صالحة";
        if (positions.containsKey(key)) return "توجد صفقة مفتوحة لهذا الزوج";
        String blocked=entryBlock(equity,now);if(blocked!=null)return blocked;
        if (candle>0 && lastEntryCandle.getOrDefault(key,0L)>=candle) return "تمت المحاولة في هذه الشمعة";
        // 10% of virtual equity in a position; at most 1% estimated loss including fees.
        double perUnitRisk=distance+FEE*(2*price+distance);
        double amount=Math.min(requested, Math.min(equity*.10, equity*.01*price/perUnitRisk));
        amount=Math.min(amount, cash/(1+FEE));
        amount=Math.min(amount,Math.max(0,equity*PORTFOLIO_EXPOSURE-locked()));
        // Remaining daily loss allowance bounds estimated stop loss; gaps may exceed it.
        amount=Math.min(amount,remainingRisk()*price/perUnitRisk);
        double stop=shortSide?price+distance:price-distance;
        double target=shortSide?price-2*distance:price+2*distance;
        if (!positive(amount)||amount<5||!positive(target)||!positive(stop)) return "الرصيد أو حجم الصفقة أقل من الحد التجريبي";
        double fee=amount*FEE;
        cash=Math.max(0,cash-amount-fee); fees+=fee;
        positions.put(key,new Position(key,shortSide,price,amount/price,amount,fee,stop,target,now,openedBy));
        if (candle>0) lastEntryCandle.put(key,candle);
        return null;
    }
    Trade close(String key, double price, String reason, long now) {
        Position p=positions.get(key);
        if (p==null||!positive(price)) return null;
        double gross=p.gross(price);
        double exitFee=Math.min(price*p.quantity*FEE, Math.max(0,p.margin+gross));
        // Isolated 1x model: margin is the maximum payable loss, no debt.
        double returned=Math.max(0,p.margin+gross-exitFee);
        double net=returned-p.margin-p.entryFee;
        cash+=returned; realized+=net; fees+=exitFee;rollDay(now);if(net<0)dailyLoss-=net;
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
            double value=Math.max(0,p.margin+p.gross(mark));
            gross+=value-p.margin;exit+=Math.min(mark*p.quantity*FEE,value);
        }
        return new Valuation(cash,locked,gross,exit,entries,missing,positions.size());
    }
    double equity(Map<String,Double> prices){return valuation(prices).equity;}
}
