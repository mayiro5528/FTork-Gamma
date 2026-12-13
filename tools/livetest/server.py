import asyncio, json, sys, websockets
from urllib.parse import urlparse, parse_qs

SCRIPT = {  # chunk index -> what speaker says. (lang, source pieces, translations by target)
  10: ("vi-VN", ["Xin ", "chào anh, "], {"ko": ["안녕하세요, ", "형님"]}),
  15: ("vi-VN", ["hôm nay ", "trời đẹp quá."], {"ko": ["오늘 ", "날씨 정말 좋네요."]}),
  45: ("ko-KR", ["감사합니다 ", "정말로"], {"vi": ["Cảm ơn ", "thật sự"]}),
  70: ("vi-VN", ["Anh ", "đi đâu ", "vậy?"], {"ko": ["어디 ", "가세요?"]}),
}
conn_no = 0

async def handler(ws):
    global conn_no
    conn_no += 1; me = conn_no
    q = parse_qs(urlparse(ws.request.path).query); scen = q.get("key", ["normal"])[0]
    setup = json.loads(await ws.recv())["setup"]
    model = setup["model"]; target = setup["generationConfig"]["translationConfig"]["targetLanguageCode"]
    print(f"[srv] conn{me} scen={scen} model={model} target={target}", flush=True)
    if scen == "badkey":
        await ws.close(1008, "API key not valid. Please pass a valid API key."); return
    if scen == "badmodel" and "bad" in model:
        await ws.close(1008, f"{model} is not found for API version v1beta"); return
    await asyncio.sleep(0.3)
    await ws.send(json.dumps({"setupComplete": {}}))
    n = 0; delay = 100 if scen == "stall" else 0
    pending = []
    try:
        async for msg in ws:
            m = json.loads(msg)
            if m.get("realtimeInput", {}).get("audioStreamEnd"): print(f"[srv] conn{me} audioStreamEnd", flush=True); continue
            n += 1
            if scen == "dropalways" and n == 5: print(f"[srv] conn{me} drop", flush=True); ws.transport.abort(); return
            if scen == "drop" and me == 1 and n == 25: print(f"[srv] conn{me} drop", flush=True); ws.transport.abort(); return
            if scen == "goaway" and me == 1 and n == 30:
                await ws.send(json.dumps({"goAway": {"timeLeft": "5s"}}))
            if scen == "goaway" and me == 1 and n == 80:
                await ws.close(1008, "session ended"); return
            # global clock: chunk count of first connection continues
            k = n
            if scen == "goaway" and me > 1: k = n + 31
            if scen == "drop" and me > 1: k = n + 25
            if k in SCRIPT:
                lang, src, outs = SCRIPT[k]
                for i, p in enumerate(src): pending.append((k + i, {"serverContent": {"inputTranscription": {"text": p, "languageCode": lang}}}))
                for i, p in enumerate(outs.get(target, [])): pending.append((k + 2 + i + delay, {"serverContent": {"outputTranscription": {"text": p}}}))
            for item in [x for x in pending if x[0] <= k]:
                pending.remove(item); await ws.send(json.dumps(item[1]))
    except websockets.ConnectionClosed:
        pass
    print(f"[srv] conn{me} closed after {n} chunks", flush=True)

async def main():
    async with websockets.serve(handler, "127.0.0.1", 8765):
        await asyncio.Future()
asyncio.run(main())
