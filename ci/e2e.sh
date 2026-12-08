#!/bin/bash
# اختبار كامل على محاكي أندرويد 12: يثبت التطبيق وتطبيق التجربة، يفعّل خدمة الضغط،
# ويجرب: الضغط بالنص، الضغط على مكان محدد، موعد مجدول والشاشة مطفية ومقفلة، وملف العمل.
set -u
APP=app/build/outputs/apk/release/app-release.apk
TGT=testapp/build/outputs/apk/release/testapp-release.apk
PKG=com.autotap4
T=com.autotap.testtarget
FAILS=0
pass() { echo "✅ PASS: $*"; }
fail() { echo "❌ FAIL: $*"; FAILS=$((FAILS + 1)); }

cfg() { adb shell "am broadcast -n $PKG/.ConfigReceiver $*"; }
dump() { adb shell "am broadcast -n $PKG/.ConfigReceiver --ez dump true"; }
# نفس الشي بس داخل ملف العمل
cfgu() { local u=$1; shift; adb shell "am broadcast --user $u -n $PKG/.ConfigReceiver $*"; }
dumpu() { adb shell "am broadcast --user $1 -n $PKG/.ConfigReceiver --ez dump true"; }
wait_doneu() {
  local u=$1 limit=${2:-120} out=""
  sleep 3
  for i in $(seq 1 "$limit"); do
    out=$(dumpu "$u")
    if echo "$out" | grep -q "running=false" && echo "$out" | grep -qE "✅|❌|☑️|🔍|ℹ️"; then break; fi
    sleep 1
  done
  echo "$out"
}
# ينتظر لين يخلص التشغيل ويطبع السجل
wait_done() {
  local limit=${1:-120} out=""
  sleep 3
  for i in $(seq 1 "$limit"); do
    out=$(dump)
    if echo "$out" | grep -q "running=false" && echo "$out" | grep -qE "✅|❌|☑️|🔍|ℹ️"; then break; fi
    sleep 1
  done
  echo "$out"
}
clicks() { adb logcat -d -s TESTTARGET:I | grep -c "CLICK user=$1"; }
done_msgs() { adb logcat -d -s TESTTARGET:I | grep -c "DONE user=$1"; }

adb root; sleep 3; adb wait-for-device
adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 1; done'
adb install -r -g "$APP" || exit 1
adb install -r -g "$TGT" || exit 1
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.TapService
adb shell settings put secure accessibility_enabled 1
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell input keyevent KEYCODE_HOME
for i in $(seq 1 40); do dump | grep -q "service=true" && break; sleep 1; done
dump | head -3

BASE="s:pkg=$T,s:label=هدف,l:user=-1,s:button=تسجيل الحضور,s:success=تم تسجيل الحضور,i:preTapDelay=1,b:close=true,b:sleepAfter=true,b:restart=false,r:point,i:which=0,b:outOn=false"

echo "=============== 1) الضغط بالنص والشاشة شغالة"
adb shell am force-stop $T; adb logcat -c
cfg "--esa set '$BASE' --ez clearLog true"
cfg "--ez run true --ei slot 0"
OUT=$(wait_done 90); echo "$OUT"
if echo "$OUT" | grep -q "✅" && [ "$(clicks 0)" = "1" ]; then pass "text mode (clicks=$(clicks 0))"; else fail "text mode (clicks=$(clicks 0) done=$(done_msgs 0))"; fi

echo "=============== 1ب) نفس الضغطة ٥ مرات ورا بعض (كان يضبط مرة ويخرب عشر)"
OKS=0
for k in 1 2 3 4 5; do
  adb shell am force-stop $T; adb logcat -c
  cfg "--ez clearLog true --ez run true --ei slot 0"
  OUT=$(wait_done 90)
  if echo "$OUT" | grep -q "✅" && [ "$(clicks 0)" = "1" ]; then OKS=$((OKS + 1)); else echo "$OUT"; fi
done
if [ "$OKS" = "5" ]; then pass "5 runs in a row"; else fail "repeat: only $OKS of 5"; fi

echo "=============== 2) فحص بدون ضغط ثم الضغط على مكان محدد"
adb shell am force-stop $T; adb logcat -c
cfg "--ez clearLog true --ez run true --ei slot 0 --ez check true"
for i in $(seq 1 40); do dump | grep -q "بضغط عند" && break; sleep 0.5; done
mkdir -p ci-out; adb exec-out screencap -p > ci-out/mark.png
OUT=$(wait_done 90); echo "$OUT"
XY=$(echo "$OUT" | grep -o 'بضغط عند [0-9]*,[0-9]*' | head -1 | grep -o '[0-9]*,[0-9]*')
if [ -n "$XY" ] && [ "$(clicks 0)" = "0" ]; then pass "check mode found button at $XY without clicking"; else fail "check mode (xy=$XY clicks=$(clicks 0))"; fi
if [ -n "$XY" ]; then
  adb shell am force-stop $T; adb logcat -c
  XYE=$(echo "$XY" | sed 's/,/\\,/')   # الفاصلة لازم تنكتب \, داخل --esa
  cfg "--esa set 's:button=,s:point=$XYE' --ez clearLog true"
  cfg "--ez run true --ei slot 0"
  OUT=$(wait_done 90); echo "$OUT"
  if echo "$OUT" | grep -q "✅" && [ "$(clicks 0)" = "1" ]; then pass "point mode"; else fail "point mode (clicks=$(clicks 0))"; fi
fi

echo "=============== 2ب) زر يستقبل اللمس بس + رسالة النجاح تنبيه مؤقت (Toast)"
adb shell am force-stop $T; adb logcat -c
cfg "--esa set '$BASE,b:outOn=true,s:button2=تسجيل الخروج,s:success2=تم تسجيل الخروج,i:which2=0,r:point2' --ez clearLog true"
cfg "--ez run true --ei slot 1"
OUT=$(wait_done 90); echo "$OUT"
OUTS=$(adb logcat -d -s TESTTARGET:I | grep -c "OUT user=0")
if echo "$OUT" | grep -q "✅" && [ "$OUTS" = "1" ]; then pass "touch-only button + toast success"; else fail "touch-only/toast (outs=$OUTS)"; fi
cfg "--esa set 'b:outOn=false'"

echo "=============== 2ج) إضافة LSPosed: الضغط من داخل التطبيق نفسه"
adb shell am force-stop $T; adb logcat -c
adb shell rm -f /data/data/$T/files/autotap_no_hook
cfg "--esa set '$BASE,b:lsposed=true' --ez clearLog true"
adb shell am start -n $T/.MainActivity; sleep 4
PING=$(cfg "--ez ping true"); echo "$PING"
if echo "$PING" | grep -q "LSP_OK"; then pass "lsposed ping"; else fail "lsposed ping: $PING"; fi
adb shell am force-stop $T; adb logcat -c
cfg "--ez run true --ei slot 0"
OUT=$(wait_done 90); echo "$OUT"
if echo "$OUT" | grep -q "✅" && echo "$OUT" | grep -q "عبر الإضافة" && [ "$(clicks 0)" = "1" ]; then pass "tap through the lsposed module"; else fail "lsposed tap (clicks=$(clicks 0))"; fi

echo "=============== 2د) الإضافة مو شغالة: لازم يرجع للطريقة العادية لحاله"
adb shell am force-stop $T
adb shell "mkdir -p /data/data/$T/files && touch /data/data/$T/files/autotap_no_hook"
adb logcat -c
cfg "--ez clearLog true --ez run true --ei slot 0"
OUT=$(wait_done 90); echo "$OUT"
if echo "$OUT" | grep -q "✅" && echo "$OUT" | grep -q "أكمل بإمكانية الوصول" && [ "$(clicks 0)" = "1" ]; then pass "falls back when the module is missing"; else fail "lsposed fallback (clicks=$(clicks 0))"; fi
adb shell rm -f /data/data/$T/files/autotap_no_hook
cfg "--esa set 'b:lsposed=false'"

echo "=============== 2هـ) بدون إمكانية الوصول نهائياً: الإضافة لحالها (حالة ملف العمل)"
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell settings delete secure enabled_accessibility_services
adb shell settings delete secure accessibility_enabled
sleep 5
echo "dump: $(dump | head -2 | tr '\n' ' ')"
if dump | grep -q "service=false"; then pass "accessibility is really off"; else fail "accessibility still on"; fi
adb shell am force-stop $T; adb logcat -c
cfg "--esa set '$BASE,b:lsposed=true' --ez clearLog true"
cfg "--ez run true --ei slot 0"
OUT=$(wait_done 120); echo "$OUT"
if echo "$OUT" | grep -q "✅" && echo "$OUT" | grep -q "بدون إمكانية الوصول" && [ "$(clicks 0)" = "1" ]; then pass "module only, no accessibility"; else fail "module only (clicks=$(clicks 0))"; fi

echo "=============== 2و) بدون إمكانية الوصول: الضغط على مكان محدد + رسالة نجاح مؤقتة"
adb shell am start -n $T/.MainActivity; sleep 4
FIND=$(adb shell "am broadcast --user 0 -a com.autotap4.LSP_REQUEST -p $T --receiver-foreground --es op find --es text 'تسجيل الخروج'" | tr -d '\r')
echo "find out-button: $FIND"
XY2=$(echo "$FIND" | grep -o 'data="OK|[0-9]*,[0-9]*' | grep -o '[0-9]*,[0-9]*' | head -1)
if [ -z "$XY2" ]; then fail "module find for the out button"; XY2="160,430"; fi
XY2E=$(echo "$XY2" | sed 's/,/\\,/')
adb shell am force-stop $T; adb logcat -c
cfg "--esa set '$BASE,b:lsposed=true,b:outOn=true,s:button2=,s:point2=$XY2E,s:success2=تم تسجيل الخروج,i:which2=0' --ez clearLog true"
cfg "--ez run true --ei slot 1"
OUT=$(wait_done 120); echo "$OUT"
OUTS=$(adb logcat -d -s TESTTARGET:I | grep -c "OUT user=0")
if echo "$OUT" | grep -q "✅" && [ "$OUTS" -ge "1" ]; then pass "module only: point tap + toast success"; else fail "module point/toast (outs=$OUTS)"; fi
cfg "--esa set 'b:outOn=false,b:lsposed=false,r:point2'"

# نرجّع خدمة إمكانية الوصول لباقي الاختبارات
adb shell settings put secure enabled_accessibility_services $PKG/$PKG.TapService
adb shell settings put secure accessibility_enabled 1
for i in $(seq 1 40); do dump | grep -q "service=true" && break; sleep 1; done
if dump | grep -q "service=true"; then pass "accessibility back on"; else fail "accessibility did not come back"; fi

echo "=============== 3) موعد مجدول والشاشة مطفية ومقفلة (سحب)"
adb shell am force-stop $T; adb logcat -c
adb shell locksettings set-disabled false >/dev/null 2>&1
NOW=$(adb shell date +%s | tr -d '\r')
AT=$((NOW + 75))
HH=$(adb shell date -d @$AT +%H | tr -d '\r'); MM=$(adb shell date -d @$AT +%M | tr -d '\r'); SS=$(adb shell date -d @$AT +%S | tr -d '\r')
cfg "--esa set '$BASE,b:daily=true,i:hour=$((10#$HH)),i:minute=$((10#$MM)),i:second=$((10#$SS))' --ez clearLog true --ez schedule true"
adb shell input keyevent KEYCODE_HOME
adb shell input keyevent KEYCODE_SLEEP
sleep 5
echo "screen: $(adb shell dumpsys power | grep -m1 mWakefulness=) keyguard: $(adb shell dumpsys window | grep -m1 -i 'mShowingLockscreen\|isKeyguardShowing\|mKeyguardShowing')"
sleep 80
OUT=$(wait_done 90); echo "$OUT"
if echo "$OUT" | grep -q "حان موعد" && echo "$OUT" | grep -q "✅" && [ "$(clicks 0)" = "1" ]; then pass "scheduled with screen off + swipe lock"; else fail "scheduled (clicks=$(clicks 0))"; fi
echo "after: $(adb shell dumpsys power | grep -m1 mWakefulness=)"
cfg "--esa set 'b:armed=false'"

echo "=============== 4) التطبيق المستهدف في ملف العمل"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent KEYCODE_HOME
CU=$(adb shell pm create-user --profileOf 0 --managed Work 2>&1 | tr -d '\r'); echo "$CU"
WU=$(echo "$CU" | grep -o 'id [0-9]*' | grep -o '[0-9]*')
if [ -z "$WU" ]; then
  echo "⚠️ SKIP: المحاكي ما سمح بإنشاء ملف عمل"
else
  adb shell am start-user -w "$WU"; sleep 3
  adb shell pm install-existing --user "$WU" $T
  SER=$(adb shell dumpsys user | tr -d '\r' | grep -A3 "UserInfo{$WU:" | grep -o 'serialNo=[0-9]*' | head -1 | grep -o '[0-9]*')
  [ -z "$SER" ] && SER=$WU
  echo "work user=$WU serial=$SER"
  adb shell am force-stop --user "$WU" $T; adb logcat -c
  cfg "--esa set '$BASE,l:user=$SER' --ez clearLog true"
  cfg "--ez run true --ei slot 0"
  OUT=$(wait_done 90); echo "$OUT"
  if echo "$OUT" | grep -q "✅" && [ "$(clicks "$WU")" = "1" ]; then pass "work profile target (clicks in user $WU)"; else fail "work profile (clicks user$WU=$(clicks "$WU") user0=$(clicks 0))"; fi
fi

if [ -n "${WU:-}" ]; then
  echo "=============== 5) موعد والشاشة مطفية والتطبيق في ملف العمل (نفس جوالك)"
  adb shell am force-stop --user "$WU" $T; adb logcat -c
  NOW=$(adb shell date +%s | tr -d '\r'); AT=$((NOW + 70))
  HH=$(adb shell date -d @$AT +%H | tr -d '\r'); MM=$(adb shell date -d @$AT +%M | tr -d '\r'); SS=$(adb shell date -d @$AT +%S | tr -d '\r')
  cfg "--esa set '$BASE,l:user=$SER,b:daily=true,i:hour=$((10#$HH)),i:minute=$((10#$MM)),i:second=$((10#$SS))' --ez clearLog true --ez schedule true"
  adb shell input keyevent KEYCODE_HOME
  adb shell input keyevent KEYCODE_SLEEP
  sleep 85
  OUT=$(wait_done 90); echo "$OUT"
  if echo "$OUT" | grep -q "حان موعد" && echo "$OUT" | grep -q "✅" && [ "$(clicks "$WU")" = "1" ]; then pass "scheduled + screen off + work profile"; else fail "scheduled work profile (clicks=$(clicks "$WU"))"; fi
  cfg "--esa set 'b:armed=false'"
fi

if [ -n "${WU:-}" ]; then
  echo "=============== 6) الإضافة داخل ملف العمل عبر الروت (نفس أمر التطبيق)"
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2
  adb shell am force-stop --user "$WU" $T
  adb shell am start --user "$WU" -n $T/.MainActivity; sleep 5
  R1=$(adb shell "am broadcast --user $WU -a com.autotap4.LSP_REQUEST -p $T --receiver-foreground --es op ping" | tr -d '\r')
  R2=$(adb shell "am broadcast --user $WU -a com.autotap4.LSP_REQUEST -p $T --receiver-foreground --es op find --es text 'تسجيل الحضور'" | tr -d '\r')
  R3=$(adb shell "am broadcast --user $WU -a com.autotap4.LSP_REQUEST -p $T --receiver-foreground --es op text --es text 'تسجيل الحضور' --ei which 0" | tr -d '\r')
  sleep 2
  R4=$(adb shell "am broadcast --user $WU -a com.autotap4.LSP_REQUEST -p $T --receiver-foreground --es op has --es text 'تم تسجيل الحضور' --el since 0" | tr -d '\r')
  echo "ping: $R1"; echo "find: $R2"; echo "click: $R3"; echo "has: $R4"
  if echo "$R1" | grep -q 'data="OK|' && echo "$R2" | grep -qE 'data="OK\|[0-9]+,[0-9]+,1' && echo "$R3" | grep -q 'data="OK|' && echo "$R4" | grep -q 'data="OK|1"'; then
    pass "module answers across profiles through root (find/click/has)"
  else
    fail "module over root in work profile"
  fi
fi

if [ -n "${WU:-}" ]; then
  echo "=============== 7) «ضغطة مجدولة» نفسه داخل ملف العمل، بدون إمكانية وصول (حالة Shelter)"
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent KEYCODE_HOME
  adb shell settings delete secure enabled_accessibility_services
  adb shell settings delete secure accessibility_enabled
  sleep 4
  adb shell pm install-existing --user "$WU" $PKG
  adb shell appops set --user "$WU" $PKG SYSTEM_ALERT_WINDOW allow 2>/dev/null
  sleep 2
  echo "dump(user $WU): $(dumpu "$WU" | tr '\n' ' ' | head -c 200)"
  adb shell am force-stop --user "$WU" $T; adb logcat -c
  # l:user=-1 يعني التطبيق المستهدف في نفس ملف «ضغطة مجدولة»
  cfgu "$WU" "--esa set '$BASE,b:lsposed=true,l:user=-1' --ez clearLog true"
  cfgu "$WU" "--ez run true --ei slot 0"
  OUT=$(wait_doneu "$WU" 120); echo "$OUT"
  if echo "$OUT" | grep -q "✅" && echo "$OUT" | grep -q "بدون إمكانية الوصول" && [ "$(clicks "$WU")" = "1" ]; then
    pass "app inside work profile, module only, no accessibility"
  else
    fail "app inside work profile (clicks user$WU=$(clicks "$WU"))"
  fi

  echo "=============== 8) نفس الشي بموعد مجدول والشاشة مطفية (داخل ملف العمل)"
  adb shell am force-stop --user "$WU" $T; adb logcat -c
  NOW=$(adb shell date +%s | tr -d '\r'); AT=$((NOW + 70))
  HH=$(adb shell date -d @$AT +%H | tr -d '\r'); MM=$(adb shell date -d @$AT +%M | tr -d '\r'); SS=$(adb shell date -d @$AT +%S | tr -d '\r')
  cfgu "$WU" "--esa set '$BASE,b:lsposed=true,l:user=-1,b:daily=true,i:hour=$((10#$HH)),i:minute=$((10#$MM)),i:second=$((10#$SS))' --ez clearLog true --ez schedule true"
  adb shell input keyevent KEYCODE_HOME
  adb shell input keyevent KEYCODE_SLEEP
  sleep 85
  OUT=$(wait_doneu "$WU" 120); echo "$OUT"
  if echo "$OUT" | grep -q "حان موعد" && echo "$OUT" | grep -q "✅" && [ "$(clicks "$WU")" = "1" ]; then
    pass "scheduled inside work profile with screen off, module only"
  else
    fail "scheduled inside work profile (clicks=$(clicks "$WU"))"
  fi
  cfgu "$WU" "--esa set 'b:armed=false'"
  adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
fi

echo "=============== معلومة: هل تشتغل خدمة إمكانية الوصول داخل ملف العمل؟"
if [ -n "${WU:-}" ]; then
  adb install -r -g --user "$WU" "$APP" >/dev/null 2>&1
  adb shell "settings put --user $WU secure enabled_accessibility_services $PKG/$PKG.TapService" 2>/dev/null
  adb shell "settings put --user $WU secure accessibility_enabled 1" 2>/dev/null
  sleep 8
  echo "work-profile accessibility: $(adb shell am broadcast --user $WU -n $PKG/.ConfigReceiver --ez dump true 2>&1 | head -2 | tr '\n' ' ')"
  adb shell pm uninstall --user "$WU" $PKG >/dev/null 2>&1
fi

echo "=============== صورة الواجهة"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -n $PKG/.MainActivity; sleep 4
mkdir -p ci-out; adb exec-out screencap -p > ci-out/ui.png
adb shell input swipe 540 1800 540 600 300; sleep 2; adb exec-out screencap -p > ci-out/ui2.png
ls -la ci-out

echo "=============== النتيجة: $FAILS فشل"
adb logcat -d -s TESTTARGET:I | tail -20
[ "$FAILS" = "0" ]
