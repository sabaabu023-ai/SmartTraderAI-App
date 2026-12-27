package com.smarttraderai.app;
import java.util.*;

public final class Indicators {
    public static final long INTERVAL=900000L;
    public static final class Candle {
        final long time; final double open,high,low,close;
        Candle(long t,double o,double h,double l,double c){time=t;open=o;high=h;low=l;close=c;}
    }
    final double rsi,macd,signal,fast,slow,atr;
    final long candle;
    private Indicators(double r,double m,double s,double f,double sl,double a,long c){
        rsi=r;macd=m;signal=s;fast=f;slow=sl;atr=a;candle=c;
    }
    static double[] ema(double[] x,int n){
        double[] out=new double[x.length]; out[0]=x[0]; double k=2.0/(n+1);
        for(int i=1;i<x.length;i++)out[i]=k*x[i]+(1-k)*out[i-1];return out;
    }
    static Indicators calculate(List<Candle> input,long now) {
        ArrayList<Candle> c=new ArrayList<>();
        for(Candle x:input) if(x.time+INTERVAL<=now && PaperEngine.positive(x.close)) c.add(x);
        int n=c.size(); if(n<60) return null;
        for(int i=1;i<n;i++)if(c.get(i).time-c.get(i-1).time!=INTERVAL)return null;
        double[] p=new double[n],m=new double[n];
        for(int i=0;i<n;i++)p[i]=c.get(i).close;
        double[] e12=ema(p,12), e26=ema(p,26), e20=ema(p,20),e50=ema(p,50);
        for(int i=0;i<n;i++)m[i]=e12[i]-e26[i];
        double[] sig=ema(m,9);
        double gain=0,loss=0,atr=0;
        for(int i=1;i<n;i++){
            double d=p[i]-p[i-1],g=Math.max(d,0),l=Math.max(-d,0);
            Candle x=c.get(i);
            double tr=Math.max(x.high-x.low,Math.max(Math.abs(x.high-p[i-1]),Math.abs(x.low-p[i-1])));
            if(i<=14){gain+=g/14;loss+=l/14;atr+=tr/14;}
            else {gain=(13*gain+g)/14;loss=(13*loss+l)/14;atr=(13*atr+tr)/14;}
        }
        double rsi=loss==0?(gain==0?50:100):100-100/(1+gain/loss);
        return new Indicators(rsi,m[n-1],sig[n-1],e20[n-1],e50[n-1],atr,c.get(n-1).time);
    }
    boolean fresh(long now){return now>=candle+INTERVAL&&now<candle+2*INTERVAL+60000;}
    int direction(){
        if(fast>slow&&macd>signal&&rsi>=45&&rsi<=68)return 1;
        if(fast<slow&&macd<signal&&rsi>=32&&rsi<=55)return -1;
        return 0;
    }
}
