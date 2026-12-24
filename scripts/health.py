"""Is everything Nira leans on still there, and is any of it newer than what we build with?   python scripts/health.py
Changes nothing. Exit code 1 = something needs attention now."""
import json, re, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone

def read(p): return open(p, encoding='utf8').read()
def get(url):
    r = urllib.request.Request(url, headers={'User-Agent': 'health-check/1.0'})
    with urllib.request.urlopen(r, timeout=25) as f: return f.read()
def nums(v): return [int(x) for x in re.findall(r'\d+', v)]

gradle, cargo = read('app/build.gradle.kts'), read('native/Cargo.toml')
def dep(name): 
    v = re.search(re.escape(name) + r':([^"]+)"', gradle).group(1)
    return re.search(rf'val {v[1:]} = "([^"]+)"', gradle).group(1) if v.startswith('$') else v

def filter_list(url):
    size = len(get(url))
    return size > 1000, f'{size/1e6:.1f} MB', ''
def maven(base, name):
    group, art = name.split(':')
    xml = get(f"{base}/{group.replace('.', '/')}/{art}/maven-metadata.xml").decode()
    stable = [v for v in re.findall(r'<version>([^<]+)', xml) if re.fullmatch(r'[\d.]+', v)]
    return newer(dep(name), max(stable, key=nums))
def crate(name):
    have = re.search(name + r' = \{ version = "=?([^"]+)"', cargo).group(1)
    return newer(have, json.loads(get(f'https://crates.io/api/v1/crates/{name}'))['crate']['max_stable_version'])
def newer(have, new): return True, have, f'new version {new}' if nums(new) > nums(have) else ''
def ytdlp():
    r = json.loads(get('https://api.github.com/repos/yt-dlp/yt-dlp-nightly-builds/releases/latest'))
    age = (datetime.now(timezone.utc) - datetime.fromisoformat(r['published_at'].replace('Z', '+00:00'))).days
    return age < 45, f"{r['tag_name']}, {age} days old", ''

google, central = 'https://dl.google.com/dl/android/maven2', 'https://repo1.maven.org/maven2'
jobs = [(u.split('/')[-1], filter_list, u) for u in re.findall(r'"(https://\S+\.txt)"', read('app/src/main/java/app/nira/browser/shields/Shields.kt'))]
jobs += [('yt-dlp (updates itself)', ytdlp), ('adblock-rust', crate, 'adblock')]
jobs += [(n, maven, b, n) for b, n in ((central, 'io.github.junkfood02.youtubedl-android:library'), (google, 'androidx.media3:media3-exoplayer'), (google, 'androidx.webkit:webkit'), (google, 'androidx.activity:activity-compose'))]
def run(j):
    for left in (1, 0):
        try: return j[0], *j[1](*j[2:])
        except Exception as e:
            if not left: return j[0], False, f'{type(e).__name__}: {e}', ''
            time.sleep(2)
bad = False
with ThreadPoolExecutor(8) as pool:
    for name, ok, what, note in pool.map(run, jobs):
        bad |= not ok
        print(f"{'ok ' if ok else 'BAD'}  {name:50} {what:28} {note}")
sys.exit(bad)
