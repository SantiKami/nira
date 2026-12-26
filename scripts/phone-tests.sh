#!/usr/bin/env bash
# Runs the on-device tests, shared between the connected emulators. Build first: gradle assembleDebug assembleDebugAndroidTest
cd /h/NiraBrowser; . env.sh
run() {
  A="adb -s $1"; out=tools/test-$1.txt
  $A install -r app/build/outputs/apk/debug/app-x86_64-debug.apk >/dev/null 2>&1
  $A install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk >/dev/null 2>&1
  $A logcat -c
  timeout 270 $A shell am instrument -w -r ${2:+-e class app.nira.browser.PhoneTest#${2//,/,app.nira.browser.PhoneTest#}} app.nira.browser.test/androidx.test.runner.AndroidJUnitRunner | tr -d '\r' > $out
  $A logcat -d > tools/log-$1.txt
  echo "== $1 (Android $($A shell getprop ro.build.version.release | tr -d '\r')): $(grep -E '^(OK|Tests run|INSTRUMENTATION_CODE|.*crashed)' $out | tr '\n' ' ')"
  python - $out <<'P'
import sys,re
name=stack=''
for l in open(sys.argv[1],encoding='utf8',errors='replace'):
    if l.startswith('INSTRUMENTATION_STATUS: test='): name=l.split('=',1)[1].strip()
    if l.startswith('INSTRUMENTATION_STATUS: stack='): print('  FAIL',name,'|',l.split('=',1)[1].strip()[:600])
P
}
phones=(${PHONES:-$(adb devices | awk '/emulator.*device$/{print $1}')})
[ -n "$1" ] && { for d in "${phones[@]}"; do run "$d" "$1" & done; wait; exit; }
# All tests, dealt out over the emulators (start each with -read-only to run two of the same one).
tests=($(sed -n 's/.*@Test fun \([A-Za-z0-9]*\).*/\1/p' app/src/androidTest/java/app/nira/browser/PhoneTest.kt)); echo "${#tests[@]} tests on ${#phones[@]} emulators"
for i in "${!phones[@]}"; do
  mine=(); for j in "${!tests[@]}"; do [ $((j % ${#phones[@]})) = "$i" ] && mine+=("${tests[j]}"); done
  run "${phones[i]}" "$(IFS=,; echo "${mine[*]}")" &
done; wait
