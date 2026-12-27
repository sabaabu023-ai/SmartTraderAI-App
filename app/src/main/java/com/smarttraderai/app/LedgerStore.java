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
        if(e.cash<0||e.positions.size()>PaperEngine.MAX_POSITIONS)throw new JSONException("Invalid ledger");
        return e;
    }
    static boolean save(SharedPreferences prefs,PaperEngine e){
        try{
            JSONObject o=new JSONObject().put("cash",e.cash).put("realized",e.realized).put("fees",e.fees);
            JSONArray p=new JSONArray(),t=new JSONArray();
            for(PaperEngine.Position x:e.positions.values())p.put(new JSONObject().put("key",x.key).put("short",x.shortSide).put("entry",x.entry).put("qty",x.quantity).put("margin",x.margin).put("entryFee",x.entryFee).put("stop",x.stop).put("target",x.target).put("time",x.time));
            for(PaperEngine.Trade x:e.trades)t.put(new JSONObject().put("key",x.key).put("reason",x.reason).put("short",x.shortSide).put("entry",x.entry).put("exit",x.exit).put("net",x.net).put("fee",x.fee).put("time",x.time));
            JSONObject a=new JSONObject();for(String k:e.lastEntryCandle.keySet())a.put(k,e.lastEntryCandle.get(k));
            o.put("positions",p).put("trades",t).put("lastEntry",a);
            return prefs.edit().putString("ledger",o.toString()).commit();
        }catch(JSONException e1){return false;}
    }
}
