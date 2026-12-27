package com.smarttraderai.app;

/** Deterministic, explainable technical agreement; not probability, ML, or a forecast. */
final class SmartSignal {
    final int signed,score,direction;final String explanation,caution;
    private SmartSignal(int signed,int direction,String explanation,String caution){
        this.signed=signed;score=Math.abs(signed);this.direction=direction;this.explanation=explanation;this.caution=caution;
    }
    static int sign(double d,double epsilon){return d>epsilon?1:d< -epsilon?-1:0;}
    static SmartSignal evaluate(Indicators i){return i.assessment;}
    static SmartSignal calculate(Indicators i){
        double eps=i.close*.0001;
        int trend=sign(i.ema21-i.slow,eps),momentum=sign(i.macd-i.signal,eps*.1);
        int rsi=i.rsi>=55&&i.rsi<=72?1:i.rsi<=45&&i.rsi>=28?-1:0;
        int slope=sign(i.ema9-i.ema21,eps);
        int location=sign(i.close-i.ema21,eps);
        int vwap=Double.isFinite(i.vwap)?sign(i.close-i.vwap,eps):0;
        int raw=trend*30+momentum*20+rsi*15+slope*15+location*10+vwap*10;
        int dir=raw>=50?1:raw<=-50?-1:0;
        String caution="";
        if(i.rsi>72||i.rsi<28){dir=0;caution="تشبع RSI؛ لا إشارة دخول.";}
        else if(trend==0||momentum==0||trend!=momentum){dir=0;caution="تعارض الاتجاه والزخم؛ الانتظار.";}
        else if(!Double.isFinite(i.volumeRatio)||i.volumeRatio<.6){dir=0;caution="الحجم غير كافٍ أو غير متاح.";}
        else if(!Double.isFinite(i.adx)||i.adx<18){dir=0;caution="قوة اتجاه ضعيفة.";}
        else if(!PaperEngine.positive(i.atr)||i.atr/i.close>.08){dir=0;caution="تذبذب مرتفع أو غير قابل للحساب.";}
        else if(dir==0)caution="درجة التوافق غير حاسمة.";
        else if(dir==1&&i.resistance>i.close&&i.resistance-i.close<i.atr)caution="مقاومة فنية قريبة.";
        else if(dir==-1&&i.support<i.close&&i.close-i.support<i.atr)caution="دعم فني قريب.";
        else caution="المؤشرات قد تنعكس؛ محاكاة تعليمية فقط.";
        String exp="EMA21/50: "+word(trend)+" ("+trend*30+")\nMACD: "+word(momentum)+" ("+momentum*20+")\nRSI: "+word(rsi)+" ("+rsi*15+")\nEMA9/21: "+word(slope)+" ("+slope*15+")\nالسعر/EMA21: "+word(location)+" ("+location*10+")\nVWAP متحرك: "+word(vwap)+" ("+vwap*10+")";
        return new SmartSignal(raw,dir,exp,caution);
    }
    static String word(int dir){return dir>0?"صاعد":dir<0?"هابط":"محايد";}
    String label(){return direction==0?"انتظار":(direction>0?"ميل صاعد":"ميل هابط");}
    boolean qualifies(){return direction!=0&&score>=80;}
    static int agreement(Indicators a,Indicators b,Indicators c,long now){
        if(a==null||b==null||c==null||!a.fresh(now)||!b.fresh(now)||!c.fresh(now))return 0;
        SmartSignal x=evaluate(a),y=evaluate(b),z=evaluate(c);
        return y.qualifies()&&x.direction==y.direction&&z.direction==y.direction?y.direction:0;
    }
}
