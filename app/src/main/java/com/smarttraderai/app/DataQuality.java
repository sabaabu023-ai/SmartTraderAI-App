package com.smarttraderai.app;

import java.util.*;
import java.net.*;
import java.io.*;

/** Pure data-quality rules shared by live requests and tests. */
final class DataQuality {
    static boolean plausibleEvent(long event,long now){
        return event>0&&event<=now+MarketIntelligence.CLOCK_TOLERANCE&&event>=now-120000;
    }
    static boolean candle(Indicators.Candle c,long close,long period,long previous){
        return period>0&&c.time>0&&c.time%period==0&&close==c.time+period-1
            &&(previous==0||c.time==previous+period)&&BacktestHistory.valid(c,c.time);
    }
    static String failure(Exception e){
        if(e instanceof SocketTimeoutException||e instanceof InterruptedIOException)return "مهلة الاتصال";
        if(e instanceof UnknownHostException||e instanceof ConnectException)return "الشبكة";
        String m=e.getMessage()==null?"":e.getMessage();
        if(m.contains("HTTP 429")||m.contains("HTTP 418")||m.contains("حد الطلبات"))return "حد الطلبات";
        if(m.contains("HTTP 403")||m.contains("HTTP 451"))return "قيود الوصول";
        if(m.contains("HTTP "))return "استجابة الخادم";
        return "بيانات / اتصال";
    }
    static long nextBulkDelay(boolean stream,int fresh,int total,int failures){
        if(failures>0)return Math.min(120000,15000L<<Math.min(3,failures));
        return stream&&total>0&&fresh>=total*.60?45000:20000;
    }
    static long reconnectDelay(int failures){\n        int n=Math.max(1,Math.min(7,failures));\n        return Math.min(120000L,2000L<<(n-1));\n    }\n    static boolean needsPriority(boolean fresh,long age,long sinceAttempt){
        return (!fresh||age>=10000)&&sinceAttempt>=5000;
    }
}
