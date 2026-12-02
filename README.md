# 聚合视频

聚合视频是面向 Android TV、电视盒子与手机的单包多端播放应用，兼容 Android 7.0（API 24）及以上。
同一份 APK 在运行时按设备模式切换界面：电视端优先遥控器远距离操作，手机端使用触屏手势与竖屏布局。

构建版本见 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME` / `TVBOX_VERSION_CODE`，当前为 `1.0.73` / `20073`；
用户实际收到的版本以 Release 产物内的 `update.json` 为准。Release 仅保留 `arm64-v8a` 原生库，
并启用 R8 full mode 与资源压缩。

## 认准官方包

| 项目 | 说明 |
| --- | --- |
| 源码与发布 | `https://github.com/cnliux/tvbox`，Release 资产名为 `juhe-video-v<版本>.apk` |
| 包名 | `com.tvbox.app` |
| 签名 | 以 GitHub Release 描述置顶的 SHA-256 前 8 字节为准；可用 `apksigner verify --print-certs <apk>` 核对 |
| OTA 清单 | 仓库根目录 `update.json`，只走 HTTPS 首跳，清单记录 APK 的 SHA-256 与大小 |

本项目是 `cnliux/tvbox` 的独立 fork，不使用上游 `ZxxXinI/tvbox` 的分发渠道。
任何要求你关闭校验、安装另一个签名包或先付款再给订阅的渠道都不是官方渠道。
商标与命名边界见 [TRADEMARKS.md](TRADEMARKS.md)。

许可证为 GPL-3.0；第三方清单见 [NOTICE.md](NOTICE.md) 与应用内「设置 → 关于 → 开源许可」。
本应用只提供播放能力，不内置也不托管任何影视内容，请确保使用的接口与直播源具备合法授权。

## 主要能力

- **影视浏览**：豆瓣热播列表、海报评分与分页加载；进入详情后才按片名到数据源查找播放资源。
- **源管理**：不内置视频源，接口由用户通过订阅地址、扫码或 JSON 文件导入。
- **搜索与详情**：多源并行搜索、增量去重；详情优先展示主来源，后台补齐播放源与选集。
- **播放器**：Media3 ExoPlayer 负责解码，遥控器快进快退、切集、倍速、画面比例、自动下一集与手机手势由应用处理。
- **观看历史**：记录影片、线路、集数与进度；首页「继续观看」优先沿用原来源。
- **电视直播**：支持 TVBox 文本与 M3U 订阅、分组、多线路、数字选台与自动换线容错；提供纯播放模式与经典模式两种界面。
- **平台直播**：哔哩哔哩、抖音、快手、网易 CC、猫耳 FM、SHOWROOM、映客、微博，统一走平台 → 分类 → 房间 → 播放器流程。
- **OTA 更新**：后台下载 APK，拒绝 HTTPS→HTTP 降级跳转，下载完成后交给系统安装器校验并安装。
- **设备模式与主题**：电视/手机模式可手动覆盖；主题强调色与字号可单独调节。

## 遥控器操作

### 首页

| 按键 | 功能 |
| --- | --- |
| 数字 1 / 2 / 4 / 5 / 6 | 历史 / 搜索 / 电视直播 / 平台直播 / 设置 |
| 方向键 | 移动焦点；列表底部继续下按加载下一页 |
| 确认键 | 打开当前焦点内容 |

### 点播播放器

| 按键 | 功能 |
| --- | --- |
| 确认键 | 展开控制栏，或操作当前聚焦控件 |
| 媒体播放暂停键 | 播放或暂停 |
| 方向左 / 右 | 控制栏关闭时快退 / 快进 10 秒（可长按）；打开时移动控件焦点 |
| 菜单键 | 切换倍速 |
| 数字 1 / 3 | 上一集 / 下一集 |
| 返回键 | 依次关闭面板、关闭控制栏、返回详情 |

### 电视直播

纯净播放模式为默认模式，采用 my-tv 的默认观看态：进入直播直接全屏播放，无常驻导航、控制条和频道列表；
右上角显示时钟，换台时短暂浮现频道号与频道名，底部居中是一行 320×80dp 的信息条（台标 + 频道名 + 当前节目）。
在「设置 → 直播 → 纯净播放模式」中关闭后，可回到带顶栏、底栏和两级频道列表的经典模式。

| 按键 | 纯净模式 | 经典模式 |
| --- | --- | --- |
| 方向上 / 下 | 上一个 / 下一个频道 | 上一个 / 下一个频道 |
| 方向左 / 右 | 左键呼出节目弹窗，右键打开线路设置 | 上一条 / 下一条线路 |
| 确认键 | 打开 / 收起节目弹窗 | 打开频道列表 |
| 菜单键 | 打开 / 收起节目弹窗 | 打开 / 收起频道列表 |
| 设置键 | 打开线路 / 切源浮层 | 打开线路 / 切源浮层 |
| 信息键 | 打开 / 收起节目弹窗 | 打开节目信息面板 |
| 数字 0-9 / 小键盘 | 频道号直选，超时或确认键跳转，返回键清空 | 同左 |
| 返回键 | 清空台号 → 关闭弹窗 → 退出直播 | 同左 |

纯净模式没有频道列表和 DIYP 时间轴：节目弹窗只列出当前档与后续档的时间、名称和「正在播出」标记，
按返回键或点弹窗关闭，立刻回到纯净画面。EPG 数据按分钟批量预计算，信息条与弹窗共用，避免反复扫描节目单。

触屏设备（含纯净模式）：上下滑动换台，单击呼出 / 关闭节目弹窗，双击或长按打开设置。
手机直播页另有左右滑动调亮度 / 音量、横滑进度等手势。

### 平台直播

| 按键 | 功能 |
| --- | --- |
| 方向左 / 右 | 上一个 / 下一个房间 |
| 方向上 / 下 | 切换候选线路 |
| 确认键 | 打开节目列表并进入房间导航 |
| 节目列表内 ▲ / ▼ | 上下切换房间，确认键播放并返回播放页 |
| 返回键 | 逐层收起浮层，最后退出播放页 |

## 目录结构

```text
app/src/main/java/com/tvbox/app
├── data       # 仓库、网络、直播数据、OTA、历史
├── domain     # 领域模型与解析规则
├── ui         # Compose 页面、播放器、直播页与浮层
├── util       # 通用工具
├── crash      # 崩溃捕获
├── MainActivity.kt
└── TvBoxApplication.kt
```

电视直播的关键界面集中在 `ui/LiveScreen.kt`（播放器与状态机）、`ui/LivePureMode.kt`（纯净观看态骨架）、
`ui/LivePureInfoBar.kt`（my-tv 底部信息条与节目弹窗）、`ui/LiveTvChannelPanel.kt`（经典频道面板）和
`ui/LiveRemoteKeyRouter.kt`（遥控语义路由）。

## 平台直播解析

Go 侧解析代码有两种同源代码形态：`platform_live_go` 通过 gomobile 打包为 `app/libs/platformlive.aar`
内置进 APK；`platform_live_go/cmd/platform-live-server` 是可独立运行的 HTTP 服务，供工具与排查复用。
两者共用同一套 resolver 与 FLV 代理，不存在「服务端一套、客户端另一套」的偏差。

部分平台对单次 HTTP-FLV 拉流有约 120 秒会话上限，另一些用 `expire` 租约到期断流。
连续播放代理对播放器只暴露一条本地 FLV，上游断开时用新签名续拉并接上时间轴；
通过 FLV 帧内容指纹识别回放、按单段时间跨度自适应回放窗口，并在音频领先时做回拉钳位。
启动失败时退回直连平台地址（仍可播放，但约每两分钟重连一次）。
算法与实测数据见 [platform_live_go/FLV_CONTINUITY_VALIDATION.md](platform_live_go/FLV_CONTINUITY_VALIDATION.md)。

## 构建

环境要求：JDK 17、Android SDK（compileSdk 36 / minSdk 24）、项目内 Gradle Wrapper；
只有需要重新生成 AAR 时才需要 Go 1.22+ 与 NDK。

```powershell
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat assembleDebug --console=plain
```

`app/libs/platformlive.aar` 不入库，构建时按 Go 源码哈希决定是否重新 `gomobile bind`。
本机缺少 Go 工具链时，可跳过绑定并复用已有 AAR：

```powershell
.\gradlew.bat assembleDebug -PtvboxSkipPlatformBind=true --console=plain
```

重新生成 AAR 使用 `tools/bind-platform-live.ps1`，要求 `go`、`gomobile`、`javac` 均在 PATH 中。
模拟器调试可加 `-PtvboxEmulatorAbis=true`（仅 Debug 额外产出 x86 / x86_64）。
Release 只由 CI 构建，本地不要执行 `assembleRelease`。

## 本地解析服务

```powershell
cd platform_live_go
go run ./cmd/platform-live-server -host 0.0.0.0 -port 8868
```

| 接口 | 说明 |
| --- | --- |
| `GET /health` | 服务状态与版本 |
| `GET /v1/live/sites` | 平台列表 |
| `GET /v1/live/categories?site=bilibili` | 分类树 |
| `GET /v1/live/rooms?site=bilibili&roomId=...` | 房间列表 |
| `GET /v1/live/resolve?site=douyin&roomId=...` | 解析播放地址，`streams` 为候选线路 |
| `GET /v1/live/resolve-link?text=...` | 分享口令 / 短链解析 |

长跑监控脚本 `tools/live_longrun_monitor.py` 会随机抽取真实房间，统计会话时长、回放帧、
时间轴回退与音画偏移；服务未启动时会自行拉起：

```powershell
python tools/live_longrun_monitor.py --rounds 6 --rooms 10 --seconds 600
```

结果写入 `.tmp_dbg/longrun/`。

## 发布流程

1. 更新 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME` / `TVBOX_VERSION_CODE`，并在 `CHANGELOG.md`
   顶部补充同版本条目（「你会感觉到」的前三条会自动进入 OTA 弹窗），README 版本行同步。
2. 提交并推送 `main`，然后打 tag：

```powershell
git tag -a v1.0.72 -m "聚合视频 v1.0.72"
git push origin v1.0.72
```

3. `.github/workflows/release.yml` 由 `v*` tag 触发，校验三方版本一致后构建签名 APK，
   发布 Release，并自动提交包含 SHA-256 与文件大小的 `update.json`。
4. 发布后核对 Release 资产与线上 `update.json`，不要仅凭 tag 判定成功。

签名信息从 `local.properties`、Gradle 属性或环境变量读取，密钥文件不入库：

```properties
TVBOX_RELEASE_STORE_FILE=signing/xxx.jks
TVBOX_RELEASE_STORE_PASSWORD=***
TVBOX_RELEASE_KEY_ALIAS=***
TVBOX_RELEASE_KEY_PASSWORD=***
```

## 文档

- 变更记录：[CHANGELOG.md](CHANGELOG.md)
- 隐私与数据处理：[PRIVACY.md](PRIVACY.md)
- 安全披露：[SECURITY.md](SECURITY.md) · 与上游的关系：[UPSTREAM.md](UPSTREAM.md)
- 第三方许可：[OSS_NOTICES.md](OSS_NOTICES.md)
- 连续播放验证：[platform_live_go/FLV_CONTINUITY_VALIDATION.md](platform_live_go/FLV_CONTINUITY_VALIDATION.md)
- 本地调试说明：`LOCAL_DEV.md`（本地保留，不入库）

代码审查、缺陷修复报告与方案计划等过程文档只在本地保留，不入版本库。
