# 聚合视频

聚合视频是面向 Android TV、电视盒子与手机的单包多端播放应用，兼容 Android 7.0（API 24）及以上。
同一份 APK 在运行时按设备模式切换界面：电视端优先遥控器远距离操作，手机端使用触屏手势与竖屏布局。

应用本身不内置任何影视源或直播源，只提供播放、解析、管理与同步能力；用户通过订阅地址或配置文件导入自己的源。

构建版本见 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME` / `TVBOX_VERSION_CODE`，当前为 `1.0.168` / `20168`；
用户实际收到的版本以仓库根目录 `update.json` 为准。Release 仅保留 `arm64-v8a` 原生库，
并启用 R8 full mode 与资源压缩。

## 官方渠道与安全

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

## 功能总览

| 模块 | 能力 |
| --- | --- |
| 影视浏览 | 豆瓣热播列表、海报评分与分页加载；进入详情后才按片名到数据源查找播放资源 |
| 订阅与源管理 | TVBox 配置、webtv config、多仓子配置、加密订阅、多订阅记录、启用/禁用、重命名、同步、删除 |
| 多订阅合并 | 开启后首页、搜索、播放聚合所有启用订阅的视频源（仅点播源/webtv）；IPTV 直播源始终聚合所有启用订阅的直播源 |
| 搜索与详情 | 多源并行搜索、增量去重；详情优先展示主来源，后台补齐播放源与选集 |
| 点播播放器 | Media3 ExoPlayer 解码；遥控器快进快退、切集、倍速、画面比例、自动下一集与手机手势 |
| 点播离线缓存 | 详情页/历史页/设置页进入「离线缓存」；支持直链与 m3u8 分集/整季下载、进度/取消/重试/删除、后台通知与本地连续播放 |
| 爬虫与解析 | jar 爬虫站点、JS 站点、解析接口（type 0/1/2/3）、DoH/代理/hosts/headers/flags 辅助段 |
| 观看历史 | 记录影片、线路、集数与进度；首页「继续观看」优先沿用原来源；支持隐私模式与 TTL |
| 电视直播（IPTV） | TVBox 文本与 M3U 订阅、分组、多线路、数字选台、自动换线容错、EPG、独立 IPTV 订阅地址切换、频道合并与逐源测试、按频道记忆上次播放线路地址 |
| 平台直播 | 哔哩哔哩、抖音、快手、网易 CC、猫耳 FM、SHOWROOM、映客、微博 |
| OTA 更新 | 后台下载 APK，拒绝 HTTPS→HTTP 降级跳转，下载完成后交给系统安装器校验并安装 |
| 设备与主题 | 电视/手机模式可手动覆盖；主题强调色、字号、播放器手势与隐藏控件可单独调节 |

## 快速开始

1. 从 GitHub Release 下载并安装 `juhe-video-v<版本>.apk`。
2. 打开应用，进入「设置 → 视频接口」或首页源管理，粘贴订阅地址或配置 JSON 导入。
3. 导入成功后，订阅会登记为一条订阅记录；首页源下拉可按订阅筛选，也可在源管理中切换、同步、启用/禁用或删除。
4. 进入电视直播页前，确保订阅包含 `lives[]` 或已在直播源管理中手动添加 IPTV 地址。
5. 需要同时使用多个订阅时，在源管理中开启「多订阅合并」（仅合并点播源/webtv，IPTV 直播源始终聚合所有启用订阅的直播源）。

## 订阅与源管理

### 支持的订阅格式

- **TVBox / webtv config**：`sites[]` 支持 MacCMS 直连接口、`csp_` jar 站点、`.js` 站点与 `.py` 站点（保留建模，暂不执行）；`lives[]` 解析为 IPTV 源；`spider`、`parses`、`doh`、`rules`、`proxy`、`ads`、`hosts`、`headers`、`flags`、`ijk`、`service` 等辅助段按订阅隔离保存，并按 FongMi 标准格式解析（`flags`/`ads` 为字符串数组，`parses`/`doh`/`proxy`/`rules`/`headers` 为对象数组或外部 JSON 地址，`hosts` 为 `原主机=目标主机或IP` 字符串数组；同时兼容对象写法与异常站点字段，单段异常不会拖垮整份配置）。
- **多仓配置**：`storeHouse[]` 与 `urls[]` 子配置按需加载，每条子配置独立登记为订阅记录。
- **加密订阅**：支持 `**` Base64（含 URL-Safe 与伪图片内嵌）、多层壳与 `2423` Hex-AES-CBC；解密结果尾部的填充残留与 `//` 注释行会被清理后再解析。
- **普通 MacCMS 订阅**：`sites[]` 为 type 1 接口时按 MacCMS 直连处理；若配置同时带 `spider/parses/doh/rules/proxy/ads` 等辅助段，会保留原文并应用辅助段。
- **直播订阅兜底**：JSON 解析失败时，若内容是合法 M3U/TXT 直播源且输入为 URL，会按直播订阅导入。

### 多订阅与隔离

- 每条订阅记录保存视频源 id、直播源地址、导入时间、健康态与启用状态。
- 每份订阅的 webtv 配置按订阅 id 备份；单订阅模式只应用当前订阅，合并模式合并所有启用订阅的 jar 信任锚点、JS 声明、解析组、嗅探规则、DoH/代理/hosts 与 `flags`。旧版本只保存全局 raw 的数据会自动回退并迁移到当前订阅，升级后不会丢失辅助段。
- 启动自动刷新：非合并模式只刷新当前订阅；合并模式刷新所有启用订阅。后台刷新或同步非当前订阅不会改写当前订阅。
- 切换订阅时，IPTV 直播源始终聚合所有启用订阅的直播源，不随当前订阅切换；多订阅合并只合并点播源/webtv。
- 删除订阅时，只撤下不再被其他订阅认领的视频源与直播源，并清理对应 webtv 备份与直播源元数据。

### 订阅地址与日志

- 订阅地址、直播源地址与播放地址属于敏感链接，应用不会把订阅地址写入日志；日志中的 URL 统一经脱敏处理。
- 复制到剪贴板的地址会提示用户及时清理剪贴板。

## IPTV 直播

### `lives[]` 条目

| 字段 | 说明 |
| --- | --- |
| `name` | 播放器直播源切换列表中的展示名称 |
| `url` | 直播源地址；支持 `#` 分隔多个地址，支持 `./`、`../`、`/` 相对地址按订阅基址解析 |
| `ua` | 该 IPTV 源拉取时使用的 User-Agent（行内 `|User-Agent=` 参数优先） |
| `timeout` | 该 IPTV 源拉取超时（秒） |
| `playerType` | 播放器类型提示（随元数据保存） |
| `epg` | 节目单地址（http/https） |

- 非 http/https 地址、空地址、无基址的相对地址会被过滤；重复 URL 去重并补全空元数据。
- 手动添加且不属于任何订阅的直播源在切换订阅后保留；订阅自带直播源始终聚合所有启用订阅的直播源（禁用订阅不参与）。
- 直播源地址支持行内参数：`url|User-Agent=xxx|Referer=xxx|Origin=xxx|Cookie=xxx`。

### 多 IPTV 源、合并与测试

- 一个订阅可包含多个 `lives[]` 条目；IPTV 源始终聚合所有启用订阅的直播源，不随多订阅合并开关或当前订阅切换。
- 线路切换与直播源切换分离：线路浮层/线路面板只切当前频道的线路；独立的「订阅」按钮打开直播源面板，按 `lives[].name` 展示所有启用订阅的 IPTV 地址。
- 「合并全部」模式合并所有启用订阅的多个直播源的频道：同频道按 `tvgId` 或 `分组|频道名` 合并线路并按 URL 去重，过滤空名、无有效线路与非法 scheme，频道号重排。
- 选中单个 IPTV 源时只加载该源；单源失败继续尝试其他源，全部失败才报错。
- 直播源管理页与 IPTV 切换面板提供「测试直播源」：逐个拉取并解析频道数/线路数/分组数，同时给出合并后的频道与线路总数。
- 设置页「直播源管理」提供「快速切换直播源」：可直接选择「合并全部」或某个直播源；「持久保存直播源选择」默认开启，关闭后每次启动回到「合并全部」；默认直播源同样列出全部启用订阅的直播源与「合并全部」。
- 每个频道按「上次播放的线路地址」记忆线路：优先按 URL 精确匹配恢复，源更新导致线路顺序变化时仍回到原线路；旧下标仅作兼容回退。
- 源自带 EPG（M3U 头部 `url-tvg` 等）取首个成功源；用户显式配置的 EPG 优先级最高。

### 电视直播界面

电视直播采用标准 IPTV 界面：默认全屏播放 + 顶部/底部信息栏（6 秒无操作自动隐藏）；
按确认键呼出频道浮层——左侧为分组条（全部 + 各分组，左右键/焦点移动即切分组）与频道列表
（台标 + 频道名 + 正在播节目 + 频道号），右侧为聚焦频道的节目单（正在播出 + 接下来 8 档）。

EPG 查找使用预建规范化索引（`EpgLookupIndex`）：频道名精确 → 去空格 → tvg-id → 分组组合键，
节目单加载后全部查找为 HashMap 命中，主线程零正则、零全表扫描，浮层与换台不再卡顿。

触屏设备：上下滑动换台，单击呼出 / 关闭浮层。
手机电视直播全屏 / 竖屏控制栏提供「频道管理」：可切换分组、只看收藏、浏览全部频道，点击换台并用星标管理收藏。
手机直播页另有左右滑动调亮度 / 音量、横滑进度等手势。

## 播放器

- **点播播放器**：Media3 ExoPlayer 解码；支持硬解/软解策略、画面比例、倍速、音轨/字幕、自动下一集、片头片尾跳过、手势控制、投屏与 DLNA 接收端。手机端竖屏面板保持底栏内嵌，横屏全屏面板改为右侧抽屉，点击抽屉外任意位置或抽屉空白处自动收起。
- **点播弹幕**：订阅配置了弹幕模板时优先使用订阅模板；未配置时自动回退公共弹幕库 `danmu.zxz.ee`（按当前集播放链接 MD5 匹配，B站/腾讯/爱奇艺/芒果/优酷等平台链接命中率更高）。解析支持 Bilibili XML、平台对象 JSON 与 danmu.zxz.ee 的 `danmuku` 数组格式，保留弹幕颜色并过滤“请遵守弹幕礼仪”占位提示。
- **离线缓存**：点播详情页、历史页与设置页提供「离线缓存」入口；可缓存当前集、整季未缓存集，缓存文件保存在应用私有空间（`vod_downloads`），支持 mp4/ts 等直链与 HLS m3u8（AES-128 加密、fMP4、主播放列表与独立音轨），缓存完成后在离线缓存页直接播放同线路连续剧集；DASH、直播流与磁力/电驴链接暂不支持缓存。
- **直播播放器**：多线路切换、线路测速、首帧统计、自动换线容错、解码策略切换、收藏、EPG 信息、独立直播源切换与测试、快进/快退 10 秒、按频道记忆上次播放线路地址。
- **平台直播播放器**：平台 → 分类 → 房间 → 播放器；支持清晰度切换、候选线路、节目列表（上下键切房，列表触底或已加载末尾自动加载下一页）、收藏与断流重连。
- **爬虫站点**：jar 站点通过 `SpiderRuntime` 加载，按订阅声明登记 jar 信任锚点与 hash；JS 站点由 `JsSpiderRuntime` 执行；解析接口按 type 0/1/2/3 分发。
- **播放缓存**：同集解析结果跨会话缓存、播放页首帧后后台预取下一集、详情页提前预取当前集、`playerContent` 并发请求合并。

## 设置

- **设备模式**：自动 / 电视 / 手机；可手动覆盖。手动「强制电视」对首页、设置与全部播放器布局一致生效，不会因为设备带触摸屏（平板/模拟器/触屏盒子）回退成手机布局。
- **外观**：主题强调色、字号、点播封面每行数量与平台直播房间每行数量（默认自动；电视可调 1~10 列，手机按屏宽自适应上限显示）、播放器隐藏控件、按场景隐藏。
- **网络**：自定义 UA、UA 作用域、DoH 档位、订阅 DoH/代理/hosts/headers、局域网解析、FLV 代理模式。
- **播放**：解码策略、硬解设备白名单、画面比例、点播弹幕源（自动 / 公共弹幕库 / 关闭）、倍速、手势、快进/快退步长、首包超时、重连次数、缓冲目标、后台播放模式。
- **历史与隐私**：观看历史策略、历史/搜索 TTL、访客模式、搜索隐私、历史隐私、崩溃日志仅本地。
- **更新**：稳定/预发布渠道、启动检查更新、仅 Wi-Fi 更新、更新前导出、回滚时长、强提醒。
- **源管理**：订阅仓库独立页（订阅记录、启用/禁用、重命名、同步、删除、多订阅合并）、视频源健康检查、源失败熔断。

## 遥控器操作

### 首页

| 按键 | 功能 |
| --- | --- |
| 数字 1 / 3 | 历史（含继续观看入口） |
| 数字 2 | 搜索 |
| 数字 4 / 5 / 6 | 电视直播 / 平台直播 / 设置 |
| 数字 7 / 8 / 9 / 0 | 豆瓣热播 / 源管理 / 刷新首页 / 远程管理 |
| 方向键 | 移动焦点；列表底部继续下按加载下一页 |
| 确认键 | 打开当前焦点内容 |

### 点播播放器

| 按键 | 功能 |
| --- | --- |
| 确认键 | 展开控制栏，或操作当前聚焦控件 |
| 媒体播放暂停键 | 播放或暂停 |
| 方向左 / 右 | 控制栏关闭时快退 / 快进 10 秒（可长按）；打开时移动控件焦点 |
| 菜单键 | 打开播放器设置面板 |
| 设置键 / 信息键 | 打开设置面板 / 播放信息面板 |
| 数字 1 / 3 | 上一集 / 下一集 |
| 返回键 | 依次关闭面板、关闭控制栏、返回详情 |

### 电视直播

| 按键 | 功能 |
| --- | --- |
| 方向上 / 下 | 上一个 / 下一个频道 |
| 方向左 / 右 | 上一条 / 下一条线路；浮层内左右移动分组 |
| 确认键 | 打开频道浮层；浮层内播放选中频道 |
| 菜单键 | 打开 / 收起频道浮层 |
| 设置键 | 打开线路浮层（内含独立「订阅」入口） |
| 信息键 | 显示当前频道与 EPG 正在播 / 下一档提示（DIYP 形态无独立信息面板） |
| 数字 0-9 / 小键盘 | 频道号直选，超时或确认键跳转，返回键清空 |
| 返回键 | 清空台号 → 关闭浮层 → 退出直播 |

> 电视直播默认方向键语义为「上/下换台、左/右切线路」，可在设置中切换为「左/右换台、上/下切线路」；按键学习与自定义键位对该页同样生效。

### 平台直播

| 按键 | 功能 |
| --- | --- |
| 方向上 / 下 | 上一个 / 下一个房间 |
| 方向左 / 右 | 上一条 / 下一条候选线路 |
| 确认键 | 打开节目列表并进入房间导航 |
| 节目列表内 ▲ / ▼ | 上下切换房间，确认键播放并返回播放页 |
| 菜单键 | 重连当前房间 |
| 设置键 / 信息键 | 打开播放器设置面板 / 播放信息面板 |
| 返回键 | 逐层收起浮层，最后退出播放页 |

> TV 端平台直播不渲染底部可聚焦控制栏，避免焦点停在按钮上却被遥控快捷键抢占；弹幕开关与解码策略收进设置面板，手机端保留触摸控制栏。

## 架构与目录

```text
app/src/main/java/com/tvbox/app
├── data          # 仓库、网络、直播数据、OTA、历史、设置持久化
├── domain        # 领域模型、解析规则、订阅/直播合并纯函数
├── ui            # Compose 页面、播放器、直播页与浮层、设置页
├── spider        # jar/JS 爬虫运行时、webtv 配置与解析接口
├── platformlive  # 平台直播纯 Kotlin 适配器
├── util          # 通用工具
├── crash         # 崩溃捕获
├── MainActivity.kt
└── TvBoxApplication.kt
```

- 电视直播关键界面：`ui/LiveScreen.kt`（播放器与状态机）、`ui/LiveTvChannelPanel.kt`（频道浮层：分组条 + 频道列表 + 节目单）、`ui/LiveRemoteKeyRouter.kt`（遥控语义路由）。
- EPG 查找索引：`domain/EpgParser.kt`。
- IPTV 源派生与频道合并：`domain/LiveSource.kt`、`domain/LiveMerge.kt`。
- 订阅解析与解码：`data/SourceConfigCodec.kt`、`data/SubscriptionDecoder.kt`。
- 直播仓库：`data/LiveRepository.kt`（支持按源 UA/timeout 拉取与「全部」模式合并）。
- webtv 配置与运行时：`spider/WebTvConfig.kt`、`spider/WebTvConfigStore.kt`、`spider/SpiderRuntime.kt`。

## 平台直播解析

平台直播是**纯 Kotlin** 实现（`app/src/main/java/com/tvbox/app/platformlive`），按
pure_live（Flutter/Dart）的站点适配器逻辑迁移：分类、房间列表、房间详情、清晰度与取流
签名都在 Kotlin 内完成，安装即可用，不依赖 Go、NDK、gomobile 或任何本机服务。

- 虎牙：`PlSigning.buildHuyaAntiCode`（anti-code 模板整串替换、uid 低 32 位旋转）+
  `PlHuyaParser`（房间页 JSON 解析、清晰度收敛、线路拼接）。
- 斗鱼：`PlSigning.buildDouyuStreamUrl` + `PlDouyuSite`（`getEncryption` 签名、
  `getH5PlayV1` 取流、`rtmp_url + rtmp_live` 拼接）。
- 断流恢复：官方流地址直连 ExoPlayer，断流后由 `resolve(forceRefresh = true)` 重新解析
  签名并自动重连。历史 Go 续流代理已删除——它本身有卡顿/重连问题。

## 构建与测试

环境要求：JDK 17、Android SDK（compileSdk 36 / minSdk 24）、项目内 Gradle Wrapper。
平台直播已无原生依赖，不再需要 Go、gomobile 或 NDK。

```powershell
.\gradlew.bat testDebugUnitTest --console=plain
.\gradlew.bat lintDebug --console=plain
.\gradlew.bat assembleDebug --console=plain
```

模拟器调试可加 `-PtvboxEmulatorAbis=true`（仅 Debug 额外产出 x86 / x86_64）。
Release 由 CI 构建；本地可执行 `./gradlew assembleRelease` 做冒烟（需配置签名）。

静态门禁：

```bash
python tools/audit_all.py --fail-on P1
python tools/pending_todo_lint.py --root .
python tools/check_direct_log.py --root .
python tools/check_action_pins.py --root .
bash tools/check_schema.sh
```

## 发布流程

1. 更新 `app/build.gradle.kts` 的 `TVBOX_VERSION_NAME` / `TVBOX_VERSION_CODE`，同步更新 `README.md` 版本行、`CHANGELOG.md` 顶部条目与 `PENDING_ITEMS.md` 基线。
2. 运行 `python tools/release_checklist.py --tag vX.Y.Z` 与本地测试/lint/静态门禁。
3. 提交并推送 `main`，然后打 annotated tag：

```powershell
git tag -a vX.Y.Z -m "聚合视频 vX.Y.Z"
git push origin vX.Y.Z
```

4. `.github/workflows/release.yml` 由 `v*` tag 触发，校验版本一致后构建签名 APK，
   发布 Release（描述包含身份卡、变更摘要、APK 与证书校验信息），并自动提交包含 SHA-256 与文件大小的 `update.json`。
5. 发布后核对 Release 资产、描述中的身份卡/校验信息与线上 `update.json`，不要仅凭 tag 判定成功。

签名信息从 `local.properties`、Gradle 属性或环境变量读取，密钥文件不入库：

```properties
TVBOX_RELEASE_STORE_FILE=signing/xxx.jks
TVBOX_RELEASE_STORE_PASSWORD=***
TVBOX_RELEASE_KEY_ALIAS=***
TVBOX_RELEASE_KEY_PASSWORD=***
```

## 文档

- 变更记录：[CHANGELOG.md](CHANGELOG.md)
- 贡献指南：[CONTRIBUTING.md](CONTRIBUTING.md)
- 隐私与数据处理：[PRIVACY.md](PRIVACY.md)
- 安全披露：[SECURITY.md](SECURITY.md) · 与上游的关系：[UPSTREAM.md](UPSTREAM.md)
- 第三方许可：[OSS_NOTICES.md](OSS_NOTICES.md)

代码审查、缺陷修复报告与方案计划等过程文档只在本地保留，不入版本库。
