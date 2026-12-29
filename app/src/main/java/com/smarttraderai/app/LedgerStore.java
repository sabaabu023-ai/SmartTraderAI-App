package com.smarttraderai.app;
import android.content.SharedPreferences;
import org.json.*;

final class LedgerStore {
    static PaperEngine load(SharedPreferences prefs)throws JSONException{
        PaperEngine e=new PaperEngine();
        String saved=prefs.getString("ledger",null);if(saved==null)return e;
        JSONObject o=new JSONObject(saved);
        e.cash=o.getDouble("cash");e.realized=o.getDouble("realized");e.fees=o.getDouble("fees");
        JSONArray p=o.getJSONArray("positions");
        for(int i=0;i<p.length();i++){
            JSONObject x=p.getJSONObject(i);
            PaperEngine.Position pos=new PaperEngine.Position(x.getString("key"),x.getBoolean("short"),x.getDouble("entry"),x.getDouble("qty"),x.getDouble("margin"),x.getDouble("entryFee"),x.getDouble("stop"),x.getDouble("target"),x.getLong("time"));
            e.positions.put(pos.key,pos);
        }
        JSONArray t=o.getJSONArray("trades");
        for(int i=0;i<t.length();i++){
            JSONObject x=t.getJSONObject(i);
            e.trades.add(new PaperEngine.Trade(x.getString("key"),x.getString("reason"),x.getBoolean("short"),x.getDouble("entry"),x.getDouble("exit"),x.getDouble("net"),x.getDouble("fee"),x.getLong("time")));
        }
        JSONObject a=o.optJSONObject("lastEntry");
        if(a!=null){java.util.Iterator<String> keys=a.keys();while(keys.hasNext()){String key=keys.next();e.lastEntryCandle.put(key,a.getLong(key));}}
        if(!Double.isFinite(e.cash)||e.cash<0||!Double.isFinite(e.realized)||!Double.isFinite(e.fees)||e.fees<0||e.positions.size()>PaperEngine.MAX_POSITIONS)throw new JSONException("Invalid ledger");
        double entryFees=0;
        for(PaperEngine.Position pos:e.positions.values()){
            if(!PaperEngine.positive(pos.entry)||!PaperEngine.positive(pos.quantity)||!PaperEngine.positive(pos.margin)||!PaperEngine.positive(pos.stop)||!PaperEngine.positive(pos.target)||!Double.isFinite(pos.entryFee)||pos.entryFee<0||pos.shortSide&&pos.key.startsWith("SPOT:"))throw new JSONException("Invalid position");
            if(Math.abs(pos.quantity*pos.entry-pos.margin)>1e-6*Math.max(1,pos.margin)||Math.abs(pos.entryFee-pos.margin*PaperEngine.FEE)>1e-6*Math.max(1,pos.margin))throw new JSONException("Invalid position accounting");
            entryFees+=pos.entryFee;
        }
        if(o.has("riskDay")){
            e.riskDay=o.getLong("riskDay");e.riskWeek=o.getLong("riskWeek");
            e.dailyNet=o.getDouble("dailyNet");e.weeklyNet=o.getDouble("weeklyNet");
            if(!Double.isFinite(e.dailyNet)||!Double.isFinite(e.weeklyNet))throw new JSONException("Invalid risk state");
        }else{
            // Migrate available historical closes; if truncated within a period, fail closed for that period.
            long now=System.currentTimeMillis();e.rollRisk(now);
            for(PaperEngine.Trade trade:e.trades){
                if(trade.time>now)throw new JSONException("Invalid trade timestamp");
                if(PaperEngine.day(trade.time)==e.riskDay)e.dailyNet+=trade.net;
                if(PaperEngine.week(trade.time)==e.riskWeek)e.weeklyNet+=trade.net;
            }
            if(e.trades.size()>=250){
                long oldest=e.trades.get(0).time;
                if(PaperEngine.day(oldest)==e.riskDay)e.dailyNet=Math.min(e.dailyNet,-PaperEngine.DAILY_LIMIT);
                if(PaperEngine.week(oldest)==e.riskWeek)e.weeklyNet=Math.min(e.weeklyNet,-PaperEngine.WEEKLY_LIMIT);
            }
        }
        double expected=PaperEngine.INITIAL+e.realized-entryFees;
        if(Math.abs(e.cash+e.locked()-expected)>1e-6*Math.max(1,Math.abs(expected)))throw new JSONException("Ledger does not reconcile");
        return e;
    }
    static boolean save(SharedPreferences prefs,PaperEngine e){
        try{
            JSONObject o=new JSONObject().put("cash",e.cash).put("realized",e.realized).put("fees",e.fees).put("riskDay",e.riskDay).put("riskWeek",e.riskWeek).put("dailyNet",e.dailyNet).put("weeklyNet",e.weeklyNet);
            JSONArray p=new JSONArray(),t=new JSONArray();
            for(PaperEngine.Position x:e.positions.values())p.put(new JSONObject().put("key",x.key).put("short",x.shortSide).put("entry",x.entry).put("qty",x.quantity).put("margin",x.margin).put("entryFee",x.entryFee).put("stop",x.stop).put("target",x.target).put("time",x.time));
            for(PaperEngine.Trade x:e.trades)t.put(new JSONObject().put("key",x.key).put("reason",x.reason).put("short",x.shortSide).put("entry",x.entry).put("exit",x.exit).put("net",x.net).put("fee",x.fee).put("time",x.time));
            JSONObject a=new JSONObject();for(String k:e.lastEntryCandle.keySet())a.put(k,e.lastEntryCandle.get(k));
            o.put("positions",p).put("trades",t).put("lastEntry",a);
            return prefs.edit().putString("ledger",o.toString()).commit();
        }catch(JSONException e1){return false;}
    }
}
