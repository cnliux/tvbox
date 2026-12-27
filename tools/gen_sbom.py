#!/usr/bin/env python3
"""生成最小 CycloneDX SBOM（从 app/gradle.lockfile 提取依赖坐标）。"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LOCKFILE = ROOT / "app" / "gradle.lockfile"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", default="dist/sbom.cdx.json")
    args = parser.parse_args()
    components = []
    seen = set()
    if LOCKFILE.is_file():
        for line in LOCKFILE.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            coord = line.split("=", 1)[0]
            parts = coord.split(":")
            if len(parts) < 3:
                continue
            group, name, version = parts[0], parts[1], parts[2]
            key = (group, name, version)
            if key in seen:
                continue
            seen.add(key)
            components.append({
                "type": "library",
                "group": group,
                "name": name,
                "version": version,
                "purl": f"pkg:maven/{group}/{name}@{version}",
            })
    payload = {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "version": 1,
        "metadata": {
            "tools": [{"vendor": "tvbox", "name": "gen_sbom.py"}],
        },
        "components": components,
    }
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"SBOM written: {out} ({len(components)} components)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
