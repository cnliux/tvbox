# 聚合并可执行入口（T8-49）：新人只需记一个词 `just`。
# 所有命令的唯一真源；CI 和本地都调这里，消灭「我本机是好的」。

set shell := ["bash", "-uc"]

default: doctor

# 环境体检：打印还差几步、预计几分钟
doctor:
    ./tools/doctor.sh

# 构建（单包多端，没有 tv/mobile flavor）
build:
    ./gradlew assembleDebug --console=plain

# 只改 Compose UI：别 assemble
ui:
    ./gradlew :app:compileDebugKotlin --console=plain

# JVM 单测（平台直播已改纯 Kotlin，不再有 Go 单测）
test:
    ./gradlew :app:testDebugUnitTest --console=plain

# 五道 Release 冒烟闸（T4-26）：冒烟脚本检查 release APK，因此依赖 release 构建
smoke:
    ./gradlew assembleRelease --console=plain
    bash tools/verify_release_smoke.sh

# 15 条探针汇总（实现后启用；未实现时打印待办）
audit *ARGS:
    python tools/audit_all.py --fail-on P1 {{ARGS}}

# T7-44/S7-38：外部 JSON 黄金语料 schema 门禁（只读）
schema-check:
    bash tools/check_schema.sh

# Room/数据层夹具采集（本仓当前无 Room，此目标保留占位）
fixture:
    echo "本仓当前未使用 Room；历史备份走 设置→数据管理→导出。T7-43 待 Room 落地后再启用。"

# 发版前总检查
release-check: doctor smoke audit schema-check

# 发版收尾（T8-52）：自动干 9 步，把必须人工判断的 2 步擦亮了递到面前。
# 第 9 步忘做的代价是「下个版本没法写迁移测试」，故下次运行会因找不到夹具而红。
release-cut V:
    #!/usr/bin/env bash
    set -e
    echo "=== 发版收尾：{{V}} ==="
    ./tools/doctor.sh || { echo "doctor 未全绿，终止发版"; exit 1; }
    ./gradlew :app:testDebugUnitTest --console=plain
    just smoke
    just audit
    echo "─────────────────────────────────────────────"
    echo "👇 还剩 2 步，必须你来："
    echo " 9) CI 绿后核对 PENDING_ITEMS / 迁移夹具（如启用）并 commit"
    echo " 10) 发社区帖：release_highlights 三段 + 身份卡（签名指纹前8字节）+ 已知问题（敢写）"
