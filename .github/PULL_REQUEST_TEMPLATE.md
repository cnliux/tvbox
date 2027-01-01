## 变更说明

<!-- 一句话：这个 PR 修了什么 / 加了什么 -->

## 自查清单（合入前请全部勾选）

- [ ] 跑了 `./gradlew :app:testDebugUnitTest` 与 `./gradlew :app:lintDebug`
- [ ] 加了或改了对应单元测试（含新增行为的回归用例）
- [ ] 动到遥控器键位 → 已跑 G3 键位语料（`tools/` 下相关校验）
- [ ] 动到设置持久化 → 已填 `schemaVersion` 迁移，旧数据可读
- [ ] 新增依赖 → `oss_notices` 已重新生成（见 S2-08）
- [ ] 新增/修改用户可见文案 → 已核对中文文案与无障碍描述（当前项目为中文单语，不强制 `strings.xml`）
- [ ] 用户可见变化 → 已更新 `CHANGELOG.md`（「你会感觉到」+ 新增/修复/改进/检查）

## 测试

<!-- 贴出相关测试输出：`./gradlew :app:testDebugUnitTest`、`./gradlew :app:lintDebug` 等 -->

## 关联 issue

<!-- 如 #123，Fix #123；无则删除 -->

## 风险 / 回滚

<!-- 高亮：是否动数据层？是否动 OTA？是否有破坏性变更？如何一键回滚？ -->
