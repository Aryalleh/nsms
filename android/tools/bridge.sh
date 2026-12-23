#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Starts the nsms SIM audio helper on a phone connected with adb. Needed once after each phone restart
# or app update. Pass extra adb options such as: -s SERIAL
set -euo pipefail
adb "$@" shell 'P=$(pidof nsms_bridge) && kill $P; A=$(pm path ir.nsms.app | head -1 | cut -d: -f2); [ -n "$A" ] || { echo "nsms is not installed"; exit 1; }
CLASSPATH=$A setsid app_process /system/bin --nice-name=nsms_bridge ir.nsms.app.bridge.ShellBridge </dev/null >/data/local/tmp/nsms-bridge.log 2>&1 &
sleep 3; cat /data/local/tmp/nsms-bridge.log'
