## v1.0.154

**你会感觉到**：

- 设置里可以自由调节「点播封面每行数量」和「平台直播房间每行数量」：默认自动保持现有布局，1~10 列可随意增减，立即生效并持久化，手机和电视设置页都有。
- 点播 / 平台直播播放器操控更顺手：平台直播控制栏新增「节目」「重连」，节目列表可上下切房、滑到底自动加载下一页并跨页续播；电视控制栏在设置按钮被隐藏时保留「更多」入口，设置面板可直接调画面 / 倍速 / 投屏 / 收藏。
- 手机版平台直播搜索框不再独占一整行，已并入顶部返回栏与返回按钮同排显示，把空间还给房间网格。

### 改进

- 网格列数设置（`GridColumns` / `AppSettings` / `SettingsPreferencesCodec` / `LegacySettingsSnapshot` / `SettingsBits` / `SettingsMobileScreen` / `SettingsTvSplitScreen` / `SettingsCatalog` / `TvBoxViewModel`）：新增列数策略与 `GridColumnsStepper` 控件，设置页支持 0=自动、1~10 列逐列增减与一键恢复默认；新旧设置读写兼容、分组重置、偏离计数与设置搜索索引同步；点播 `MovieGrid` / `MobileHomeFeed` 与平台直播房间网格接入。
- 平台直播播放器操控（`PlatformLiveScreen` / `PlatformLivePlaybackLogic` / `TvBoxViewModel` / `PlayerChrome`）：控制栏增加「节目」「重连」；节目列表支持触底自动加载、加载中 / 失败重试与遥控下键加载；「下一间」位于已加载末尾且还有下一页时自动加载并切到新页第一间；触摸端节目面板居中显示并带「关闭」按钮；房间切换按钮文案统一为「上一间 / 下一间」。
- 播放器设置面板（`PlayerChrome` / `PlayerControlPolicy`）：电视端设置按钮被默认隐藏或用户隐藏但设置面板可用时保留「更多」兜底入口；电视设置面板新增画面 / 倍速 / 投屏 / 收藏直切项并保持面板打开；手机设置面板线路项去重。
- 手机平台直播搜索（`PlatformLiveScreen`）：搜索框并入顶部返回行，使用紧凑胶囊输入框与清除按钮；电视端仍保留整行搜索框；网格滚动定位按端区分搜索项偏移。
- 文档（`README` / `RemoteKeyBindings`）：同步点播与平台直播按键说明。
- 测试：新增 `GridColumnsTest`，补充 `PlatformLivePlaybackLogicTest`（下一间 / 跨页决策）、`PlayerControlPolicyTest`（更多兜底）、`QuantitySettingsTest`、`SettingsCatalogTest`、设置编解码与旧版快照读写用例。

### 检查

- 由 GitHub Actions 发布流水线执行 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 与静态门禁。
