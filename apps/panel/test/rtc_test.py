"""Talk page test (assets/rtc.html) in headless Chromium with a fake microphone: two pages call each other like two
panels (offer → answer → connected), mute, and the door-station offer (send+receive audio, receive video).
    python3 apps/panel/test/rtc_test.py apps/panel/assets/rtc.html      (needs: pip install playwright; playwright install chromium)
The page is served as https://ajpanel.invalid/ exactly like the app does (a secure origin is needed for the microphone)."""
import asyncio, sys
from playwright.async_api import async_playwright
HTML = open(sys.argv[1]).read()
async def main():
    async with async_playwright() as p:
        b = await p.chromium.launch(args=["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"])
        ctx = await b.new_context()
        await ctx.route("https://ajpanel.invalid/**", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
        await ctx.grant_permissions(["microphone"], origin="https://ajpanel.invalid")
        got = {}
        async def setup(name):
            page = await ctx.new_page()
            await page.expose_function("_cb", lambda kind, val: got.setdefault(name + ":" + kind, []).append(val))
            await page.add_init_script("window.AJ={offer:s=>_cb('offer',s),answer:s=>_cb('answer',s),state:s=>_cb('state',s),log:s=>_cb('log',s)};")
            await page.goto("https://ajpanel.invalid/")
            return page
        pa = await setup("A"); pb = await setup("B")
        async def wait(k, n=80):
            for _ in range(n):
                if got.get(k): return got[k][0]
                await asyncio.sleep(0.1)
        await pa.evaluate("offer('[]', false)")
        offer = await wait("A:offer")
        print("A offer: audio m-line", "m=audio" in offer, "| sendrecv", "a=sendrecv" in offer, "| candidates", offer.count("a=candidate"))
        await pb.evaluate("([i,s]) => answerOffer(i, s)", ["[]", offer])
        ans = await wait("B:answer")
        print("B answer ok:", ans.startswith("v="), "| candidates", ans.count("a=candidate"))
        await pa.evaluate("s => remoteAnswer(s)", ans)
        for _ in range(80):
            if any(s in ("connected","completed") for s in got.get("A:state", [])) and any(s in ("connected","completed") for s in got.get("B:state", [])): break
            await asyncio.sleep(0.1)
        print("A states:", got.get("A:state"), "| B states:", got.get("B:state"))
        await pa.evaluate("mute(true)")
        muted = await pa.evaluate("local && local.getAudioTracks().every(t => !t.enabled)")
        print("mute works:", muted)
        await pa.evaluate("hang()"); await pb.evaluate("hang()")
        print("logs:", got.get("A:log"), got.get("B:log"))
        # door style: offer with video receive
        pc = await ctx.new_page(); await pc.expose_function("_cb", lambda k, v: got.setdefault("C:" + k, []).append(v))
        await pc.add_init_script("window.AJ={offer:s=>_cb('offer',s),answer:s=>_cb('answer',s),state:s=>_cb('state',s),log:s=>_cb('log',s)};")
        await pc.goto("https://ajpanel.invalid/"); await pc.evaluate("offer('[]', true)")
        o2 = await wait("C:offer")
        print("door offer: audio sendrecv + video recvonly:", "m=audio" in o2 and "m=video" in o2 and "a=recvonly" in o2)
        await b.close()
asyncio.run(main())
