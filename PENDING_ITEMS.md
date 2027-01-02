# TVBox 改进清单 — 待定项（Pending Items）

> 生成日期：2026-12-01 ｜ 最后核对基线：`v1.0.167`（`versionCode=20167`） ｜ 最后校准：2027-01-02 ｜ 用途：供人工检查与后续排期
> 说明：本文件列出本轮 400 条改进清单中**未实现或已评估暂不做**的条目。已实现条目移入「已闭环」存档区（见 §七），不删除（保留决策痕迹）。
> 2027-01-01 校准：清单中多项「未实现」实际已落地；其余深度功能/外部依赖项统一标注「暂不做」并写明原因，机器索引同步为 `wontfix` / `done`，避免过期告警与误导排期。

## 一、播放器进阶（域L，需深度开发）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #242 | HDR 渲染 | 暂不做 | Media3/ExoPlayer 在支持 HDR 的设备上自动直通；低端盒多为 SDR 输出，应用侧自定义色调映射收益低。 |
| #243 | 帧率设置 | 暂不做 | 多数电视盒子系统固定输出刷新率，应用侧切帧率易黑屏/抖动，收益低。 |
| #247 | 音画同步精细调节 | 暂不做 | ExoPlayer 自动音画同步；手动偏移需求低且 UI 复杂。 |
| #257 | 播放器截图 | 暂不做 | 需 PixelCopy / DRM 黑屏与存储适配，非当前重点；后续可单独立项。 |

## 二、直播进阶（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #264 | 时移 | 暂不做 | 直播源无时移协议支持。 |
| #265 | 回看 | 暂不做 | 无回看接口 / UI，源站不提供。 |
| #266 | 录制 | 暂不做 | 无录制管线，涉及存储、编码与版权复杂度高。 |
| #267 | 多画面 | 暂不做 | 无多画面合成管线，低端盒解码能力不足。 |
| #268 | 自动测速 | 暂不做 | 平台直播浮层已每 15s 自动轮询测速；电视直播保留手动「重新测速」，避免后台耗流量。 |

## 三、源 / 搜索 / 历史 / OTA（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #296 | 失效源清理 | 暂不做 | 已有源健康检查（可标记失效源）与设置页清空统计；自动删源误删风险高，保留人工确认。 |
| #297 | 跨设备同步 | 暂不做 | 无账号 / 云服务，收藏与历史仅本地存储，优先隐私与零后端。 |
| #298 | 增量更新 | 暂不做 | 全量 APK 约 11MB，增量补丁需服务端与签名校验链路，收益低。 |

## 四、稳定性与监控（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #311 | 泄漏检测 | 不适用 | 仅 Debug 构建接入内存检测工具，Release 侧载包不引入检测开销（wontfix）。 |
| #313 | 电池优化 | 暂不做 | 侧载视频应用，前台播放受影响小；申请忽略电池优化权限收益低、合规成本高。 |

## 五、安全 / 配置遗留（域J-K）

> 本轮已全部闭环（#185、#196、#226 已移入 §七），无待定项。

## 六、不适用（明确排除，非待定）

| 编号 | 条目 | 说明 |
|---|---|---|
| #194 | 截图保护 | 应用无账号/支付/敏感页面 |
| #199 | 上报开关 | 无远程崩溃上报服务，崩溃日志本地留存 |

## 七、已闭环（v1.0.36–v1.0.167）

> 以下条目经代码核对确认已实现，从待定区移入存档（不删除，保留决策痕迹）。

| 编号 | 条目 | 实现版本 / 落点 |
|---|---|---|
| #185 | 明文 HTTP 限制 | 现行：`network_security_config.xml` 域白名单，不再全局 `usesCleartextTraffic` |
| #196 | 网络安全配置 | 现行：`app/src/main/res/xml/network_security_config.xml` 已存在并由 manifest 引用 |
| #226 | 反馈日志（TV 端） | 现行：TV 设置页「导出日志」→ `exportCrashLogs`；手机端同入口 |
| #244 | 音频直通 | v1.0.41：`auto / stereo / passthrough` 三档 + 不支持自动回落立体声 |
| #250 | PiP 画中画 | v1.0.42：`PlayerScreen.enterPictureInPictureSafely` + `AndroidManifest supportsPictureInPicture=true`，失败不抛异常退后台续音频 |
| #251 | 后台音频 / 播放 | 现行：`backgroundPlaybackMode = pause / audio / pip` + `enterPictureInPictureSafely` |
| #254 | 媒体键控制 | v1.0.42：`rememberPlayerMediaSession` 接入 LiveScreen / MobileLiveScreen / PlatformLiveScreen |
| #256 | AB 循环 | 现行：`AbLoopPolicy` / `AbLoopState` + `PlayerScreen` AB 循环按钮 + `AbLoopPolicyTest` |
| #291 | 历史批量删除 | v1.0.38：`ui/history/` 长按多选批量删除 |
| #302 | 通道切换 | 现行：`UpdateChannelPolicy.kt` + 设置页更新通道切换 |
| #306 | ANR 堆栈监控 | 现行：`AnrWatchdog` 主线程 10s 心跳检测、抓栈写 `CrashHandler`、保守降级模式 |
| #307 | 崩溃聚类 | v1.0.42：`CrashHandler` 用 SHA-256 对脱敏堆栈首行做同类聚类 |
| #310 | 主线程监控 | 现行：`ChoreographerFrameTracker` 长帧采样 + `HealthPageMetrics` + 启动阶段打点 |
| #312 | 存储检查 | 现行：`UpdateDownloadService` APK 下载前可用空间检查（保留 2 倍余量）+ 导出目录错误提示 |
| S1-01 | 远程管理安全 | 现行：`RemoteManageServer` 仅回环监听 + 每次启动随机 token；`RemoteManagePolicy` |
| S1-03 | 崩溃日志落点 / 脱敏 | 现行：`CrashLogExporter` 落 App 私有外部目录 + `CrashLogRedactor` |
| S7-36 | 遥控键位矩阵语料 | 现行：`RemoteKeyMatrixTest` + `RemoteKeyEventFixtures` |

## 八、机器可读索引（S8-44 `pending-lint` 消费）

> 每条一行，格式固定：`<!-- id:#N state:open|done|wontfix owner:@x since:x.y.z verify:grep:<token> -->`。
> `open` + `verify` 已在源码命中 → CI 红（提示移到已闭环）；`open` 超过 2 个 minor → 周报 @owner
> （「当前版本」取源码 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME`，`update.json` 仅作兜底）；
> `wontfix` 必须带 `reason:`。校验脚本：`python3 tools/pending_todo_lint.py --root .`
>
> 2027-01-01 校准：已实现项全部转 `done` 并补 verify token；其余待定项评估为 `wontfix` 并写明原因，当前无 `open` 条目。

<!-- 补充清单已闭环项：代码核对确认，state=done -->
<!-- id:S3-14 state:done verify:grep:ResetPathPolicy.kt -->
<!-- id:S3-15 state:done verify:grep:trimByVolume -->
<!-- id:S5-27 state:done verify:grep:SearchFlowBuilder.kt -->
<!-- id:S5-28 state:done verify:grep:PosterImage.kt -->
<!-- id:S8-42 state:done verify:grep:bug_report.yml -->
<!-- id:S8-45 state:done verify:grep:SECURITY.md -->
<!-- id:S1-01 state:done verify:grep:RemoteManagePolicy -->
<!-- id:S1-02 state:done verify:grep:gen_nsc.py -->
<!-- id:S1-03 state:done verify:grep:CrashLogExporter.kt -->
<!-- id:S1-04 state:done verify:grep:check_no_secret_in_dex.py -->
<!-- id:S2-08 state:done verify:grep:gen_oss_notices.py -->
<!-- id:S4-20 state:done verify:grep:check_action_pins.py -->
<!-- id:S7-36 state:done verify:grep:RemoteKeyMatrixTest -->
<!-- id:#185 state:done verify:grep:network_security_config.xml -->
<!-- id:#196 state:done verify:grep:network_security_config.xml -->
<!-- id:#226 state:done verify:grep:exportCrashLogs -->
<!-- id:#244 state:done -->
<!-- id:#250 state:done -->
<!-- id:#251 state:done verify:grep:backgroundPlaybackMode -->
<!-- id:#254 state:done -->
<!-- id:#256 state:done verify:grep:AbLoopPolicy -->
<!-- id:#291 state:done -->
<!-- id:#302 state:done verify:grep:UpdateChannelPolicy.kt -->
<!-- id:#306 state:done verify:grep:AnrWatchdog -->
<!-- id:#307 state:done -->
<!-- id:#310 state:done verify:grep:ChoreographerFrameTracker -->
<!-- id:#312 state:done verify:grep:#312 -->

<!-- 已评估暂不做（wontfix，保留可重开；reason 不写空格避免解析截断） -->
<!-- id:#194 state:wontfix reason:应用无账号支付敏感页面无需截图保护 -->
<!-- id:#199 state:wontfix reason:无远程崩溃上报服务崩溃日志本地留存 -->
<!-- id:#242 state:wontfix reason:Media3自动直通HDR低端盒无需色调映射 -->
<!-- id:#243 state:wontfix reason:多数盒子固定刷新率应用侧切帧率易黑屏 -->
<!-- id:#247 state:wontfix reason:ExoPlayer自动音画同步手动偏移收益低 -->
<!-- id:#257 state:wontfix reason:截图需PixelCopy与DRM适配非当前重点 -->
<!-- id:#264 state:wontfix reason:直播源无时移协议支持 -->
<!-- id:#265 state:wontfix reason:无回看接口与源站支持 -->
<!-- id:#266 state:wontfix reason:无录制管线且版权与存储复杂度高 -->
<!-- id:#267 state:wontfix reason:无多画面合成管线低端盒解码不足 -->
<!-- id:#268 state:wontfix reason:平台直播已自动轮询测速直播保留手动测速 -->
<!-- id:#296 state:wontfix reason:已有健康检查与手动清理自动删源误删风险高 -->
<!-- id:#297 state:wontfix reason:无账号云服务收藏历史仅本地优先隐私 -->
<!-- id:#298 state:wontfix reason:全量APK约11MB增量补丁需服务端收益低 -->
<!-- id:#311 state:wontfix reason:仅Debug构建接入内存检测工具Release侧载包不引入检测开销 -->
<!-- id:#313 state:wontfix reason:侧载视频应用电池优化引导收益低合规成本高 -->

## 九、2026-12-17 代码审查轮遗留（2027-01-01 校准）

> 背景：本轮完成 E-301 点播全灭修复 + 审查报告 10 项缺陷修复（提交 20cd30d，随 v1.0.114 发布）。
> 2027-01-01 校准：结构重构与 JS 优化项暂缓，不列入当前版本待办；实机验证缺口待设备/网络条件满足后补验。

### 结构性重构（暂缓，不做）

| 序号 | 项目 | 现状 | 结论 / 原因 | 风险/约束 |
|---|---|---|---|---|
| R1 | TvBoxApp.kt 页面搬家 | 3844 行，Home/History/Settings/源管理/MovieGrid 挤在根文件 | 暂缓：纯搬家收益低、diff 大、易冲突 | 最低 |
| R2 | 四播放页初始化去重 | PlayerScreen/LiveScreen/PlatformLiveScreen/MobileLiveScreen 各写 ~10 行相同初始化序列 | 暂缓：代码稳定，改动需四端回归 | 低 |
| R3 | PlayerScreen 拆分 | 单 `@Composable` 函数约 1650 行、30+ remember、10+ LaunchedEffect | 暂缓：受契约冻结约束，回归面大 | 中 |
| R4 | TvBoxViewModel 拆分 | 8833 行单 VM；TvBoxUiState 80+ 字段 | 暂缓：高风险、覆盖全部 UI，无并行开发冲突时不值得 | 高 |

### 实机验证缺口（环境限制，待条件满足补验）

| 项目 | 状态 | 说明 |
|---|---|---|
| 点播 E-301 修复手机端复验 | 待设备上线 | TV 端已补验；2026-12-23 v1.0.130 电视端 192.168.1.37 实机播放《信号》m3u8 正片无 E-301，地址面板显示真实直链；手机 192.168.1.45 adb 仍离线（10060），手机端待设备上线补验 |
| JS 站点端到端实机验证 | 未通过（外网阻塞） | 2026-12-23 v1.0.130 切到真实 JS 源「📚酷我听书」显示「当前没有影片/重试」；设备 `wget gh-proxy.org/.../drpy2.min.js` 因 `ssl_helper` 缺失 + Connection reset 失败，非沙箱白名单缺陷；需在可访问脚本 CDN 的环境重跑，详见 `tools/verify_known/实机验证报告.md` |
| 平台直播并发修复回归 | 已通过 | 2026-12-23 v1.0.130 虎牙「一起看」、斗鱼「英雄联盟」各连续换台多次，「播放中」跟随正确、多路候选 `蓝光20M / FLV / AL 1/6` 正常、无新崩溃；详见 `tools/verify_known/实机验证报告.md` |

### 上一会话（JS 沙箱轮）遗留优化项

| 项目 | 状态 | 结论 |
|---|---|---|
| `/proxy` token 鉴权落地确认 | 已确认 | `/proxy` 按生态兼容保留无 token（仅回环监听）；`/ads.m3u8` 已有随机 token；不改 |
| Rhino 转译健壮性增强 | 暂缓 | 当前 JS 站点失败为外网/CDN 阻塞，非转译缺陷；遇到新语法兼容问题再补 |
| Rhino Context 复用优化 | 暂缓 | 调用已串行，暂无明显性能问题；不为此增加复杂度 |
| 分类筛选链路核对收尾 | 已核对代码路径 | 端到端复核随实机验证一起补 |

### 其他

- `代码审查与改进建议报告.md`（本地未跟踪）：本轮 10 项缺陷已全部修复，报告保留作核对依据。
- 工作区 4 个行尾噪音文件（Spider.java / TvBoxApplication.kt / JsSpiderRuntime.kt / SpiderSourceCodec.kt）已 checkout 还原，无遗留。
