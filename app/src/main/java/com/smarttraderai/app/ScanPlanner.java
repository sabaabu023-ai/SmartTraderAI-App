package com.smarttraderai.app;
import java.util.*;

/** Per-market bounded scheduler. Uses monotonic time, fair oldest-attempt ordering and per-pair retry. */
final class ScanPlanner {
    enum Result { WAITING, LOADING, COMPLETE, STALE, INSUFFICIENT, ERROR }
    static final class Choice {
        final String key; final boolean current; final double volume;
        Choice(String key,boolean current,double volume){this.key=key;this.current=current;this.volume=Double.isFinite(volume)?Math.max(0,volume):0;}
    }
    static final class Claim {
        final String key; final long id;
        Claim(String key,long id){this.key=key;this.id=id;}
    }
    private static final class Entry {
        long last=-1,next,token; int failures; Result result=Result.WAITING;
    }
    private final Map<String,Entry> state=new HashMap<>();
    private long sequence,lastStart=-10000,nextProbe;
    private int active;
    synchronized boolean canReserve(long now,boolean eco){
        return active<(eco?1:2)&&now>=nextProbe&&now-lastStart>=(eco?4000:900);
    }
    synchronized Claim reserve(Collection<Choice> choices,long now,boolean eco){
        if(!canReserve(now,eco))return null;
        Choice best=null;long oldest=Long.MAX_VALUE;
        for(Choice c:choices){
            if(c.current)continue;
            Entry e=state.get(c.key);
            if(e!=null&&(e.token!=0||now<e.next))continue;
            long last=e==null?-1:e.last;
            if(best==null||last<oldest||last==oldest&&(c.volume>best.volume||c.volume==best.volume&&c.key.compareTo(best.key)<0)){best=c;oldest=last;}
        }
        if(best==null){nextProbe=now+1000;return null;}
        Entry e=state.computeIfAbsent(best.key,k->new Entry());
        e.last=now;e.token=++sequence;e.result=Result.LOADING;lastStart=now;active++;
        return new Claim(best.key,e.token);
    }
    synchronized void finish(Claim claim,Result result,long now){
        Entry e=state.get(claim.key);
        if(e==null||e.token!=claim.id)return; // completion from a cancelled/old generation
        e.token=0;active=Math.max(0,active-1);e.result=result;
        if(result==Result.ERROR){e.failures=Math.min(6,e.failures+1);e.next=now+Math.min(120000,5000L<<(e.failures-1));}
        else{e.failures=0;e.next=now+(result==Result.INSUFFICIENT?180000:result==Result.STALE?8000:1000);}
    }
    synchronized void cancel(){for(Entry e:state.values())if(e.token!=0){e.token=0;e.result=Result.WAITING;e.next=0;}active=0;nextProbe=0;}
    synchronized void retain(Set<String> keys){
        Iterator<Map.Entry<String,Entry>> it=state.entrySet().iterator();
        while(it.hasNext()){Map.Entry<String,Entry> x=it.next();if(!keys.contains(x.getKey())){if(x.getValue().token!=0)active=Math.max(0,active-1);it.remove();}}
    }
    synchronized Result status(String key){Entry e=state.get(key);return e==null?Result.WAITING:e.result;}
    synchronized long last(String key){Entry e=state.get(key);return e==null?-1:e.last;}
    synchronized int active(){return active;}
}
