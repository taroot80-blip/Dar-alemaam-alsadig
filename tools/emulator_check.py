"""Installs the shrunk release on an emulator, solves the built-in example inside the app,
compares the result with the known one, saves the PDF through the app, and fails on any crash."""
import json, os, re, subprocess, sys, time, urllib.request
import websocket  # pip install websocket-client

PKG = "org.daralemaam.mawarith"
EXPECTED = ["١٨٠٬٠٠٠", "١٥٨٬٠٠٠", "١٠٬٥٩٣٫٧٥", "٢٧٬٨٣٩٫٢٨٦", "٣٥٬٠٥٤٫٨٤٧", "١٦٬٩٠٢٫٤٢٣"]
os.makedirs("emu", exist_ok=True)

def adb(*a):
    return subprocess.run(["adb", *a], capture_output=True, text=True, errors="replace", timeout=240).stdout

def shot(name):
    with open(f"emu/{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)

def start():
    adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity")

print(adb("install", "-r", sys.argv[1]))
adb("logcat", "-c")
start(); time.sleep(20); shot("1-open")

checks = {}
pid = adb("shell", "pidof", PKG).strip()
checks["running"] = bool(pid)
print("sockets", re.findall(r"@(webview\S+)", adb("shell", "cat", "/proc/net/unix")))
adb("forward", "tcp:9333", f"localabstract:webview_devtools_remote_{pid}")
pages = json.load(urllib.request.urlopen("http://127.0.0.1:9333/json"))
page = next(p for p in pages if "index.html" in p["url"])
ws = websocket.create_connection(page["webSocketDebuggerUrl"], suppress_origin=True, timeout=120)
n = 0
def js(expr):
    global n; n += 1
    ws.send(json.dumps({"id": n, "method": "Runtime.evaluate", "params": {"expression": expr, "returnByValue": True, "awaitPromise": True}}))
    while True:
        r = json.loads(ws.recv())
        if r.get("id") == n:
            return r["result"]["result"].get("value")

checks["bridge"] = js("typeof AndroidApp.savePdf + typeof AndroidApp.success + typeof AndroidApp.adBreak + typeof AndroidApp.copy + typeof AndroidApp.privacy") == "function" * 5
checks["privacy call"] = js("AndroidApp.privacyNeeded()") in (True, False)
js("document.querySelector('#example').click()"); time.sleep(3)
js("document.querySelector('#calc').click()"); time.sleep(8); shot("2-result")
text = js("document.querySelector('#result').innerText") or ""
checks["result"] = all(x in text for x in EXPECTED)
checks["copy"] = js("(()=>{try{AndroidApp.copy('test');return true}catch(e){return String(e)}})()") is True
js("document.querySelector('#pdfBtn').click()"); time.sleep(25)
message = js("document.querySelector('#pdfMsg').textContent"); shot("3-pdf")
files = adb("shell", "ls", "-la", "/sdcard/Download"); print("pdf:", message, "\n", files)
checks["pdf"] = ".pdf" in files.lower()
start(); time.sleep(3)
adb("shell", "monkey", "-p", PKG, "--pct-syskeys", "0", "--throttle", "150", "-s", "7", "400")
time.sleep(3); shot("4-monkey")
log = adb("logcat", "-d")
with open("emu/logcat.txt", "w") as f: f.write(log)
mine = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or (PKG in l and re.search(r"NoSuchMethod|NoClassDef|ClassNotFound|VerifyError", l))]
checks["no crash"] = not mine
print("CHECKS", checks, mine[:5])
sys.exit(0 if all(checks.values()) else 1)
