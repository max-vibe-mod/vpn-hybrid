#!/usr/bin/env python3
"""Windows-friendly smoke check for the iOS scaffold (no Xcode required)."""

from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

REQUIRED = [
    "project.yml",
    "README.md",
    "Shared/Constants.swift",
    "Shared/Models.swift",
    "Shared/Prefs.swift",
    "Shared/ConfigBuilder.swift",
    "Shared/NodePolicy.swift",
    "Shared/AppGroup.swift",
    "VPNHybrid/VPNHybridApp.swift",
    "VPNHybrid/ContentView.swift",
    "VPNHybrid/VpnManager.swift",
    "VPNHybrid/AppModel.swift",
    "VPNHybrid/Theme.swift",
    "VPNHybrid/Views/HomeView.swift",
    "VPNHybrid/Views/ServersView.swift",
    "VPNHybrid/Views/SettingsView.swift",
    "VPNHybrid/Views/Components.swift",
    "VPNHybrid/VPNHybrid.entitlements",
    "VPNHybrid/Info.plist",
    "PacketTunnel/PacketTunnelProvider.swift",
    "PacketTunnel/PacketTunnel.entitlements",
    "PacketTunnel/Info.plist",
    "Tests/ConfigBuilderTests.swift",
    "Scripts/generate_project.sh",
    "ExportOptions.plist",
    "SIMULATOR.md",
    "SIDELOAD.md",
    "Scripts/package_sideload_ipa.sh",
    "Scripts/validate_ipa.py",
    "Scripts/render_altstore_source.py",
    "Shared/SigningDiagnostics.swift",
    "VPNHybrid/Views/DiagnosticsView.swift",
]


def main() -> int:
    missing = [p for p in REQUIRED if not (ROOT / p).exists()]
    if missing:
        print("MISSING:")
        for item in missing:
            print(f"  - {item}")
        return 1

    yml = (ROOT / "project.yml").read_text(encoding="utf-8")
    for token in ("app.vpnhybrid", "app.vpnhybrid.tunnel", "PacketTunnel", "VPNHybrid"):
        if token not in yml:
            print(f"project.yml missing token: {token}")
            return 1

    entitlements = (ROOT / "VPNHybrid/VPNHybrid.entitlements").read_text(encoding="utf-8")
    if "packet-tunnel-provider" not in entitlements:
        print("App entitlements missing packet-tunnel-provider")
        return 1
    if "group.app.vpnhybrid" not in entitlements:
        print("App entitlements missing app group")
        return 1

    builder = (ROOT / "Shared/ConfigBuilder.swift").read_text(encoding="utf-8")
    for needle in ('"action": "sniff"', "blockQuic", "fakeip", "hijack-dns"):
        if needle not in builder:
            print(f"ConfigBuilder.swift missing: {needle}")
            return 1

    settings = (ROOT / "VPNHybrid/Views/SettingsView.swift").read_text(encoding="utf-8")
    for block in ("Туннель", "Обход ТСПУ", "Маршрутизация", "Экран", "Приватность"):
        if block not in settings:
            print(f"SettingsView missing block: {block}")
            return 1

    sample = {
        "log": {"level": "error", "timestamp": True},
        "inbounds": [{"type": "tun", "tag": "tun-in", "mtu": 1280, "auto_route": True, "stack": "system"}],
        "route": {"rules": [{"action": "sniff"}, {"protocol": "quic", "action": "reject"}]},
    }
    encoded = json.dumps(sample)
    assert "quic" in encoded and "sniff" in encoded

    print(f"OK — {len(REQUIRED)} paths present under {ROOT}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
