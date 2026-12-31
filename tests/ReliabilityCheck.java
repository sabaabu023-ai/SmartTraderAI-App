package com.smarttraderai.app;
import java.util.*;

public class ReliabilityCheck {
    static void check(boolean b,String message){if(!b)throw new AssertionError(message);}
    static void near(double a,double b){check(Math.abs(a-b)<1e-7,a+" != "+b);}
    public static void main(String[] args)throws Exception{
        long now=1700000000000L,p=Indicators.INTERVAL,t=Math.floorDiv(now,p)*p-p;
        check(DataQuality.plausibleEvent(now,now),"valid event");
        check(!DataQuality.plausibleEvent(now+6000,now)&&!DataQuality.plausibleEvent(now-121000,now),"reject future and stale source");
        check(!MarketIntelligence.quoteFresh(100,now-31000,0,now),"recent receipt cannot revive old event");
        check(DataQuality.reconnectDelay(1)==2000&&DataQuality.reconnectDelay(2)==4000&&DataQuality.reconnectDelay(7)==120000&&DataQuality.reconnectDelay(9)==120000,"bounded reconnect backoff");\n        check(DataQuality.needsPriority(false,100000,5000)&&!DataQuality.needsPriority(false,100000,4999),"priority retry pacing");
        check(!DataQuality.needsPriority(true,9999,5000)&&DataQuality.needsPriority(true,10000,5000),"priority refresh only if needed");
        check(DataQuality.nextBulkDelay(true,90,100,0)>DataQuality.nextBulkDelay(false,90,100,0),"active WS slows bulk backup");
        check(DataQuality.nextBulkDelay(true,90,100,3)>=60000,"backoff");
        Indicators.Candle c=new Indicators.Candle(t,100,101,99,100,50);
        check(DataQuality.candle(c,t+p-1,p,t-p),"valid closed kline");
        check(!DataQuality.candle(c,t+p-2,p,t-p)&&!DataQuality.candle(c,t+p-1,p,t-2*p),"wrong close and gap rejected");
        check(!DataQuality.candle(new Indicators.Candle(t,100,101,99,100,-1),t+p-1,p,0),"bad volume");
        ScanCycle cycle=new ScanCycle();
        Set<String> keys=new HashSet<>(),ready=new HashSet<>();
        for(int i=0;i<541;i++){String k="SPOT:"+i+"USDT";keys.add(k);if(i<400)ready.add(k);}
        cycle.observe(t,keys,ready);
        check(cycle.snapshot().current==400&&cycle.snapshot().total==541&&cycle.completed()==null,"partial");
        cycle.finish(t,"SPOT:400USDT",false);
        check(cycle.snapshot().failed==1,"terminal failure");
        cycle.observe(t+p,keys,Collections.emptySet());
        check(cycle.previous().current==400&&cycle.snapshot().current==0,"rollover preserves previous not current");
        cycle.finish(t,"SPOT:400USDT",true);
        check(cycle.snapshot().current==0,"late old completion ignored");
        cycle.observe(t+p,keys,keys);
        check(cycle.completed().complete()&&cycle.completed().current==541,"complete");
        PaperEngine e=new PaperEngine(); e.dailyLimitPercent=1;
        check(e.open("FUTURES:BTCUSDT",true,100,25,2,1000,1,now)==null,"open short");
        check(e.positions.get("FUTURES:BTCUSDT").openedBy.equals("آلي")&&e.reservedRisk()>0,"origin and reserved risk");
        check(e.exitReason(e.positions.get("FUTURES:BTCUSDT"),105).equals("وقف خسارة"),"stop");
        PaperEngine.Trade trade=e.close("FUTURES:BTCUSDT",1000,"gap",now);
        check(trade!=null&&e.dailyLoss>10&&e.remainingRisk()==0,"gap loss triggers risk circuit");
        check(e.close("FUTURES:BTCUSDT",1000,"repeat",now)==null,"no duplicate exit");
        check(e.open("SPOT:ETHUSDT",false,100,25,2,e.cash,2,now)!=null,"no new position after loss limit");
        check(e.open("SPOT:ETHUSDT",false,100,25,2,e.cash,2,now+PaperEngine.DAY)==null,"UTC next day resets gate");
        near(e.dailyLoss,0);
        check(e.entryBlock(e.cash,now)!=null,"clock rollback blocks");
        PaperEngine cap=new PaperEngine();cap.dailyLimitPercent=5;
        for(int i=0;i<5;i++)cap.open("SPOT:"+i+"USDT",false,100,100,.5,1000,i+1,now);
        check(cap.locked()<=350.000001,"portfolio exposure");
        check(cap.riskDay>=0&&cap.remainingRisk()<=cap.dailyLimit(),"bounded reserved risk");
        System.out.println("PASS: fresh source, priority pacing, retry, candles, 541-pair epoch, daily budget, reserved risk, portfolio cap, gap and no double close");
    }
}
