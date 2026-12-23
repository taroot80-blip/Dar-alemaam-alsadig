"""Installs the shrunk release, solves the built-in example, saves the PDF, and fails on any crash."""
import re, subprocess, sys, time, os
PKG = "org.daralemaam.mawarith"
os.makedirs("emu", exist_ok=True)
def adb(*a, **k): return subprocess.run(["adb", *a], capture_output=True, text=True, errors="replace", timeout=180, **k).stdout
def shot(n):
    with open(f"emu/{n}.png", "wb") as f: subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f)
def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/u.xml")
    x = adb("shell", "cat", "/sdcard/u.xml")
    return [(m[1] or m[2], [int(v) for v in re.findall(r"\d+", m[3])]) for m in re.finditer(r'text="([^"]*)".*?content-desc="([^"]*)".*?bounds="([^"]*)"', x)]
def tap(word, swipes=14):
    for _ in range(swipes):
        for t, b in nodes():
            if word in t and b[3] - b[1] > 20 and 250 < (b[1] + b[3]) // 2 < H - 200:
                adb("shell", "input", "tap", str((b[0] + b[2]) // 2), str((b[1] + b[3]) // 2)); print("tapped", t[:50]); time.sleep(3); return True
        adb("shell", "input", "swipe", str(W // 2), str(H * 3 // 4), str(W // 2), str(H * 2 // 5), "300"); time.sleep(1)
    print("NOT FOUND", word); return False
print(adb("install", "-r", sys.argv[1]))
W, H = [int(v) for v in re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]]
adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", PKG + "/.MainActivity"); time.sleep(15); shot("1-open")
steps = []
for i, w in enumerate(sys.argv[2:] or ["مثال", "احسب", "PDF"]):
    steps.append((w, tap(w))); shot(f"{i+2}-step"); open(f"emu/{i+2}-text.txt", "w").write("\n".join(t for t, _ in nodes() if t))
time.sleep(8); shot("9-end")
print("downloads:", adb("shell", "ls", "-la", "/sdcard/Download"))
adb("shell", "am", "start", "-n", PKG + "/.MainActivity"); time.sleep(3)
adb("shell", "monkey", "-p", PKG, "--pct-syskeys", "0", "--throttle", "150", "-s", "7", "400")
log = adb("logcat", "-d"); open("emu/logcat.txt", "w").write(log)
bad = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or "NoSuchMethod" in l and PKG in l or "ClassNotFoundException" in l and PKG in l]
print("steps", steps, "crashes", bad)
sys.exit(1 if any("FATAL" in l for l in bad) or not all(s for _, s in steps) else 0)
