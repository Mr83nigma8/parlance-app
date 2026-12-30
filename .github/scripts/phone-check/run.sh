#!/usr/bin/env bash
# Starts an Android emulator the size of the Galaxy Z Fold8, an invented dating site and stand-ins
# for Gemini and ChatGPT, then runs the phone check. Pictures of each step end up in the out folder.
set -euo pipefail
work="$1"
here="$(cd "$(dirname "$0")" && pwd)"
out="$work/out"
mkdir -p "$out/sent"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
app="app.parlance"

sudo apt-get -qq update && sudo apt-get -qq install -y libpulse0 > /dev/null || true
(yes || true) | "$tools/sdkmanager" --licenses > /dev/null 2>&1 || true
"$tools/sdkmanager" --list 2>/dev/null | grep -oE 'system-images;android-[0-9.]+;google_apis;x86_64' | sort -u > "$work/images.txt"
image="$(sed -E 's/.*android-([0-9.]+);.*/\1 &/' "$work/images.txt" | sort -V | tail -1 | cut -d' ' -f2)"
echo "Android image: $image"
"$tools/sdkmanager" --install emulator platform-tools "$image" > /dev/null
export PATH="$ANDROID_HOME/platform-tools:$PATH"

export ANDROID_AVD_HOME="$work/avd"
mkdir -p "$ANDROID_AVD_HOME"
echo no | "$tools/avdmanager" create avd -f -n phone -k "$image" -d pixel_6 > /dev/null
config="$ANDROID_AVD_HOME/phone.avd/config.ini"
sed -i -E '/^(hw.lcd.width|hw.lcd.height|hw.lcd.density|hw.ramSize|hw.keyboard|disk.dataPartition.size)=/d' "$config"
printf 'hw.lcd.width=1940\nhw.lcd.height=2570\nhw.lcd.density=420\nhw.ramSize=4096\nhw.keyboard=yes\ndisk.dataPartition.size=6G\n' >> "$config"

"$ANDROID_HOME/emulator/emulator" -version | head -1 || true
"$ANDROID_HOME/emulator/emulator" -accel-check || true
ls -l /dev/kvm || true
df -h "$HOME" | tail -1

# This computer's own name server, which the emulator can't find by itself.
dns="$(awk '/^nameserver/ {print $2}' /run/systemd/resolve/resolv.conf /etc/resolv.conf 2>/dev/null | grep -v '^127\.' | grep -v : | sort -u | paste -sd, || true)"
echo "Name server: ${dns:=8.8.8.8}"

# Starts it, and starts it again another way if it stops or never answers.
booted=0
for gpu in swiftshader_indirect swiftshader auto; do
  nohup "$ANDROID_HOME/emulator/emulator" -avd phone -no-window -gpu "$gpu" -dns-server "$dns" -no-snapshot \
    -noaudio -no-boot-anim -camera-back emulated -camera-front emulated > "$out/emulator.log" 2>&1 &
  emulator=$!
  for _ in $(seq 150); do
    kill -0 "$emulator" 2>/dev/null || break
    if [ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then booted=1; break; fi
    sleep 2
  done
  [ "$booted" = 1 ] && { echo "Started with $gpu graphics"; break; }
  echo "== It didn't start with $gpu graphics"
  tail -40 "$out/emulator.log"
  kill -9 "$emulator" 2>/dev/null || true
  adb kill-server || true
  sleep 3
done
[ "$booted" = 1 ]
adb root > /dev/null || true
timeout 60 adb wait-for-device
adb shell getprop ro.build.version.release
adb shell getprop ro.product.cpu.abilist

python3 -I "$here/fake_gemini.py" "$out/sent" "$work/ca.pem" "$work/key.pem" > "$out/fake.log" 2>&1 &
python3 -I -m http.server 8080 --directory "$here/site" > "$out/site.log" 2>&1 &

sleep 2
echo "Gemini's stand-in: $(curl -s -m 10 --noproxy '*' --cacert "$work/ca.pem" --resolve x:8443:127.0.0.1 -k -X POST -d '{"generationConfig":{},"contents":[]}' https://127.0.0.1:8443/v1beta/models/x:generateContent | head -c 200)"
cat "$out/fake.log"
echo "The internet from Android: $(adb shell ping -c 1 -W 5 api.github.com 2>&1 | head -1 || true)"
for scale in window_animation_scale transition_animation_scale; do adb shell settings put global "$scale" 0; done
adb shell settings put system screen_off_timeout 1800000
adb shell svc power stayon true
adb shell settings put secure show_ime_with_hard_keyboard 1
# The browser takes the certificate made for ChatGPT's stand-in, and only that one.
spki="$(openssl x509 -in "$work/ca.pem" -pubkey -noout | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | base64)"
adb shell "echo 'chrome --disable-fre --no-default-browser-check --no-first-run --ignore-certificate-errors-spki-list=$spki' > /data/local/tmp/chrome-command-line"
adb shell "mkdir -p /data/local/tmp/check && chmod 777 /data/local/tmp/check"

adb shell pm grant com.android.chrome android.permission.POST_NOTIFICATIONS || true
ls -l android/app/build/outputs/apk/release/app-release.apk
adb install -r -g android/app/build/outputs/apk/release/app-release.apk
adb shell pm grant "$app" android.permission.ACCESS_LOCAL_NETWORK || true
adb install -r -t android/phonecheck/build/outputs/apk/androidTest/debug/phonecheck-debug-androidTest.apk
adb shell settings put secure enabled_accessibility_services "$app/app.parlance.feature.assist.AssistAccessibilityService"
adb shell settings put secure accessibility_enabled 1

cover() { adb shell wm size 1247x1971; adb shell wm density 420; sleep 3; }
cover
adb logcat -c || true
for _ in 1 2 3 4 5 6 7 8; do
  adb shell am force-stop "$app"
  adb shell settings put secure enabled_accessibility_services "$app/app.parlance.feature.assist.AssistAccessibilityService"
  adb shell am start -W -n "$app/app.parlance.MainActivity" | grep -E "TotalTime|WaitTime" | tee -a "$out/start-times.txt"
done

status=0
runner=app.parlance.phonecheck.test/androidx.test.runner.AndroidJUnitRunner
# What Parlance works out on the phone itself, with Android's own text, date and XML code.
# Not the ones that time a real computer, or that look at a computer's folder of compiled code.
not=app.parlance.core.framepick.FramePickerSpeedTest,app.parlance.core.studio.StudioEngineTest#renders1024pxImageUnder150Ms
not=$not,app.parlance.core.model.NoPersonalTextInToStringTest#everyModelClassIsChecked
not=$not,app.parlance.core.imports.ChatImportTest#largeExportUnderTwoSeconds
timeout 900 adb shell am instrument -w -e package app.parlance.core -e notClass "$not" "$runner" > "$out/logic.txt" 2>&1 || status=1
echo "== Worked out on Android itself"
grep -E "^OK|^FAILURES|Tests run|^[0-9]+\) |Process crashed" "$out/logic.txt" | head -60 || true
grep -E -A 6 "^[0-9]+\) " "$out/logic.txt" | cut -c1-240 | head -200 || true
grep -q "^OK (" "$out/logic.txt" || status=1

# What OpenAI itself answers to the request Parlance makes. Nobody signs in, and it may well turn a
# computer in the cloud away, so this is only to look at.
echo "== OpenAI's own sign-in"
curl -s -m 20 https://auth.openai.com/.well-known/openid-configuration > "$work/openai.json" || true
grep -E 'issuer|_endpoint"|jwks_uri|code_challenge|S256' "$work/openai.json" || true
if page="$(python3 -I "$here/openai_page.py" "$work/openai.json")"; then
  curl -s -m 20 -o /dev/null -w '%{http_code} %{redirect_url}\n' "$page" | cut -c1-400 || true
  adb shell "am start -W -a android.intent.action.VIEW -d '$page' com.android.chrome" > /dev/null 2>&1 || true
  sleep 20
  adb shell screencap -p /data/local/tmp/check/00-openai.png || true
  adb shell am force-stop com.android.chrome || true
fi

timeout 2100 adb shell am instrument -w -r -e class app.parlance.phonecheck.PhoneCheckTest "$runner" > "$out/results.txt" 2>&1 || status=1
adb pull /data/local/tmp/check "$out/pictures" > /dev/null 2>&1 || true
adb logcat -d > "$out/logcat.txt" || true
grep -E "^INSTRUMENTATION_STATUS: (test|stack|said)=|^OK|^FAILURES|Tests run|Exception|Error" "$out/results.txt" | uniq | head -120 || true
grep -E "FATAL EXCEPTION" -A 25 "$out/logcat.txt" | head -80 || true
grep -q "^OK (" "$out/results.txt" || status=1
cat "$out/start-times.txt" || true
grep -aE "AndroidRuntime|ActivityTaskManager: START|parlance.*(E|W) |ANR in" "$out/logcat.txt" | grep -avE "chrome" | cut -c1-260 | tail -60 || true
echo "== The stand-ins"; tail -20 "$out/fake.log" || true
grep -aE "javax.net.ssl|CertPath|SSLHandshake|okhttp" "$out/logcat.txt" | head -20 || true
python3 -I "$here/sheets.py" "$out" || true
exit "$status"
