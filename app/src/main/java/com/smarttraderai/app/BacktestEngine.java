package com.smarttraderai.app;

import java.util.*;
import java.io.*;

/** Deterministic historical paper simulation. Signal at close, execution at next open.
 * One isolated virtual position. Fixed rules, no fitting, no real orders. */
final class BacktestEngine {
    static final double CAPITAL=1000, EXPOSURE=.10, RISK=.01;
    static final String CONSENSUS="التوافق الفني", TREND="اتجاه EMA21/50", BREAKOUT="اختراق نطاق 20 شمعة";
    static final class Trade {
        final long entryTime,exitTime;final int direction;final double entry,exit,net,fee,slippage,grossBeforeCosts,capAdjustment;final String reason;
        Trade(long entryTime,long exitTime,int direction,double entry,double exit,double net,double fee,double slippage,double grossBeforeCosts,double capAdjustment,String reason){
            this.entryTime=entryTime;this.exitTime=exitTime;this.direction=direction;this.entry=entry;this.exit=exit;this.net=net;this.fee=fee;this.slippage=slippage;this.grossBeforeCosts=grossBeforeCosts;this.capAdjustment=capAdjustment;this.reason=reason;
        }
    }
    static final class Result {
        final String name;final double[] curve;final List<Trade> trades;final double finalBalance,net,returnPct,maxDrawdown,fees,slippage,profitFactor,winRate,exposure,grossBeforeCosts,capAdjustment,reconciliation;
        final int wins,losses;
        Result(String name,double[] curve,List<Trade> trades,int held){
            this.name=name;this.curve=curve;this.trades=Collections.unmodifiableList(new ArrayList<>(trades));
            finalBalance=curve[curve.length-1];net=finalBalance-CAPITAL;returnPct=net/CAPITAL*100;
            double peak=CAPITAL,dd=0,fee=0,slip=0,profit=0,loss=0,gross=0,cap=0;int w=0,l=0;
            for(double mark:curve){peak=Math.max(peak,mark);dd=Math.max(dd,100*(peak-mark)/peak);}
            for(Trade t:trades){fee+=t.fee;slip+=t.slippage;gross+=t.grossBeforeCosts;cap+=t.capAdjustment;if(t.net>1e-9){w++;profit+=t.net;}else if(t.net< -1e-9){l++;loss-=t.net;}}
            maxDrawdown=dd;fees=fee;slippage=slip;grossBeforeCosts=gross;capAdjustment=cap;reconciliation=net-(gross-slip-fee+cap);wins=w;losses=l;
            winRate=trades.isEmpty()?Double.NaN:100.0*w/trades.size();profitFactor=loss>0?profit/loss:Double.NaN;
            exposure=100.0*held/Math.max(1,curve.length-1);
        }
    }
    static final class Comparison {
        final Result full,early,late;
        Comparison(Result full,Result early,Result late){this.full=full;this.early=early;this.late=late;}
    }
    static final class Report{
        final BacktestHistory.Data data;final Comparison consensus,trend,breakout;final Result hold;final long split;
        Report(BacktestHistory.Data data,Comparison consensus,Comparison trend,Comparison breakout,Result hold,long split){this.data=data;this.consensus=consensus;this.trend=trend;this.breakout=breakout;this.hold=hold;this.split=split;}
        void writeCsv(Writer w,boolean synthetic)throws IOException{
            BacktestHistory.Spec s=data.spec;
            w.write("paper_backtest,2\nsource,"+(synthetic?"synthetic_fixture":"Binance_public_klines")+"\nmarket_symbol,"+s.key+"\nframe,"+s.frame+"\nstart_utc_ms,"+data.start+"\nend_exclusive_utc_ms,"+data.end+"\nchronological_split_utc_ms,"+split+"\ncapital,"+CAPITAL+"\nfee_each_side,"+s.fee+"\nslippage_each_side,"+s.slip+"\nmax_position_fraction,"+EXPOSURE+"\nmax_estimated_risk_fraction,"+RISK+"\n");
            w.write("strategy,segment,final_usdt,net_usdt,return_pct,max_close_drawdown_pct,trades,win_rate_pct,profit_factor,fees_usdt,estimated_slippage_usdt,exposure_pct,gross_before_costs_usdt,isolated_cap_adjustment_usdt,reconciliation_difference_usdt\n");
            writeSummary(w,"technical_consensus","full",consensus.full);writeSummary(w,"technical_consensus","first_70pct",consensus.early);writeSummary(w,"technical_consensus","last_30pct",consensus.late);
            writeSummary(w,"ema_trend","full",trend.full);writeSummary(w,"ema_trend","first_70pct",trend.early);writeSummary(w,"ema_trend","last_30pct",trend.late);writeSummary(w,"breakout20","full",breakout.full);writeSummary(w,"breakout20","first_70pct",breakout.early);writeSummary(w,"breakout20","last_30pct",breakout.late);writeSummary(w,"hold_10pct","full",hold);
            w.write("\nstrategy,entry_utc_ms,exit_utc_ms,direction,entry_price,exit_price,net_usdt,fee_usdt,estimated_slippage_usdt,gross_before_costs_usdt,isolated_cap_adjustment_usdt,reason\n");
            writeTrades(w,"technical_consensus",consensus.full);writeTrades(w,"ema_trend",trend.full);writeTrades(w,"breakout20",breakout.full);writeTrades(w,"hold_10pct",hold);
            w.write("\ntime_utc_ms,technical_consensus_usdt,ema_trend_usdt,breakout20_usdt,hold_10pct_usdt\n");
            for(int i=0;i<hold.curve.length;i++)w.write((data.start+i*s.period)+","+consensus.full.curve[i]+","+trend.full.curve[i]+","+breakout.full.curve[i]+","+hold.curve[i]+"\n");
        }
        private static String optional(double v){return Double.isFinite(v)?Double.toString(v):"";}
        private static void writeSummary(Writer w,String name,String seg,Result r)throws IOException{
            w.write(name+","+seg+","+r.finalBalance+","+r.net+","+r.returnPct+","+r.maxDrawdown+","+r.trades.size()+","+optional(r.winRate)+","+optional(r.profitFactor)+","+r.fees+","+r.slippage+","+r.exposure+","+r.grossBeforeCosts+","+r.capAdjustment+","+r.reconciliation+"\n");
        }
        private static void writeTrades(Writer w,String name,Result r)throws IOException{
            for(Trade t:r.trades)w.write(name+","+t.entryTime+","+t.exitTime+","+(t.direction>0?"Long":"Short")+","+t.entry+","+t.exit+","+t.net+","+t.fee+","+t.slippage+","+t.grossBeforeCosts+","+t.capAdjustment+","+t.reason+"\n");
        }
    }
    private static final class Position{
        final int dir;final long time;final double entry,rawEntry,qty,margin,entryFee,stop,target;
        Position(int dir,long time,double entry,double rawEntry,double qty,double margin,double entryFee,double stop,double target){
            this.dir=dir;this.time=time;this.entry=entry;this.rawEntry=rawEntry;this.qty=qty;this.margin=margin;this.entryFee=entryFee;this.stop=stop;this.target=target;
        }
    }
    private static final class Account{
        double cash=CAPITAL;Position p;final ArrayList<Trade> trades=new ArrayList<>();
        Position open(int dir,Indicators.Candle c,double atr,BacktestHistory.Spec s,boolean benchmark){
            if(p!=null||cash<=0||dir==0||dir<0&&s.spot())return null;
            double entry=c.open*(1+dir*s.slip),distance=Math.max(entry*.005,2*atr);
            double stop=entry-dir*distance,target=entry+dir*2*distance;
            if(!PaperEngine.positive(entry)||!benchmark&&(!PaperEngine.positive(stop)||!PaperEngine.positive(target)||!PaperEngine.positive(atr)))return null;
            double stopFill=stop*(1-dir*s.slip);
            double perRisk=distance+Math.abs(stop-stopFill)+s.fee*(entry+stopFill);
            double amount=Math.min(cash*EXPOSURE,cash/(1+s.fee));
            if(!benchmark)amount=Math.min(amount,cash*RISK*entry/perRisk);
            if(!Double.isFinite(amount)||amount<5)return null;
            double qty=amount/entry,fee=amount*s.fee;cash-=amount+fee;
            return p=new Position(dir,c.time,entry,c.open,qty,amount,fee,stop,target);
        }
        double exitPrice(Position p,double raw,BacktestHistory.Spec s){return raw*(1-p.dir*s.slip);}
        double returnValue(Position p,double raw,BacktestHistory.Spec s){
            double price=exitPrice(p,raw,s);
            double gross=p.dir*(price-p.entry)*p.qty;
            double available=Math.max(0,p.margin+gross);
            return Math.max(0,available-Math.min(available,price*p.qty*s.fee));
        }
        double mark(double price,BacktestHistory.Spec s){return p==null?cash:cash+returnValue(p,price,s);}
        void close(double raw,long time,String reason,BacktestHistory.Spec s){
            if(p==null)return;
            double price=exitPrice(p,raw,s),gross=p.dir*(price-p.entry)*p.qty;
            double available=Math.max(0,p.margin+gross);
            double exitFee=Math.min(available,price*p.qty*s.fee);
            double returned=Math.max(0,available-exitFee);
            double net=returned-p.margin-p.entryFee;
            double slip=(Math.abs(p.rawEntry-p.entry)+Math.abs(raw-price))*p.qty;
            cash+=returned;trades.add(new Trade(p.time,time,p.dir,p.entry,price,net,p.entryFee+exitFee,slip,p.dir*(raw-p.rawEntry)*p.qty,Math.max(0,-(p.margin+gross)),reason));p=null;
        }
    }
    static Report evaluate(BacktestHistory.Data data,BacktestHistory.Progress progress,BacktestHistory.Check check)throws Exception{
        List<Indicators.Candle> bars=data.bars;BacktestHistory.Spec s=data.spec;
        int from=BacktestHistory.WARMUP,to=bars.size();
        if(to!=from+s.count||data.end-data.start!=s.count*s.period||s.count<10)throw new IllegalArgumentException("نافذة تاريخية غير صالحة.");
        long first=data.start-from*s.period;
        for(int i=0;i<to;i++)if(!BacktestHistory.valid(bars.get(i),first+i*s.period))throw new IllegalArgumentException("تاريخ غير متصل.");
        int[] tech=new int[to],ema=new int[to],breakout=new int[to];double[] atr=new double[to];
        // Recompute exactly from the trailing 240 closed candles as of each close. Never use the future.
        for(int i=from-1;i<to;i++){
            if((i&31)==0){check.check();progress.update(i-(from-1),s.count+1);}
            Indicators v=Indicators.calculate(bars.subList(i-from+1,i+1),bars.get(i).time+s.period,s.period);
            if(v==null)throw new IllegalArgumentException("تعذر حساب المؤشرات التاريخية.");
            atr[i]=v.atr;
            boolean admissible=PaperEngine.positive(v.atr)&&v.atr/v.close<.04&&Double.isFinite(v.volumeRatio)&&v.volumeRatio>=.6&&v.adx>=18;
            if(admissible){
                SmartSignal sig=SmartSignal.evaluate(v);
                tech[i]=sig.qualifies()?sig.direction:0;
                ema[i]=SmartSignal.sign(v.ema21-v.slow,v.close*.0001);
                // Breakout compares this closed bar with the preceding 20 closed bars only.
                if(v.volumeRatio>=1.2&&v.close>v.resistance&&v.ema21>v.slow)breakout[i]=1;
                else if(v.volumeRatio>=1.2&&v.close<v.support&&v.ema21<v.slow)breakout[i]=-1;
            }
        }
        check.check();progress.update(s.count+1,s.count+1);
        int split=from+(int)Math.floor(s.count*.70);
        Comparison a=compare(CONSENSUS,bars,s,tech,atr,from,split,to,check);
        Comparison b=compare(TREND,bars,s,ema,atr,from,split,to,check);
        Result hold=hold(bars,s,from,to,check);
        return new Report(data,a,b,compare(BREAKOUT,bars,s,breakout,atr,from,split,to,check),hold,bars.get(split).time);
    }
    private static Comparison compare(String name,List<Indicators.Candle> bars,BacktestHistory.Spec s,int[] dirs,double[] atr,int from,int split,int to,BacktestHistory.Check check)throws Exception{
        return new Comparison(run(name,bars,s,dirs,atr,from,to,check),run(name,bars,s,dirs,atr,from,split,check),run(name,bars,s,dirs,atr,split,to,check));
    }
    /** Package visible for deterministic execution tests. dirs[i] is only read at i+1. */
    static Result run(String name,List<Indicators.Candle> bars,BacktestHistory.Spec s,int[] dirs,double[] atr,int from,int to,BacktestHistory.Check check)throws Exception{
        Account a=new Account();double[] curve=new double[to-from+1];curve[0]=CAPITAL;int held=0;
        for(int i=from;i<to;i++){
            if((i&63)==0)check.check();
            Indicators.Candle c=bars.get(i);int direction=dirs[i-1];
            boolean hadPosition=a.p!=null;
            if(a.p!=null){
                Position p=a.p;
                if(p.dir>0?c.open<=p.stop:c.open>=p.stop)a.close(c.open,c.time,"gap_stop",s);
                else if(p.dir>0?c.open>=p.target:c.open<=p.target)a.close(p.target,c.time,"gap_target",s);
                else if(direction==-p.dir)a.close(c.open,c.time,"opposite_signal",s);
            }
            if(!hadPosition&&a.p==null&&(direction>0||direction<0&&!s.spot()))a.open(direction,c,atr[i-1],s,false);
            if(hadPosition||a.p!=null)held++;
            if(a.p!=null){
                Position p=a.p;
                // If both levels occur during a candle with unknown ordering, choose the stop.
                boolean stop=p.dir>0?c.low<=p.stop:c.high>=p.stop;
                boolean target=p.dir>0?c.high>=p.target:c.low<=p.target;
                if(stop)a.close(p.stop,c.time+s.period-1,target?"ambiguous_stop":"stop",s);
                else if(target)a.close(p.target,c.time+s.period-1,"target",s);
            }
            if(i==to-1&&a.p!=null)a.close(c.close,c.time+s.period-1,"end_of_test",s);
            curve[i-from+1]=a.mark(c.close,s);
        }
        return new Result(name,curve,a.trades,held);
    }
    private static Result hold(List<Indicators.Candle> bars,BacktestHistory.Spec s,int from,int to,BacktestHistory.Check check)throws Exception{
        Account a=new Account();double[] curve=new double[to-from+1];curve[0]=CAPITAL;a.open(1,bars.get(from),0,s,true);
        for(int i=from;i<to;i++){
            if((i&63)==0)check.check();Indicators.Candle c=bars.get(i);
            if(i==to-1)a.close(c.close,c.time+s.period-1,"end_of_test",s);
            curve[i-from+1]=a.mark(c.close,s);
        }
        return new Result("احتفاظ 10%",curve,a.trades,to-from);
    }
}
