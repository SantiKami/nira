"""Leaves the app in the middle of a download, five ways, and checks that the whole file still arrives.
leave.py app.apk   (emulator on port 5572; the app is reinstalled)"""
import subprocess, sys, time, threading, re, http.server
CLIP = open('app/src/androidTest/assets/clip.mp4', 'rb').read()
RATE = 45_000
asked = []
class Slow(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_HEAD(self): self.do_GET(False)
    def do_GET(self, body=True):
        r = re.match(r'bytes=(\d+)-(\d*)', self.headers.get('Range') or '')
        a = int(r[1]) if r else 0; b = int(r[2]) + 1 if r and r[2] else len(CLIP); b = min(b, len(CLIP))
        asked.append((self.path, a)); self.send_response(206 if r else 200)
        self.send_header('Content-Type', 'video/mp4'); self.send_header('Accept-Ranges', 'bytes'); self.send_header('Content-Length', str(b - a))
        if r: self.send_header('Content-Range', f'bytes {a}-{b-1}/{len(CLIP)}')
        self.end_headers()
        try:
            while body and a < b: self.wfile.write(CLIP[a:min(b, a + RATE // 10)]); a += RATE // 10; time.sleep(.1)
        except OSError: pass
srv = http.server.ThreadingHTTPServer(('127.0.0.1', 8791), Slow); threading.Thread(target=srv.serve_forever, daemon=True).start()
P = 'app.nira.browser'
def sh(c): return subprocess.run(['adb', '-s', 'emulator-5572', 'shell', c], capture_output=True, timeout=60).stdout.decode('utf8', 'replace').strip()
def tool(*a): return subprocess.run([sys.executable, 'scripts/phone.py', '5572', *a], capture_output=True, timeout=120).stdout.decode('utf8', 'replace')
def start(name):
    sh('input keyevent 224; wm dismiss-keyguard'); print(tool('share', f'http://10.0.2.2:8791/{name}.mp4', ';', 'wait', 'Save video', '60', ';', 'tap', 'Save video').strip()); time.sleep(4)
def size(name): return sum(int(x) for x in sh(f'stat -c %s /sdcard/Movies/Nira/{name}*.mp4 2>/dev/null').split())
def done(name, secs=90):
    t = time.time()
    while time.time() - t < secs:
        if size(name) >= len(CLIP) and not held(): return True
        time.sleep(2)
    return False
def held(): return 'LOCK' in sh('dumpsys power | grep "WAKE_LOCK.*nira:download"')
def home(): sh('input keyevent 3')
def screen_off(): home(); sh('input keyevent 223; dumpsys battery unplug; dumpsys deviceidle force-idle')
def swipe(): sh('input keyevent 187'); time.sleep(2); sh('input swipe 540 1100 540 100 150'); time.sleep(2); sh('input keyevent 3')
def offline(): home(); sh('cmd connectivity airplane-mode enable'); time.sleep(45); sh('cmd connectivity airplane-mode disable')
def killed(): home(); time.sleep(1); sh(f'kill -9 $(pidof {P})'); time.sleep(6); print('   alive after kill:', bool(sh(f'pidof {P}'))); sh(f'am start -n {P}/.MainActivity')
subprocess.run(['adb', '-s', 'emulator-5572', 'root'], capture_output=True); time.sleep(3)
sh(f'pm uninstall {P}'); subprocess.run(['adb', '-s', 'emulator-5572', 'install', sys.argv[1]], capture_output=True); sh(f'pm grant {P} android.permission.POST_NOTIFICATIONS; rm -f /sdcard/Movies/Nira/*')
bad = 0
for name, leave in (('home', home), ('screenoff', screen_off), ('swipe', swipe), ('offline', offline), ('killed', killed)):
    if len(sys.argv) > 2 and name not in sys.argv[2:]: continue
    start(name); early = size(name); lock = held(); t = time.time(); leave()
    tasks = sh(f'dumpsys activity recents | grep -c "Recent #.*{P}"')
    ok = lock and done(name, 90); sh('dumpsys deviceidle unforce; dumpsys battery reset')
    bad += not (ok and not early)
    print(f"{'ok  ' if ok and not early else 'BAD '} {name}: unfinished when left={not early}, awake lock={lock}, in recents={tasks}, saved {size(name)} bytes after {time.time()-t:.0f} s, restarts at {[a for p, a in asked if name in p][2:]}", flush=True)
sys.exit(bad)
