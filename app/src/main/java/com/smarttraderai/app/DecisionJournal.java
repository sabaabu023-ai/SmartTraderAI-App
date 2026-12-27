package com.smarttraderai.app;
import java.util.*;

/** Bounded, transition-only decision log. No private exchange data. */
final class DecisionJournal {
    static final int LIMIT=150;
    static final class Entry {
        final long time,candle;final String key,action,reason;final int strength,risk;
        Entry(long time,long candle,String key,String action,String reason,int strength,int risk){
            this.time=time;this.candle=candle;this.key=key;this.action=action;this.reason=reason;this.strength=strength;this.risk=risk;
        }
    }
    final ArrayList<Entry> entries=new ArrayList<>();
    private final LinkedHashMap<String,String> last=new LinkedHashMap<>();
    private final HashMap<String,MarketIntelligence.Status> statuses=new HashMap<>();
    boolean observe(String key,MarketIntelligence.Decision d,long now){
        String signature=d.status.name()+"|"+d.candidate.candle+"|"+d.reason;
        if(signature.equals(last.get(key)))return false;
        MarketIntelligence.Status old=statuses.put(key,d.status);
        last.put(key,signature);
        if(last.size()>300){String first=last.keySet().iterator().next();last.remove(first);statuses.remove(first);}
        String action=old==MarketIntelligence.Status.READY&&d.status!=MarketIntelligence.Status.READY?"إلغاء الإشارة":d.status.label;
        append(new Entry(now,d.candidate.candle,key,action,d.reason,d.candidate.strength,d.candidate.risk));
        return true;
    }
    void event(String key,String action,String reason,int strength,int risk,long candle,long now){append(new Entry(now,candle,key,action,reason,strength,risk));}
    void append(Entry e){entries.add(e);while(entries.size()>LIMIT)entries.remove(0);}
}
