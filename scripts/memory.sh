#!/usr/bin/env bash
# Memory of the app and its page processes with three sites open, on screen and after leaving:  bash scripts/memory.sh one.apk [two.apk]
cd /h/NiraBrowser; . env.sh; export MSYS_NO_PATHCONV=1; A="adb -s emulator-5572"; P=app.nira.browser
sum() { $A shell dumpsys meminfo | tr -d '\r' | awk -F: '/^Total PSS by process/{on=1;next} /^Total/{on=0} on && /app.nira.browser|webview.*sandboxed/{gsub(/[^0-9]/,"",$1); s+=$1; n++} END{print int(s/1024) " MB in " n " processes"}'; }
for f in "$@"; do
  $A uninstall $P >/dev/null; $A install $f >/dev/null; $A shell pm grant $P android.permission.POST_NOTIFICATIONS
  for u in https://en.wikipedia.org/wiki/Thailand https://archive.org/details/movies https://m.youtube.com/; do $A shell am start -a android.intent.action.VIEW -d $u $P >/dev/null 2>&1; sleep 9; done
  a=$(sum); $A shell input keyevent 3; sleep 3; $A shell am send-trim-memory $P BACKGROUND; sleep 4; b=$(sum)
  echo "$(basename $f): $a with three sites open, $b after leaving"; $A shell am force-stop $P
done
