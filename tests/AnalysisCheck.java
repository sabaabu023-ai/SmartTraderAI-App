package com.smarttraderai.app;
import java.util.*;
public class AnalysisCheck {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    static void near(double a,double b){check(Math.abs(a-b)<1e-7,"expected "+b+" got "+a);}
    static List<Indicators.Candle> candles(int n,long period,double start,double slope,boolean volume){
        ArrayList<Indicators.Candle> xs=new ArrayList<>();
        for(int i=0;i<n;i++){
            double v=start+slope*i;
            xs.add(new Indicators.Candle(i*period,v,v+1,v-1,v,volume?100:Double.NaN));
        }
        return xs;
    }
    public static void main(String[] args){
        long p=Indicators.interval("5m"),now=240*p;
        Indicators flat=Indicators.calculate(candles(240,p,100,0,true),now,p);
        check(flat!=null,"flat data");
        near(flat.rsi,50);near(flat.atr,2);near(flat.volumeRatio,1);near(flat.vwap,100);near(flat.bollHigh,100);near(flat.bollLow,100);near(flat.adx,0);near(flat.support,99);near(flat.resistance,101);near(flat.ema200,100);
        check(SmartSignal.evaluate(flat).direction==0,"flat wait");
        check(flat.fresh(now),"current bar");
        check(!flat.fresh(now+p+60001),"old bar");
        Indicators up=Indicators.calculate(candles(240,p,100,.2,true),now,p);
        near(up.rsi,100);check(SmartSignal.evaluate(up).direction==0,"overbought wait");
        Indicators down=Indicators.calculate(candles(240,p,100,-.2,true),now,p);
        near(down.rsi,0);check(SmartSignal.evaluate(down).direction==0,"oversold wait");
        near(up.adx,100);near(down.adx,100);
        List<Indicators.Candle> gap=candles(240,p,100,.03,true);gap.remove(50);
        check(Indicators.calculate(gap,now,p)==null,"gap rejected");
        List<Indicators.Candle> shortList=candles(100,p,100,0,false);
        Indicators noVolume=Indicators.calculate(shortList,100*p,p);
        check(Double.isNaN(noVolume.ema200)&&Double.isNaN(noVolume.volumeRatio)&&Double.isNaN(noVolume.vwap),"missing metrics not invented");
        check(SmartSignal.agreement(flat,up,null,now)==0,"no multi-frame data");
        check(SmartSignal.agreement(flat,flat,flat,now)==0,"no neutral order");
        List<Indicators.Candle> forming=candles(240,p,100,0,true);
        forming.add(new Indicators.Candle(now,5000,6000,4999,5500,5000));
        Indicators closed=Indicators.calculate(forming,now,p);near(closed.close,100);near(closed.rsi,50);
        long anchor=240*Indicators.interval("1h");
        Indicators[] positive=new Indicators[3],negative=new Indicators[3];
        String[] frames={"5m","15m","1h"};
        for(int f=0;f<3;f++){
            long interval=Indicators.interval(frames[f]);ArrayList<Indicators.Candle> pos=new ArrayList<>(),neg=new ArrayList<>();
            for(int j=0;j<240;j++){
                double x=100+j*.01+Math.sin(j*.4)*.23,y=200-x;
                long time=anchor-(240-j)*interval;
                pos.add(new Indicators.Candle(time,x,x+.1,x-.1,x,100));
                neg.add(new Indicators.Candle(time,y,y+.1,y-.1,y,100));
            }
            positive[f]=Indicators.calculate(pos,anchor,interval);negative[f]=Indicators.calculate(neg,anchor,interval);
            check(SmartSignal.evaluate(positive[f]).qualifies()&&SmartSignal.evaluate(positive[f]).direction==1,"positive fixture");
            check(SmartSignal.evaluate(negative[f]).qualifies()&&SmartSignal.evaluate(negative[f]).direction==-1,"negative fixture");
        }
        check(SmartSignal.agreement(positive[0],positive[1],positive[2],anchor)==1,"aligned upward");
        check(SmartSignal.agreement(negative[0],negative[1],negative[2],anchor)==-1,"aligned downward");
        check(SmartSignal.agreement(positive[0],positive[1],negative[2],anchor)==0,"conflicting frame");
        check(SmartSignal.agreement(positive[0],positive[1],positive[2],anchor+3600000)==0,"expired frame");
        System.out.println("PASS: multi-frame arithmetic, RSI extremes, EMA200, volume, VWAP, ADX, Bollinger, support/resistance, freshness, missing bars and no look-ahead");
    }
}
