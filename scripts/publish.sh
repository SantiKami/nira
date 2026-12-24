#!/usr/bin/env bash
# Publishes the version in app/build.gradle.kts on GitHub, for everyone to see:  bash scripts/publish.sh "what changed"
# Phones look at .../releases/latest/download/nira.json. A draft isn't "latest", so none sees a half-finished release.
set -euo pipefail
cd /h/NiraBrowser; . ./env.sh; export GH_CONFIG_DIR=H:/NiraBrowser/tools/gh-config GH_PROMPT_DISABLED=1; gh() { tools/gh/bin/gh.exe "$@"; }
notes=${1:?say what changed}
code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts); name=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
url=$(sed -n 's/^nira.updateUrl=//p' gradle.properties | tr -d '\r'); repo=$(echo "$url" | sed -n 's#^https://github.com/\([^/]*/[^/]*\)/releases/latest/download/nira.json$#\1#p')
[ -n "$repo" ] || { echo "set nira.updateUrl=https://github.com/OWNER/REPO/releases/latest/download/nira.json in gradle.properties"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "commit the changes first: the published source has to match the app"; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "not signed in to GitHub"; exit 1; }
if gh release view "v$name" -R "$repo" >/dev/null 2>&1; then echo "v$name is already there: raise versionCode and versionName"; exit 1; fi
python scripts/licences.py; [ -z "$(git status --porcelain)" ] || { echo "licences/ has changed: commit app/src/main/assets/licences.txt"; exit 1; }
gradle.bat -q testDebugUnitTest assembleRelease
out=app/build/outputs/apk/release; files=("release/Nira-$name.apk" "release/other-old-32bit-$name.apk" "release/other-emulator-$name.apk")
cp $out/app-arm64-v8a-release.apk "${files[0]}"; cp $out/app-armeabi-v7a-release.apk "${files[1]}"; cp $out/app-x86_64-release.apk "${files[2]}"
python scripts/release.py "$code" "$name" "https://github.com/$repo/releases/download/v$name" "$notes"
# One big piece: GitHub answered 401 when this git sent the source in chunks.
git -c http.postBuffer=209715200 -c credential.helper= -c credential.helper='!H:/NiraBrowser/tools/gh/bin/gh.exe auth git-credential' push "https://github.com/$repo.git" HEAD:main
gh release create "v$name" -R "$repo" --draft --target "$(git rev-parse HEAD)" --title "Nira $name" --notes "$notes"$'\n\n'"ลงบนมือถือ: โหลด **Nira-$name.apk** ไฟล์อื่นไม่ต้องโหลด"$'\n\n'"GPL-3.0 ซอร์สโค้ดของรุ่นนี้: https://github.com/$repo/tree/v$name (ส่วนประกอบและสัญญา: licences/)" "${files[@]}" release/nira.json
gh release edit "v$name" -R "$repo" --draft=false --latest
sleep 5; curl -fsSL "$url" | cmp - release/nira.json && echo "published: phones can see $name"
for f in "${files[@]}"; do curl -fsSL "https://github.com/$repo/releases/download/v$name/${f#release/}" | cmp - "$f" && echo "${f#release/} is right" & done; wait
