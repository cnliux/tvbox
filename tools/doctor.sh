#!/usr/bin/env bash
# T8-47：一条命令自检本地环境，并给出「还差几步 / 预计几分钟」。
# 退出码：0=可构建  1=有缺失（stdout 仍给完整清单，CI 可按 1 走 skipped）
set -uo pipefail
cd "$(dirname "$0")/.."

OK="✅"; WARN="⚠️ "; BAD="❌"
missing=0

check_cmd() { # label, command, hint
  local label="$1" cmd="$2" hint="$3"
  if command -v "$cmd" >/dev/null 2>&1; then
    echo "$OK $label  $($cmd --version 2>&1 | head -1)"
  else
    echo "$BAD $label  未找到 $cmd → $hint"
    missing=$((missing+1))
  fi
}

echo "── 聚合视频 本地环境体检 ─────────────────────────────"

# JDK / javac
check_cmd "JDK    " java "安装 JDK 17，并设置 JAVA_HOME=/path/to/jdk17"
if command -v javac >/dev/null 2>&1; then echo "$OK javac  on PATH"; else
  echo "$BAD javac  不在 PATH → export PATH=\$JAVA_HOME/bin:\$PATH"; missing=$((missing+1)); fi

# ANDROID_HOME / SDK
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] && [ -f local.properties ]; then
  SDK=$(sed -n 's/^sdk.dir=//p' local.properties | head -1)
fi
if [ -n "$SDK" ] && [ -d "$SDK" ]; then echo "$OK ANDROID_HOME  $SDK"
else echo "$BAD ANDROID_HOME  未配置 → export ANDROID_HOME=/path/to/android-sdk（或写 local.properties 的 sdk.dir）"; missing=$((missing+1)); fi

# Git hooks（存在即提示，不强制）
if [ -d .git/hooks ] && ls .git/hooks/*.sample >/dev/null 2>&1; then
  echo "$WARN Git hooks  仍是样例；可选：配置 pre-commit 跑 just lint"
else
  echo "$OK Git hooks  已配置或无需配置"
fi

# Gradle wrapper
if [ -f gradlew ] && [ -f gradle/wrapper/gradle-wrapper.jar ]; then echo "$OK Gradle wrapper  ready"
else echo "$BAD Gradle wrapper  缺失 → 从仓库恢复 gradle/wrapper/"; missing=$((missing+1)); fi

echo "──────────────────────────────────────────"
if [ "$missing" -eq 0 ]; then
  echo "结论：环境齐全，可离线 assembleDebug。下一步：just test && just smoke"
  exit 0
else
  echo "结论：还差 $missing 步就能编，预计 $((missing*2)) 分钟。补齐后重跑 ./tools/doctor.sh"
  exit 1
fi
