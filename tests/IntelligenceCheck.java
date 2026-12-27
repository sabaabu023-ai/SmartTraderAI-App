package com.smarttraderai.app;

import java.util.*;

public class IntelligenceCheck {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static final long NOW=240*Indicators.interval("1h");
    static List<Indicators.Candle> bars(String f,boolean up,int n,long end){
        long p=Indicators.interval(f);ArrayList<Indicators.Candle> out=new ArrayList<>();
        for(int j=0;j<n;j++){
            double x=100+j*.01+Math.sin(j*.4)*.23,y=up?x:200-x;
            out.add(new Indicators.Candle(end-(n-j)*p,y,y+.1,y-.1,y,100));
        }return out;
    }
    static Indicators val(String f,boolean up){return Indicators.calculate(bars(f,up,240,NOW),NOW,Indicators.interval(f));}
    static MarketIntelligence.Pulse pulse(Indicators i,int n,int missing){
        MarketIntelligence.PulseBuilder b=new MarketIntelligence.PulseBuilder();
        for(int j=0;j<n;j++)b.add(i,true,NOW);
        for(int j=0;j<missing;j++)b.add(null,false,NOW);
        return b.finish(NOW);
    }
    public static void main(String[] args){
        check(MarketIntelligence.quoteFresh(100,NOW-30000,30000,NOW),"fresh boundary");
        check(!MarketIntelligence.quoteFresh(100,NOW-30001,1,NOW),"old exchange quote");
        check(!MarketIntelligence.quoteFresh(100,NOW,30001,NOW),"old arrival");
        check(!MarketIntelligence.quoteFresh(100,NOW+5001,0,NOW),"future clock");
        check(!MarketIntelligence.quoteFresh(Double.NaN,NOW,0,NOW),"invalid price");
        Indicators u=val("15m",true),d=val("15m",false),f=val("5m",true),h=val("1h",true);
        check(MarketIntelligence.current(u,NOW),"closed current");
        check(!MarketIntelligence.current(u,NOW+Indicators.INTERVAL),"old candle");
        MarketIntelligence.Pulse p=pulse(u,20,80);
        check(p.regime==MarketIntelligence.Regime.STRONG_UP&&p.coverage()==20,"sample up");
        check(pulse(u,19,81).regime==MarketIntelligence.Regime.UNKNOWN,"insufficient coverage");
        check(pulse(d,20,80).regime==MarketIntelligence.Regime.STRONG_DOWN,"sample down");
        MarketIntelligence.PulseBuilder mix=new MarketIntelligence.PulseBuilder();
        for(int j=0;j<20;j++)mix.add(j%2==0?u:d,true,NOW);
        check(mix.finish(NOW).regime==MarketIntelligence.Regime.RANGE,"mixed market");
        MarketIntelligence.Candidate c=MarketIntelligence.candidate(u,u.close,1e7,true,true,NOW);
        check(c.watchable()&&c.risk<65&&c.strength>=80,"candidate");
        check(MarketIntelligence.candidate(u,u.close,999999,true,true,NOW).status==MarketIntelligence.Status.BLOCKED,"volume gate");
        check(MarketIntelligence.candidate(u,u.close+3*u.atr,1e7,true,true,NOW).status==MarketIntelligence.Status.BLOCKED,"price drift");
        check(MarketIntelligence.candidate(d,d.close,1e7,true,true,NOW).status==MarketIntelligence.Status.WAIT,"spot no short");
        MarketIntelligence.Decision ready=MarketIntelligence.decide(f,u,h,u.close,1e7,true,true,p,NOW);
        check(ready.direction()==1,"aligned decision: "+ready.reason);
        check(MarketIntelligence.decide(f,u,val("1h",false),u.close,1e7,true,true,p,NOW).direction()==0,"conflict");
        check(MarketIntelligence.decide(f,u,h,u.close,1e7,false,true,p,NOW).direction()==0,"stale");
        check(MarketIntelligence.decide(f,u,h,u.close,1e7,true,true,p,NOW+10001).direction()==0,"pulse expired");
        check(MarketIntelligence.decide(f,u,h,u.close,1e7,true,true,pulse(d,20,80),NOW).direction()==0,"opposed pulse");
        check(MarketIntelligence.decide(val("5m",false),d,val("1h",false),d.close,1e7,true,false,pulse(d,20,80),NOW).direction()==-1,"futures short");
        long period=Indicators.INTERVAL;
        List<Indicators.Candle> old=bars("15m",true,120,NOW),delta=bars("15m",true,8,NOW+period);
        check(ScanWindow.canRefresh(old,NOW+period,period),"incremental possible");
        List<Indicators.Candle> merged=ScanWindow.merge(old,delta,NOW+period,period);
        check(merged!=null&&merged.size()==120&&merged.get(119).time==NOW,"incremental closed");
        delta=new ArrayList<>(delta);delta.remove(6);delta.remove(6);
        List<Indicators.Candle> tooLate=bars("15m",true,8,NOW+30*period);
        check(ScanWindow.merge(old,tooLate,NOW+30*period,period)==null,"gap fallback");
        DecisionJournal journal=new DecisionJournal();
        check(journal.observe("SPOT:BTCUSDT",ready,NOW),"first log");
        check(!journal.observe("SPOT:BTCUSDT",ready,NOW+1000),"deduplicate");
        MarketIntelligence.Decision stale=MarketIntelligence.decide(f,u,h,u.close,1e7,false,true,p,NOW);
        check(journal.observe("SPOT:BTCUSDT",stale,NOW+2000)&&journal.entries.get(1).action.equals("إلغاء الإشارة"),"cancel readiness");
        for(int j=0;j<200;j++)journal.event("X","test","test",0,0,0,NOW+j);
        check(journal.entries.size()==150,"bounded journal");
        System.out.println("PASS: strict quote and candle freshness, market sample, trend regime, risk/account gates, three-frame decisions, incremental candles, bounded audit");
    }
}
