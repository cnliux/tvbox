## v1.0.152

**你会感觉到**：

- 整份订阅巡检修复：27 个缺少分类父级的 MacCMS 站点自动补齐电影/电视剧/综艺/动漫/短剧/伦理/体育赛事等父子分类；13 个关闭 `wd` 搜索的站点自动回退 `search=`/`key=`，天涯等站点恢复搜索；通用站点的「港台动漫」等分类不再被误隐藏。
- 导入含 IPTV 的订阅时，直播源按 URL 归一化去重并自动并入统一列表/元数据；首次导入且未显式设置默认源时自动把首个新 IPTV 设为默认。直播源管理显示来源/默认标记、每行可设为默认，添加弹窗支持显示名称与「同时设为默认」；手机快捷切换显示默认标记。
- 手机播放器面板更大（最大高度约 72%，播放信息/播放地址子面板约 58%），底栏「地址」按钮默认显示（仍可在播放器按钮设置中隐藏）。
- 网络层将 OkHttpClient.Builder 收口到 `HttpClients.newBuilder()`，并清理 9 处裸超时数字（保持原超时值）。

### 新增与优化

- 分类推断：新增 `MacCmsCategoryTaxonomy.kt`，仅在 `class[]` 全部缺 `type_pid` 时按标准 MacCMS 分类名与别名（电影/电影片、电视剧/连续剧、综艺/综艺片、动漫/动漫片、短剧/爽文短剧/ai短剧、伦理/伦理片、体育赛事）推断父分类；`VodDto` 支持 `type_id_1`，`ac=list` 无分类时从 `videolist` 条目反推父子关系；`MovieRepository.getCategories` 与 `MacCmsResponse.toPagedMovies` 均接入。
- 隐藏分类修复：移除全局 `hiddenCategoryIds = {41,42,43,44}`，改为仅对旧量子采集域名（`lziapi.com`/`lzizy*`/`lzzy.tv`）生效，避免误隐藏通用站点的 44 港台动漫等分类。
- 搜索回退：`MacCmsApi` 在关键字搜索时按 `wd` → `search` → `key` 顺序尝试；`wd` 返回非 JSON/HTTP 4xx/`code != 1`（如茅台 1002、樱花 403、天涯「暂不支持搜索」）时自动切换，仍保留取消透传与重试策略。
- IPTV 合并与默认：新增 `normalizeLiveSourceStoredUrl`（保留行内请求头、去尾斜杠）、`mergeImportedLiveSources`（按 `liveSourceUrlKey` 去重、合并元数据、首次导入自动默认）、`addCustomLiveSource`（名称/同时设为默认）、`liveSourceOriginOf`（订阅导入/自定义来源）；`importSourceConfigInternal`、`importLiveSubscriptionIfPresent`、`setLiveSourceDefaultUrl` 全部接入。
- 直播源管理 UI：`LiveSourceSetting` 快速切换/默认列表显示来源标签与默认标记，每行提供「设为默认」；`LiveSourceManagementScreen` 添加弹窗新增可选名称与「同时设为默认」；`MobileQuickSwitchCard` 直播源菜单与当前标签显示「（默认）」。
- 手机播放器：`PlayerChromeMobilePanel` 最大高度 50%→72%、圆角 12→16dp、内边距 12→16dp；信息/地址子面板 38%→58%；`PlayerControlLayout.defaultHidden` 将 `Url` 移出点播/电视直播/平台直播默认隐藏集合。
- 网络收口：`HttpClients.newBuilder()` 成为全仓唯一原始 Builder 出口，`NetworkTransport`/`ParallelDns` 改用它（ParallelDns 保持独立系统 DNS，避免循环解析）；`MacCmsApi` 慢分类 5s/15s/20s、`SubscriptionNetworkOverrides` 3s/5s/8s、`BilibiliPlayback` 1s/2s、`NetdiskLoginScreen` 500ms 改为具名常量。

### 修复

- 订阅全量巡检（`https://cnliux.github.io/1`，81 个站点）：58 个 API 可达（含需跟随重定向的红牛资源站、滴滴资源），23 个远端不可用（18 连接超时、2 连接重置、1 自签名 TLS、1 反爬滑块、1 已关闭）仅记录、不修改远端订阅、不绕过远端限制；3 个无尽站点搜索仍被远端 Cloudflare 403 拦截。
- 测试：新增 `MacCmsCategoryTaxonomyTest`、`MacCmsApiSearchFallbackTest`；扩展 `PlaybackParserTest`（旧量子隐藏仅限量子域名、通用站点保留 44 并推断父级）、`LiveSourceMergeTest`（归一化/去重/默认/来源/自定义添加）、`PlayerControlLayoutTest`（地址默认可见且仍可按场景隐藏）。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`（1534 个测试 0 失败）、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：`audit_all --fail-on P1` 0 缺陷（T-Q22 已修复）、`pending_todo_lint`、`check_direct_log`、`check_action_pins`、`gen_nsc --check`、`gen_oss_notices --check`、`verify_guardrails.sh`、`check_schema.sh`、`check_timeouts.py --strict`（0 告警）、`release_checklist --tag v1.0.152`、`release_verify.py --self-test` 通过。

## v1.0.151

**你会感觉到**：

- 设置页「快捷切换」改为菜单切换：手机端用下拉菜单、电视端用遥控弹窗菜单选择订阅源与 IPTV 直播源，不再横向平铺 chips。
- IPTV 直播源恢复聚合所有启用订阅的直播源（不限于当前订阅）：切换订阅不再改变 IPTV 源列表，「合并全部」合并全部启用订阅的直播源；禁用订阅不参与。
- 「订阅仓库」从「数据源与网络」拆到独立页面：集中管理订阅地址、多订阅合并、切换、同步、改名与删除，设置页不再又长又乱。
- 修复切换订阅源后返回卡住：设置 → 视频接口管理/直播源管理 → 切换订阅 → 返回设置 → 返回首页不再陷入死循环；切换订阅时立即关闭弹层并显示切换中状态。

### 新增与优化

- 快捷切换菜单化：手机 `MobileQuickSwitchCard` 改为「订阅源」「IPTV 直播源（聚合全部启用订阅）」两行下拉菜单（当前值 + ▾），保留「直播源管理」入口，切换中显示状态并禁用订阅菜单；TV `TvOverviewDetail` 改为两行 `TvARow` + 「切换 ▾」按钮 + `AlertDialog` 弹窗菜单（`TvFocusButton` 列表），保留回焦与直播源管理入口。
- 订阅仓库独立页：手机 `SubscriptionRepositoryPageMobile` 与 TV `SubscriptionRepositoryPageTv` 集中展示当前订阅地址、添加/更换订阅地址、多订阅合并开关、全部订阅行（切换/同步/改名/删除）与最近操作；`SourcesDetail`/`TvSourcesDetail` 只保留「订阅仓库」入口行；手机切换订阅弹层新增「管理」入口；TV 概览「管理订阅」直接进入订阅仓库页。
- IPTV 聚合：`effectiveLiveSources` 改为聚合所有启用订阅的 `liveUrls` + 无主手动源；`LiveSourceSetting`、播放器「订阅」面板、默认直播源列表与测试直播源均按全部启用订阅生效；更新合并开关、订阅卡、切换弹层与 README 文案。
- 切换订阅体验：`MobileSubscriptionSwitcherSheet` 切换后立即关闭弹层；`VideoSourceManagementScreen` 在 `source.importing` 时显示切换/同步状态条。

### 修复

- 返回卡住：`TvBoxUiState` 新增 `navigationReturnStack`，新增 `ui/NavigationReturnStack.kt` 纯函数（`pushNavigationReturn`/`popNavigationReturn`）；`openHome` 清栈，`openSearch`/`openLive`/`openPlatformLive`/`openSettings`/`openSourceManager`/`openLiveSourceManager`/`openVideoSourceManager`/`openHistory`/`openFavorites`/`openEpgReminderChannel` 统一压栈，`goBack` 弹栈恢复；修复从设置进入视频接口管理/直播源管理后返回目标被覆盖成设置页自身导致的无法退出。
- 移除 v1.0.150 的「切视频源联动切当前订阅」逻辑与 `subscriptionOwningVideoLine`：IPTV 源已聚合全部启用订阅，切视频源不再改写 `activeSubscriptionId`。
- 测试：更新 `LiveSourceMergeTest`（全部启用订阅 + 手动源聚合、禁用订阅排除、跨订阅去重），新增 `NavigationReturnStackTest`（嵌套返回逐层恢复、空栈回退）。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`（1518 个测试 0 失败）、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.150

**你会感觉到**：

- 彻底移除「AI 找片 / 语音找片」入口与相关配置，设置页更精简；修复 10 处逻辑边界（直播加载跳页、详情返回与续播、外部投屏返回、源管理返回、直播运行态重置等）。
- 手机首页支持下拉刷新，顶栏来源下拉自适应宽度，首页错误态可直接「导入订阅 / 去源管理」，详情页顶栏改「影片详情」并补充无剧集提示，历史页「有更新」筛选无更新时自动关闭。
- IPTV 更顺手：切换订阅时直播源跟随当前订阅，默认直播源支持「合并全部」且不跨订阅合并，设置首页可快捷切换订阅源与直播源，播放器按钮改名「订阅」，手机/TV 直播支持快进/快退 10 秒。

### 新增与优化

- 移除 AI：删除 `app/src/main/java/com/tvbox/app/ai/` 与对应测试，清理 ViewModel、导航、设置页、设置目录、`AppSettings`、旧设置快照/编解码、`build.gradle.kts`、`AndroidManifest.xml`、`PRIVACY.md` 中的 AI 字段、入口与配置。
- 手机 UI：首页 `PullToRefreshBox` 下拉刷新；顶栏来源下拉 `weight(1f)` 自适应，无源时点击进入视频源管理；首页错误态增加「导入订阅 / 去源管理」；详情页顶栏改「影片详情」；手机/TV 详情页无剧集时提示「当前线路暂无可用剧集，请切换其他线路」；历史页「有更新」筛选无更新时自动关闭并禁用 chip。
- IPTV 订阅联动：`effectiveLiveSources` 始终按当前订阅 `liveUrls` + 无主手动源，不再随多订阅合并跨订阅合并；新增 `subscriptionOwningVideoLine`，`updateHomeApiLine` 在唯一启用归属且该订阅有直播源时联动切换 `activeSubscriptionId` 并刷新直播；更新合并开关文档与 UI 文案。
- 默认直播源与快捷切换：`LiveSourceSetting` 默认区只列当前订阅直播源 + 「合并全部」；新增 `setLiveSourceDefaultUrl(url)`，保存直播源按 URL 保留默认项；手机设置首页新增「快捷切换」卡，TV 设置概览新增「快捷切换」区（订阅源 + IPTV 直播源 chips + 直播源管理入口）。
- 播放器：手机 `PlayerChromeAction("订阅")`、TV `ControlButton("订阅")`，面板标题/说明改为「切换直播源」/「合并当前订阅的多个直播源频道并去重」；手机开启直播 seek（进度条 + ±10s，保留上一台/下一台），TV 新增 `LiveRemoteEffect.SeekBy` 映射 `SeekBack`/`SeekForward` → ±10s，线路浮层新增「快退 10s」「快进 10s」，不可 seek 时明确提示；`LivePrompt` 移到所有浮层之后绘制。

### 修复

- 直播/平台直播加载不再强制改写 `screen`/`destination`；`resumeHistory` 增加 `screen == Detail` 守卫并新增 `cancelDetailLoads()`；新增 `resetLiveChannelRuntimeState()` 统一重置直播运行态并刷新 `liveLineStartAtMs`；`selectedSourceIndex` 统一 0=合并全部；`openPlayer` 按最终选择重算续播位置；外部投屏返回来源页且不写历史；`openEpgReminderChannel` 补返回栈；源管理记录并按来源返回（底部按钮改「返回」）；`remeasurePlatformLiveLatencies` 使用 try/finally 复位；`updateLiveSourceUrls` 在直播页时刷新直播。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`（1516 个测试 0 失败）、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.149

**你会感觉到**：

- 设置页「直播源管理」新增「快速切换 IPTV 订阅」：直接点选「合并全部」或某个 IPTV 地址，不必进入直播页再切。
- 新增「持久保存 IPTV 订阅选择」开关（默认开启）：开启后下次启动继续使用上次选中的 IPTV 地址；关闭后每次启动回到「合并全部」。
- 复查并修正了 v1.0.148 的几处逻辑边界：直播浮层互斥、分类接口空响应回退、订阅辅助段对象写法兼容。

### 新增与修复

- IPTV 持久化：`AppSettings` 新增 `livePersistSelectedSource`（默认 true）与 `liveSelectedSourceUrl`（归一化 URL，空串表示合并全部），写入 `SettingsPreferencesCodec` 与 `LegacySettingsSnapshot`；`applyLiveSourceConfig` 按持久化 URL 恢复选择并同步 UI 下标，`selectLiveSource`/`selectLiveSourceFromSettings` 在开启持久化时保存选择，`updateLivePersistSelectedSource` 关闭时清空已保存选择。
- 设置页快速切换：`LiveSourceSetting` 增加「合并全部」与各 IPTV 地址的可点击列表、当前选中标记、持久化开关；设置页切换只更新选择与持久化，不跳转直播页。
- 逻辑复查修正：TV `showChannelList` 关闭 IPTV 订阅浮层；手机打开线路/IPTV 面板时互斥关闭另一个；`refreshLiveAfterSourceChange` 不再强制重置为合并全部，而是按持久化选择恢复；`MovieRepository.getCategories` 在 `ac=list` 返回成功码但分类为空时也回退 `ac=videolist`；`WebTvConfig.parse` 支持 `parses`/`rules`/`proxy` 的对象映射写法；分类慢请求客户端连接超时放宽到 5s。
- 测试：新增 `resolveLiveSourceSelectionIndex` 纯函数与 `LiveSourceMergeTest` 持久化选择用例；扩展 `DataStoreAppSettingsRepositoryTest`/`LegacySettingsSnapshotTest` 持久化往返、`MovieRepositoryTest` 成功码空分类回退。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.148

**你会感觉到**：

- 天涯影院这类慢源/无 `class` 的 MacCMS 站点恢复分类显示：分类接口超时预算放宽，失败时自动从列表接口反推分类，`type_pid: null` 不再把分类挂到错误父级。
- IPTV 线路切换与订阅地址切换彻底分开：线路面板只切线路，独立的「IPTV订阅」/「IPTV」按钮切换订阅地址；支持「合并全部」与逐源测试。
- 直播播放器按频道记住上次播放的线路地址，源更新后线路顺序变化也能回到原线路。
- 订阅里的 `flags`/`parses`/`hosts`/`doh`/`headers`/`rules` 等辅助段按 FongMi 标准格式解析并生效；旧版本只保存全局 raw 的订阅会自动回退迁移，不再被误判为未配置。

### 修复

- 分类获取：`MacCmsApi.getCategories` 为 `ac=list` 使用独立慢请求客户端（读 15s / 整次 20s）；`MovieRepository.getCategories` 在分类接口失败时回退 `ac=videolist` 并从条目 `type_id/type_name` 反推分类；`MacCmsResponse.categoriesOrDerived` 在 `class` 缺失时同样从列表反推；主接口失败且兜底为空时不缓存空分类。
- 分类解析：`FlexibleTypeId`/`FlexibleVodId` 正确处理 JSON `null`，避免 `type_pid: null` 被哈希成非零父级导致分类栏为空。
- 订阅辅助段：`WebTvConfig.parse` 改为逐段容错解析，支持 `flags`/`ads` 字符串数组与对象混排、`hosts` 对象写法、`doh`/`parses`/`headers` 对象写法、尾部控制字符清理；`WebTvConfigStore.save/saveFor` 保留原始配置；`applyActiveWebTvConfigs` 在按订阅备份缺失时回退旧全局 raw 并迁移到当前订阅；`SubscriptionNetworkOverrides` 支持字符串 `proxy.urls` 与主机名形式的 `hosts` 目标。
- 直播线路记忆：`LiveLinePreference` 新增按频道保存线路 URL，`resolveRememberedLineIndex` 优先按 URL 匹配、旧下标兜底；手动切线路、自动容错、起播成功都会更新记忆。

### 新增与优化

- IPTV 订阅切换：TV `LiveLineOverlay` 移除直播源列表，新增独立「IPTV订阅」按钮与 `LiveSourceOverlay`；手机 `MobileLiveLinePanel` 移除直播源区，播放器按钮改为独立「IPTV」并新增 `MobileLiveSourcePanel`；第 0 项「合并全部」合并多个 IPTV 地址频道。
- IPTV 测试：`TvBoxViewModel.testLiveSources` 并发拉取当前生效的全部 IPTV 地址，输出每源频道/线路/分组与合并后总数；直播源管理页与 IPTV 切换面板均可触发并展示结果。
- 测试：新增 `LiveLinePreferenceTest`，扩展 `MovieRepositoryTest`（分类反推/回退/空缓存）、`MacCmsVodIdTest`（`type_pid: null`/列表反推）、`WebTvConfigTest`（对象写法/异常站点/尾部控制字符）。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.147

**你会感觉到**：

- 这类加密订阅恢复解析：AES 解密尾部填充残留不再导致 JSON 解析失败，普通订阅里的 spider/parses/doh/rules/proxy/ads 辅助段也会保留生效，部分站点分类恢复。
- 启动只刷新当前订阅（合并模式刷新所有启用订阅），不再每次打开 App 把所有订阅重新拉一遍。
- 切换订阅时 IPTV 直播源跟着切换；合并模式下聚合所有启用订阅的 IPTV，播放器内可按名称切换多个 IPTV 源。
- IPTV「全部」模式真正合并多个源的频道与线路；合并订阅下各订阅的 jar 与 webtv 辅助配置一起生效。

### 修复

- 订阅解析：`SubscriptionDecoder.extractJsonPayload` 去掉 JSON 尾部控制字符（AES 填充残留 0x0e）并按 JSON 边界截断，修复 `Extra data` 导致的整份订阅无法解析；`SourceConfigCodec.parseObject` 对带 `spider/parses/doh/rules/proxy/ads/hosts/headers/flags/ijk/service` 的普通订阅保留原文，不再丢弃 webtv 辅助段；订阅地址不写入日志。
- 启动刷新：`TvBoxViewModel.startAutoRefreshSources` 非合并模式只刷新当前订阅，合并模式刷新所有启用订阅；`importSourceConfigInternal` 增加 `activate` 参数，同步/后台刷新非当前订阅不再改写 `activeSubscriptionId`。
- 合并订阅 jar：`WebTvConfig.mergeWebTvConfigs` 合并多份配置；`SpiderRuntime.applyWebTvConfigs` 统一登记所有启用订阅的 jar 信任锚点、JS 声明、解析组、嗅探规则、DoH/代理/hosts 与 flags；`ensureDeclaredJarsLoaded` 遍历全部生效配置；`SpiderApi`/`SpiderPlaybackResolver` 按站点 key 取 `vipFlags`。

### 新增与优化

- IPTV 条目解析：`lives[]` 保留 `name/url/ua/timeout/playerType`，支持 `#` 多地址与 `./`、`../`、`/` 相对地址按订阅基址解析，过滤非 http/空地址并去重；新增 `AppSettings.liveSourceMeta` 持久化元数据。
- 订阅切换与 IPTV：新增 `effectiveLiveSources`，非合并模式取当前订阅的直播源 + 无主手动源，合并模式聚合所有启用订阅的直播源 + 无主手动源；切订阅、开关合并、启停订阅、删除订阅、导入后立即重算并刷新直播页。
- 播放器直播源切换：TV `LiveLineOverlay` 增加「直播源」入口与源列表浮层；手机 `MobileLiveLinePanel` 增加直播源切换区与播放器「直播源」按钮；按 `lives[].name` 展示，按各源 UA/timeout 拉取。
- IPTV 合并：新增 `mergeLiveChannels`，同频道按 `tvgId`/`groupName|name` 合并线路并按 URL 去重，过滤空名/无有效线路/非法 scheme，重排频道号；`DefaultLiveRepository` 在「全部」模式合并所有成功源，单源失败继续，全部失败才报错，`bundledEpgUrl` 取首个成功源。
- 测试：新增 `SourceConfigCodecLiveTest`、`LiveSourceMergeTest`、`LiveMergeTest`、`WebTvConfigMergeTest`，扩展 `LiveRepositoryTest` 与 `SubscriptionDecoderTest`。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.146

**你会感觉到**：

- 点播起播更快：起播缓冲阈值从 2.5 秒降到 1 秒，无扩展名直链的容器探测最多等 2 秒，慢探测不再拖住首帧。
- 切集与重进更快：同一集解析结果跨会话缓存 10 分钟，播放页首帧后后台预取下一集，详情页提前预取当前集，jar 站点 `playerContent` 并发请求合并为一次。
- 多清晰度与解析接口更快：多清晰度候选并行解析，播放页静态直链多目标并行提取，JSON 解析接口并行竞速；海报磁盘缓存不再被 CDN 的 no-cache 头绕过。

### 优化

- 播放器：`PlayerSafety.kt` 抽出 `bufferLoadControlParams`，起播阈值 `min(1000, target*0.15)`、重缓冲阈值 `min(3000, target*0.3)`，最小缓冲保持目标一半；新增 `BufferLoadControlParamsTest`。
- 播放解析：`PlaybackSniffer.kt` 新增跨会话 `PlaybackTargetCache`（64 条 / TTL 10 分钟，订阅切换与账号变化时清空）；多清晰度候选并行解析；播放页静态提取多目标并行且首个命中即取消其余；`probeVodContainerMime` 增加 2 秒上限。
- 解析接口：`WebParse.kt` type 1 JSON 解析接口改为并行竞速（首个有效直链胜出，总预算 5 秒），请求改用可取消执行器。
- 预取与单飞：`SpiderApi.resolvePlayback` 同 key 并发请求合并；`TvBoxViewModel.prefetchPlaybackForEpisode` 在详情页选中集变化与 `openPlayer` 时后台预取 jar 占位集；`PlayerScreen` 首帧后后台预取下一集。
- 播放列表构建：`headerAwareMediaSourceFactory` 按 UA/请求头指纹复用 `DefaultMediaSourceFactory`；`PlaybackPlayUrl.decode` 增加 LRU 解码缓存；整季 `MediaItem` 列表在 `Dispatchers.Default` 预构建。
- 海报：`ImageLoader.kt` 增加 `respectCacheHeaders(false)`，CDN 返回 no-cache 时仍复用本地磁盘缓存。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:verifyVersionName`、`:app:verifyVersionCode`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1）、pending_todo_lint、check_direct_log、check_action_pins、check_schema、release_checklist 通过。

## v1.0.145

**你会感觉到**：

- 手机首页、详情、历史、设置更紧凑：分类标签与网格间距收紧，顶栏来源/搜索固定宽度，详情页优先播放按钮和选集、影片信息移到底部，历史页筛选/排序/有更新/更多收成一行。
- 手机播放器更好用：功能按钮保持完整不折叠，面板再次点击同一按钮或点画面即可关闭，横屏“更多”面板三列排布。
- TV 端同步收紧首页网格与详情页边距，播放器面板支持再次点击关闭。

### 修复

- 手机首页：分类标签上方间距收紧，海报网格纵向间距 10dp→6dp；顶栏来源下拉固定 160dp、搜索框固定 110dp，避免大字号下互相抢占。
- 手机详情：重排为返回栏 → 海报/标题/meta → 线路 → 全宽播放按钮 → 收藏/追更 → 选集 → 底部“影片信息”6 条（导演/主演/地区/语言/年份/类型）→ 剧情简介；移除旧折叠信息卡。
- 手机历史：筛选、排序、有更新、更多操作合并为单行横向滚动，去掉多行 FlowRow 空白；修复排序按钮在横向滚动容器内只显示箭头的问题。
- 手机播放器：恢复完整功能行（投屏/选集/线路/清晰度/倍速/音轨/字幕/画面/跳过/信息/地址/设置/更多/音量/调试等按能力显示）；面板按钮再次点击关闭，点画面关闭面板；横屏“更多”面板 3 列、竖屏 2 列。
- 手机设置：主页列表与订阅卡、快捷入口间距收紧。
- TV 端：首页网格横向 18dp→16dp、纵向 22dp→18dp；详情页水平 28dp→24dp、垂直 24dp→20dp；播放器面板按钮支持再次点击关闭。
- 清理：移除无消费端的设置 IA/摘要死代码，补齐手机排序控件与危险操作模型。

### 检查

- `:app:testDebugUnitTest`（1471 个测试）、`:app:lintDebug`、`:app:assembleRelease`、`:app:verifyVersionName`、`:app:verifyVersionCode` 通过。
- 静态门禁：audit_all（--fail-on P1，仅既有 P2 T-Q22）、pending_todo_lint、check_direct_log、verify_guardrails、check_schema、check_timeouts、gen_oss_notices --check、release_verify --self-test 通过。
- 手机真机验证首页、详情、历史单行按钮、播放器完整功能行与面板关闭；TV 首页/详情/播放器回归正常。

## v1.0.144

**你会感觉到**：

- 订阅里的采集站恢复可用：spider jar 声明 hash 与实际文件不一致时不再拒绝加载，首页、详情、选集播放恢复正常。
- TV 与手机界面更顺手：设置项与搜索索引对齐，播放器/直播面板遥控可达，手机竖屏入口和返回逻辑补齐，详情/历史/搜索的焦点、滚动与空态统一。
- 少儿锁更完整：统一 4 位 PIN，覆盖 TV 顶栏/遥控数字键、手机底部 Tab 与手机直播平台入口。

### 修复

- 订阅回归：`JarLoader` 对远程 jar 的声明 hash 不一致改为记录告警后继续加载，`SpiderRuntime` 恢复按订阅声明 URL+hash 信任并同步加载；`file://` 本地 jar 仍严格校验。
- 设置：移除/隐藏无消费端设置并同步搜索索引与重置统计；TV 补齐 DoH、UA 作用域/导出、平台直播管理、订阅地址、更新策略、重置偏好及只读项可编辑；`EPG 节目条数` 接入 TV 节目单。
- 播放器/直播：修复 TV 设置行 OK、底栏横向滚动、字幕面板、URL 面板首焦、手机竖屏入口、平板触摸判断、失败重试焦点；TV 平台直播接入 PlayerChrome、控制条唤回、线路浮层按钮可达；手机直播补手势提示、设置面板、EPG 回顶、网页遥控注册、EPG 信息面板与平台直播收藏。
- 浏览/详情/搜索/历史：TV 搜索防抢焦点、手机首页状态栏避让、TV 首页空态、手机详情按钮与滚动记忆、TV 详情单滚动与焦点环、手机历史空态头部+下拉刷新、TV 历史全选+删除确认、窄屏搜索源筛选、历史主题令牌与角标。
- 少儿锁：统一固定 4 位 PIN，TV 顶栏/遥控 4/5、手机底部 Tab、手机直播平台 Tab 统一门禁。

### 检查

- `:app:testDebugUnitTest`（1478 个测试）、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 真机验证订阅拉取、采集站首页/详情/播放恢复。
- 静态门禁：audit_all（--fail-on P1）、pending_todo_lint、check_direct_log、verify_guardrails、check_schema、check_timeouts、gen_oss_notices --check、release_verify --self-test 通过。

## v1.0.143

**你会感觉到**：

- 播放更稳：切集/换源/解码策略重建后不再误自动播放，AB 循环随集复位，片尾暂停不会误切集，续播不会直接落到片尾。
- 直播与投屏更安全：直播线路探测、弹幕解压/解析、DLNA 设备描述与投屏控制地址都加了边界与安全校验。
- 设置与历史更清楚：观看历史与搜索历史 TTL 独立配置，手机/TV 设置项与搜索索引对齐，少儿锁/局域网解析确认流程补齐。
- 启动更轻：崩溃日志扫描、定时关闭存储、仓库初始化移出主线程；播放进度刷新不再带动整页重组。

### 修复

- 审计 P0/P1/P2 全量修复：远程管理鉴权与请求解析、OTA 下载校验与 CDN 重试、出厂重置路径、DataStore 设置迁移与并发、直播线路测速/隔离/规范化、播放器嗅探与续播、搜索/详情/历史导航与焦点、设置项双端一致性、崩溃日志脱敏等。
- 安全与供应链：移除构建期 AI API Key 与未使用 okhttp-logging 依赖；补充 GPL-3.0 LICENSE 与 SBOM 生成；Release 工作流增加发布前单测/lint/静态门禁、cosign 校验和与 update.json 发布后回写。
- 网络与数据：外部配置拉取复用主客户端并限制响应体；DoH 强制 HTTPS 与明文守卫；ParallelDns 缓存命中不再竞速并限制容量；RawVodIdStore/SourceConfigCodec/LiveLinePreference 改用 64-bit 哈希或长度前缀键；观看历史 TTL 独立为 watchHistoryTtlDays。
- 播放器：嗅探 key 集合化、字幕记忆按集/播放器重置、双击取消单击、遥控切集补齐 P2P/空队列/预解析、片尾仅播放中触发、嗅探头合并、.strm 限长读取、续播 >= 片长钳制、删除 embedded 死分支与未使用参数、手势锁设置生效、进度读取下沉到 PlaybackProgressHost。
- 清理与测试：删除 FlvContinuityProxy、PacerDebugPrefs、applyToBridge 空实现等死代码；补齐 Tars 边界、DNS 缓存、host 匹配、RawVodIdStore 分隔符、独立历史 TTL、续播边界等回归测试。

### 检查

- `:app:testDebugUnitTest`（1478 个测试）、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 静态门禁：audit_all（--fail-on P1）、pending_todo_lint、check_direct_log、verify_guardrails、check_schema、check_action_pins、check_timeouts、gen_oss_notices --check、release_verify --self-test 通过。

## v1.0.142

**你会感觉到**：

- 手机端同步/切换订阅时能看到「同步中…/切换中…」，完成后在订阅卡、切换面板或数据源详情里看到最近操作结果，不会点了没反应。
- 手机端删除订阅前会先弹确认，不再一点就撤下关联视频源。
- 订阅同步失败（解码失败、JSON/配置解析失败等）会正确标记为异常，不再显示成「正常」。

### 修复

- `TvBoxViewModel`：新增 `isImportFailureMessage`，`syncSubscriptionSource` 按完整失败文案前缀写回订阅健康态；补 `ImportMessageTest`。
- `MobileSettingsComponents` / `SettingsMobileScreen`：主页订阅卡、切换订阅面板、数据源详情订阅行接入 `state.source.importing` 与 `managerMessage`；同步/切换/改名/删除在导入中禁用；删除订阅补确认对话框。
- `SettingsMobileScreen`：`SubscriptionRepoRowMobile` 标题与 `AStackedRow` 标题/内边距收紧到与 `ARow` 一致。
- `SettingsComponents`：更新 `SettingsHeroCard` 注释，说明 TV 概览页的「管理订阅」入口。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug` 通过。
- 新增 `ImportMessageTest` 覆盖解码/解析失败与成功文案判定。

## v1.0.141

**你会感觉到**：

- 进入播放页直接自动播放，不用再点一次播放；退后台再回来会恢复播放，手动暂停或音频焦点被打断后不会自动恢复。
- 详情页选集标题再长也不会把右侧「正序/倒序」按钮挤出屏幕；手机版「导演」「地区」收进简介折叠区，首屏更清爽。
- 手机设置页分类详情顶部的分类横幅随页面滚动，主页/详情字号与行高整体收紧，一屏能看到更多设置项。
- TV 设置概览卡直接显示当前订阅名称与健康状态，新增「管理订阅」直达「数据源与网络」；删除订阅前会先确认，同步/切换订阅有即时状态提示。
- B 站系列站点分类内容与 JSON 对应，点播在 jar 返回空地址/不可播地址时自动回退兼容解析与官方 durl。

### 修复

- `PlaybackInterruptionPolicy` / `PlaybackSession` / `PlayerScreen`：记录退后台前播放意图，回前台自动恢复；重复退后台保持恢复意图；首次进入播放页强制起播，避免初始化回调覆盖播放意图。
- `DetailScreen`：选集标题行左侧 `weight(1f)` + 单行省略，右侧排序按钮固定保留；手机版导演/地区并入 `CollapsibleDescription` 折叠区。
- `SettingsMobileScreen` / `MobileSettingsComponents` / `SettingsComponents`：分类横幅移入 `LazyColumn` 首项并支持紧凑样式；手机设置标题、订阅卡、分类卡、`ARow` 字号/行高/内边距收紧。
- `SettingsTvSplitScreen` / `SettingsComponents` / `TvBoxViewModel`：概览订阅名称+健康状态与「管理订阅」入口；订阅删除确认；同步/切换即时提示、按钮禁用与行内 `managerMessage`。
- `SpiderApi`：`rememberTypeIds` 改用 `firstJsonValue` 容错并提取 `parseTypeIdEntries`；`resolvePlayback` 在 `playerContent` 为空、解析失败或 `url` 为空时统一调用 `BilibiliPlayback.resolve`，本地代理不可达回退官方 `playurl` durl。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37：TV 设置概览/管理订阅/删除确认/同步反馈、详情正倒序按钮、播放器自动起播、B 站「哔哩影视」与「相声小品」分类及点播验证通过；logcat 无 `com.tvbox.app` 崩溃。
- 手机版设置/详情折叠已通过编译与代码检查；TV 盒子强制手机模式存在窗口/触控异常，未完成手机版触控视觉验收。

## v1.0.140

**你会感觉到**：

- 手机设置页改为「订阅优先」：顶部直接显示当前订阅与源数量，可一键切换/同步订阅；分类入口更清晰，搜索命中后会定位到具体设置项。
- 远程管理网页更好用：当前订阅卡片置顶、订阅管理不再埋在接口列表下方；遥控器数字键盘修正为 0/1–9，断线会提示并自动重连。
- 同一集有多个清晰度时，播放页新增「清晰度」入口（TV 底栏/设置面板、手机功能行/底部面板），切换时保留当前进度与播放状态。
- `assets://`、`file://` 本地播放地址会转成回环 HTTP 地址交给播放器，支持 Range 拖动。
- 相声小品恢复分类与播放：修复 `Blixs.json` 尾部多余 `}` 导致整站分类为空的问题。
- 分类巡检 round17：直链 52 / 需嗅探 3 / 需客户端模块 12 / 不可用 18（round16 为 52 / 3 / 5 / 25）；7 个站点从「不可用」归因为需网盘/BT 客户端，相声小品、爱看机器人恢复直链。

### 修复

- `SpiderApi.parse`：解析失败时截取首个完整 JSON 值再解析，兼容站点配置尾部杂讯（如 `Blixs.json` 多一个 `}`）。
- `SpiderProxyServer`：新增 `/assets/`、`/file/` 回环端点（支持单段 Range），`SpiderRuntime`/`JsSpiderRuntime` 初始化上下文；`SpiderPlaybackResolver` 直链判定加入 `assets://`/`file://`。
- `PlaybackPlayUrl` / `SpiderPlaybackResolver` / `PlaybackSniffer` / `PlayerScreen` / `PlayerChrome`：新增 `PlaybackQuality` 与多清晰度候选解析（扁平/嵌套/对象/纯 URL 数组），新增清晰度切换与面板入口；旧包装与旧缓存保持兼容。
- `MacCmsDtos`：站点级 header 合并时保留多清晰度候选。
- `RemoteManageServer`：订阅卡片置顶、当前订阅摘要、遥控器数字键盘与断线重连提示、海报 URL 转义、移动端 viewport 调整。
- `SettingsMobileScreen` / `SettingsTvSplitScreen` / `RemoteManageScreen`：手机设置页订阅优先主页与分类详情、搜索定位、订阅切换面板、远程管理入口；新增 `MobileSettingsComponents.kt`。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37：release 覆盖安装并完成 85 站分类巡检；`/file/` 200/Range 206、`/assets/` 200 验证通过；logcat 无 `com.tvbox.app` 崩溃。
- FongMi 5.9.4 对照 33 站、jar 反编译缺口核对、round17 巡检对比完成；amns 6 站因 FongMi 加载 amns jar 崩溃未取得有效对照结果。

## v1.0.139

**你会感觉到**：

- 瓜子等站点不再只报「容器/编码不支持」：站点返回 403/404 或「链接失效」页面时，失败卡直接显示「线路返回失效页面」，并保留真实 HTTP 状态。
- 热播（csp_TTian）的 ffzy 线路恢复播放：解析接口拼在 m3u8 末尾的 `qiaojino` 标记会被自动去掉。
- 播放请求头与 FongMi 对齐：`playerContent` 返回的 `Icy-MetaData`、`Origin` 等自定义头会随播放请求透传（Host/Content-Length/Range 等协议头仍剔除）。

### 修复

- `SpiderPlaybackResolver`：header 解析由白名单改为剔除协议头的透传；新增 `qiaojino` 标记剥离。
- `PlaybackSniffer` / `PlayerScreen`：失效页识别扩展到无 Content-Type 的 403/404/410/451 与更多中英文失效文案；HTTP 错误也回查响应体并传请求头。
- `Spider` / `JarLoader`：补齐 FongMi 的 `proxyUrl`/`danmakuUrl`/`danmaku`/`close` 默认实现，清空 spider 时先 `close()` 再 `destroy()`。
- `CategoryAuditRunner`：媒体地址判定识别 `qiaojino` 标记。

### 检查

- `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37：瓜子显示「线路返回失效页面」，热播恢复播放。

## v1.0.138

**你会感觉到**：

- 一批「打不开 / 无法播放」的采集站恢复：之前某个站点报错一次，会让**所有站点**的首页被永久跳过（崩溃保护写成了全局标记），现在只跳过出错的那一个站、且只跳过一次。
- 短剧/动漫类站点（围观短剧、拜拜短剧、喵喵短剧、冬瓜动漫、瓜子等）能正常出片：这类站的详情接口不回片名，以前整条被丢，现在用列表里的片名兜底。
- 播放失败提示更准：会带上站点自述原因和真实 HTTP 状态（401 需登录、403/404 失效、429 限流、5xx 源站故障、3xx 重定向异常分别给码）。
- 多订阅管理：每条订阅能看到地址、能改名字；「固定」某个订阅时会自动关闭多订阅合并，切了不会再「看起来没生效」。
- 新增「设置 → 数据源与网络 → 网络诊断」（手机 + 电视）：只读展示当前生效的 DoH / 代理 / hosts / 请求头 / 广告 / flags。

### 修复

- `SpiderApi` / `SpiderRuntime`：homeContent 崩溃标记改为按站点 key 存储、读取即清除、异常路径 `finally` 清除（此前是全局 key，一次异常会把所有站点首页拉黑）。
- `MacCmsDtos`：`vod_id` 超出 int32 不再丢条目（改用代理 ID）；带前导零的数字 ID 不再被规范化；详情允许空片名并用列表阶段片名兜底（`RawVodIdStore.rememberName/nameOf`）；详情映射不再走内容过滤（列表照旧）。
- `JarLoader`：`ext` 原样交给 jar（JSON 不再 percent-encode，仅非 JSON 的 URL 做 ASCII 化）；`Net` 绑定站点 key，与 FongMi 调用口径一致。
- `CategoryAuditRunner` / `TvBoxViewModel`：巡检预算 30–45s、并发 3→2、最多试 3 个分类、最多试 3 条线路（换线口径）、无扩展名直链按 Content-Type 兜底；分类为空时透出 jar 原始异常。
- `PlaybackFailureCode` / `PlaybackHost` / `PlayerScreen`：新增 E-204（3xx/304）、E-402（401），按异常链里的真实 HTTP 状态归类并展示。
- `AppSettings` / `TvBoxViewModel` / 设置页：订阅地址展示、改名对话框、固定订阅同时关闭多订阅合并。
- 新增 `NetworkDiagnostics`（只读网络诊断）与对应单测。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`（1438 用例 0 失败）、`:app:lintDebug`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37 连跑 12 轮分类巡检（85 站/轮）：可播 35 → 65，FongMi 同订阅基线 44。

## v1.0.137

**你会感觉到**：

- 起播失败时不再只有一句「视频地址解析失败」：站点自己给的原因（如「请先扫码登录」「链接已失效」）会以「提示：…」显示在失败浮层里。
- 本地 `.strm` 文件（含 `content://`、`file://`、本地路径与远程 strm）现在能播了：读取首行地址作为播放源。
- 某个站点爬虫一进首页就崩时，不再每次都崩：上次崩过就先跳过该站首页一次。
- 订阅里 `youtube://`、`tvbus://` 的地址不再报「容器/编码不支持」，而是明确提示需要对应的解析/播放模块。

### 修复

- `SpiderRuntime`：新增 `setLastPlaybackMessage` / `lastPlaybackMessage`（最近一次 playerContent 的 `msg`）与 `spider_crash` 偏好（`isHomeCrashSuspected` / `markHomePending` / `clearHomePending`）。
- `SpiderPlaybackResolver`：`SpiderPlayerContent` 增加 `msg` 字段并解析响应根节点的 `msg`；`SpiderApi.resolvePlayback` 在拿到响应后写入旁路缓存，地址为空时清空。
- `PlayerScreen`：播放失败浮层在原因后追加「提示：<站点 msg>」，对齐 FongMi 直接展示 `Result.msg` 的行为。
- `SpiderApi.getVod` 首页分支：调用 `homeContent` 前置位崩溃标记、正常返回后清除；检测到上次未清除时跳过该站首页，避免崩溃循环。
- `PlaybackSniffer`：新增 `resolveStrmTarget`（对齐 FongMi `Strm` Extractor，取首行非空非 `#` 内容，最多读 64KB）；识别 `youtube://`、`tvbus://`、`youtube.com`、`youtu.be` 并给出明确提示。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`（1430 个用例 0 失败）、`:app:lintDebug` 通过。
- 仍未实现（本轮按要求不做）：Thunder/BT 引擎、YouTube 解析引擎、`tvbus://` 播放引擎；详见 `资料/fongmi-TV/缺失代码清单.md`。

## v1.0.136

**你会感觉到**：

- 少数返回 `video://`、`webview://` 写法的站点不再直接报「容器/编码不支持」：前者去掉前缀直接播，后者强制走 WebView 嗅探（与 FongMi 的 Extractor 一致）。
- 订阅里如果有 `flags` 段（vipFlags），起播时会真正带给爬虫；此前恒传空列表，依赖它的站点解析会失败。
- 新增 `资料/fongmi-TV/缺失代码清单.md`：按 FongMi 源码逐项对照我们的播放链路，标出已对齐、本轮补齐与仍未实现的缺口。

### 修复

- `SpiderPlaybackResolver.parsePlayerContentJson`：识别 `video://`（去前缀）与 `webview://`（去前缀 + `needsParse`），对齐 FongMi `Video`/`WebView` 两个 Extractor。
- `SpiderRuntime`：新增 `vipFlags`（来自订阅 `flags` 段）与 `currentVipFlags()`，在 `restoreWebTvConfig` 时更新。
- `SpiderApi` / `SpiderPlaybackResolver`：`playerContent(flag, id, vipFlags)` 三处调用改传订阅声明的 flags，不再恒传空列表。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest` 通过。
- 对照结论见 `资料/fongmi-TV/缺失代码清单.md`；仍未实现：`Result.msg` 展示、YouTube 解析、BT/迅雷引擎、`tvbus://`、`.strm`、崩溃保护。

## v1.0.135

**你会感觉到**：

- 「设置 → 视频源 → 分类巡检（电影分类）」改按 FongMi 口径判定：`parse=1` 的网页地址算「需嗅探可播」（FongMi 会起 WebView 嗅探），磁力/115 离线摘要算「需客户端模块」，不再一律记成站点失效。
- 新增 `资料/XC分类巡检报告-FongMi口径.md`：同一订阅重跑后 45 站可播（直链 35 + 需嗅探 2 + 需客户端 8）、40 站不可用；上一版报告把其中 15 站判错。
- 新增 FongMi 播放解析追踪工具 `资料/fongmi-TV/playtrace/`：给它打补丁后，`adb logcat -s PlayerTrace:V` 能看到 playerContent 入参/Result 字段/选中的 Extractor/嗅探结果，用来核对我们的解析是否与上游一致。

### 修复

- `CategoryAuditRunner`：取流判定改为三档（直链 / 需嗅探 / 需客户端），并新增本地代理（`127.0.0.1/proxy`）与 115 离线摘要（`hash+hash+片名.mp4`）识别；失败时调用探针取站点自述原因。
- `CategoryAuditRunner`：单环节预算下限放宽（10–30s），`*Amns` 壳首次解包慢不再被判成「死站」。
- `SpiderPlaybackResolver`：`needsParse` 改为 `parse=1 || jx=1`，对齐 FongMi `Result.needParse()`；此前返回 `jx=1` 的站点会被当成直链交给播放器。
- `RepositoryContracts` / `MovieRepository` / `MacCmsApi` / `SpiderApi`：新增 `probePlayback` 探针，原样返回爬虫的 playerContent 响应（含 `msg`），把「未返回地址」细分成「站点提示需登录/链接失效」。
- `TvBoxViewModel`：巡检摘要与报告按「直链 / 需嗅探 / 需客户端 / 不可用」分档统计。

### 检查

- `:app:compileDebugKotlin`、`:app:testDebugUnitTest`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37 连续四轮巡检：修正前「32 可播 / 53 不可用」，修正后「45 可播 / 40 不可用」，15 站改判有逐站证据。

## v1.0.134

**你会感觉到**：

- 「设置 → 视频源 → 分类巡检（电影分类）」的结果不再一律判失败：详情只看当前站点自己的响应，起播按线路真实 flag 调 `playerContent`，网页播放页也不再被当成「可播直链」。
- 新增 `资料/XC订阅分类巡检报告.md`：XC 订阅 85 个采集站的实测结论（可用 32 / 不可用 53），逐站标注爬虫类型、命中分类与失败环节。

### 修复

- `CategoryAuditRunner`：详情阶段改用 `getDetailProgressively(...).firstOrNull()` 只取主源首个结果。此前用 `getDetail` 会等整轮跨源合并，把「别的源慢」记成被巡检站点超时（实测同一批站点从「0 可用」变为「32 可用」）。
- `CategoryAuditRunner`：取流 flag 改从 `tvbox-play://` 包装或线路 `sourceName`（原 `vod_play_from`）取，id 用包装内原始 id。此前传站点 id，jar 的 `playerContent` 找不到线路恒返回空。
- `CategoryAuditRunner`：可播判定改为真实媒体扩展名（`.m3u8/.mp4/.mpd/.flv/.ts` 等），`/vod/play/id/1/sid/1/nid/1.html` 这类网页地址不再算直链；`magnet:` 单列为「需 BT/网盘客户端」。
- `MainActivity`：新增 `--es audit category` 入口（`onCreate` 与 `onNewIntent`），可用 adb 触发巡检，便于无人值守复测。

### 检查

- `:app:compileDebugKotlin`、`:app:assembleRelease` 通过。
- 真机 192.168.1.37 实跑：85 站、3 并发、单环节 15s 预算，约 4 分钟完成，报告落在 `/sdcard/Android/data/com.tvbox.app/files/category-audit.md`。

## v1.0.133

**你会感觉到**：

- 播放器选集面板的「倒序」现在真的倒序了（此前只改了标题文案，列表仍按正序渲染）。
- 手机端卡片片名改为两行显示，长片名不再只露出半句；超出两行才截断。
- 「设置 → 数据源与网络」顶部新增「订阅地址」：一眼看到当前订阅地址，粘贴新地址即可导入并切换。
- 播放器弹出层打开时，画面顶部居中显示当前时间与日期。
- 订阅里写的 `hosts` 与 `proxy` 现在对爬虫站点（占流量绝大多数）也生效，不再只影响 App 自己的网络请求。
- 订阅带多条 DoH 时不再只认第一条：取前 3 条依次尝试，全部不可用自动回落系统 DNS；DoH 端点不可达也不会长时间卡住解析。
- 手机「设置 → 直播」新增「DNS over HTTPS」三档：跟随订阅 / 系统 / 优先 DoH。
- 「设置 → 数据源与网络 → 网络诊断」可直接看到当前生效的 DoH 档位、hosts 条数、代理规则数、请求头规则数与嗅探规则数（TV 端同）。
- 重启 App 后，订阅声明的 DNS 覆盖、按 host 注入头与代理不再丢失。

### 修复

- 播放器选集面板：新增 `episodeOrder`（展示顺序 → 原始下标），倒序时列表、选中态与回传下标三者一致；此前倒序只影响标题。
- 卡片片名：`MediaCard` 触摸端统一两行并固定文字区高度（`cardTitleLines`/`fixTextBlock`），避免同行卡片参差。
- 设置页：`SourcesDetail` 顶部前置「订阅地址」段（当前订阅 + 地址输入），`SubscriptionRepoRowMobile` 增加「使用」切换按钮与订阅地址行。
- 播放器：`PlayerChrome` 面板打开时叠加 `PlayerClockOverlay`（HH:mm + 日期，顶部居中）。
- `TvBoxApplication`：启动时重放 `SubscriptionNetworkOverrides.install/clear`（此前只在导入订阅时安装一次，重启后主网络覆盖全部回退默认）。
- `SpiderRuntime.applyNetworkConfig`：按 FongMi `BaseConfig.setHosts/setProxy` 口径，把订阅 `hosts`/`proxy` 注入 catvod `OkHttp.dns()/selector()`；每次应用前先 `clear()`，切换订阅不残留旧规则。
- `SubscriptionNetworkOverrides`：新增 `currentHostLines()` / `currentCatvodProxies()`，与主网络同源；`proxy` 的 `{scheme,host,port}` 对象写法折算成 catvod 需要的字符串 URL。
- `OkDns`：DoH 支持多候选（失败下标进程内不再重试、全部失败回落系统 DNS），查询客户端 5s/5s/10s 超时。
- `AppSettings.dohMode`（默认 `subscription`）：三档 DoH 策略，设置变更即时重装网络覆盖；手机设置页新增入口。
- 设置页新增「网络诊断」只读分区（手机 + TV），数字取自 `SubscriptionNetworkOverrides` 运行时快照，与真正注入 jar 网络的数据同源。
- `Proxy.of(name, hosts, urls)`：宿主侧直接构造代理规则，避免 Gson 反射 `java.net.Proxy` 在 JVM 单测下失败。

### 检查

- `:app:compileDebugKotlin` / `:app:compileDebugJavaWithJavac` 通过；`:app:testDebugUnitTest` 全量通过。
- `SubscriptionNetworkOverridesTest` 新增：jar 网络 hosts/proxy 注入、DoH system 档压制。

## v1.0.132

**你会感觉到**：

- 瓜子、荐片这类「图片地址写法不规范」的站点，分类页海报不再整页空白：镜像域名并列（`http://h1,h2,h3/...`）会先取第一个可用域名。
- 厂长这类详情接口不返回 `vod_id` 的源，点进详情不再提示「影片详情不存在」；多线路站点也不会再因为列表 key 重复直接闪退。
- 手机设置页顶部不再固定，标题随页面滚动；快捷按钮（B站登录 / 清理存储 / 检查更新 / 导出日志）与概览数值不再显示成「清理…」「100 个 · …」。
- 「网盘登录」移到设置主页最底部，单独一页管理各网盘账号；电视首页顶栏新增「扫码管理」，手机扫码即可打开远程管理页。

### 修复

- 海报 URL 归一化：新增 `firstMirrorUrl`（`MacCmsDtos.kt`），`normalizePosterUrl` 与 `SpiderApi.normalizePics` 共用——镜像并列域名取第一个，再剥 `@Header=` 后缀、补站点根。
- Spider 详情：新增 `fillMissingVodIds`（`SpiderApi.kt`），用请求 id 按下标回填详情 `list` 里缺失的 `vod_id`，已有值不覆盖。
- 列表 key：分类页与搜索页影片列表 key 追加下标，避免同一影片在多线路/多分组重复时 `Key ... was already used` 崩溃。
- 设置页（手机）：标题+统计改为 `LazyColumn` 首项随内容滚动；副标题独占一行；`QuickActionTile` / `HeroTile` 允许两行；「网盘登录」独立为底部入口卡 + `NetdiskAccountsPage`，数据源与网络页末保留快捷入口行（搜索仍可达）。
- TV 首页：`AppHeader` 新增可选 `onScanManage`，顶栏「扫码管理」直接打开带二维码的远程管理页（与数字键 0 等价）。
- 新增《已知缺陷与防回归清单.md》：按问题类型归档 8 类缺陷、回归命令与硬编码审计口径；《排障已知坑.md》顶部加交叉引用。
- 测试：`MacCmsPosterUrlTest` 补镜像域名并列用例；新增 `SpiderDetailIdTest`（全缺 / 部分缺 / 不缺）。

### 检查

- 采集站硬编码审计：全仓未发现站点域名常量、站点 key/名特判、host 级 UA/Referer 白名单；本次及 v1.0.130/131 的修复均为类型级（URL 归一化、id 回填、列表 key、解析失败出口、UA 优先级），详见清单第六节。

## v1.0.131

**你会感觉到**：

- 播放页型地址不再被直接喂给 ExoPlayer：解析不出直链时明确提示「视频地址解析失败」并给出重试/换线路出口，不再误报 E-301「容器/编码不支持」。
- 「重试」对解析失败的线路会清缓存重新解析；农民源这类对无 UA/Referer 请求返回 200 空 body 的播放页也能正常提取直链。

### 修复

- `PlaybackSniffer`：播放页静态直链提取先取原始播放页、再退解析代理页；请求缺失时补浏览器 UA/Referer。未包装的播放页地址（MacCMS `.../play/...html`）也进入页面解析流程；切换集数/Cast 时按需解析后替换 MediaItem。
- 新增 `PlaybackFailureKind.ParseFailed`：解析不出直链时提示「视频地址解析失败」，不再把 HTML 交给 ExoPlayer；解析失败后点「重试」清缓存并重跑解析，而不是对旧网页地址直接 prepare。
- `PlayerScreen` / `PlayerSurface` / `PlaybackWatchdog`：补齐播放页判定与失败出口；失败级日志统一 `TLog.e`（只记 host+path）。
- `JarLoader`：补充 native 保护壳兼容处理；新增 `PlaybackPageDetectTest` 与《排障已知坑.md》。
- 工具门禁：`pending_todo_lint.py` 跳过 gitignore 的 `.box-agent-scratch/`，避免本地反编译临时目录污染 `verify:grep` 判定。

## v1.0.130

**你会感觉到**：

- 饭太硬这类「按 UA 分流」的发布页地址（如 `http://www.饭太硬.cc/tv`）现在直接导入站点自己的订阅，不会再被当成导航页、解析成页面里别人的配置。
- 订阅请求不再伪装浏览器：没配置 UA 时用 OkHttp 标识（与 FongMi 一致）；自己填了自定义 UA 或地址里带 `|User-Agent=` 的，仍然优先。
- 真正的 HTML 导航页仍会自动解析候选订阅地址，原有能力不变。

### 修复

- 订阅拉取（`TextFileExporter.kt`）：不再伪造浏览器 UA，对齐 FongMi `Decoder.load`——未显式配置 UA 时不发 `User-Agent`，交给 OkHttp 自带 `okhttp/x`。饭太硬（`http://www.饭太硬.cc/tv`）这类发布页按 UA 分流：浏览器 UA 会被 302 到导航页，okhttp UA 才直接返回站点自己的伪图片订阅；现在导入得到的是站点真配置，而不是从导航页候选里竞速到的别人的配置。行内 `|User-Agent=` 与用户显式配置的全局 UA 仍优先。
- `GlobalUserAgent` 新增 `configured`（用户显式配置值，未配置为空），让订阅拉取能区分「用户真的选了这个 UA」与「内置默认」。
- 设置页「自定义 User-Agent」说明补充订阅拉取的留空口径（手机端 / TV 端）。
- 新增单测：`SubscriptionRequestUaTest`（本机 HttpServer 实测默认 `okhttp/` UA 与显式 UA 透传）、`SourceConfigFetcherResolveTest` 补 UA 优先级用例。

## v1.0.129

**你会感觉到**：

- 订阅导入更稳：粘贴导航页/发布页地址也能导入，自动从页面里解析出真正的订阅地址；中文域名、伪图片/Base64 壳订阅与「`//` 注释行」都能正确识别。
- 播放与登录补齐：哔哩哔哩扫码登录后恢复播放，设置里新增 UC / 115 / 123 / 天翼 / 百度 / 迅雷等网盘登录入口，磁力/电骡/迅雷链接可复制或用外部播放器打开。
- 订阅适配不再写死：裸类名 `csp_` 站点自动补前缀，`parse` 类型 2/4、`cat_ext` 远程规则与多格式订阅自动识别；源管理新增「逐站可用性巡检」。

### 功能与修复

- 订阅拉取（`TextFileExporter.kt`）：地址返回 HTML 导航页时，从 `data-clipboard-text` 等属性与页面链接中提取候选订阅地址（过滤图片/脚本静态资源、去重、上限 8 个）并发拉取，取首个非 HTML 响应；不写死任何域名或后缀。拉取失败时错误信息补充域名与原因。
- 订阅导入（`TvBoxViewModel.kt`）：预览/导入统一使用解析后的生效地址并提示「已从导航页解析出订阅地址 …」，复用已有订阅记录避免重复。
- 订阅分发（`SourceConfigCodec.kt`）：裸类名 `api` 在有全局 `spider` 时自动补 `csp_` 前缀；`isWebTvConfig` 识别裸类名配置；`type` 为 JS/`.py`/MacCMS 时按形态建模而不是丢弃。
- 解析接口（`WebParse.kt` / `SpiderRuntime.kt`）：`parse` 类型 2（`Json{key}`）纳入有效解析组并支持 `cat_ext` 远程规则；type 4 `superParse` 增加运行时降级；`Mix`/`MixWeb` 返回的 `proxy://` 地址转本地代理、`ua` 透传。
- 哔哩哔哩播放（`BilibiliPlayback.kt`）：jar 内置授权校验导致返回空时，宿主按同一协议补全 DASH；本地代理不可达时回退官方 `playurl` durl 直链（`fnval=1` / `html5`）。
- 网盘登录（`AppSettings.kt` / `NetdiskAuth.kt` / `NetdiskLoginScreen.kt`）：网盘类型扩展为阿里云盘、夸克、UC、115、123、天翼、百度、迅雷，登录页轮询等待关键 Cookie 并在成功后同步到 jar 偏好键。
- 磁力链接（`PlaybackSniffer.kt` / `PlayerScreen.kt`）：识别 `magnet:` / `ed2k:` / `thunder:` 并弹窗提供复制链接、外部播放器打开，避免误送解析器报错。
- 源巡检（`TvBoxViewModel.kt` / `SourceManagerUiState.kt` / 双端设置页）：新增「逐站可用性巡检」入口，并发检测首页→详情→首集取流并汇总结果。
- `JarLoader.java`：远程 jar 的 native 保护壳在当前系统不可用（`Init.loader()` 为空）时跳过受保护站点，避免 Android 7.1 上 JNI 崩溃闪退。
- 新增单测：`SourceConfigFetcherResolveTest`（导航页候选提取/HTML 区分）、`SourceConfigCodecSiteDispatchTest`（站点分发/裸类名）、`WebParseTest`（type2/extUrl/Mix/MixWeb）、`PlaybackPageDetectTest`（页面判定/P2P 识别）。

## v1.0.128

**你会感觉到**：

- 设置中心全新改版：手机端首页变为「设置搜索 + 运行概览 + 快捷入口 + 分类列表」，输入「倍速 / 跳过 / UA / 清理」等词即可直接跳到对应分类；电视端新增「概览」页与图标侧栏，所有分类统一渐变横幅与卡片样式。
- 以前藏着的设置现在都能在界面里调：跳过片头/片尾、剧集倒序、硬解设备白名单、播放器详细日志、启动检查更新、DLNA 接收端、搜索热词/拼音联想/豆瓣热词数量与回退源数、直播切台横幅时长、直播遥控方向键语义、首页继续观看、历史布局、封面更新角标、访客模式；每个分类可一键「重置本分类」，新设置项也会随分类一起复位。
- 搜索页更顺手：手机端搜索框带搜索/清除图标与远程搜索开关，拼音首字母扩展时顶部回显「按实际词搜索」；空词页的近期搜索/热门搜索/相关内容分卡展示，热门搜索可「换一批」；电视宽屏/窄屏热词同样可换一批，加载进度与配色统一。

### 功能与修复

- 新增 `SettingsCatalog`：手机端与电视端共用的分类定义（概览 + 8 分类）、分类渐变、自定义项偏差统计（覆盖全部新纳入设置）、设置搜索索引（约 90 条，支持中英文别名与多关键词交集过滤）；新增 `SettingsCatalogTest` 6 项。
- `SettingCategoryPalette` 扩充为 9 组分类渐变（概览置顶）；`SettingsComponents` 重写 `SettingsHeroCard` 为「运行概览」六格卡，新增 `SettingsCategoryIcon` / `SettingsCategoryBanner`。
- `SettingsMobileScreen`：主页重构为设置搜索 + 运行概览 + 4 个快捷入口 + 分类列表行；详情页加渐变横幅与「重置本分类」胶囊；行原语统一为 18dp 圆角卡片、Accent 胶囊值/按钮、自定义 Switch 配色，危险操作组保留红色边框；补齐 General（字体缩放、启动检查更新、DLNA）、Playback（跳过片头/片尾、剧集倒序、硬解白名单、播放器日志）、Search（热词/联想/豆瓣热词与回退源数、搜索历史 TTL 归位、刷新热词、打开搜索）、Controls（直播遥控方向键）、Live（切台横幅时长）、Data（首页继续观看、历史布局、封面角标、访客模式）设置项。
- `SettingsTvSplitScreen`：迁移到共享 `SettingsCategory`，左侧栏改为图标 + 文字导航并新增「概览」页（运行概览 + 快捷入口）；详情顶部改为渐变横幅；`TvSearchDetail` 从空态占位改为完整「搜索与 AI」设置页（与手机端同能力）；补齐与手机端一致的新增设置项；按钮统一 Accent 胶囊风格并保留 48dp 焦点目标与弹窗回焦逻辑。
- `TvBoxViewModel.resetCategorySettings`：补齐各分类重置字段覆盖（新设置项、字号、启动检查更新、历史布局、访客模式等），并在重置后同步搜索历史 TTL、访客模式写入开关、单源超时与全局 UA 的运行时状态。
- `SearchScreen`：手机端顶部搜索区重做（搜索/清除图标、状态胶囊回显实际搜索词、远程搜索开关），空词发现区卡片化并支持热词「换一批」与加载态，结果状态卡带确定进度条与部分失败提示，分组头与筛选胶囊重配色并去除硬编码黑白；电视端宽/窄屏热词支持「换一批」与加载态，输入框、按钮、进度条统一主题色，相关搜索标题配色对齐。
- 未新增第三方依赖（无需更新 OSS 声明）。

## v1.0.127

**你会感觉到**：

- 哔哩哔哩系列站点（哔哩哔哩、演唱会、相声小品、戏曲、少儿、小学、初中、高中、哔哩影视）恢复播放：不再点开就返回空、黑屏或 `FileNotFoundException`。
- 酷狗音乐能正常出声：返回 `parse=1` 的 MP3 直链不再被误送进网页嗅探。
- 设置 → 数据源与网络 → 账号登录 → 哔哩哔哩，可扫码登录或手动粘贴 Cookie；登录后会员内容用账号身份解析，退出即清除。

### 功能与修复

- `BilibiliPlayback`（新增）：jar 的 `Bili.playerContent` 内置宿主授权校验（`BaseApi.isOk("bili")` 在非白名单宿主恒为 true）导致直接返回空串。宿主按同一协议补全（解析 `aid+BV→cid`、`Server.x(aid, cid, qn)`、`format=application/dash+xml`、播放请求头），按 spider 类名判断，对任意订阅里的 `csp_Bili*` 站点生效。
- `BilibiliAuth`（新增）：扫码登录（生成 / 轮询 / 过期刷新）、手动输入 Cookie、退出登录；cookie 落盘到 jar 约定的 `/sdcard/TV/.bilibili_user`，并由 `JarLoader` 在 `csp_Bili*` 的 `ext.cookie` 为空时注入兜底；`SpiderRuntime.resetSpiders()` 在登录态变化后重置 spider 与解析缓存。
- `BilibiliLoginScreen`（新增）+ 设置页账号登录入口（手机 / TV 双端）。
- 依赖：新增 `androidx.media3:media3-exoplayer-dash`，支持哔哩哔哩返回的 DASH（`application/dash+xml`）。
- `SpiderPlaybackResolver`：解析 `playerContent.format` 并归一化为容器 MIME；`parse=1` 但 url 本身是媒体直链（如酷狗 MP3、带 `format` 的 DASH）时不再送 WebView 嗅探；`PlaybackPlayUrl` / `PlaybackSniffer` / `PlayerScreen` 透传 mime 到 `MediaItem.setMimeType`，解析失败兜底不再把 `tvbox-play://` 伪协议喂给播放器。
- `JarLoader`：jar 缓存改为临时文件下载 + 原子替换并记录声明 hash，避免「hash 与声明不一致」反复删除正在使用的 jar（导致 libstub / `Server.x` 失效）。
- 新增单测：`format` 解析、MIME 归一化、媒体直链识别、DASH 缓存条目、`parse=1` 直链不嗅探。

## v1.0.126

**你会感觉到**：

- 部分站点的播放地址尾部被 jar 拼上 `@ff`、`@User-Agent=...` 等请求头后缀，整串请求会 404；现在自动剥掉，这些线路恢复播放。
- 带账号密码、或查询参数里含 `@` 的合法地址不会被误改。

### 功能与修复

- `PlaybackParser.stripHeaderSuffix`：新增播放地址请求头后缀截断，仅处理路径里的 `@`，跳过 `user:pass@host` 凭证与 query/fragment 中的 `@`。
- `SpiderPlaybackResolver.firstPlayableUrl`：`|` 多源与单源地址统一走后缀清理，避免取出的直链仍带请求头尾巴。
- 新增 `PlaybackParserTest` 3 项（后缀截断 / 账号密码保留 / 查询与片段保留）。

## v1.0.125

### 你会感觉到

- 切换视频源后，首页片单会跟着换：不会再出现「顶部写着哔哩哔哩、下面还是豆瓣热播」的错位。
- 哔哩哔哩能正常出内容了：之前把分类编号当关键词搜索，出来的是一堆无关视频；现在「热门」「电影」「电视剧」等都是真实分类内容。
- 首页本身不返回影片的源（如哔哩哔哩）会自动落到第一个可用分类，不再停在空列表。
- 平台直播页可以按主播/房间名搜索。
- 农民影视能加载播放列表了（规则文件地址里的中文没编码导致 404）；瓜子等站点的海报也能正常显示（`@请求头` 后缀不再破坏图片地址）。

### 功能与修复

- `TvBoxViewModel`：`updateHomeApiLine` 切源时把 `homeFeedMode` 复位为 `Catalog`，源名与片单不再错位；首页「全部」拿不到影片且站点只返回分类时，用 `pickAutoCategoryId` 自动落到第一个非账号态分类（跳过「推荐/观看历史/历史」）。新增 `AutoCategoryPickTest`（4 项）。
- `SpiderApi`：jar/JS 伪 URL 源不再接收 MacCMS 的「全部」`type_id=13`（spider 会把它当搜索关键词）；`type_id` 原文映射改为跨实例索引 `siteKey#Int`，缺失时补拉一次 `homeContent` 重建，冷启动直接进分类也能拿到正确分类。
- `PlatformLiveScreen`：平台直播间网格加入搜索框（按主播/房间名过滤，含无匹配提示与清除），新增 `PlatformLiveSearchTest`（4 项）。
- `JarLoader`：`ext` 含非 ASCII 字符时按 URI 规则做百分号编码再交给 spider，修复中文规则路径 404。
- `MacCmsDtos` / `SpiderApi`：`vod_pic` 截断 `@Header=Value` 后缀，Coil 不再因非法 URL 缺封面。
- `NetdiskAuth.syncJarPrefs`：把夸克/夸父登录态写入默认 SharedPreferences 的 `quarkCookie`，对齐 FongMi 的存储键，网盘类 spider 可直接复用登录态。

## v1.0.124

### 你会感觉到

- 饭太硬等 JPEG/PNG 伪图片订阅现在能正常导入：图片二进制里恰好含 `{` 字节时不再被误判成 JSON；站点数组中间的 `//` 注释行也能正确剥离。
- 同一集多个播放地址用 `|` 拼接的源不再 403/500：App 会取第一个可直链地址，而不是把整串丢给播放器。
- spider 返回播放页却漏标 `parse=1` 时，会自动用 WebView 嗅探取真实直链，不再直接播 HTML 报错。

### 功能与修复

- `SubscriptionDecoder`：`startsJsonCandidate` 改为必须以 `{`/`[` 开头（伪图片二进制里的 `{` 不再触发误判）；`extractJsonPayload` 无条件逐行剥离 `//` 注释行（原先只在开头剥离）。新增 2 个单测，`SubscriptionDecoderTest` 19 项全过。
- `SpiderPlaybackResolver`：新增 `firstPlayableUrl`，`playerContent` 的 `url` 支持 `|` 多源拆分，取第一个可直链地址；`url` 数组元素同样处理。
- `PlaybackSniffer`：新增 `looksLikePlayPage`（`.html/.htm/.php/.aspx/.jsp` 后缀或 `play` 路径段），命中则转 `resolveViaParses` + WebView 嗅探；`PlayerScreen` 的 `allowSniff` 恒为 true，直链在内部提前返回，不产生额外开销。
- 新增 `PlaybackPageDetectTest`（3 项），`SpiderPlaybackResolverTest` 23 项全过。

## v1.0.123

### 你会感觉到

- 订阅地址导入解密更可靠：全面对齐 tvbox_decrypt.php，支持 JSON 明文、`**Base64`、`2423` Hex/AES-CBC、JPEG/PNG/BMP 伪图片内嵌配置以及多层嵌套壳（最多剥 5 层），遇到各类常见订阅格式都能正确导入。
- 设置页完整重构：手机端改为「分区块式主页」——主页是 8 张圆润渐变分类卡组成的卡片网格，点进卡片进入该分区详情；每张卡片使用专属渐变配色，界面更轻盈、更有层次。

### 功能与修复

- 订阅解码器 `SubscriptionDecoder` 重构为 `decodeWith` 主流程 + `peelLayer` 多层循环剥壳（对齐 PHP 的 tvboxVerify 最多 5 层）；新增 `2423` Hex/AES-CBC 壳解析、伪图片内嵌 `**Base64` 抽取、URL-safe Base64 容错（`-`→`+`、`_`→`/`）；任何解码失败只抛固定文案的异常，不透传底层异常原文。新增 3 组测试（双层壳 / URL-safe / 伪图片）。
- 设置页手机端 `SettingsMobileScreen` 重构：顶层按 `selectedCategory` 分流主页与详情；`MobileSettingsHome` 用 `LazyVerticalGrid` 网格铺 8 张 `MobileCategoryCard`（宽屏 3 列 / 手机 2 列）；`MobileSettingsDetailPage` 带返回按钮并复用原有分区内容；`MobileCategoryCard` 改用分类渐变背景 + 白色图标，圆角加大至 22dp。

## v1.0.122

### 你会感觉到

- 打开 App 自动刷新全部订阅源：每次启动在后台重新拉取点播源与订阅内声明的直播源 URL，获取最新版本；新增设置开关，默认开启，可在「数据源与网络」关闭或手动立即触发。
- 设置页分类配色整体升级为更精致的现代渐变体系（手机/TV 同步生效）。

### 功能与修复

- 新增 `autoRefreshSourcesEnabled` 设置项：启动后延后到首屏之后，串行自动同步全部订阅源，单条失败不中断、不阻塞启动；IPTV 频道列表仍按进入直播页刷新。
- 设置页「数据源与网络」新增「打开 App 自动刷新订阅源」开关（手机端 + 电视端），开启即立即执行一次全订阅刷新。
- 设置页分类调色板（`SettingCategoryPalette`）重新设计为统一、有层次的 8 组渐变，作为唯一真源两端同步生效。

## v1.0.121

### 你会感觉到

- 修复 🍉瓜子 及所有 \*Amns 站点无法加载分类/内容：完整移植 FongMi 辅助类（Net / Local / Js / Dialog / Runtime / Crypto 等）并向 Spider 基类补齐 net/local/js/dialog 字段，使瓜子的真实 spider 能通过 native 正常构造并返回数据，不再回退到内置豆瓣源。

### 功能与修复

- 移植 FongMi 辅助类：`com/github/catvod/Runtime.java`、`net/Net.java`（含 Result / StreamResult / SessionCookies / Strict 内部类）、`net/NetCache.java`、`utils/Crypto.java`、`utils/CallTimeout.java`、`utils/Local.java`、`utils/Dialog.java`、`utils/Js.java`、`utils/Task.java` 等，并按需补齐 `utils/Json`、`net/OkHttp`、`utils/Path` 的缺失方法。
- `Spider` 基类新增 `net` / `local` / `js` / `dialog` 字段（描述符与 FongMi 一致），消除 `NativeAmns.getSpider` 经 GetFieldID 访问字段时的 `NoSuchFieldError`。
- `JarLoader.createSpider` 在创建后注入 `net` 与 `local`，`SpiderRuntime.kt` 注入 `Runtime` context，使瓜子源分类列表与影片内容真实加载（.37 ARM 真机已验证）。

## v1.0.120

### 你会感觉到

- 设置页重做：手机端顶部横向分类 Tab + 单列分组列表；TV 端左侧纵向分类栏 + 右侧内容列，布局对标 FongMi。
- 订阅支持多仓库并存：可一次导入多个订阅并逐个管理（同步 / 删除 / 查看健康态）。
- 新增「多订阅合并」开关：默认关闭（仅加载当前订阅），开启后首页 / 搜索 / 播放聚合全部启用订阅的源。
- 修复播放时偶发闪退：本地 spider 代理在播放器中途断开连接时不再崩溃。
- 详情页移除内嵌播放器：海报始终常驻，播放统一走全屏。

### 功能与修复

- 设置页视觉重构（对标 FongMi）：手机端 `SettingsMobileScreen` 改为顶部横向 `ScrollableTabRow` 分类 + 单列分组列表；TV 端 `SettingsTvSplitScreen` 改为左侧纵向分类栏 + 右侧内容列，两端沿用同一配色与尺寸规范。
- 多订阅并存：`SubscriptionSource` 记录新增上次拉取时间 / 健康态 / 失败信息字段；`SubscriptionSourceStore` 新增 `enabledVideoIds`（全启用并集）与 `markFetched`（回写拉取结果）；两端源管理页逐仓库展示，支持「同步」与「删除」。
- 多订阅合并开关：`mergeMultiSourceEnabled` 默认关闭保持「仅当前订阅」隔离语义，开启后 `applySourceSettings` 装载全部启用订阅源的并集（null 回退全部源）；同步订阅后自动更新健康态与上次同步时间。
- 修复本地 spider 代理崩溃：`writeProxyResponse` 回写全程捕获连接断开（`Broken pipe` / 连接重置），并对服务协程加 `CoroutineExceptionHandler` 兜底，客户端中途取消不再导致进程崩溃。

## v1.0.119

### 你会感觉到

- 点播新增网盘登录：阿里云盘 / 夸克网盘的分享直链可扫码登录后在线播放，对标 FongMi。
- 修复音乐类点播一直转圈不播放：纯音频流现在能正常停转圈、出封面开始播。
- 修复部分线路「下一集 / 下一首」点了无反应：目标集为嗅探地址时切换前会先解析。
- 手机端详情页顶部内嵌竖屏播放器回归：海报位置直接开播，「⛶」一键切横屏全屏。
- 点播播放器强制注入 UA 请求头，修复部分线路 403 及封面缺失。

### 功能与修复

- 网盘登录（阿里云盘 + 夸克，对标 FongMi）：设置「网盘登录」入口，WebView 自动捕获扫码登录后的 token / cookie，播放器为对应网盘直链注入鉴权头；直链用 `User-Agent` + `Referer` 携带账号凭证。
- 播放器信息面板新增 `User-Agent` 请求头展示，便于排查 403。
- 修复纯音频流（音乐类）转圈：`onVideoSizeChanged` 对无视频轨通常不触发，现改在 `STATE_READY` 时用轨道表判定「无视频轨即首帧已出」，停掉加载遮罩并持续显示封面（PlayerScreen / PlayerSurface 双处兜底，不覆盖失败态）。
- 修复「下一集 / 下一首」无响应：切集目标为嗅探占位（`parse=1`）时，`changeEpisode` 切换前先按需解析该集并替换队列项，再 seek，命中缓存同步替换、未命中交给后台嗅探，不阻塞点击。
- 手机端详情页顶部内嵌竖屏播放器回归：`inlinePlayerActive` 激活时顶部以内嵌 `PlayerScreen(embedded=true)` 替代海报，「立即播放 / 继续播放」激活内嵌播放，选集在内嵌位置原位切换，⛶ 切全屏、退出全屏回详情继续内嵌播放。
- 点播播放器强制注入 UA 头：直链 / HLS 分段统一携带自定义 `User-Agent`，并修复封面缺失（相对路径 / 同源 Referer 重试）。

## v1.0.118

### 你会感觉到

- 手机当遥控器：局域网内打开网页即可遥控电视盒子的播放控制与频道切换，播控更顺手。
- 电视盒变身投屏接收端：手机/其他 App 能通过 DLNA 把视频投到盒子上播放。
- 点播支持弹幕：订阅接口带弹幕模板的剧集，播放页可一键开弹幕，随进度滚动。
- 设置界面重做为更贴合 TVBox 的简约卡片式布局。

### 功能与修复

- 局域网遥控：9527 远程管理页新增 `/remote` 独立遥控页与 `/remote/status`、`/remote/action/*`、`/remote/key/*` 接口，状态查询 active/title/position/duration/speed/canSeek，支持 play/pause/seek/speed/next/prev/repeat 与方向/OK/BACK/数字键长按自动松开；播放页登记活跃 PlaybackHost，遥控指令穿透到真实播放器。
- DLNA 接收端：内置 `DlnaRendererServer`，按 UPnP AV / DLNA 规范接收手机投屏，解码播放并支持进度/暂停控制，网络白名单同步放行。
- 点播弹幕（FongMi `danmaku` 规范）：支持 `{name}`/`{episode}` 占位 GET 与无占位 POST 表单两种请求；解析 Bilibili XML / 逐行 TXT / 平台 JSON / 爱奇艺 protobuf（gzip/zlib 解压）四种格式；按时间轴同步逐条弹出，拖动/切集自动回退重算。
- 设置界面重做：仅保留卡片式样式与信息分区，其余整体重制，风格更贴近 TVBox、布局更简约。

## v1.0.117

### 你会感觉到

- 点播改为详情页顶部内嵌竖屏播放：海报位置直接开播，「⛶」一键切横屏全屏，退出全屏回到详情继续看。
- 修复个别线路播放报「容器/编码不支持（E-301）」：移除 m3u8 贴片去广告过滤，播放列表不再被误改。
- 回退 v1.0.116 的找片页频道筛选与竖屏横滑选集条，竖屏播放方案重做为详情页内嵌播放器。

### 功能与修复

- 手机端详情页顶部内嵌播放器：复用完整 PlayerScreen 播控（手势/倍速/选集/线路切换/投屏），海报位置直接开播；「⛶」切到横屏全屏，退出全屏回详情页顶部继续内嵌播放；选集点选在内嵌位置原地切换。
- 移除 m3u8 去广告功能：贴片剔除启发式会重写个别线路的播放列表，播放器解析失败报 E-301「容器/编码不支持」；`/ads.m3u8` 端点保留为 302 回源兜底，直链交由播放器按源站原始内容播放。
- 还原 v1.0.116 的找片页频道筛选与竖屏横滑选集改动（SearchScreen / MobileNavigationBar / PlayerScreen），底部导航恢复「搜索」。

## v1.0.116

### 你会感觉到

- 手机端找片更顺手：底部导航「搜索」改为「找片」，结果页新增频道筛选，海报网格固定 3 列更好翻。
- 点播播放改为竖屏播放：画面在上方，下方直接横滑选集，长剧选集不再翻页翻到累。

### 功能与修复

- 找片页频道筛选：从各源结果的类型名归纳出「全部 / 电影 / 电视剧 / 综艺 / 动漫 / 其他」筛选条，点选只看该频道，换搜索词自动回退「全部」。
- 竖屏播放页：画面固定顶部 16:9，下方提供横滑选集条（自动定位当前集）、「全部选集」展开网格、播放线路切换与影片简介；「⛶」在竖屏播放与横屏全屏间切换，切换不重建播放器、画面不黑闪。
- 包含 v1.0.115 的 OTA 升级链路修复（GitHub 官方源单线路 + 升级弹窗更新要点展示）。

## v1.0.115

### 你会感觉到

- 升级弹窗现在会展示真实更新要点，不再是一片空白。
- 更新下载走 GitHub 官方源单线路，断点续传保留，下载过程更稳。

### 功能与修复

- OTA 清单修复：release.yml 的「你会感觉到」提取正则此前失配，导致 update.json 的 changelog/release_highlights 恒为空；现修复提取并让两字段同源填充，弹窗优先展示 releaseHighlights、为空时回退 changelog。
- OTA 下载链路收敛：取消 GitHub 多 CDN 镜像测速（探活/速度排序/健康度持久化/手动线路选择），清单与 APK 统一走官方源；保留断点续传 + ETag 门禁 + 进度闸门 + 停滞检测 + HTTPS 门禁。
- 清单移除 apkMirrors 字段（老客户端 ignoreUnknownKeys 自动容忍）；网络白名单同步移除 gh-proxy 系 5 个代理域（保留 jsDelivr），NSC 与 BuiltinEndpoints.kt 由 tools/gen_nsc.py 重新生成。
- 存储空间不足归因文案补充 INSUFFICIENT_STORAGE 匹配，下载/安装失败提示更具体。

## v1.0.114

### 你会感觉到

- 修复 v1.0.112 起点播全部失败（E-301 · 容器/编码不支持）的问题：所有 m3u8 线路恢复可播。
- 平台直播换台、弱网重试更稳：重复请求与无效等待减少。

### 功能与修复

- 修复 E-301 点播全灭：本地 m3u8 去广告代理端点路径 `/m3u8` 缺少点号扩展名，被 Media3 误判为普通 progressive 流，导致播放器把播放列表文本当容器嗅探失败；端点改为 `/ads.m3u8`，并新增防双重包装守卫。
- m3u8 去广告重写列表时，`EXT-X-KEY`/`EXT-X-MAP`/`EXT-X-MEDIA` 的相对 URI 一并转绝对，避免密钥/初始化段经代理解析 404。
- 平台直播加固：斗鱼 encKey 并发保护（@Volatile + Mutex）、虎牙房间详情/令牌缓存 per-key 互斥防击穿、TARS 响应越界统一抛 IOException。
- 网络层加固：RetryArbiter 清理过期 host 防无界增长；内置域名明文拒绝不再被当可重试错误白白消耗重试预算；连接池默认值收敛为单一常量源。
- 代码质量清理：删除 formatClock 冗余别名包装；TvBoxViewModel 状态更新改原子 `_state.update`；直播首帧看门狗轮询节拍提为命名常量。

## v1.0.113

### 你会感觉到

- 音乐类（纯音频）播放不再一直转圈，播完直接显示封面背景。
- 新增「音乐封面 API」设置项，可用 URL 模板（含 {name} 歌曲名占位）为音乐播放页配封面。

### 功能与修复

- 修复音乐类纯音频源播放时一直转圈、不出画面的问题。
- 新增可配置的音乐封面 API：设置页填写 URL 模板（支持 {name} 歌曲名占位），播放音乐时作为背景封面展示；留空则回退到源自带封面。

## v1.0.112

### 你会感觉到

- 搜索现在能同时覆盖多个订阅源，结果按片名合并去重，一个关键词就能搜遍你导入的全部接口。
- 订阅源支持逐个启用/禁用，被关掉的源不再参与搜索与点播，管理更省心。
- 爬虫源图片加载、分类筛选、m3u8 去广告与 JS 沙箱白名单补齐，稳定性提升。

### 功能与修复

- 聚合搜索：搜索遍历所有「启用订阅」的源 + 独立自定义源，跨源按归一化片名去重合并。
- 源独立开关：订阅源可单独启用/禁用，禁用源从搜索、点播、线路分组中排除。
- 视频源健康管理开关：设置页可切换后台健康体检。
- 二维码分享：订阅源地址可生成二维码展示分享。
- 移除二维码扫码导入（相机扫码能力下线）。
- 爬虫源图片加载、分类筛选全链路、m3u8 去广告与 JS 沙箱白名单补齐。
- 文档与清理：重写 README，移除扫码/LOCAL_DEV 冗余说明。
