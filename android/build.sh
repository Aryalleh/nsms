#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
# ساخت APK بدون Gradle. نیازمندی‌ها (Ubuntu/Debian):
#   sudo apt-get install -y openjdk-17-jdk aapt dalvik-exchange zipalign apksigner android-sdk-platform-23
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
DX=${DX:-/usr/lib/android-sdk/build-tools/debian/dx}
OUT=build
KEYSTORE=${KEYSTORE:-nsms.keystore}

rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/classes"

# پیش‌فرض‌های نسخه شخصی (اختیاری): NSMS_SVC_URL، NSMS_SVC_KEY، NSMS_SRC
# assets/config.js در .gitignore است تا کلید وارد مخزن نشود.
python3 - <<'PY'
import json, os
d = {k: os.environ[e] for k, e in (("svcUrl", "NSMS_SVC_URL"), ("svcKey", "NSMS_SVC_KEY"), ("src", "NSMS_SRC")) if os.environ.get(e)}
open("assets/config.js", "w").write("window.NSMS_DEFAULTS = " + json.dumps(d) + ";\n")
print("==> config.js:", ", ".join(d) or "(بدون پیش‌فرض)")
PY

echo "==> aapt: منابع"
aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -A assets -I "$ANDROID_JAR"

echo "==> javac"
javac -encoding UTF-8 --release 8 -Xlint:-options -nowarn \
  -classpath "$ANDROID_JAR" -d "$OUT/classes" \
  $(find src "$OUT/gen" -name '*.java')

echo "==> dx: classes.dex"
"$DX" --dex --min-sdk-version=21 --output="$OUT/classes.dex" "$OUT/classes"

echo "==> بسته‌بندی APK"
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$ANDROID_JAR" -F "$OUT/unsigned.apk"
(cd "$OUT" && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  echo "==> ساخت کلید امضا ($KEYSTORE)"
  keytool -genkeypair -keystore "$KEYSTORE" -storepass nsms1234 -keypass nsms1234 \
    -alias nsms -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=nsms" >/dev/null 2>&1
fi

echo "==> امضا"
apksigner sign --ks "$KEYSTORE" --ks-pass pass:nsms1234 --key-pass pass:nsms1234 \
  --out "$OUT/nsms.apk" "$OUT/aligned.apk"
apksigner verify "$OUT/nsms.apk"
echo "APK آماده است: android/$OUT/nsms.apk"
