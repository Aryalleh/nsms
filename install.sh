#!/usr/bin/env bash
# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
# Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
#
# Installs or updates the nsms server (nsms-inbox: API-line inbox, phone gateway, admin panel) on a systemd Linux.
#   curl -fsSL https://raw.githubusercontent.com/aryalleh/nsms/api-inbox/install.sh | sudo bash
# While the repository is private, a GitHub token with read access is needed for both downloads; see README.
#
# Options (after "bash -s --"):  --domain sms.example.com   also set up HTTPS with Caddy (only if ports 80/443 are free)
#                                --uninstall                stop and remove the service; config and data are kept
# Environment: GITHUB_TOKEN, NSMS_REF (branch or tag), NSMS_SOURCE (local .tar.gz instead of GitHub),
#              NAVATEL_USERNAME, NAVATEL_PASSWORD (asked for when missing and a terminal is available)
# Running it again updates the program and keeps /etc/nsms-inbox.env and all data.
set -euo pipefail

REPO=aryalleh/nsms
REF=${NSMS_REF:-api-inbox}
ROOT=${NSMS_ROOT:-}                       # tests only: install under this directory
APP=$ROOT/opt/nsms-inbox
CONF=$ROOT/etc/nsms-inbox.env
UNIT=$ROOT/etc/systemd/system/nsms-inbox.service
FILES="nsms_inbox.py nsms_gateway.py nsms_admin.py nsms_api.py nsms_sip.py nsms_voice.py nsms_routes.py nsms_navatel.py admin.html qrcode.js Vazirmatn-Regular.woff2 Vazirmatn-Bold.woff2"
TMP=

say() { printf '==> %s\n' "$*"; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }
conf() { sed -n "s/^$1=//p" "$CONF" 2>/dev/null | tail -1 | sed 's/^"\(.*\)"$/\1/'; }

ask() { # ask PROMPT [secret]; empty without a terminal
  local v=
  if { : </dev/tty; } 2>/dev/null; then
    if [ "${2:-}" = secret ]; then read -rsp "$1" v </dev/tty; echo >/dev/tty; else read -rp "$1" v </dev/tty; fi
  fi
  printf '%s' "$v"
}

fetch() {
  if [ -n "${NSMS_SOURCE:-}" ]; then cp "$NSMS_SOURCE" "$TMP/src.tgz"
  else
    say "Downloading $REPO ($REF) from GitHub"
    # the token goes through a config on stdin, so it does not show up in the process list
    { [ -z "${GITHUB_TOKEN:-}" ] || printf 'header = "Authorization: Bearer %s"\n' "$GITHUB_TOKEN"; } |
      curl -fsSL --retry 2 -K - -o "$TMP/src.tgz" "https://api.github.com/repos/$REPO/tarball/$REF" ||
      die "download failed. If the repository is private, set GITHUB_TOKEN to a token that can read it."
  fi
  mkdir "$TMP/src"
  tar -xzf "$TMP/src.tgz" -C "$TMP/src" --strip-components=1 --no-same-owner
  SRC=$TMP/src/server/nsms-inbox
  local f
  for f in $FILES nsms-inbox.service; do [ -f "$SRC/$f" ] || die "$f is missing from the download"; done
  python3 -c 'import ast,sys
for f in sys.argv[1:]: ast.parse(open(f, encoding="utf-8").read(), f)' "$SRC"/*.py
}

write_conf() { # adds what is missing, never changes a value that is set
  local user=${NAVATEL_USERNAME:-} pass=${NAVATEL_PASSWORD:-}
  if [ ! -e "$CONF" ] && [ -z "$user" ]; then
    user=$(ask "Navatel panel username (Enter to skip the API line): ")
    [ -z "$user" ] || pass=$(ask "Navatel panel password: " secret)
  fi
  mkdir -p "$(dirname "$CONF")"
  NU=$user NP=$pass python3 - "$CONF" <<'PY'
import os, re, secrets, sys
path = sys.argv[1]
text = open(path, encoding="utf-8").read() if os.path.exists(path) else "# nsms-inbox config; after a change: systemctl restart nsms-inbox\n"
want = {"NAVATEL_USERNAME": os.environ["NU"], "NAVATEL_PASSWORD": os.environ["NP"], "APP_KEY": secrets.token_urlsafe(32),
        "ADMIN_PASSWORD": secrets.token_urlsafe(18), "LISTEN_HOST": "127.0.0.1", "LISTEN_PORT": "8091"}
for k, v in want.items():
    m = re.search(r"^%s=(.*)$" % k, text, re.M)
    if m and m.group(1).strip().strip('"'):
        continue
    if "\n" in v or "\r" in v:
        sys.exit("error: line break in " + k)
    line = '%s="%s"' % (k, v.replace("\\", "\\\\").replace('"', '\\"')) if v else k + "="
    text = text[:m.start()] + line + text[m.end():] if m else text.rstrip("\n") + "\n" + line + "\n"
fd = os.open(path + ".new", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
with os.fdopen(fd, "w", encoding="utf-8") as f:
    f.write(text)
os.chmod(path + ".new", 0o600)
os.replace(path + ".new", path)
PY
}

healthy() {
  local i port; port=$(conf LISTEN_PORT)
  for i in 1 2 3 4 5 6 7 8; do
    curl -fsS -m 3 "http://127.0.0.1:${port:-8091}/health" >/dev/null 2>&1 && return 0
    sleep 1
  done
  return 1
}

install_app() {
  local f old=
  mkdir -p "$APP" "$(dirname "$UNIT")"
  if [ -f "$APP/nsms_inbox.py" ]; then
    old=$TMP/old; mkdir "$old"
    for f in $FILES; do [ ! -f "$APP/$f" ] || cp -p "$APP/$f" "$old/"; done
    [ ! -f "$UNIT" ] || cp -p "$UNIT" "$old/"
  fi
  for f in $FILES; do install -m 644 "$SRC/$f" "$APP/$f"; done
  install -m 644 "$SRC/nsms-inbox.service" "$UNIT"
  systemctl daemon-reload
  systemctl enable nsms-inbox >/dev/null 2>&1 || true
  systemctl restart nsms-inbox || true
  if healthy; then say "nsms-inbox is running"; return; fi
  journalctl -u nsms-inbox -n 15 --no-pager >&2 || true
  if [ -n "$old" ]; then
    say "The new version did not start; putting the old one back"
    for f in $FILES; do if [ -f "$old/$f" ]; then cp -p "$old/$f" "$APP/$f"; else rm -f "$APP/$f"; fi; done
    [ ! -f "$old/nsms-inbox.service" ] || cp -p "$old/nsms-inbox.service" "$UNIT"
    systemctl daemon-reload; systemctl restart nsms-inbox || true
  fi
  die "nsms-inbox did not start (see the log above)"
}

caddy_block() { printf '%s {\n\thandle /nsms/* {\n\t\treverse_proxy 127.0.0.1:%s\n\t}\n}\n' "$1" "$(conf LISTEN_PORT)"; }

setup_https() {
  local file=$ROOT/etc/caddy/Caddyfile
  if [ -e "$file" ] || command -v caddy >/dev/null || ss -ltnH 2>/dev/null | awk '{print $4}' | grep -qE ':(80|443)$'; then
    say "A web server is already here, so its config was not changed. For Caddy, add:"
    caddy_block "$1"; return
  fi
  command -v apt-get >/dev/null || { say "Install Caddy, then use this config:"; caddy_block "$1"; return; }
  say "Installing Caddy for https://$1"
  DEBIAN_FRONTEND=noninteractive apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -y -qq caddy >/dev/null
  caddy_block "$1" > "$file"
  systemctl restart caddy
}

main() {
  local domain= uninstall=
  while [ $# -gt 0 ]; do case $1 in
    --domain) domain=${2:-}; [[ $domain =~ ^[A-Za-z0-9.-]+$ ]] || die "bad domain"; shift 2;;
    --uninstall) uninstall=1; shift;;
    *) die "unknown option: $1";;
  esac; done
  [ -n "$ROOT" ] || [ "$(id -u)" = 0 ] || die "run as root (sudo)"
  command -v systemctl >/dev/null || die "systemd is required"
  if [ -n "$uninstall" ]; then
    systemctl disable --now nsms-inbox 2>/dev/null || true
    rm -f "$UNIT"; for f in $FILES; do rm -f "$APP/$f"; done; systemctl daemon-reload
    say "Removed. Kept: $CONF and /var/lib/nsms-inbox"; return
  fi
  for c in python3 curl tar; do command -v $c >/dev/null || die "$c is required (apt-get install -y $c)"; done
  python3 -c 'import sys,sqlite3; sys.exit(sys.version_info < (3, 8))' || die "Python 3.8 or newer with sqlite3 is required"
  TMP=$(mktemp -d); trap 'rm -rf "$TMP"' EXIT
  fetch
  write_conf
  install_app
  [ -z "$domain" ] || setup_https "$domain"
  local url="https://${domain:-YOUR-DOMAIN}/nsms"
  cat <<TXT

nsms server is ready.
  Admin panel:       $url/admin
  App, service URL:  $url
  Show the admin password and app key:
    sudo grep -E '^(ADMIN_PASSWORD|APP_KEY)=' $CONF
TXT
  [ -n "$domain" ] || echo "  It listens on 127.0.0.1 only: put HTTPS in front of it, or run again with --domain."
}

main "$@"
