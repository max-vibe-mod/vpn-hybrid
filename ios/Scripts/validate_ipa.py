#!/usr/bin/env python3
"""Structural check for sideload IPA (Payload/*.app + optional PlugIns)."""

from __future__ import annotations

import sys
import zipfile
from pathlib import Path


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: validate_ipa.py file.ipa", file=sys.stderr)
        return 2
    ipa = Path(sys.argv[1])
    if not ipa.is_file():
        print(f"missing: {ipa}", file=sys.stderr)
        return 1

    with zipfile.ZipFile(ipa) as zf:
        names = zf.namelist()
    apps = [n for n in names if n.startswith("Payload/") and n.count("/") == 2 and n.endswith(".app/")]
    if not apps:
        # also accept Payload/Foo.app without trailing slash entries
        apps = sorted({"/".join(n.split("/")[:2]) + "/" for n in names if n.startswith("Payload/") and ".app/" in n})
    if not apps:
        print("IPA has no Payload/*.app", file=sys.stderr)
        return 1

    app_prefix = apps[0]
    has_info = any(n == app_prefix + "Info.plist" or n.endswith(".app/Info.plist") for n in names)
    plugin_names = {
        n.split("/PlugIns/", 1)[1].split("/", 1)[0]
        for n in names
        if "/PlugIns/" in n and ".appex" in n
    }
    plugins = sorted(p for p in plugin_names if p.endswith(".appex"))
    print(f"ipa={ipa.name} size={ipa.stat().st_size}")
    print(f"app={app_prefix} info_plist={has_info} plugins={len(plugins)} {plugins}")
    if not has_info:
        print("WARN: Info.plist not found at expected path")
    if not plugins:
        print("WARN: no PacketTunnel .appex inside IPA — VPN extension missing from bundle")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
