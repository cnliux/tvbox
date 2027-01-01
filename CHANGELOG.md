## v1.0.159

**你会感觉到**：

- GitHub Release 说明现在直接展示身份卡、变更摘要、APK SHA-256 与签名证书指纹，下载前即可核对安装包身份。
- 手机端手动调高的点播封面/平台直播房间列数会按当前屏宽自适应上限收敛，不再把卡片挤成细条；电视端仍可自由调 1~10 列。
- 贡献指南、发布文档、隐私与安全说明已对齐当前实际流程，避免照着过期要求操作。

### 改进

- 发布流程（`.github/workflows/release.yml`）：Release 描述由 `Generate release body` 生成，包含身份卡、CHANGELOG 摘要、APK 大小/SHA-256、证书指纹与 `apksigner` 校验命令；发布后校验新增描述身份卡断言；补充发布并发保护，并把 CI 的 OSS/NSC/密钥自检/护栏/超时门禁同步到 Release 流水线。
- 发布后校验（`tools/release_verify.py`）：新增 Release 描述身份卡、APK SHA-256 与证书前 8 字节校验及自测用例；修正脚本说明中的单 APK/多 flavor 表述。
- 自适应列数（`GridColumns` / `PlatformLiveScreen` / `TvBoxApp`）：新增 `resolveTouch`，手机端点播封面与平台直播房间的手动列数按屏宽自适应上限收敛，电视端保留 1~10 列自由调整；设置页说明同步更新，并补充 `GridColumnsTest` 用例。
- 文档与模板：`CONTRIBUTING.md` 与 PR 模板对齐中文单语 Compose 文案与 CHANGELOG 实际格式；README 发布 tag 示例改为通用的 annotated tag；`PRIVACY.md` 更新核对版本并补充离线缓存文件说明；`SECURITY.md` 改用 GitHub 私密漏洞报告入口；`UPSTREAM.md` 改为单包多端发布描述；`device-matrix.yml` 移除不存在的文档/Release 点名承诺；`PENDING_ITEMS.md` 基线与闭环版本范围更新。

### 检查

- 本地执行 `release_checklist.py --tag v1.0.159`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.158

**你会感觉到**：

- 修复手机版平台直播房间列表不显示：搜索框不再异常撑高整页，进入分类后房间卡片恢复正常排列与滚动。

### 修复

- 平台直播手机端紧凑搜索框的 `BasicTextField` 装饰容器由 `fillMaxSize()` 改为 `fillMaxWidth()`，避免输入框占满父级剩余高度、把下方房间网格挤出可视区域。

### 检查

- 由 GitHub Actions 执行 `:app:testDebugUnitTest`、`:app:lintDebug`、静态门禁与 Release 构建。

## v1.0.157

**你会感觉到**：

- 点播影视现在支持离线缓存：详情页、历史页与设置页都能进入「离线缓存」，可按集或整季缓存，缓存完成后没网也能直接播放。
- 缓存支持 mp4/ts 等直链与 m3u8（含加密、多清晰度与独立音轨），带实时进度、取消、重试、删除与后台下载通知。
- 缓存文件保存在应用私有空间，离线缓存页显示已用/可用空间，删除即释放；同一线路的已缓存剧集可连续播放。

### 新增

- 离线缓存领域模型与存储（`domain/VodDownload.kt`、`data/VodDownloadStore.kt`）：稳定任务 id、状态/进度/分组/离线播放列表构建、私有目录路径校验与持久化。
- 离线缓存管理器（`data/VodDownloadManager.kt`）：复用播放链路解析 jar/网页/直链与 UA/Referer/网盘鉴权头；直链流式下载与 HLS 下载（主播放列表选最高码率、默认音轨、AES-128 密钥、fMP4 初始化分片、字节范围分片、本地 m3u8 重写）；并发 2 任务、进度节流、失败保留分片重试、取消/删除清理与空间检查。
- 前台保活服务（`data/VodDownloadService.kt`）：缓存期间显示进度通知，无活动任务自动退出。
- 离线缓存页（`ui/DownloadScreen.kt`）：当前影片按集缓存面板、缓存列表、进度条、播放/取消/重试/删除与空间汇总；入口覆盖详情页、历史页（手机/电视）、设置页（手机/电视）。
- 离线播放（`PlaybackSniffer.kt` / `TvBoxViewModel.kt`）：应用私有目录本地文件直连 ExoPlayer（绕过本地回环代理，避免 HLS 分片 token 失效）；离线播放不写入常规观看历史，返回时恢复原详情影片与选集位置。

### 检查

- 新增 `VodDownloadTest`、`VodHlsPlaylistTest` 与 `HttpClientsTimeoutTest` 离线缓存客户端断言；由 GitHub Actions 执行 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 与静态门禁。

## v1.0.156

**你会感觉到**：

- 手机播放器横屏全屏打开面板时改为右侧抽屉：固定标题、内容区独立滚动、铺满屏幕高度，不再被底栏挤压裁切；竖屏保持当前底栏内嵌样式不变。
- 侧边抽屉打开时，点击抽屉外任意位置（视频、底栏、空白区）或抽屉空白处都会自动收起，不必专门找「收起」按钮。

### 改进

- 手机播放器横屏面板（`PlayerChrome`）：`PlayerChromeMobilePanel` 新增 `sideSheet` 模式与固定标题 / 独立滚动内容区；`PlayerChromeTouch` 在非竖屏下把面板渲染为右侧抽屉（占宽 46%、左侧圆角、安全区适配、背景遮罩），竖屏仍使用原有底栏内嵌面板；横屏点击遮罩或抽屉空白处调用 `closePanel()` 自动收起。
- 手机电视直播（`MobileLiveScreen`）：播放画面单击在面板打开时先收起面板，再按横屏规则切换控件显示。
- 文档（`README`）：补充手机端横屏侧边抽屉与点击收起说明。

### 检查

- 由 GitHub Actions 发布流水线执行 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 与静态门禁。
