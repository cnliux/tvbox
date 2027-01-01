# 贡献指南（Contributing）

感谢你愿意为聚合视频（原 TVBox）贡献。这是一个单包多端的 Android 播放应用，
代码改动请遵循下面的约定，避免 review 反复。

## 提交前必做

1. **跑单测**：`./gradlew :app:testDebugUnitTest`（JVM；平台直播已是纯 Kotlin，无 Go 单测）。
2. **跑 lint**：`./gradlew :app:lintDebug`；本项目用 `lint-baseline.xml` 基线化历史错误，**不要新增 lint 错误**。
3. **跑 TODO lint**：`./gradlew :app:lintTodo`——`TODO/FIXME/HACK` 必须写成 `TODO(域-序号@责任人)`（如 `TODO(OTA-12@cnliux)`），域 ∈ REMOTE/OTA/LIVE/HISTORY/A11Y/PERF/SEC；不合规会 fail。
4. **对照 PR 模板**：`.github/PULL_REQUEST_TEMPLATE.md` 的 7 个勾选框逐条确认。

## 改动约定

- **遥控器键位**：改 `RemoteKeyBindings` / 路由后，补对应单测（`RemoteKeyBindingsTest` / `LiveRemoteKeyRouterTest`），并确认键位语料（G3）通过。
- **设置持久化**：改偏好/DataStore 结构必须带 `schemaVersion` 迁移，保证旧数据可读、不静默丢弃。
- **新增依赖**：重新生成 `OSS_NOTICES`（开源许可清单），并在 PR 里说明许可证。
- **用户可见文案**：当前为中文单语 Compose 界面，文案直接写在对应页面中并保持简洁一致；`strings.xml` 仅保留 `app_name` 等系统级资源，后续引入多语言时再统一迁移。
- **用户可见行为变化**：更新 `CHANGELOG.md`，以「你会感觉到」开头列出 1~3 条用户能感知的变化，再按「新增 / 修复 / 改进 / 检查」分类记录；`release.yml` 会抽取「你会感觉到」写入 `update.json.release_highlights` 与 Release 描述。

## 分支与提交

- 建议每个 PR 聚焦一个改动，最大 ~400 行，可独立回滚。
- 不要用 `--force` 改已合入的提交；历史是决策痕迹，别重写。

## 安全

- **不要**把密钥、token、`.env` 写进代码、日志或提交。
- 发现安全漏洞请走 `SECURITY.md` 的私密渠道，不要公开贴 0-day。

## 社区

- 提交 issue 前先搜是否已有相同问题；用 `.github/ISSUE_TEMPLATE/` 的表单（bug / 遥控键位 / 功能建议）。
- 有盒子、有真机、有遥控器怪癖？欢迎在 issue 中登记设备型号与遥控器行为，帮我们补全测试矩阵。
