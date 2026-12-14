#!/usr/bin/env python3
"""把 Gradle 编译失败日志里的 Kotlin/Java 错误转成 ::error:: 注解输出。

CI 上 Compile Kotlin 步骤的原始日志需要登录才能拉取（check-run annotations
无需登录即可读）。Compile 步骤用 `tee` 落一份日志文件，失败时由本脚本解析，
让 "Compile Kotlin failure" 直接在 annotations 里看到具体报错（文件+行号+消息）。

用法：
    python3 tools/diagnose_compile_errors.py --log build/compile-debug.log

不修改退出码：编译步骤本身已负责失败信号，本脚本只负责把错误带出来。
"""

from __future__ import annotations

import argparse
import pathlib
import re
import sys

# Kotlin: e: file:///path/File.kt:12:34 message
KOTLIN_ERROR = re.compile(r"^e: (?:(?:file:)?/*(?P<file>[^:]+):(?P<line>\d+)(?::\d+)?)?\s*(?P<msg>.*)$")
# Java: path/File.java:12: error: message
JAVA_ERROR = re.compile(r"^(?P<file>[^\s:]+\.java):(?P<line>\d+):\s*error:\s*(?P<msg>.*)$")


def emit(file: str, line: str, msg: str) -> None:
    msg = msg.strip() or "编译失败（无详细消息）"
    props = []
    if file:
        props.append(f"file={file}")
    if line:
        props.append(f"line={line}")
    props.append(f"title=Compile error: {pathlib.Path(file).name if file else 'unknown'}")
    annotation = "::error " + ",".join(props) + "::" + msg.replace("\n", " ")[:400]
    print(annotation)


def diagnose(text: str) -> int:
    count = 0
    for raw in text.splitlines():
        line = raw.rstrip("\n")
        match = KOTLIN_ERROR.match(line)
        if match:
            emit(match.group("file") or "", match.group("line") or "", match.group("msg"))
            count += 1
            continue
        match = JAVA_ERROR.match(line)
        if match:
            emit(match.group("file"), match.group("line"), match.group("msg"))
            count += 1
    if count == 0:
        # 没匹配到结构化错误时，把 failure 字样附近的行带出来兜底。
        tail = [ln for ln in text.splitlines() if "FAILURE" in ln or "Caused by" in ln]
        for ln in tail[-5:]:
            print(f"::error title=Compile failure::{ln.strip()[:400]}")
        if not tail:
            print("::error title=Compile failure::未在日志中定位到具体编译错误行，请查看 Actions 日志原文")
    return count


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--log", required=True, help="Compile Kotlin 步骤 tee 出来的日志文件")
    args = parser.parse_args()
    path = pathlib.Path(args.log)
    if not path.exists():
        print(f"::error title=Compile diagnosis::日志文件不存在: {args.log}")
        return 0
    text = path.read_text(encoding="utf-8", errors="replace")
    diagnose(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
