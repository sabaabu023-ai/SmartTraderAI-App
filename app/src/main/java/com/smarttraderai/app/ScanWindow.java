package com.smarttraderai.app;
import java.util.*;

/** Incremental scanner uses only consecutive closed exchange candles; full refetch on a gap. */
final class ScanWindow {
    static final int LIMIT=120,DELTA=8;
    static boolean canRefresh(List<Indicators.Candle> prior,long now,long period){
        if(prior==null||prior.size()<60)return false;
        long latest=Math.floorDiv(now,period)*period-period,last=prior.get(prior.size()-1).time;
        return latest>=last&&latest-last<=(DELTA-2)*period;
    }
    static List<Indicators.Candle> merge(List<Indicators.Candle> prior,List<Indicators.Candle> newBars,long now,long period){
        if(newBars==null||newBars.isEmpty()||period<=0)return null;
        TreeMap<Long,Indicators.Candle> merged=new TreeMap<>();
        if(prior!=null)for(Indicators.Candle c:prior)if(c.time<=now-period)merged.put(c.time,c);
        boolean closed=false;
        for(Indicators.Candle c:newBars)if(c.time<=now-period){merged.put(c.time,c);closed=true;}
        if(!closed)return null;
        while(merged.size()>LIMIT)merged.pollFirstEntry();
        if(merged.size()<60)return null;
        ArrayList<Indicators.Candle> out=new ArrayList<>(merged.values());
        for(int i=1;i<out.size();i++)if(out.get(i).time-out.get(i-1).time!=period)return null;
        return Collections.unmodifiableList(out);
    }
}
