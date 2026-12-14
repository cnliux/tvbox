#!/usr/bin/env python3
"""把 Android lint 的 XML 报告里的 Error 级问题转成 ::error:: 注解输出。

lint 的 Actions 日志需要登录才能拉取；annotations 无需登录即可读。
Android lint 步骤失败时由本脚本解析 app/build/reports/lint-results-debug.xml，
把 severity="Error"（不含基线内的）逐条输出为注解，便于远程定位。

用法：
    python3 tools/diagnose_lint_errors.py --xml app/build/reports/lint-results-debug.xml
"""

from __future__ import annotations

import argparse
import pathlib
import sys
import xml.etree.ElementTree as ET


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--xml", required=True, help="lint-results-debug.xml 路径")
    parser.add_argument("--max", type=int, default=30, help="最多输出的注解条数")
    args = parser.parse_args()
    path = pathlib.Path(args.xml)
    if not path.exists():
        print(f"::error title=Lint diagnosis::lint 报告不存在: {args.xml}")
        return 0
    try:
        root = ET.parse(path).getroot()
    except ET.ParseError as error:
        print(f"::error title=Lint diagnosis::lint 报告解析失败: {error}")
        return 0
    count = 0
    for issue in root.iter("issue"):
        if (issue.get("severity") or "").lower() != "error":
            continue
        message = (issue.get("message") or "").strip()
        check_id = issue.get("id") or "?"
        # lint XML 里 location 可能多条（解释处/引用处），取第一条。
        location = issue.find("location")
        file_attr = (location.get("file") if location is not None else "") or ""
        line_attr = (location.get("line") if location is not None else "") or ""
        props = []
        if file_attr:
            props.append(f"file={file_attr}")
        if line_attr:
            props.append(f"line={line_attr}")
        props.append(f"title=Lint error: {check_id}")
        text = f"{message} [{check_id}]".replace("\n", " ")[:400]
        print("::error " + ",".join(props) + "::" + text)
        count += 1
        if count >= args.max:
            print(f"::error title=Lint diagnosis::还有更多 Error 未展示，共超出上限 {args.max} 条")
            break
    if count == 0:
        print("::error title=Lint diagnosis::lint 失败但 XML 报告里没有 Error 级条目，请查看 Actions 日志原文")
    return 0


if __name__ == "__main__":
    sys.exit(main())
