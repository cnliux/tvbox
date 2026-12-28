# TVBox 改进清单 — 待定项（Pending Items）

> 生成日期：2026-12-01 ｜ 最后核对基线：`v1.0.145`（`versionCode=20145`） ｜ 用途：供人工检查与后续排期
> 说明：本文件列出本轮 400 条改进清单中**未实现或仅部分实现**的条目。已实现条目移入「已闭环」存档区（见 §七），不删除（保留决策痕迹）。

## 一、播放器进阶（域L，需深度开发）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #242 | HDR 渲染 | 未实现 | ExoPlayer 未配置 HDR/色调映射 |
| #243 | 帧率设置 | 未实现 | 未提供帧率选择 |
| #247 | 音画同步精细调节 | 未实现 | 未提供音画偏移调节 |
| #251 | 后台音频/播放 | 未实现 | 退后台策略为暂停，无后台播放 |
| #256 | AB 循环 | 未实现 | 无 A/B 区间循环 |
| #257 | 播放器截图 | 未实现 | 无帧截图导出 |

## 二、直播进阶（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #264 | 时移 | 未实现 | 直播源无时移支持 |
| #265 | 回看 | 未实现 | 无回看接口/UI |
| #266 | 录制 | 未实现 | 无录制管线 |
| #267 | 多画面 | 未实现 | 无多画面合成 |
| #268 | 自动测速 | 部分 | 有线路延迟记录，无主动自动测速 |

## 三、源 / 搜索 / 历史 / OTA（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #296 | 失效源清理 | 部分 | v1.0.36 源健康管理 + v1.0.39 播放管家线路质量统计已做；设置页可清空统计 |
| #297 | 跨设备同步 | 未实现 | 收藏/历史仅本地 |
| #298 | 增量更新 | 未实现 | OTA 仅全量 APK，无增量补丁 |
| #302 | 通道切换 | 已实现 | `UpdateChannelPolicy` + 设置页更新通道切换 |

## 四、稳定性与监控（域L）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #306 | ANR 堆栈监控 | 部分 | 有主线程耗时记录，无独立 ANR 采集 |
| #310 | 主线程监控 | 部分 | 部分路径有耗时记录，未全覆盖 |
| #311 | 泄漏检测 | 不适用 | 仅 Debug 构建接入内存检测工具，Release 侧载包不引入检测开销（wontfix） |
| #312 | 存储检查 | 部分 | 有下载目录处理，无统一空间检查 |
| #313 | 电池优化 | 未实现 | 无电池优化引导 |

## 五、安全 / 配置遗留（域J-K）

| 编号 | 条目 | 现状 | 原因 / 备注 |
|---|---|---|---|
| #185 | 明文 HTTP 限制 | 已实现 | 使用 `network_security_config.xml` 域白名单，不再全局 `usesCleartextTraffic` |
| #196 | 网络安全配置 | 已实现 | `app/src/main/res/xml/network_security_config.xml` 已存在并由 manifest 引用 |
| #226 | 反馈日志（TV 端） | 部分 | 手机端已落地导出入口；TV 端无系统分享 UI 故简化 |

## 六、不适用（明确排除，非待定）

| 编号 | 条目 | 说明 |
|---|---|---|
| #194 | 截图保护 | 应用无账号/支付/敏感页面 |
| #199 | 上报开关 | 无远程崩溃上报服务，崩溃日志本地留存 |

## 七、已闭环（v1.0.36–v1.0.43）

> 以下条目经代码核对确认已实现，从待定区移入存档（不删除，保留决策痕迹）。

| 编号 | 条目 | 实现版本 / 落点 |
|---|---|---|
| #244 | 音频直通 | v1.0.41：`auto / stereo / passthrough` 三档 + 不支持自动回落立体声 |
| #250 | PiP 画中画 | v1.0.42：`PlayerScreen.enterPictureInPictureSafely` + `AndroidManifest supportsPictureInPicture=true`，失败不抛异常退后台续音频 |
| #254 | 媒体键控制 | v1.0.42：`rememberPlayerMediaSession` 接入 LiveScreen / MobileLiveScreen / PlatformLiveScreen |
| #291 | 历史批量删除 | v1.0.38：`ui/history/` 长按多选批量删除 |
| #307 | 崩溃聚类 | v1.0.42：`CrashHandler` 用 SHA-256 对脱敏堆栈首行做同类聚类 |

## 八、机器可读索引（S8-44 `pending-lint` 消费）

> 每条一行，格式固定：`<!-- id:#N state:open|done|wontfix owner:@x since:x.y.z verify:grep:<token> -->`。
> `open` + `verify` 已在源码命中 → CI 红（提示移到已闭环）；`open` 超过 2 个 minor → 周报 @owner
> （「当前版本」取源码 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME`，`update.json` 仅作兜底）；
> `wontfix` 必须带 `reason:`。校验脚本：`python3 tools/pending_todo_lint.py --root .`

<!-- 补充清单已闭环项：代码核对确认，state=done -->
<!-- id:S3-14 state:done verify:grep:ResetPathPolicy.kt -->
<!-- id:S3-15 state:done verify:grep:trimByVolume -->
<!-- id:S5-27 state:done verify:grep:SearchFlowBuilder.kt -->
<!-- id:S5-28 state:done verify:grep:PosterImage.kt -->
<!-- id:S8-42 state:done verify:grep:bug_report.yml -->
<!-- id:S8-45 state:done verify:grep:SECURITY.md -->
<!-- id:#244 state:done -->
<!-- id:#250 state:done -->
<!-- id:#254 state:done -->
<!-- id:#291 state:done -->
<!-- id:#307 state:done -->
<!-- id:#302 state:done verify:grep:UpdateChannelPolicy.kt -->

<!-- 仍待办项：owner 与 since 必填，超过 2 个 minor 会自动进周报 issue -->
<!-- id:#242 state:open owner:@cnliux since:1.0.31 verify:grep:ToneMapping -->
<!-- id:#243 state:open owner:@cnliux since:1.0.31 -->
<!-- id:#247 state:open owner:@cnliux since:1.0.31 -->
<!-- id:#256 state:open owner:@cnliux since:1.0.31 -->
<!-- id:#297 state:open owner:@cnliux since:1.0.31 -->
<!-- id:#311 state:wontfix reason:仅 Debug 构建接入内存检测工具，Release 侧载包不引入检测开销 -->

<!-- 补充清单安全/工程项（详见 待执行/TVBox_v1.0.42_补充问题清单_安全合规与工程化盲区.md） -->
<!-- id:S1-01 state:open owner:@cnliux since:1.0.43 -->
<!-- id:S1-02 state:done verify:grep:gen_nsc.py -->
<!-- id:S1-03 state:open owner:@cnliux since:1.0.43 -->
<!-- id:S1-04 state:done verify:grep:check_no_secret_in_dex.py -->
<!-- id:S2-08 state:done verify:grep:gen_oss_notices.py -->
<!-- id:S4-20 state:done verify:grep:check_action_pins.py -->
<!-- id:S7-36 state:open owner:@cnliux since:1.0.43 -->

## 九、2026-12-17 代码审查轮遗留（未执行项）

> 背景：本轮完成 E-301 点播全灭修复 + 审查报告 10 项缺陷修复（提交 20cd30d，随 v1.0.114 发布）。
> 以下事项经确认**尚未执行**，供后续排期。

### 结构性重构（未开工，建议按风险从低到高分批）

| 序号 | 项目 | 现状 | 目标 | 风险/约束 |
|---|---|---|---|---|
| R1 | TvBoxApp.kt 页面搬家 | 3506 行，Home/History/Settings/源管理/MovieGrid 挤在根文件 | 各页面拆独立文件，纯搬家零行为变化 | 最低 |
| R2 | 四播放页初始化去重 | PlayerScreen/LiveScreen/PlatformLiveScreen/MobileLiveScreen 各写 ~10 行相同初始化序列（host+缓冲监视+看门狗+媒体会话+硬解回落提示） | 抽 `rememberPlaybackRuntime(...)` 单入口 | 低 |
| R3 | PlayerScreen 拆分 | 单 `@Composable` 函数约 1650 行、30+ remember、10+ LaunchedEffect | 拆 PlayerControls/PlayerIssueOverlay/VodSniffer/CastCoordinator；编排逻辑下沉 domain | 中；受契约冻结约束（PlayerChrome/PlayerInput/PlaybackHost/PlayerSurface/PlayerDiagnostics 不得改语义，只能加参数） |
| R4 | TvBoxViewModel 拆分 | 7700 行单 VM；TvBoxUiState 206 行 80+ 字段，任一字段变化全量 copy | 按域拆子 VM 或子 UiState（LiveUiState/PlatformLiveUiState 已有先例） | 高；回归面覆盖全部 UI；是并行开发主要冲突源 |

### 实机验证缺口

| 项目 | 状态 | 说明 |
|---|---|---|
| 点播 E-301 修复手机端复验 | TV 端已补验；手机端仍待补 | 2026-12-23 v1.0.130 电视端 192.168.1.37 实机播放《信号》m3u8 正片无 E-301，地址面板显示真实直链；手机 192.168.1.45 adb 仍离线（10060），手机端待设备上线补验 |
| JS 站点端到端实机验证 | 未通过（外网阻塞） | 2026-12-23 v1.0.130 切到真实 JS 源「📚酷我听书」显示「当前没有影片/重试」；设备 `wget gh-proxy.org/.../drpy2.min.js` 因 `ssl_helper` 缺失 + Connection reset 失败，非沙箱白名单缺陷；需在可访问脚本 CDN 的环境重跑，详见 `tools/verify_known/实机验证报告.md` |
| 平台直播并发修复回归 | 已通过 | 2026-12-23 v1.0.130 虎牙「一起看」、斗鱼「英雄联盟」各连续换台多次，「播放中」跟随正确、多路候选 `蓝光20M / FLV / AL 1/6` 正常、无新崩溃；详见 `tools/verify_known/实机验证报告.md` |

### 上一会话（JS 沙箱轮）遗留优化项

| 项目 | 状态 |
|---|---|
| `/proxy` token 鉴权落地确认 | 待确认（上轮记录为待办，需核实 v1.0.112 是否已含） |
| Rhino 转译健壮性增强 | 未执行 |
| Rhino Context 复用优化 | 未执行 |
| 分类筛选链路核对收尾 | 上轮记录已实现，未做端到端复核 |

### 其他

- `代码审查与改进建议报告.md`（本地未跟踪）：本轮 10 项缺陷已全部修复，报告保留作核对依据。
- 工作区 4 个行尾噪音文件（Spider.java / TvBoxApplication.kt / JsSpiderRuntime.kt / SpiderSourceCodec.kt）已 checkout 还原，无遗留。

