#!/usr/bin/env bash
# RokuPad M0 probe (Linux/macOS/WSL/Git Bash). Usage: ./probe.sh 192.168.1.50 [outdir]
# Requires: curl. Saves fixtures + probe-results.tsv in outdir (default ./fixtures).
set -u
TV="${1:?usage: ./probe.sh <tv-ip> [outdir]}"
OUT="${2:-fixtures}"
BASE="http://${TV}:${ECP_PORT:-8060}"   # ECP_PORT only for testing against the mock server
mkdir -p "$OUT"
LOG="$OUT/probe-results.tsv"
printf 'probe\tstatus\tbytes\tbody_first_120\n' > "$LOG"

record() { # name status file
  local bytes snippet
  bytes=$(wc -c < "$3" 2>/dev/null | tr -d ' ')
  snippet=$(head -c 120 "$3" 2>/dev/null | tr '\r\n\t' '   ')
  printf '%s\t%s\t%s\t%s\n' "$1" "$2" "$bytes" "$snippet" | tee -a "$LOG"
}

get() { # path outfile   (fixed from the spec, which read $2/$3 and aborted under set -u)
  local code
  code=$(curl -sS --max-time 5 -o "$OUT/$2" -w '%{http_code}' "$BASE/$1" 2>/dev/null) || code="ERR"
  record "GET $1" "$code" "$OUT/$2"
}

post() { # path   (path may contain %XX; sent exactly as given)
  local tmp code
  tmp=$(mktemp)
  code=$(curl -sS --max-time 5 -X POST -o "$tmp" -w '%{http_code}' "$BASE/$1" 2>/dev/null) || code="ERR"
  record "POST $1" "$code" "$tmp"
  rm -f "$tmp"
}

echo "== GET probes (fixtures) =="
get query/device-info device-info.xml
get query/active-app  active-app.xml
get query/apps        apps.xml
APPID=$(grep -o 'id="[0-9A-Za-z_.-]*"' "$OUT/apps.xml" 2>/dev/null | head -1 | sed 's/id="//;s/"//')
if [ -n "${APPID:-}" ]; then get "query/icon/$APPID" "icon-$APPID.png"; else echo "no app id found; skipping icon"; fi
echo "Check device-info for: vendor-name model-name software-version serial-number power-mode supports-private-listening"

echo "== Basic keys =="
post keypress/Home
post keypress/VolumeUp
post "search/browse?keyword=test"

echo
echo "On the TV open Home > Search so a text field is focused, then press Enter here."
read -r _
echo "== Literal characters =="
post keypress/Lit_a
post keypress/Lit_%20
post keypress/Lit_+
post keypress/Lit_%2B
post keypress/Lit_%40
post "keypress/Lit_@"
post keypress/Lit_%E2%82%AC
post keypress/Backspace
post keypress/Enter
echo "Write down what actually appeared on the TV for each Lit_ probe (the TSV only has HTTP codes)."

echo
echo "== DESTRUCTIVE section (last) =="
echo "WARNING: if PowerOn fails the TV may drop off the network and need its physical remote/button."
printf 'Type YES to continue, anything else to stop: '
read -r ans
if [ "$ans" = "YES" ]; then
  post keypress/PowerOff
  echo "waiting 20 s for standby..."; sleep 20
  get query/device-info device-info-after-poweroff.xml
  post keypress/PowerOn
  sleep 10
  get query/device-info device-info-after-poweron.xml
  echo "If the TV is on: testing Power (toggle) off then on."
  post keypress/Power; sleep 15; post keypress/Power; sleep 10
  printf 'Also test Sleep? Type YES: '; read -r s2
  [ "$s2" = "YES" ] && post keypress/Sleep
fi
echo "Done. Results: $LOG"
