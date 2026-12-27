package com.smarttraderai.app;
import java.util.*;

public final class Indicators {
    public static final long INTERVAL=900000L;
    static long interval(String frame){
        switch(frame){case "1m":return 60000;case "5m":return 300000;case "15m":return INTERVAL;case "30m":return 1800000;case "1h":return 3600000;case "4h":return 14400000;case "1d":return 86400000;default:throw new IllegalArgumentException("interval");}
    }
    public static final class Candle {
        final long time; final double open,high,low,close,volume;
        Candle(long t,double o,double h,double l,double c){this(t,o,h,l,c,Double.NaN);}
        Candle(long t,double o,double h,double l,double c,double v){time=t;open=o;high=h;low=l;close=c;volume=v;}
    }
    final double rsi,macd,signal,fast,slow,atr,ema9,ema21,ema200,close,volumeRatio,support,resistance,bollLow,bollHigh,vwap,adx;
    final long candle,period;
    final int sampleCount;
    final SmartSignal assessment;
    private Indicators(double r,double m,double s,double f,double sl,double a,double e9,double e21,double e200,double close,double vr,double support,double resistance,double bl,double bh,double vwap,double adx,long c,long period,int count){
        rsi=r;macd=m;signal=s;fast=f;slow=sl;atr=a;ema9=e9;ema21=e21;ema200=e200;this.close=close;volumeRatio=vr;this.support=support;this.resistance=resistance;bollLow=bl;bollHigh=bh;this.vwap=vwap;this.adx=adx;candle=c;this.period=period;sampleCount=count;assessment=SmartSignal.calculate(this);
    }
    static double[] ema(double[] x,int n){
        double[] out=new double[x.length]; out[0]=x[0]; double k=2.0/(n+1);
        for(int i=1;i<x.length;i++)out[i]=k*x[i]+(1-k)*out[i-1];return out;
    }
    static Indicators calculate(List<Candle> input,long now){return calculate(input,now,INTERVAL);}
    static Indicators calculate(List<Candle> input,long now,long period) {
        if(period<=0)return null;
        ArrayList<Candle> c=new ArrayList<>();
        for(Candle x:input) if(x.time<=now-period){
            if(!PaperEngine.positive(x.open)||!PaperEngine.positive(x.high)||!PaperEngine.positive(x.low)||!PaperEngine.positive(x.close)||x.high<Math.max(x.open,x.close)||x.low>Math.min(x.open,x.close))return null;
            c.add(x);
        }
        int n=c.size(); if(n<60) return null;
        for(int i=1;i<n;i++)if(c.get(i).time-c.get(i-1).time!=period)return null;
        double[] p=new double[n],m=new double[n];
        for(int i=0;i<n;i++)p[i]=c.get(i).close;
        double[] e12=ema(p,12), e26=ema(p,26), e20=ema(p,20), e50=ema(p,50), e9=ema(p,9), e21=ema(p,21);
        for(int i=0;i<n;i++)m[i]=e12[i]-e26[i];
        double[] sig=ema(m,9);
        double gain=0,loss=0,atr=0,plusDM=0,minusDM=0,adx=0,dxSum=0;
        int dxCount=0;
        for(int i=1;i<n;i++){
            double d=p[i]-p[i-1],g=Math.max(d,0),l=Math.max(-d,0);
            Candle x=c.get(i),prev=c.get(i-1);
            double tr=Math.max(x.high-x.low,Math.max(Math.abs(x.high-p[i-1]),Math.abs(x.low-p[i-1])));
            double up=x.high-prev.high,down=prev.low-x.low;
            double pd=up>down&&up>0?up:0,md=down>up&&down>0?down:0;
            if(i<=14){gain+=g/14;loss+=l/14;atr+=tr/14;plusDM+=pd/14;minusDM+=md/14;}
            else {gain=(13*gain+g)/14;loss=(13*loss+l)/14;atr=(13*atr+tr)/14;plusDM=(13*plusDM+pd)/14;minusDM=(13*minusDM+md)/14;}
            if(i>=14){double sum=plusDM+minusDM;double dx=sum>0?100*Math.abs(plusDM-minusDM)/sum:0;
                if(dxCount<14){dxSum+=dx;dxCount++;if(dxCount==14)adx=dxSum/14;}
                else adx=(13*adx+dx)/14;
            }
        }
        double rsi=loss==0?(gain==0?50:100):100-100/(1+gain/loss);
        double support=Double.MAX_VALUE,resistance=0,avg=0,volSum=0,weighted=0,priorVol=0;boolean volumeValid=true;
        // Bollinger and rolling VWAP of last 20 closed bars; support/resistance of 20 prior bars.
        for(int i=n-21;i<n;i++){
            Candle x=c.get(i);
            if(i<n-1){support=Math.min(support,x.low);resistance=Math.max(resistance,x.high);if(Double.isFinite(x.volume)&&x.volume>=0)priorVol+=x.volume;else volumeValid=false;}
            if(i>=n-20){
                avg+=x.close/20;
                if(Double.isFinite(x.volume)&&x.volume>=0){volSum+=x.volume;weighted+=(x.high+x.low+x.close)/3*x.volume;}else volumeValid=false;
            }
        }
        double variance=0;for(int i=n-20;i<n;i++)variance+=Math.pow(p[i]-avg,2)/20;
        double std=Math.sqrt(variance),lastVol=c.get(n-1).volume;
        double vr=volumeValid&&priorVol>0?lastVol/(priorVol/20):Double.NaN;
        return new Indicators(rsi,m[n-1],sig[n-1],e20[n-1],e50[n-1],atr,e9[n-1],e21[n-1],n>=200?ema(p,200)[n-1]:Double.NaN,p[n-1],vr,support,resistance,avg-2*std,avg+2*std,volumeValid&&volSum>0?weighted/volSum:Double.NaN,dxCount>=14?adx:Double.NaN,c.get(n-1).time,period,n);
    }
    boolean fresh(long now){return now>=candle+period&&now<candle+2*period+Math.min(60000,period/4);}
    int direction(){return SmartSignal.evaluate(this).direction;}
}
