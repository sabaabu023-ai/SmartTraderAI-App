#!/usr/bin/env python3
"""Smart Trader AI Lite - paper trading only; Python standard library."""
import argparse
import json
import math
import time
from pathlib import Path
from urllib.request import urlopen, Request
from urllib.parse import urlencode
from urllib.error import HTTPError

MARKETS = {
    "SPOT": "https://data-api.binance.vision/api/v3/klines",
    "FUTURES": "https://fapi.binance.com/fapi/v1/klines",
}
SYMBOLS = ("BTCUSDT", "ETHUSDT", "SOLUSDT")
FEE = 0.001  # Simplified estimated fee, not an exact exchange quote.
STATE = Path.home() / "smarttrader_lite_state.json"

def ema(values, n):
    a = 2 / (n + 1)
    result = [values[0]]
    for x in values[1:]:
        result.append(a*x+(1-a)*result[-1])
    return result

def indicators(rows):
    closed = rows[:-1]
    if len(closed) < 50:
        raise ValueError("Not enough candle data")
    c = [float(r[4]) for r in closed]
    h = [float(r[2]) for r in closed]
    l = [float(r[3]) for r in closed]
    fast, slow = ema(c, 20), ema(c, 50)
    macd = [a-b for a,b in zip(ema(c,12),ema(c,26))]
    signal = ema(macd,9)
    changes = [b-a for a,b in zip(c,c[1:])]
    gains = [max(x,0) for x in changes]
    losses = [max(-x,0) for x in changes]
    avg_g = sum(gains[:14])/14
    avg_l = sum(losses[:14])/14
    for g,d in zip(gains[14:],losses[14:]):
        avg_g = (13*avg_g+g)/14
        avg_l = (13*avg_l+d)/14
    rsi = 100-100/(1+avg_g/avg_l) if avg_l else (100 if avg_g else 50)
    tr = [max(h[i]-l[i],abs(h[i]-c[i-1]),abs(l[i]-c[i-1])) for i in range(1,len(c))]
    atr = sum(tr[-14:])/14
    score = (1 if fast[-1]>slow[-1] else -1) + (1 if macd[-1]>signal[-1] else -1)
    if 45 <= rsi <= 68 or rsi < 30:
        score += 1
    elif rsi > 75:
        score -= 1
    direction = "BUY" if score >= 2 else "SELL" if score <= -2 else "HOLD"
    return direction, rsi, atr, float(rows[-1][4]), int(closed[-1][0])

def fetch(market, symbol):
    query = urlencode(dict(symbol=symbol, interval="15m", limit=120))
    with urlopen(Request(MARKETS[market]+"?"+query,headers={"User-Agent":"SmartTraderLite/1.0"}),timeout=15) as r:
        rows = json.load(r)
    if not isinstance(rows,list):
        raise ValueError("Unexpected exchange response")
    return rows

def fresh(balance):
    return {"cash":balance,"positions":{},"last":{},"trades":[],"pnl":0.0}

def cycle(state, key, signal, atr, price, candle):
    if not math.isfinite(price) or price<=0 or not math.isfinite(atr) or atr<0:
        raise ValueError("Invalid price or volatility")
    positions=state["positions"]
    p=positions.get(key)
    if p:
        side=p["side"]
        stop=(price<=p["stop"] if side==1 else price>=p["stop"])
        target=(price>=p["target"] if side==1 else price<=p["target"])
        reverse=(signal=="SELL" if side==1 else signal=="BUY")
        if stop or target or reverse:
            gross=(price-p["entry"])*p["qty"]*side
            exit_fee=price*p["qty"]*FEE
            net=gross-p["fee"]-exit_fee
            state["cash"]+=p["margin"]+gross-exit_fee
            state["pnl"]+=net
            state["trades"].append({"market":key,"pnl":net,"exit":price,"time":int(time.time())})
            state["trades"]=state["trades"][-1000:]
            del positions[key]
            state["last"][key]=candle
            return f"CLOSE paper | P/L {net:+.2f} USDT"
        return "OPEN paper"
    if state["last"].get(key)==candle:
        return "WAIT new candle"
    state["last"][key]=candle
    if signal=="HOLD" or (key.startswith("SPOT:") and signal=="SELL") or len(positions)>=3:
        return "WAIT"
    cash=max(0,state["cash"])
    distance=max(1.5*atr,price*0.003)
    qty=min(cash*0.01/distance,cash*0.1/price)
    margin=qty*price
    fee=margin*FEE
    if margin<5 or margin+fee>cash:
        return "WAIT balance"
    side=1 if signal=="BUY" else -1
    state["cash"]-=margin+fee
    positions[key]=dict(side=side,entry=price,qty=qty,margin=margin,fee=fee,
                        stop=price-side*distance,target=price+side*2*distance)
    return "OPEN paper "+("LONG" if side==1 else "SHORT")

def save(state):
    tmp=STATE.with_suffix(".tmp")
    tmp.write_text(json.dumps(state,indent=2),encoding="utf-8")
    tmp.replace(STATE)

def self_test():
    rows=[[i*900000,100+i/10,101+i/10,99+i/10,100+i/10,10] for i in range(120)]
    sig,rsi,atr,price,candle=indicators(rows)
    assert sig in ("BUY","SELL","HOLD") and 0<=rsi<=100 and atr>0 and price>0
    s=fresh(1000.0)
    assert cycle(s,"SPOT:BTCUSDT","BUY",1,100,1).startswith("OPEN")
    assert s["cash"]<1000
    assert cycle(s,"SPOT:BTCUSDT","SELL",1,103,2).startswith("CLOSE")
    assert s["pnl"]>0 and not s["positions"]
    assert cycle(s,"FUTURES:BTCUSDT","SELL",1,100,3).startswith("OPEN")
    assert cycle(s,"FUTURES:BTCUSDT","BUY",1,98,4).startswith("CLOSE")
    assert abs(s["cash"]-1000-s["pnl"])<1e-8
    print("SELF TEST OK - indicators and simulated long/short orders")

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("--test",action="store_true",help="Offline tests")
    parser.add_argument("--once",action="store_true",help="Scan one time")
    parser.add_argument("--balance",type=float,default=1000,help="Initial virtual balance only")
    a=parser.parse_args()
    if a.test:
        self_test()
        return
    if not math.isfinite(a.balance) or a.balance<=0:
        parser.error("Virtual balance must be positive")
    state=json.loads(STATE.read_text()) if STATE.exists() else fresh(a.balance)
    print("Smart Trader AI Lite | PAPER ONLY | Spot + Futures 1x",flush=True)
    print("No API keys, deposits, or real orders. Ctrl+C to stop.",flush=True)
    while True:
        ok=0
        for market in MARKETS:
            for symbol in SYMBOLS:
                key=f"{market}:{symbol}"
                try:
                    sig,rsi,atr,price,candle=indicators(fetch(market,symbol))
                    action=cycle(state,key,sig,atr,price,candle)
                    save(state)
                    ok+=1
                    print(f"{key} | {price:.5f} | RSI {rsi:.1f} | {sig} | {action}",flush=True)
                except HTTPError as e:
                    print(f"{key} | HTTP {e.code}: data unavailable",flush=True)
                except (OSError,ValueError,TypeError,KeyError,IndexError) as e:
                    print(f"{key} | ERROR: {e}",flush=True)
        print(f"Data OK: {ok}/6 | Free virtual cash: {state['cash']:.2f} USDT | Realized P/L: {state['pnl']:+.2f} | Positions: {len(state['positions'])}",flush=True)
        if a.once:
            return
        time.sleep(300)

if __name__=="__main__":
    try:
        main()
    except KeyboardInterrupt:
        print("\nStopped safely.")
