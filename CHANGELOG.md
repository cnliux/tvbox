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
