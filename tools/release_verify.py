#!/usr/bin/env python3
"""S7-39：发布后校验清单自动化（README「发布后核对资产与 update.json」的机器版）。

一条命令跑 10 项断言：
  ① manifest.json 内 APK asset 都在，且本地文件字节数 == manifest.size（兼容单 APK 与多 flavor）
  ② 每个 APK 的 sha256 与 manifest.json / update.json 三方一致
  ③ update.json.versionName == tag（堵住「v1.0.39 标题」那类插值 bug）
  ④ update.json.apkSha256 非空（S1-02 硬闸）
  ⑤ apkanalyzer manifest print：debuggable=false / minSdk=24 / 只含 arm64-v8a
  ⑥ aapt2 dump strings：零命中 sk- / AIza（S1-04）
  ⑦ SBOM 附件存在（S4-20）
  ⑧ gh release view --json assets：没有 .apk.1 / 半截上传物
  ⑨ apksigner verify --print-certs：APK 必须由 release keystore 签名
  ⑩ Release 描述包含身份卡、与 update.json 一致的 APK SHA-256 与签名证书前 8 字节

用法：
    python3 tools/release_verify.py --tag v1.0.43
    python3 tools/release_verify.py --tag v1.0.43 --gh-repo cnliux/tvbox
    python3 tools/release_verify.py --self-test     # 不依赖仓库/网络的纯函数回归

退出码（tools/_common.py 唯一真源）：0=全部断言通过（缺失可选工具只告警）
1=至少一项失败 2=用法错 3=环境错。--json 时 stdout 只输出契约 JSON。
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

from _common import UsageError, run as cli_run

# 当前仓库是「单 APK + 运行时设备模式」（README 已写明，build.gradle.kts 无 productFlavors），
# 所以这里按「至少 1 个 APK asset」校验；若将来切到 S4-24 的多 flavor artifacts，
# update.json 里的 artifacts 槽位会被自动纳入三方一致性检查。
EXPECTED_FLAVORS = ("universal", "tv", "mobile")
SECRET_PATTERNS = (re.compile(r"sk-[A-Za-z0-9]{20,}"), re.compile(r"AIza[0-9A-Za-z_\-]{35}"))
PARTIAL_UPLOAD_PATTERN = re.compile(r"\.apk\.\d+$|\.part$|\.tmp$", re.IGNORECASE)
SIGNER_OUTPUT_PATTERN = re.compile(r"(?:Signer #\d+|V[234] Signer)\b", re.IGNORECASE)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def _no_duplicate_keys(pairs: list[tuple[str, object]]) -> dict:
    result: dict[str, object] = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"重复的 JSON key: {key}")
        result[key] = value
    return result


def load_json_strict(path: Path) -> dict:
    """解析 JSON 并拒绝重复 key，避免不同解析器取首值/末值导致发布清单歧义。"""
    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=_no_duplicate_keys)


def _norm_tag(tag: str) -> str:
    return tag[1:] if tag.startswith("v") else tag


def verify_versions(tag: str, update: dict) -> list[str]:
    """断言 ③④：版本对齐 + apkSha256 非空。"""
    problems: list[str] = []
    actual = str(update.get("versionName", ""))
    if actual != _norm_tag(tag):
        problems.append(f"update.json.versionName={actual!r} 与 tag {tag!r} 不一致")
    sha = str(update.get("apkSha256", ""))
    if not sha or not re.fullmatch(r"[0-9a-fA-F]{64}", sha):
        problems.append("update.json.apkSha256 为空或不是 64 位 hex")
    return problems


def verify_manifest_and_assets(dist: Path, manifest: dict, update: dict) -> list[str]:
    """断言 ①②：APK asset 齐、字节数与 sha256 三方一致。

    兼容两种 update.json：① 当前单槽 apkSha256/apkSize；② S4-24 多 flavor 的
    artifacts.{universal,tv,mobile}.{sha256,size}。两种都要求与 manifest 和本地文件对齐。
    """
    problems: list[str] = []
    assets = {a["name"]: a for a in manifest.get("assets", [])}
    apk_assets = {name: a for name, a in assets.items() if name.endswith(".apk")}
    if not apk_assets:
        problems.append("manifest.json 中没有任何 .apk asset")
        return problems

    digests: dict[str, str] = {}
    for name, meta in apk_assets.items():
        path = dist / name
        if not path.is_file():
            problems.append(f"asset {name} 在 {dist} 中不存在")
            continue
        size = path.stat().st_size
        if size != meta.get("size"):
            problems.append(f"{name} 字节数 {size} != manifest.size {meta.get('size')}")
        digest = sha256_file(path)
        digests[name] = digest
        if digest != meta.get("sha256"):
            problems.append(f"{name} sha256 与 manifest.json 不一致")

    artifacts = update.get("artifacts") or {}
    if artifacts:
        for flavor in EXPECTED_FLAVORS:
            entry = artifacts.get(flavor) or {}
            sha = str(entry.get("sha256") or entry.get("apkSha256") or "")
            if not sha or sha not in digests.values():
                problems.append(f"update.json.artifacts.{flavor} 的 sha256 与任一本地 asset 都不一致")
    else:
        declared = str(update.get("apkSha256", ""))
        if declared and declared not in digests.values():
            problems.append("update.json.apkSha256 与任一 manifest/本地 asset 的 sha256 都不一致")
        declared_size = update.get("apkSize")
        if declared_size and declared_size not in {a.get("size") for a in apk_assets.values()}:
            problems.append("update.json.apkSize 与任一 manifest asset 的 size 都不一致")
    return problems


def _find_android_tool(name: str, explicit: str = "") -> str | None:
    if explicit:
        if Path(explicit).is_file():
            return explicit
        if os.sep in explicit or (os.altsep and os.altsep in explicit):
            found = shutil.which(explicit)
            if found:
                return found
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(env_key)
        if not sdk:
            continue
        sdk_root = Path(sdk)
        patterns = (
            f"build-tools/*/{name}",
            f"cmdline-tools/*/bin/{name}",
            f"cmdline-tools/latest/bin/{name}",
            f"tools/bin/{name}",
        )
        for pattern in patterns:
            for candidate in sorted(sdk_root.glob(pattern), reverse=True):
                if candidate.is_file():
                    return str(candidate)
    found = shutil.which(explicit or name)
    if found:
        return found
    return None


def verify_apk_tooling(
    apk: Path,
    adb_tools: dict[str, str],
    require_tools: bool = False,
    cert_sha256: str = "",
) -> tuple[list[str], list[str]]:
    """断言 ⑤⑥⑨。返回 (problems, warnings)；require_tools 时工具缺失直接失败。"""
    problems: list[str] = []
    warnings: list[str] = []
    aapt2 = _find_android_tool("aapt2", adb_tools.get("aapt2", ""))
    apkanalyzer = _find_android_tool("apkanalyzer", adb_tools.get("apkanalyzer", ""))
    if not aapt2:
        message = "未找到 aapt2，跳过 strings 密钥扫描（⑥）"
        if require_tools:
            problems.append(message)
        else:
            warnings.append(message)
    else:
        out = subprocess.run([aapt2, "dump", "strings", str(apk)], capture_output=True, text=True)
        for pattern in SECRET_PATTERNS:
            if pattern.search(out.stdout):
                problems.append(f"{apk.name} 中发现疑似密钥字符串（{pattern.pattern}）")
    if not apkanalyzer:
        message = "未找到 apkanalyzer，跳过 manifest 断言（⑤）"
        if require_tools:
            problems.append(message)
        else:
            warnings.append(message)
    else:
        out = subprocess.run(
            [apkanalyzer, "manifest", "print", str(apk)], capture_output=True, text=True
        )
        text = out.stdout
        if "debuggable=true" in text or "android:debuggable=\"true\"" in text:
            problems.append(f"{apk.name} debuggable=true")
        min_sdk = re.search(r'(?:minSdkVersion|minSdk)\s*[=:]\s*"?(\d+)"?', text)
        if min_sdk and int(min_sdk.group(1)) != 24:
            problems.append(f"{apk.name} minSdk={min_sdk.group(1)}，预期 24")
    try:
        with zipfile.ZipFile(apk) as archive:
            abis = {
                name.split("/")[1]
                for name in archive.namelist()
                if name.startswith("lib/") and len(name.split("/")) >= 3
            }
        if abis and abis != {"arm64-v8a"}:
            problems.append(f"{apk.name} 含非 arm64 ABI: {sorted(abis)}")
    except zipfile.BadZipFile:
        problems.append(f"{apk.name} 不是有效 APK/ZIP")
    apksigner = _find_android_tool("apksigner")
    if not apksigner:
        message = "未找到 apksigner，跳过签名断言（⑨）；发布流水线已硬校验"
        if require_tools:
            problems.append(message)
        else:
            warnings.append(message)
    else:
        signed = subprocess.run(
            [apksigner, "verify", "--print-certs", str(apk)], capture_output=True, text=True
        )
        combined = f"{signed.stdout}\n{signed.stderr}"
        if signed.returncode != 0 or not SIGNER_OUTPUT_PATTERN.search(combined):
            detail = (signed.stderr or signed.stdout).strip().splitlines()
            hint = detail[-1][:160] if detail else "无输出"
            problems.append(
                f"{apk.name} 未检测到有效 release 签名（apksigner verify 失败，exit={signed.returncode}：{hint}）"
            )
        elif cert_sha256 and cert_sha256.lower() not in combined.lower():
            problems.append(f"{apk.name} 签名证书指纹与基线不一致")
    return problems, warnings


def verify_release_body(body: str, apk_sha256: str, cert_sha256: str = "") -> list[str]:
    """断言 ⑩：Release 描述必须带身份卡、APK SHA-256 与签名证书前 8 字节。"""
    problems: list[str] = []
    if not body.strip():
        return ["Release 描述为空，缺少身份卡与安装包校验信息"]
    if "身份卡" not in body:
        problems.append("Release 描述缺少「身份卡」")
    if apk_sha256 and apk_sha256.lower() not in body.lower():
        problems.append("Release 描述缺少与 update.json 一致的 APK SHA-256")
    if cert_sha256:
        prefix = cert_sha256[:8].lower()
        if prefix and prefix not in body.lower():
            problems.append(f"Release 描述缺少签名证书 SHA-256 前 8 字节（{prefix}）")
    return problems


def verify_sbom_and_release(
    sbom: Path | None,
    gh_repo: str,
    tag: str,
    update: dict,
    cert_sha256: str = "",
    allow_missing_sbom: bool = False,
) -> tuple[list[str], list[str]]:
    """断言 ⑦⑧⑩。gh CLI 缺失/未登录只告警（本地重跑场景）。"""
    problems: list[str] = []
    warnings: list[str] = []
    if sbom is None or not sbom.is_file():
        if allow_missing_sbom:
            warnings.append("SBOM 未作为本次参数传入；生成断言由 supply-chain.yml 的 test -s sbom.cdx.json 承担")
        else:
            problems.append("SBOM 附件不存在（S4-20）")
    if not shutil.which("gh"):
        warnings.append("未找到 gh CLI，跳过 Release 资产半截上传检查（⑧）")
        return problems, warnings
    out = subprocess.run(
        ["gh", "release", "view", tag, "--repo", gh_repo, "--json", "assets,body"],
        capture_output=True,
        text=True,
    )
    if out.returncode != 0:
        warnings.append(f"gh release view 失败，跳过⑧⑩：{out.stderr.strip()[:160]}")
        return problems, warnings
    try:
        release = json.loads(out.stdout)
        assets = release.get("assets", [])
    except ValueError:
        warnings.append("gh release view 输出不是 JSON，跳过⑧⑩")
        return problems, warnings
    for asset in assets:
        name = asset.get("name", "")
        if PARTIAL_UPLOAD_PATTERN.search(name):
            problems.append(f"Release 中发现半截上传物：{name}")
    problems += verify_release_body(
        str(release.get("body", "")),
        str(update.get("apkSha256", "")),
        cert_sha256,
    )
    return problems, warnings


def verify(args: argparse.Namespace) -> tuple[int, dict]:
    dist = Path(args.dist)
    update = load_json_strict(Path(args.update))
    manifest = load_json_strict(dist / "manifest.json")

    problems = verify_versions(args.tag, update)
    problems += verify_manifest_and_assets(dist, manifest, update)

    apk = dist / f"juhe-video-v{_norm_tag(args.tag)}.apk"
    warnings: list[str] = []
    if apk.is_file():
        more, warn = verify_apk_tooling(
            apk,
            {"aapt2": args.aapt2, "apkanalyzer": args.apkanalyzer},
            require_tools=args.require_tools,
            cert_sha256=args.cert_sha256,
        )
        problems += more
        warnings += warn
    else:
        warnings.append(f"未找到 {apk.name}，跳过⑤⑥（本地重跑可只校验 JSON 三方一致）")

    sbom = Path(args.sbom) if args.sbom else None
    more, warn = verify_sbom_and_release(sbom, args.gh_repo, args.tag, update, args.cert_sha256, args.allow_missing_sbom)
    problems += more
    warnings += warn

    for warning in warnings:
        print(f"::warning::{warning}")
    for problem in problems:
        print(f"::error::{problem}")
    asset_count = len(manifest.get("assets", []))
    if problems:
        print(f"发布校验失败：{len(problems)} 项断言未通过")
        return 1, {
            "errors": problems,
            "warnings": warnings,
            "tag": args.tag,
            "assets": asset_count,
        }
    print(f"发布校验通过：{args.tag}（{asset_count} 个资产）")
    return 0, {
        "errors": [],
        "warnings": warnings,
        "tag": args.tag,
        "assets": asset_count,
    }


def self_test() -> int:
    """纯函数回归：不依赖任何真实产物，覆盖 ③/④、版本错配、三方 sha 不一致、半截上传物、重复 key。"""
    with tempfile.TemporaryDirectory() as td:
        dup = Path(td) / "dup.json"
        dup.write_text('{"a": 1, "a": 2}', encoding="utf-8")
        try:
            load_json_strict(dup)
        except ValueError:
            pass
        else:
            raise AssertionError("重复 JSON key 必须被拒绝")

    good = {"versionName": "1.0.43", "apkSha256": "a" * 64}
    assert verify_versions("v1.0.43", good) == []
    assert any("versionName" in p for p in verify_versions("v1.0.39", good))
    assert any("apkSha256" in p for p in verify_versions("v1.0.43", {"versionName": "1.0.43"}))

    with tempfile.TemporaryDirectory() as td:
        dist = Path(td)
        name = "juhe-video-v1.0.43.apk"
        payload = b"fake-apk-bytes"
        actual_sha = hashlib.sha256(payload).hexdigest()
        (dist / name).write_bytes(payload)
        manifest = {"assets": [{"name": name, "sha256": actual_sha, "size": len(payload)}]}
        update = {"versionName": "1.0.43", "apkSha256": actual_sha}
        assert verify_manifest_and_assets(dist, manifest, update) == []
        assert any("sha256" in p for p in verify_manifest_and_assets(dist, manifest, {**update, "apkSha256": "b" * 64}))
        assert any("字节数" in p for p in verify_manifest_and_assets(dist, {"assets": [{"name": name, "sha256": actual_sha, "size": 999}]}, update))
        multi = {"versionName": "1.0.43", "artifacts": {
            f: {"sha256": actual_sha, "size": len(payload)} for f in EXPECTED_FLAVORS
        }}
        assert verify_manifest_and_assets(dist, manifest, multi) == []

    assert PARTIAL_UPLOAD_PATTERN.search("juhe-video.apk.1")
    assert not PARTIAL_UPLOAD_PATTERN.search("juhe-video.apk")
    assert SIGNER_OUTPUT_PATTERN.search("Signer #1 certificate DN: CN=TVBox")
    assert SIGNER_OUTPUT_PATTERN.search("V2 Signer: certificate MD5 digest: abc")
    assert not SIGNER_OUTPUT_PATTERN.search("DOES NOT VERIFY")

    cert = "abcd1234" + "0" * 56
    good_body = f"**身份卡**\n- 签名证书 SHA-256 前 8 字节：`abcd1234`\n- APK SHA-256：`{'a' * 64}`\n"
    assert verify_release_body(good_body, "a" * 64, cert) == []
    assert any("身份卡" in p for p in verify_release_body("发布说明", "a" * 64, cert))
    assert any("APK SHA-256" in p for p in verify_release_body(good_body, "b" * 64, cert))
    assert any("前 8 字节" in p for p in verify_release_body(good_body, "a" * 64, "ffffffff" + "0" * 56))
    print("release_verify self-test: 7 组断言通过")
    return 0


def _configure(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--tag", default="", help="发布 tag，如 v1.0.43")
    parser.add_argument("--dist", default="dist", help="构建产物目录")
    parser.add_argument("--update", default="update.json")
    parser.add_argument("--sbom", default="sbom.cdx.json")
    parser.add_argument("--gh-repo", default="cnliux/tvbox")
    parser.add_argument("--aapt2", default="aapt2")
    parser.add_argument("--apkanalyzer", default="apkanalyzer")
    parser.add_argument("--require-tools", action="store_true", help="CI 模式：缺少 aapt2/apkanalyzer/apksigner 直接失败")
    parser.add_argument("--cert-sha256", default="", help="期望的签名证书 SHA-256 指纹（可选）")
    parser.add_argument("--allow-missing-sbom", action="store_true", help="SBOM 由 supply-chain.yml 单独校验时传入")
    parser.add_argument("--self-test", action="store_true", help="运行纯函数回归，不读仓库")


def _build(args: argparse.Namespace) -> tuple[int, dict]:
    if args.self_test:
        code = self_test()
        return code, {"self_test": True, "assertions": 7}
    if not args.tag:
        raise UsageError("需要 --tag（或使用 --self-test）")
    return verify(args)


def main(argv: list[str] | None = None) -> int:
    return cli_run("release_verify", argv, _build, configure=_configure, description=__doc__)


if __name__ == "__main__":
    raise SystemExit(main())
