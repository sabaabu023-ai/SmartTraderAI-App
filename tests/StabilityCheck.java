package com.smarttraderai.app;
import java.util.*;

public class StabilityCheck {
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    static void near(double a,double b){check(Math.abs(a-b)<1e-7,a+" != "+b);}
    static ScanPlanner.Choice c(String key,double volume){return new ScanPlanner.Choice(key,false,volume);}
    public static void main(String[] args){
        ScanPlanner p=new ScanPlanner();
        List<ScanPlanner.Choice> choices=Arrays.asList(c("A",100),c("B",80),c("C",1));
        ScanPlanner.Claim a=p.reserve(choices,0,false);check(a!=null&&a.key.equals("A"),"liquid first");
        check(p.reserve(choices,899,false)==null,"spacing");
        ScanPlanner.Claim b=p.reserve(choices,900,false);check(b!=null&&b.key.equals("B"),"unique concurrent");
        check(p.reserve(choices,1800,false)==null,"two-worker cap");
        p.finish(a,ScanPlanner.Result.ERROR,2000);
        ScanPlanner.Claim c=p.reserve(choices,2100,false);check(c!=null&&c.key.equals("C"),"failed pair cannot block another");
        p.finish(b,ScanPlanner.Result.COMPLETE,2300);p.finish(c,ScanPlanner.Result.COMPLETE,2400);
        List<ScanPlanner.Choice> retry=Arrays.asList(c("A",100),new ScanPlanner.Choice("B",true,80),new ScanPlanner.Choice("C",true,1));
        check(p.reserve(retry,6000,false)==null,"per-pair delay");
        ScanPlanner.Claim again=p.reserve(retry,7000,false);check(again!=null&&again.key.equals("A"),"automatic retry");
        p.cancel();p.finish(again,ScanPlanner.Result.ERROR,7200);check(p.active()==0&&p.status("A")==ScanPlanner.Result.WAITING,"old generation completion ignored");
        ScanPlanner.Claim next=p.reserve(retry,11000,true);check(next!=null,"resume eco");
        check(p.reserve(choices,15000,true)==null,"eco one worker");
        p.finish(next,ScanPlanner.Result.COMPLETE,16000);
        check(p.reserve(Arrays.asList(new ScanPlanner.Choice("A",true,100)),20000,false)==null,"current candles skipped");

        // Simulate fair discovery of 541 pairs, including very low-volume ones. No external connection.
        ScanPlanner many=new ScanPlanner();ArrayList<ScanPlanner.Choice> list=new ArrayList<>();
        for(int j=0;j<541;j++)list.add(c("PAIR"+j,j));
        HashSet<String> visited=new HashSet<>();
        for(int j=0;j<541;j++){
            long now=j*1000L;ScanPlanner.Claim q=many.reserve(list,now,false);
            check(q!=null&&visited.add(q.key),"fair visit "+j);many.finish(q,ScanPlanner.Result.COMPLETE,now+50);
        }
        check(visited.size()==541,"all scanned in fixture");
        // Reconciliation for long/short, open entry fee and estimated exit fee, fresh/missing price.
        PaperEngine e=new PaperEngine();
        check(e.open("SPOT:A",false,100,50,2,1000,1,1)==null,"long");
        check(e.open("FUTURES:B",true,100,50,2,1000,1,1)==null,"short");
        Map<String,Double> marks=new HashMap<>();marks.put("SPOT:A",110.0);marks.put("FUTURES:B",90.0);
        PaperEngine.Valuation v=e.valuation(marks);
        near(v.cash,899.9);near(v.locked,100);near(v.markedGross,(109.945-100.05)*50/100.05+(99.95-90.045)*50/99.95);near(v.estimatedExitFee,(109.945*50/100.05+90.045*50/99.95)*.001);
        near(v.equity,899.9+100+v.markedGross-v.estimatedExitFee);near(v.equity,v.cash+v.locked+v.adjustment);near(v.openEntryFees,.1);
        check(v.complete(),"both marks");
        marks.put("FUTURES:B",Double.NaN);v=e.valuation(marks);
        check(v.missing==1&&!v.complete()&&Double.isFinite(v.equity),"invalid mark fallback");
        marks.put("FUTURES:B",90.0);v=e.valuation(marks);double before=v.equity;
        e.close("SPOT:A",110,"close",2);e.close("FUTURES:B",90,"close",2);
        near(e.cash,before);near(e.cash,PaperEngine.INITIAL+e.realized);
        // Short gap is capped at margin, so marked equity and the fill agree without debt.
        check(e.open("FUTURES:B",true,100,50,2,e.cash,2,3)==null,"gap setup");
        marks.put("FUTURES:B",1000.0);before=e.valuation(marks).equity;
        e.close("FUTURES:B",1000,"gap",4);near(e.cash,before);
        PaperEngine r=new PaperEngine();long day=86400000L, monday=4*day;
        check(r.open("FUTURES:R",true,100,50,2,1000,1,monday)==null,"risk setup");
        near(r.positions.get("FUTURES:R").entry,99.95);
        PaperEngine.Trade loss=r.close("FUTURES:R",150,"loss",monday+1);
        near(loss.exit,150.075);check(loss.net<-20,"loss fixture");
        check(r.open("SPOT:R",false,100,25,2,r.cash,2,monday+2)!=null,"daily block");
        check(r.riskBlock(monday+day)==null,"daily resets");
        r.recordRisk(-30,monday+day);check(r.riskBlock(monday+2*day)!=null,"weekly block");
        check(r.riskBlock(monday+7*day)==null,"week resets");
        check(r.riskBlock(monday)!=null,"clock rollback blocked");
        System.out.println("PASS: scheduled scan spacing, concurrent claim cap, per-symbol retry, pause/resume, fairness across 541 synthetic pairs, and mark-to-market reconciliation");
    }
}
