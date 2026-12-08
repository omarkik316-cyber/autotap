#!/bin/bash
# اختبار كامل على محاكي أندرويد 12: يثبت التطبيق وتطبيق التجربة، يفعّل خدمة الضغط،
# ويجرب: الضغط بالنص، الضغط على مكان محدد، موعد مجدول والشاشة مطفية ومقفلة، وملف العمل.
set -u
APP=app/build/outputs/apk/release/app-release.apk
TGT=testapp/build/outputs/apk/debug/testapp-debug.apk
PKG=com.autotap4
T=com.autotap.testtarget
FAILS=0
pass() { echo "✅ PASS: $*"; }
fail() { echo "❌ FAIL: $*"; FAILS=$((FAILS + 1)); }

cfg() { adb shell "am broadcast -n $PKG/.ConfigReceiver $*"; }
dump() { adb shell "am broadcast -n $PKG/.ConfigReceiver --ez dump true"; }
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

echo "=============== صورة الواجهة"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard
adb shell am start -n $PKG/.MainActivity; sleep 4
mkdir -p ci-out; adb exec-out screencap -p > ci-out/ui.png
adb shell input swipe 540 1800 540 600 300; sleep 2; adb exec-out screencap -p > ci-out/ui2.png
ls -la ci-out

echo "=============== النتيجة: $FAILS فشل"
adb logcat -d -s TESTTARGET:I | tail -20
[ "$FAILS" = "0" ]
