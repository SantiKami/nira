#!/usr/bin/env bash
# Cold start and memory of release builds, one after the other on the emulator:  bash scripts/speed.sh one.apk [two.apk]
cd /h/NiraBrowser; . env.sh; export MSYS_NO_PATHCONV=1; A="adb -s emulator-5572"; P=app.nira.browser
for f in "$@"; do
  $A uninstall $P >/dev/null; $A install $f >/dev/null; $A shell pm grant $P android.permission.POST_NOTIFICATIONS
  $A shell am start -W -n $P/.MainActivity >/dev/null; sleep 5; $A shell am force-stop $P
  $A shell cmd package compile -m speed-profile -f $P >/dev/null   # what a phone does overnight
  t=""; for i in 1 2 3 4 5 6 7 8; do
    t="$t $($A shell am start -W -n $P/.MainActivity | tr -d '\r' | sed -n 's/TotalTime: //p')"; sleep 1.5
    [ $i = 8 ] && { sleep 4; m=$($A shell dumpsys meminfo $P | tr -d '\r' | awk '/TOTAL PSS/{print int($3/1024)}'); c=$($A shell cat /proc/$($A shell pidof $P | tr -d '\r')/stat | awk '{print ($14+$15)*10}'); }
    $A shell am force-stop $P; sleep 0.3
  done
  echo "$(basename $f): median $(echo $t | tr ' ' '\n' | sort -n | sed -n 4p) ms (all:$t), $m MB, CPU $c ms in the first 5 s"
done
