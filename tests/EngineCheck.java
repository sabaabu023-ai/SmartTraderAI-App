package com.smarttraderai.app;
import java.util.*;
public class EngineCheck {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void near(double a,double b){check(Math.abs(a-b)<1e-7,a+" != "+b);}
 public static void main(String[] args){
  PaperEngine e=new PaperEngine();
  check(e.open("SPOT:BTCUSDT",true,100,25,2,1000,1,1)!=null,"spot short");
  check(e.open("SPOT:BTCUSDT",false,100,25,2,1000,1,1)==null,"open");
  near(e.cash,974.975);near(e.locked(),25);
  check(e.open("SPOT:BTCUSDT",false,100,25,2,1000,1,2)!=null,"duplicate");
  near(e.equity(Collections.singletonMap("SPOT:BTCUSDT",100.0)),974.975+25+(99.95-100.05)*25/100.05-99.95*25/100.05*.001);
  PaperEngine.Position p=e.positions.get("SPOT:BTCUSDT");near(p.entry,100.05);near(p.stop,98.05);near(p.target,104.05);
  check("وقف خسارة".equals(e.exitReason(p,97)),"stop");
  check("جني أرباح".equals(e.exitReason(p,104.1)),"target");
  PaperEngine.Trade t=e.close(p.key,104,"target",2);near(t.net,(103.948-100.05)*25/100.05-.025-103.948*25/100.05*.001);near(e.cash,1000+t.net);
  check(e.open(p.key,false,100,25,2,1000,1,3)!=null,"candle guard");
  check(e.open("FUTURES:ETHUSDT",true,100,25,2,1000,2,3)==null,"short");
  check(e.exitReason(e.positions.get("FUTURES:ETHUSDT"),103)!=null,"short stop");
  e.close("FUTURES:ETHUSDT",500,"gap",4);check(e.cash>=0,"no debt");
  PaperEngine limits=new PaperEngine();
  check(limits.open("SPOT:XUSDT",false,10,1000,1,1000,1,1)==null,"risk open");
  check(limits.locked()<=100,"exposure cap");
  ArrayList<Indicators.Candle> c=new ArrayList<>();
  for(int i=0;i<70;i++)c.add(new Indicators.Candle(i*Indicators.INTERVAL,100,101,99,100));
  Indicators ind=Indicators.calculate(c,70*Indicators.INTERVAL);
  check(ind!=null,"indicators");near(ind.rsi,50);near(ind.atr,2);near(ind.macd,0);check(ind.fresh(70*Indicators.INTERVAL),"fresh candle");
  check(Indicators.calculate(c.subList(0,30),70*Indicators.INTERVAL)==null,"insufficient");
  c.remove(1);check(Indicators.calculate(c,70*Indicators.INTERVAL)==null,"gap");
  System.out.println("PASS: ledger limits, spot/futures, accounting, stops, duplicate guard, indicators");
 }
}
