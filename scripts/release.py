"""Writes release/nira.json, the note that tells installed copies about a new version.
release.py VERSION_CODE VERSION_NAME BASE_URL "what changed"   (BASE_URL is the folder where the APKs will be)"""
import hashlib, json, os, sys
code, name, base, notes = int(sys.argv[1]), sys.argv[2], sys.argv[3].rstrip('/'), sys.argv[4]
apk = {}
for abi, short in (('arm64-v8a', 'arm64'), ('armeabi-v7a', 'armv7'), ('x86_64', 'x86_64')):
    file = f'release/Nira-{name}-{short}.apk'
    if os.path.exists(file):
        data = open(file, 'rb').read()
        apk[abi] = {'url': f'{base}/{os.path.basename(file)}', 'sha256': hashlib.sha256(data).hexdigest(), 'size': len(data)}
assert apk, 'no APKs for this version in release/'
json.dump({'versionCode': code, 'versionName': name, 'minSdk': 34, 'notes': notes, 'apk': apk}, open('release/nira.json', 'w', encoding='utf8'), ensure_ascii=False, indent=1)
print('release/nira.json:', ', '.join(apk))
