"""Drive one emulator by what is on screen: phone.py PORT cmd [args] ; cmd ...
tap TEXT|#tag, wait TEXT SECONDS, shot NAME, text STRING, key CODE, open URL, share URL, start, sleep N, sh COMMAND"""
import subprocess, sys, re, time, xml.etree.ElementTree as ET
port=sys.argv[1]
def adb(*a,**k): return subprocess.run(['adb','-s',f'emulator-{port}',*a],capture_output=True,timeout=60,**k).stdout
def nodes():
    raw=b''
    for _ in range(4):
        adb('shell','uiautomator dump /sdcard/u.xml'); raw=adb('exec-out','cat /sdcard/u.xml')
        try: return list(ET.fromstring(raw.decode('utf8')).iter('node'))
        except ET.ParseError: time.sleep(1)
    return []
def find(q):
    ns=nodes()
    for exact in (True,False):
        for n in ns:
            vals=[n.get('resource-id','')] if q[0]=='#' else [n.get('text',''),n.get('content-desc','')]
            w=q.lstrip('#')
            if any(v==w if exact else w in v for v in vals):
                x=list(map(int,re.findall(r'\d+',n.get('bounds')))); return (x[0]+x[2])//2,(x[1]+x[3])//2
def main():
    sys.stdout.reconfigure(encoding='utf8')
    cmds=[[]]
    for a in sys.argv[2:]:
        if a==';': cmds.append([])
        else: cmds[-1].append(a)
    for c,*r in cmds:
        if c=='tap':
            p=find(r[0]); print('tap',r[0],p) if not p else adb('shell',f'input tap {p[0]} {p[1]}'); time.sleep(1)
        elif c=='wait':
            end=time.time()+float(r[1]); ok=None
            while time.time()<end and not (ok:=find(r[0])): time.sleep(1)
            print('wait',r[0],'ok' if ok else 'TIMEOUT')
        elif c=='shot': open(f'tools/shots/{r[0]}.png','wb').write(adb('exec-out','screencap -p'))
        elif c=='text': adb('shell',f"input text '{r[0]}'")
        elif c=='key': adb('shell',f'input keyevent {r[0]}'); time.sleep(1)
        elif c=='open': adb('shell',f"am start -a android.intent.action.VIEW -d '{r[0]}' app.nira.browser")
        elif c=='share': adb('shell',f"am start -n app.nira.browser/.MainActivity -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT '{r[0]}'")
        elif c=='start': adb('shell','am start -n app.nira.browser/.MainActivity')
        elif c=='sleep': time.sleep(float(r[0]))
        elif c=='sh': print(adb('shell',r[0]).decode('utf8','replace').strip())
main()
