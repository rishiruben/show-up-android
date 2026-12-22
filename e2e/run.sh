#!/usr/bin/env bash
# Drives the release build on an emulator, against the website's branch and the demo script's made-up people.
# Runs only in CI on develop (see the end of app/build.gradle.kts). It never fails that build step, because
# the results are uploaded after it: `test` reads e2e/out/result and fails instead.
set -uo pipefail
# It stops every web server on the machine when it ends, so it must never run anywhere else.
[ "${GITHUB_ACTIONS:-}" = true ] || { echo "e2e/run.sh runs only in GitHub Actions"; exit 1; }
E2E=$(cd "$(dirname "$0")" && pwd)
ROOT=$(dirname "$E2E")
OUT=$E2E/out
WORK=${RUNNER_TEMP:-/tmp}/e2e
UPLOAD=$ROOT/app/build/outputs/apk/debug
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
IMG="system-images;android-36;google_apis;x86_64"
SITE_BRANCH=single-android-app
export PATH=$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH
# avdmanager follows XDG_CONFIG_HOME and the emulator doesn't, so both are told where the phone lives.
export ANDROID_AVD_HOME=$WORK/avd
BT=$(ls -d "$SDK"/build-tools/3[56].* | grep -v rc | sort -V | tail -1)
JAR=$SDK/platforms/android-36/android.jar

rm -rf "$OUT" "$WORK"
mkdir -p "$OUT/shots" "$WORK" "$UPLOAD" "$ANDROID_AVD_HOME"
echo "fail: did not finish" > "$OUT/result"

say() { echo "[e2e $(date +%H:%M:%S)] $*"; }
fail() { say "FAILED: $*"; echo "fail: $*" > "$OUT/result"; exit 0; }
finish() {
  timeout 30 adb logcat -d > "$OUT/logcat.txt" 2>/dev/null
  timeout 30 adb emu kill > /dev/null 2>&1
  pkill -f next-server; pkill -f tls.mjs; pkill -f qemu-system
  timeout 20 adb kill-server > /dev/null 2>&1
  (cd "$OUT" && zip -qr "$UPLOAD/e2e.apk" .)
  say "result: $(cat "$OUT/result")"
}
trap finish EXIT

# --- The website, with its own database -----------------------------------------------------------
site() {
  git clone -q --depth 1 -b "$SITE_BRANCH" https://github.com/rishiruben/pongal-boys-fitness "$WORK/site" || return 1
  cd "$WORK/site" || return 1
  git log --oneline -1
  npm ci --no-audit --no-fund || return 1
  mkdir -p data
  export DATABASE_URL=file:./data/qa-app.db
  npx prisma generate && npx prisma migrate deploy && npx tsx scripts/seed-demo.ts > "$WORK/links.txt" && npx next build
}

# --- The phone ------------------------------------------------------------------------------------
phone() {
  sudo chmod 666 /dev/kvm || return 1
  yes 2>/dev/null | sdkmanager --licenses > /dev/null
  sdkmanager --install platform-tools emulator "$IMG" > /dev/null || return 1
  echo no | avdmanager create avd -n e2e -k "$IMG" -d pixel_7 --force || return 1
  emulator -list-avds | grep -x e2e
}

# --- Both versions of the app and the steps writer, signed with one key that lives for this run ---
apks() {
  local ks=$WORK/e2e.p12 s=$WORK/seeder
  keytool -genkeypair -keystore "$ks" -storetype PKCS12 -storepass throwaway -alias e2e -keyalg RSA -keysize 2048 -validity 30 -dname CN=e2e || return 1
  sign() { "$BT/zipalign" -f 4 "$1" "$2.aligned" && "$BT/apksigner" sign --ks "$ks" --ks-pass pass:throwaway --out "$2" "$2.aligned"; }
  curl -fsSL -o "$WORK/v1-published.apk" https://github.com/rishiruben/show-up-android/releases/download/v1.0.0/show-up.apk || return 1
  sign "$WORK/v1-published.apk" "$WORK/v1.apk" || return 1
  sign "$ROOT/app/build/outputs/apk/foss/release/show-up.apk" "$WORK/v2.apk" || return 1
  mkdir -p "$s/classes"
  javac --release 11 -classpath "$JAR" -d "$s/classes" "$E2E/seeder/Main.java" || return 1
  "$BT/d8" --min-api 34 --lib "$JAR" --output "$s" $(find "$s/classes" -name '*.class') || return 1
  "$BT/aapt2" link -I "$JAR" --manifest "$E2E/seeder/AndroidManifest.xml" --min-sdk-version 34 --target-sdk-version 36 -o "$s/raw.apk" || return 1
  (cd "$s" && zip -qj raw.apk classes.dex) || return 1
  sign "$s/raw.apk" "$WORK/seeder.apk"
}

# --- HTTPS for the site, from an authority that exists only in this run ----------------------------
certs() {
  cd "$WORK" || return 1
  cat > ca.cnf <<'CNF'
[req]
distinguished_name = dn
x509_extensions = ca
prompt = no
[dn]
CN = Show Up e2e
[ca]
basicConstraints = critical,CA:TRUE
keyUsage = critical,keyCertSign,cRLSign
subjectKeyIdentifier = hash
CNF
  cat > site.ext <<'CNF'
basicConstraints = CA:FALSE
keyUsage = critical,digitalSignature,keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName = IP:10.0.2.2,DNS:localhost
CNF
  openssl req -x509 -newkey rsa:2048 -nodes -days 30 -config ca.cnf -keyout ca.key -out ca.pem 2>/dev/null &&
    openssl req -new -newkey rsa:2048 -nodes -subj /CN=10.0.2.2 -keyout site.key -out site.csr 2>/dev/null &&
    openssl x509 -req -in site.csr -CA ca.pem -CAkey ca.key -CAcreateserial -days 20 -extfile site.ext -out site.pem 2>/dev/null
}

# The certificate goes only where Android looks for authorities, and only until the emulator stops. The app
# itself is untouched, so what runs here is what people install. Chrome only looks at authorities the person
# added, so it goes there too.
trust() {
  local name
  name=$(openssl x509 -subject_hash_old -noout -in "$WORK/ca.pem").0
  adb shell 'rm -rf /data/local/tmp/ca && mkdir /data/local/tmp/ca && cp /apex/com.android.conscrypt/cacerts/* /data/local/tmp/ca/' &&
    adb push "$WORK/ca.pem" "/data/local/tmp/ca/$name" > /dev/null &&
    adb shell 'chown -R root:root /data/local/tmp/ca; chmod 755 /data/local/tmp/ca; chmod 644 /data/local/tmp/ca/*
      chcon -R u:object_r:system_security_cacerts_file:s0 /data/local/tmp/ca
      for z in $(pidof zygote64) $(pidof zygote); do
        nsenter --mount=/proc/$z/ns/mnt -- /system/bin/mount --bind /data/local/tmp/ca /apex/com.android.conscrypt/cacerts || exit 1
      done
      nsenter --mount=/proc/$(pidof zygote64)/ns/mnt -- ls /apex/com.android.conscrypt/cacerts | wc -l' &&
    adb shell "d=/data/misc/user/0/cacerts-added; mkdir -p \$d && cp /data/local/tmp/ca/$name \$d/ && chown -R system:system \$d && chmod 755 \$d && chmod 644 \$d/$name && restorecon -R \$d"
}

say "preparing the site, the phone and the apps ($(nproc) cores, $(free -m | awk '/Mem/{print $7}') MB free)"
certs || fail "certificates"
site > "$OUT/site-build.log" 2>&1 < /dev/null & SITE=$!
phone > "$OUT/phone-setup.log" 2>&1 < /dev/null & PHONE=$!
apks > "$OUT/apks.log" 2>&1 < /dev/null || { tail -20 "$OUT/apks.log"; fail "signing or building the APKs"; }
wait $PHONE || { tail -20 "$OUT/phone-setup.log"; fail "emulator setup"; }
wait $SITE || { tail -30 "$OUT/site-build.log"; fail "building the site"; }

say "starting the site"
cd "$WORK/site"
DATABASE_URL=file:./data/qa-app.db PUBLIC_BASE_URL=https://10.0.2.2:8443 DISABLE_JOBS=1 STRAVA_CLIENT_ID=1234 STRAVA_CLIENT_SECRET=mock \
  NODE_OPTIONS="--import=file://$E2E/strava.mjs" npx next start -p 3000 -H 127.0.0.1 > "$OUT/site.log" 2>&1 < /dev/null &
node "$E2E/tls.mjs" 8443 3000 "$WORK/site.pem" "$WORK/site.key" > "$OUT/requests.log" 2>&1 < /dev/null &
for _ in $(seq 60); do curl -fsS --cacert "$WORK/ca.pem" https://localhost:8443/api/health > /dev/null 2>&1 && break; sleep 1; done
curl -fsS --cacert "$WORK/ca.pem" https://localhost:8443/api/health || { tail -20 "$OUT/site.log"; fail "the site didn't start"; }
echo

say "starting the emulator"
emulator -avd e2e -no-window -gpu swiftshader_indirect -no-snapshot -no-audio -no-boot-anim -camera-back none -camera-front none \
  -memory 4096 -cores 3 -timezone America/New_York > "$OUT/emulator.log" 2>&1 < /dev/null &
timeout 180 adb wait-for-device || { tail -20 "$OUT/emulator.log"; fail "the emulator didn't start"; }
for _ in $(seq 180); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 2; done
[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = 1 ] || { tail -20 "$OUT/emulator.log"; fail "the emulator didn't boot"; }
adb root; sleep 3; timeout 60 adb wait-for-device
placed=$(trust) || fail "trusting the test certificate"
say "authorities in place: $placed"
adb shell 'svc power stayon true; input keyevent 82; wm dismiss-keyguard; settings put global window_animation_scale 0; settings put global transition_animation_scale 0
  settings put secure show_ime_with_hard_keyboard 1; settings put global stay_on_while_plugged_in 7'

say "driving the app"
timeout 2400 node "$E2E/drive.mjs" "$WORK" "$OUT" 2>&1 | tee "$OUT/drive.log"
