#!/usr/bin/env python3
"""Render AltStore / SideStore source JSON for a sideload IPA."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--ipa", required=True, type=Path)
    p.add_argument("--out", required=True, type=Path)
    p.add_argument("--download-url", required=True, help="Public HTTPS URL to the IPA")
    p.add_argument("--version", default="1.0.0")
    p.add_argument("--build", default="1")
    args = p.parse_args()

    if not args.ipa.is_file():
        print(f"missing ipa: {args.ipa}")
        return 1

    size = args.ipa.stat().st_size
    digest = sha256(args.ipa)

    source = {
        "name": "VPN Hybrid",
        "identifier": "app.vpnhybrid.source",
        "subtitle": "Бесплатный sideload (как моды)",
        "description": (
            "Unsigned/ldid IPA. SideStore/AltStore подпишут твоим бесплатным Apple ID (7 дней). "
            "Системный Packet Tunnel на free ID часто недоступен — см. ios/SIDELOAD.md."
        ),
        "iconURL": "",
        "headerURL": "",
        "website": args.download_url.rsplit("/", 1)[0],
        "tintColor": "E8E8EA",
        "apps": [
            {
                "name": "VPN Hybrid",
                "bundleIdentifier": "app.vpnhybrid",
                "developerName": "VPN Hybrid",
                "subtitle": "sing-box · sideload",
                "version": args.version,
                "versionDate": __import__("datetime").date.today().isoformat(),
                "versionDescription": f"build {args.build} · free ceiling sideload",
                "downloadURL": args.download_url,
                "localizedDescription": (
                    "Клиент VPN Hybrid. Ставь через SideStore/AltStore/Sideloadly. "
                    "Не удаляй PlugIns при установке."
                ),
                "iconURL": "",
                "tintColor": "E8E8EA",
                "size": size,
                "versions": [
                    {
                        "version": args.version,
                        "date": __import__("datetime").date.today().isoformat(),
                        "localizedDescription": f"build {args.build}",
                        "downloadURL": args.download_url,
                        "size": size,
                        "minOSVersion": "16.0",
                    }
                ],
                "appPermissions": {},
            }
        ],
        "news": [],
        "_vpnHybrid": {
            "sha256": digest,
            "tunnelBundleId": "app.vpnhybrid.tunnel",
            "note": "Do not strip PlugIns / Network Extension when sideloading.",
        },
    }

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(source, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {args.out} sha256={digest}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
