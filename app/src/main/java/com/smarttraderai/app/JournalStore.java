package com.smarttraderai.app;
import android.content.SharedPreferences;
import org.json.*;
final class JournalStore {
    static DecisionJournal load(SharedPreferences prefs){
        DecisionJournal j=new DecisionJournal();
        try{
            JSONArray a=new JSONArray(prefs.getString("decisionJournal","[]"));
            for(int i=Math.max(0,a.length()-DecisionJournal.LIMIT);i<a.length();i++){
                JSONObject x=a.getJSONObject(i);
                j.append(new DecisionJournal.Entry(x.getLong("time"),x.optLong("candle"),x.getString("key"),x.getString("action"),x.getString("reason"),x.optInt("strength",-1),x.optInt("risk",-1)));
            }
        }catch(Exception ignored){}
        return j;
    }
    static boolean save(SharedPreferences prefs,DecisionJournal j){
        try{
            JSONArray a=new JSONArray();
            for(DecisionJournal.Entry e:j.entries)a.put(new JSONObject().put("time",e.time).put("candle",e.candle).put("key",e.key).put("action",e.action).put("reason",e.reason).put("strength",e.strength).put("risk",e.risk));
            prefs.edit().putString("decisionJournal",a.toString()).apply();return true;
        }catch(Exception e){return false;}
    }
}
