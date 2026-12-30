package com.smarttraderai.app;
import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;
public class MarketParseTest {
 @Test public void miniTicker() throws Exception {
  long now=1700000000000L;
  JSONObject x=new JSONObject().put("s","BTCUSDT").put("c","110").put("o","100").put("q","100000").put("E",now);
  MarketFeed.Quote q=MarketFeed.parse("SPOT",x,true,123,now);
  assertNotNull(q);assertEquals(10,q.change,1e-8);assertEquals(110,q.price,1e-8);
  x.put("E",now+6000);assertNull(MarketFeed.parse("SPOT",x,true,123,now));
  x.put("E",now-180000);assertNull(MarketFeed.parse("SPOT",x,true,123,now));
 }
 @Test public void restAndFutures() throws Exception {
  long now=1700000000000L;
  JSONObject x=new JSONObject().put("symbol","ETHUSDT").put("lastPrice","2000").put("priceChangePercent","-3.5").put("quoteVolume","5000").put("closeTime",now);
  assertEquals(-3.5,MarketFeed.parse("FUTURES",x,false,100,now).change,0);
  x.put("closeTime",now-180000);assertNull(MarketFeed.parse("FUTURES",x,false,100,now));x.put("closeTime",now);
  JSONObject mini=new JSONObject().put("symbol","BTCUSDT").put("lastPrice","110").put("openPrice","100").put("quoteVolume","5000").put("closeTime",now);
  assertEquals(10, MarketFeed.parse("SPOT",mini,false,100,now).change,1e-8);
  x.put("lastPrice","0");assertNull(MarketFeed.parse("FUTURES",x,false,100,now));
  JSONObject y=new JSONObject().put("s","ETHUSDT").put("c","2000").put("P","2.5").put("q","2000").put("E",now);
  assertEquals(2.5,MarketFeed.parse("FUTURES",y,true,100,now).change,0);
 }
}
