package com.smarttraderai.app;

import java.util.*;

/** Closed-candle epochs: counts refer to this epoch, never to old cached data. */
final class ScanCycle {
    static final class Snapshot {
        final long candle; final int total,current,attempted,failed;
        Snapshot(long c,int n,int ok,int a,int f){candle=c;total=n;current=ok;attempted=a;failed=f;}
        boolean complete(){return total>0&&current==total;}
    }
    private long epoch=-1;
    private Set<String> universe=new HashSet<>(), ready=new HashSet<>(), attempted=new HashSet<>(),failed=new HashSet<>();
    private Snapshot previous,completed;
    synchronized void observe(long candle,Set<String> keys,Set<String> current){
        if(candle<epoch)return;
        if(candle!=epoch){
            if(epoch>=0)previous=snapshot();
            epoch=candle;ready.clear();attempted.clear();failed.clear();
        }
        universe=new HashSet<>(keys);ready=new HashSet<>(current);ready.retainAll(universe);
        attempted.retainAll(universe);failed.retainAll(universe);attempted.addAll(ready);failed.removeAll(ready);
        remember();
    }
    synchronized void finish(long candle,String key,boolean success){
        if(candle!=epoch||!universe.contains(key))return;
        attempted.add(key);if(success){ready.add(key);failed.remove(key);}else if(!ready.contains(key))failed.add(key);
        remember();
    }
    private void remember(){Snapshot s=snapshot();if(s.complete())completed=s;}
    synchronized Snapshot snapshot(){return new Snapshot(epoch,universe.size(),ready.size(),attempted.size(),failed.size());}
    synchronized Snapshot previous(){return previous;}
    synchronized Snapshot completed(){return completed;}
}
