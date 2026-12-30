## v1.0.153

**你会感觉到**：

- 内置「分类巡检（电影分类）」结果更准确：优先检查精确「电影」分类，跳过登录/配置类伪分类，并排除网盘/直播/体育/音乐/教育/MV 等非采集站；带 `Cloud-drive` 配置的采集站（如立播）不再被漏掉。
- 并发巡检时失败原因与详情摘要按站点隔离，不再把别的站点错误写进当前站点。

### 修复

- 分类巡检规则（`CategoryAuditRunner`）：补充跳过关键词（看球/回放/小说/教育/课堂/急救/儿童/启蒙/MV/广告/搜搜），移除 `Cloud-drive` ext 跳过；新增伪分类过滤（登陆/登录/配置/公告/说明）；分类排序改为精确「电影」优先、其次其它含「电影」分类、其余内容分类，单站最多尝试 8 个分类；巡检开始重置站点诊断并按 siteKey 读取失败详情。
- 站点诊断隔离（`SpiderRuntime` / `SpiderApi`）：`lastSpiderError` / `lastDetailSummary` 增加按 siteKey 的读写与 `resetLastSpiderDiagnostics(siteKey)`，保留原全局方法兼容。
- 饭太硬订阅巡检归因：核心 19 个点播采集站可播 12 个、不可用 7 个（1 个需网盘扫码登录，6 个为远端接口/上游超时）；修复后真机分类巡检 20 站完成（直链 12 / 需客户端模块 1 / 不可用 7）；未修改远端订阅/jar。
- 测试：新增 `CategoryAuditRunnerTest`（4 个用例）。

### 检查

- `:app:testDebugUnitTest`（1538 个测试 0 失败）、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 静态门禁：`pending_todo_lint`、`check_direct_log` 通过。
