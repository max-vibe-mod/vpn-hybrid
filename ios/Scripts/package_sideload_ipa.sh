#!/usr/bin/env bash
# Max free path: unsigned iphoneos .app → ldid entitlements → Payload IPA.
# Sideloadly/SideStore/AltStore (free Apple ID) or TrollStore (ldid).
set -euo pipefail

APP_PATH="${1:?usage: package_sideload_ipa.sh /path/to/App.app [output.ipa]}"
OUT_IPA="${2:-$PWD/VPNHybrid-sideload.ipa}"

case "$OUT_IPA" in
  /*) ;;
  *) OUT_IPA="$PWD/$OUT_IPA" ;;
esac
mkdir -p "$(dirname "$OUT_IPA")"

if [ ! -d "$APP_PATH" ]; then
  echo "Not an .app: $APP_PATH" >&2
  exit 1
fi

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WORK="$(mktemp -d)"
cleanup() { rm -rf "$WORK"; }
trap cleanup EXIT

mkdir -p "$WORK/Payload"
cp -R "$APP_PATH" "$WORK/Payload/"
APP_NAME="$(basename "$APP_PATH")"
PAYLOAD_APP="$WORK/Payload/$APP_NAME"

sign_macho() {
  local bin="$1"
  local ent="$2"
  [ -f "$bin" ] || return 0
  [ -f "$ent" ] || return 0
  if command -v ldid >/dev/null 2>&1; then
    echo "ldid -S$(basename "$ent") → $(basename "$bin")"
    ldid "-S$ent" "$bin"
  else
    echo "WARN: ldid missing, skip fake-sign for $bin" >&2
  fi
}

# Main binary (PRODUCT_NAME may contain spaces)
MAIN_BIN="$(find "$PAYLOAD_APP" -maxdepth 1 -type f \( -perm -111 -o -name 'VPN Hybrid' -o -name 'VPNHybrid' \) ! -name '*.dylib' | head -n 1 || true)"
if [ -z "$MAIN_BIN" ]; then
  MAIN_BIN="$(find "$PAYLOAD_APP" -maxdepth 1 -type f ! -name 'PkgInfo' ! -name '*.plist' ! -name '*.car' | head -n 1 || true)"
fi
sign_macho "$MAIN_BIN" "$ROOT/VPNHybrid/VPNHybrid.entitlements"

# Embedded Network Extension
if [ -d "$PAYLOAD_APP/PlugIns" ]; then
  for EXT in "$PAYLOAD_APP"/PlugIns/*.appex; do
    [ -d "$EXT" ] || continue
    EXT_BIN="$(find "$EXT" -maxdepth 1 -type f -perm -111 | head -n 1 || true)"
    if [ -z "$EXT_BIN" ]; then
      EXT_BIN="$(find "$EXT" -maxdepth 1 -type f ! -name 'Info.plist' ! -name 'PkgInfo' | head -n 1 || true)"
    fi
    sign_macho "$EXT_BIN" "$ROOT/PacketTunnel/PacketTunnel.entitlements"
  done
else
  echo "WARN: no PlugIns/ — tunnel extension not embedded" >&2
fi

# Strip Apple signatures so Sideloadly/TrollStore re-sign cleanly
find "$PAYLOAD_APP" -name "_CodeSignature" -type d -prune -exec rm -rf {} + 2>/dev/null || true
find "$PAYLOAD_APP" -name "embedded.mobileprovision" -type f -delete 2>/dev/null || true

(
  cd "$WORK"
  zip -qry "$OUT_IPA" Payload
)

python3 "$ROOT/Scripts/validate_ipa.py" "$OUT_IPA"
echo "OK $OUT_IPA ($(du -h "$OUT_IPA" | cut -f1))"
