#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

if ! command -v xcodegen >/dev/null 2>&1; then
  echo "Install XcodeGen: brew install xcodegen"
  exit 1
fi

xcodegen generate
echo "Generated VPNHybrid.xcodeproj"
echo "Open: open VPNHybrid.xcodeproj"
echo "Then set DEVELOPMENT_TEAM and add Frameworks/Libbox.xcframework to PacketTunnel."
