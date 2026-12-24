#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE.
# Puts a built APK on the server; phones with automatic update install it within about six hours.
# Usage: server/publish-app.sh root@SERVER [android/build/nsms.apk]      (needs aapt in PATH)
set -euo pipefail
HOST=$1; APK=${2:-android/build/nsms.apk}; DIR=/opt/nsms-inbox/app
B=$(aapt dump badging "$APK" | head -1)
[[ $B =~ name=\'ir.nsms.app\'.*versionCode=\'([0-9]+)\'.*versionName=\'([0-9.]+)\' ]] || { echo "not an nsms APK"; exit 1; }
J="{\"code\": ${BASH_REMATCH[1]}, \"name\": \"${BASH_REMATCH[2]}\", \"size\": $(stat -c %s "$APK"), \"sha256\": \"$(sha256sum "$APK" | cut -d' ' -f1)\"}"
ssh "$HOST" "mkdir -p $DIR && cat > $DIR/nsms.apk.new" < "$APK"
ssh "$HOST" "cat > $DIR/app.json.new && chmod 644 $DIR/*.new && mv $DIR/nsms.apk.new $DIR/nsms.apk && mv $DIR/app.json.new $DIR/app.json && cat $DIR/app.json" <<< "$J"
