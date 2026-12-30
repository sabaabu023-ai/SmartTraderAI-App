package com.smarttraderai.app;
import java.util.*;
import java.io.*;

public class BacktestCheck {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static void near(double a,double b){check(Math.abs(a-b)<1e-7,a+" != "+b);}
    static final BacktestHistory.Check CHECK=()->{};
    static final BacktestHistory.Progress PROGRESS=(a,b)->{};
    static Indicators.Candle bar(long t,double o,double h,double l,double c){return new Indicators.Candle(t,o,h,l,c,100);}
    static BacktestHistory.Data dataset(BacktestHistory.Spec s)throws Exception{
        long end=Math.floorDiv(1700000000000L,s.period)*s.period;
        return BacktestHistory.load(s,new BacktestHistory.Source(){
            public long serverTime(){return end+s.period/2;}
            public List<Indicators.Candle> page(long start,int n,long period){return BacktestHistory.synthetic(start,n,period);}
        },PROGRESS,CHECK);
    }
    public static void main(String[] args)throws Exception{
        BacktestHistory.Spec s=new BacktestHistory.Spec("SPOT:BTCUSDT","15m",7,.001,.0005);
        BacktestHistory.Data data=dataset(s);
        check(data.bars.size()==s.count+240,"warmup and requested period");
        check(data.bars.get(240).time==data.start&&data.bars.get(data.bars.size()-1).time+s.period==data.end,"exact closed window");
        try{
            BacktestHistory.load(s,new BacktestHistory.Source(){
                public long serverTime(){return data.end;}
                public List<Indicators.Candle> page(long start,int n,long period){List<Indicators.Candle> a=BacktestHistory.synthetic(start,n,period);a.set(2,a.get(1));return a;}
            },PROGRESS,CHECK);throw new AssertionError("duplicate accepted");
        }catch(IllegalArgumentException expected){}
        try{
            BacktestHistory.load(s,new BacktestHistory.Source(){
                public long serverTime(){return data.end;}
                public List<Indicators.Candle> page(long start,int n,long period){return BacktestHistory.synthetic(start,n-1,period);}
            },PROGRESS,CHECK);throw new AssertionError("partial history accepted");
        }catch(IllegalArgumentException expected){}
        try{new BacktestHistory.Spec("SPOT:BTCUSDT","15m",90,.001,.001);throw new AssertionError("excessive history");}catch(IllegalArgumentException expected){}
        long p=s.period,t=data.start;
        List<Indicators.Candle> bars=Arrays.asList(bar(t,100,101,99,100),bar(t+p,100,106,97,100),bar(t+2*p,103,104,102,103));
        int[] dirs={1,0,0};double[] atr={1,1,1};
        BacktestEngine.Result r=BacktestEngine.run("test",bars,s,dirs,atr,1,3,CHECK);
        check(r.trades.size()==1,"one trade");
        BacktestEngine.Trade x=r.trades.get(0);
        check(x.entryTime==t+p&&x.entry>100,"next open with adverse slip");
        check(x.reason.equals("ambiguous_stop")&&x.net<0&&x.fee>0&&x.slippage>0,"both levels: stop first");
        near(r.finalBalance,1000+x.net);near(r.curve[0],1000);
        check(r.maxDrawdown>0&&r.winRate==0,"loss metrics");
        dirs=new int[]{0,1,0};
        r=BacktestEngine.run("test",bars,s,dirs,atr,1,3,CHECK);
        check(r.trades.size()==1&&r.trades.get(0).entryTime==t+2*p&&r.trades.get(0).reason.equals("end_of_test"),"no current-candle lookahead");
        dirs=new int[]{-1,0,0};
        check(BacktestEngine.run("SPOT",bars,s,dirs,atr,1,3,CHECK).trades.isEmpty(),"spot no short");
        BacktestHistory.Spec futures=new BacktestHistory.Spec("FUTURES:BTCUSDT","15m",7,.001,.0005);
        r=BacktestEngine.run("FUTURES",bars,futures,dirs,atr,1,3,CHECK);
        check(r.trades.size()==1&&r.trades.get(0).direction==-1&&r.trades.get(0).entry<100,"short side slippage");
        List<Indicators.Candle> gap=Arrays.asList(bar(t,100,101,99,100),bar(t+p,100,100.3,99.8,100),bar(t+2*p,80,81,79,80));
        r=BacktestEngine.run("gap",gap,s,new int[]{1,0,0},atr,1,3,CHECK);
        check(r.trades.size()==1&&r.trades.get(0).reason.equals("gap_stop")&&r.trades.get(0).exit<80,"stop gap actual open");
        r=BacktestEngine.run("no trade",bars,s,new int[]{0,0,0},atr,1,3,CHECK);
        near(r.finalBalance,1000);check(Double.isNaN(r.winRate)&&Double.isNaN(r.profitFactor)&&r.maxDrawdown==0,"no trades not evidence");
        BacktestEngine.Report report=BacktestEngine.evaluate(data,PROGRESS,CHECK);
        check(report.consensus.full.curve.length==s.count+1&&report.trend.full.curve.length==s.count+1&&report.hold.curve.length==s.count+1,"curves aligned");
        check(report.consensus.early.curve.length+report.consensus.late.curve.length==s.count+2,"chronological split");
        near(report.consensus.early.curve[0],1000);near(report.consensus.late.curve[0],1000);
        for(BacktestEngine.Result result:Arrays.asList(report.consensus.full,report.trend.full,report.breakout.full,report.hold)){
            double net=0;for(BacktestEngine.Trade trade:result.trades){check(trade.entryTime>=data.start&&trade.exitTime<data.end&&trade.entryTime<=trade.exitTime,"trade range");near(trade.net,trade.grossBeforeCosts-trade.slippage-trade.fee+trade.capAdjustment);net+=trade.net;}
            near(net,result.net);near(result.reconciliation,0);check(result.maxDrawdown>=0&&result.maxDrawdown<=100,"drawdown");
        }
        // A changed future candle cannot change earlier equity marks.
        List<Indicators.Candle> changed=new ArrayList<>(data.bars);Indicators.Candle last=changed.get(changed.size()-1);
        changed.set(changed.size()-1,bar(last.time,last.open,Math.max(last.open,last.close*3)*1.01,Math.min(last.open,last.close*.95),last.close*3));
        BacktestEngine.Report future=BacktestEngine.evaluate(new BacktestHistory.Data(s,changed,data.start,data.end),PROGRESS,CHECK);
        for(int i=0;i<s.count;i++){near(report.consensus.full.curve[i],future.consensus.full.curve[i]);near(report.trend.full.curve[i],future.trend.full.curve[i]);near(report.breakout.full.curve[i],future.breakout.full.curve[i]);}
        StringWriter w=new StringWriter();report.writeCsv(w,true);
        check(w.toString().contains("synthetic_fixture")&&w.toString().contains("last_30pct")&&w.toString().contains("time_utc_ms")&&w.toString().contains("breakout20")&&w.toString().contains("reconciliation_difference_usdt"),"export content");
        System.out.println("PASS: exact paginated closed data, no partial/gap/duplicate bars, next-open no lookahead, adverse slippage, stop-first ambiguity and gap, spot/short rules, balance/drawdown, chronological reset, future mutation independence, CSV report");
        System.out.printf(Locale.US,"Synthetic only: technical %d trades %.2f%%; trend %d trades %.2f%%; hold %.2f%%%n",report.consensus.full.trades.size(),report.consensus.full.returnPct,report.trend.full.trades.size(),report.trend.full.returnPct,report.hold.returnPct);
    }
}
