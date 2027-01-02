## v1.0.168

**你会感觉到**：

- 点播播放器新增公共弹幕库 `danmu.zxz.ee` 支持：订阅未配置弹幕接口时，默认「自动」会改用公共弹幕库，点「弹幕」即可按当前集播放链接拉取弹幕；有颜色的弹幕会按原色滚动显示。
- 设置 → 播放与画面新增「点播弹幕源」：可选「自动」（订阅优先，未配置时用公共弹幕库）、「公共弹幕库」（始终用 `danmu.zxz.ee`）或「关闭」（隐藏点播弹幕入口）。
- 公共弹幕库按当前集播放链接的 MD5 匹配（平台链接的 MD5 同样可命中），B站/腾讯/爱奇艺/芒果/优酷等平台链接命中率更高；普通 CMS 直链若公共库未收录，会像无弹幕一样静默收起，不打断播放。

### 改进

- 弹幕解析（`VodDanmakuParser`）：支持 `danmu.zxz.ee` 的 `{"code":200,"danmuku":[[time, mode, "#RRGGBB", text, timestamp], ...]}` 数组格式并保留颜色；Bilibili XML 解析同时读取 `p` 属性里的颜色；过滤「请遵守弹幕礼仪」占位提示弹幕，`code=404`/空结果按无弹幕处理；原有对象 JSON、TXT、压缩格式继续兼容。
- 弹幕客户端（`VodDanmakuClient`）：模板占位符新增 `{url}`、`{urlMd5}`、`{nameMd5}`，并传入当前集解包后的播放链接；内置公共弹幕库模板 `https://danmu.zxz.ee/?type=json&id={urlMd5}`；依赖视频链接的模板在链接为空时不展示弹幕入口。
- 弹幕来源设置（`VodDanmakuSource` / `AppSettings` / `SettingsPreferencesCodec` / `LegacySettingsSnapshot` / `SettingsMobileScreen` / `SettingsTvSplitScreen` / `TvBoxViewModel` / `SettingsCatalog`）：新增持久化字段 `vod_danmaku_source`（默认 `auto`），旧配置缺键或非法值回退自动；手机与电视设置页均可切换，并接入搜索索引与偏离统计。
- 回归测试：新增 `VodDanmakuParserTest`（公共弹幕库数组/颜色/礼仪过滤/404、XML 颜色、对象 JSON 兼容、`{url}`/`{urlMd5}` 占位符）与 `VodDanmakuSourceTest`，补充设置持久化/迁移/设置目录搜索与偏离统计用例；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.168`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.167

**你会感觉到**：

- 手机电视直播竖屏改成上半屏播放器（占屏幕 50% 高度，画面铺满）+ 下半屏「频道与节目单」：每行直接显示台标、频道名/分组、当前节目与时间进度、下一档节目，点行换台、星标收藏，分组筛选（全部/★收藏/各分组）常驻；上一台/下一台和点行换台会自动滚到当前行，当前行红底并标「播放中」。独立 EPG 区、相关频道区和竖屏重复的「频道管理」入口已移除，线路胶囊与「重新测速」保留在播放器下方。
- 手机点播竖屏为全屏画面：默认「裁剪铺满」整屏，字幕浮在底栏上方并在控件收起时下移；点「画面」或设置里的画面比例仍可切回原始比例、16:9、4:3、1:1、21:9、9:16、拉伸铺满。
- 设置 → 播放与画面新增「进入播放器方向」：默认保持现状（点播/平台直播横屏、电视直播竖屏），可选竖屏或横屏，进入点播、电视直播、平台直播时按所选方向打开，播放中仍可用全屏按钮临时切换。

### 改进

- 手机电视直播竖屏布局（`MobileLiveScreen`）：播放器 `weight(0.5f)` 固定占上半屏，下半屏线路胶囊 + 「频道与节目单」头部 + 分组筛选 + 频道/EPG 合并列表；列表按当前时刻计算当前节目进度条与下一档节目，分组/收藏筛选与滚动状态在横竖屏切换间保留；竖屏底栏不再叠加底部系统栏 inset，避免半屏播放器底栏被抬高。
- 手机点播竖屏（`PlayerScreen` / `PlayerSurface` / `VideoScaleMemory`）：新增 `resolvePortraitVideoScaleMode`，未按内容单独记忆且全局为默认 Fit 时在竖屏使用 Zoom 裁剪铺满；`PlayerSurface` 支持字幕底部留白，控件显示/收起时在 168dp/92dp 间切换。
- 进入播放器方向设置（`PlayerEnterOrientation` / `AppSettings` / `SettingsPreferencesCodec` / `LegacySettingsSnapshot` / `SettingsMobileScreen` / `SettingsTvSplitScreen` / `TvBoxViewModel`）：新增持久化字段 `player_enter_orientation`（默认 `default`），并接入点播、手机电视直播、手机平台直播的进入方向；旧配置缺键或非法值回退默认。
- 回归测试：新增 `PlayerEnterOrientationTest`、竖屏画面比例单测，补充设置持久化/迁移/设置目录搜索与偏离统计用例；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.167`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.166

**你会感觉到**：

- 透明侧栏叠在亮色直播画面上时，频道名、副标题、编号、节目单标题与“暂无节目单”提示更清晰；视频仍可从侧栏透出。

### 改进

- 频道选择透明侧栏可读性（`LiveTvChannelPanel` / `LiveTvOverlays`）：在 v1.0.165 透明侧栏基础上略微加深渐变（左侧 82%、中段 68%、右侧 25%）与节目单轻黑底（30%），并提高分组计数、频道副标题/编号、EPG 标题/时间/节目名、底部快捷键说明等文字透明度，避免亮色画面上文字发虚。
- 回归测试：沿用现有单测；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.166`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.165

**你会感觉到**：

- 电视直播频道选择浮层改成透明侧栏：左侧分组/频道列表与右侧节目单不再用整块不透明深色面板盖住画面，而是用从左到右渐透的轻遮罩，浏览频道时直播画面仍然可见。
- 侧栏文字、分组计数、频道副标题与编号在透出画面的背景上提高了对比度，焦点行白边与红底保持不变。

### 改进

- 频道选择侧栏（`LiveTvChannelPanel` / `LiveTvOverlays`）：移除频道浮层整块 `LiveTvPanelBg` 不透明背景，改用 `LiveTvChannelScrim` 水平渐变（左侧深、右侧浅）；外层全屏遮罩由 0.35 降为 `LiveTvChannelMask`（约 0.10）；节目单右栏改用轻黑底，分组行/频道行/编号等文字透明度同步提高，保持视频可见的同时保证可读性。
- 回归测试：沿用现有单测；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.165`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.164

**你会感觉到**：

- 电视直播打开「查看 URL」后按返回关闭浮层不会再闪退，焦点正常回到失败卡「重试」或播放器根节点。
- 其余 v1.0.163 的电视直播线路/直播源浮层方向键、URL 浮层首焦与全屏单次返回行为保持不变。

### 修复

- 电视直播 URL 浮层焦点陷阱（`LiveRemoteKeyRouter.livePanelFocusTrap`）：只在遮罩自身获得焦点时重定向到首焦按钮，不再在 `!hasFocus`（焦点离开/浮层卸载）时请求已卸载的关闭按钮，避免关闭浮层时 Compose 抛出 `IllegalStateException: LayoutNode should be attached to an owner` / `Must run runDetachLifecycle() before markAsDetached()` 崩溃。
- 回归测试：沿用现有单测；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.164`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.163

**你会感觉到**：

- 电视直播线路浮层里，从当前线路按「下」可以移动到快退/快进以及收藏、解码、复制 URL、查看 URL、重新测速、订阅、关闭等按钮；直播源浮层同样可以从源行移动到「测试直播源」「关闭」。
- 电视直播 URL 浮层打开后焦点真正落在「关闭」，确认键即可关闭；背景不再抢焦点，失败卡在场时关闭浮层后焦点回到「重试」。
- 电视直播全屏播放时按一次返回即退出直播页，不再因为焦点节点先吃掉返回键而要按两次。
- 平台直播线路浮层打开时首焦落到当前线路行，关闭后焦点稳定回到播放器。

### 修复

- 电视直播浮层焦点（`LiveTvChannelPanel` / `LiveRemoteKeyRouter`）：移除线路/直播源浮层遮罩上的可聚焦焦点陷阱，避免方向键从线路行/源行按下时被遮罩抢回；修正 `livePanelFocusTrap` 的 `onFocusChanged` 与 `focusable` 顺序，使 URL 浮层遮罩自身获得焦点或焦点逃逸时都会重定向到「关闭」按钮。
- 电视直播返回与焦点恢复（`LiveScreen`）：全屏返回改由 `LiveRemoteKeyRouter` 根预览层直接退出，避免 Compose 焦点节点先消费返回键清焦点；关闭浮层统一触发 `focusRestoreNonce`，并把浮层显隐与 `streamBlocked` 一起作为回焦副作用 key，失败卡稍后出现或浮层关闭后都能把焦点交给「重试」。
- 平台直播浮层焦点（`PlatformLiveScreen`）：线路浮层 `scrollToItem` 后逐帧重试请求当前线路行焦点；线路浮层/节目列表关闭后回焦播放器根节点同样加入逐帧重试。
- 回归测试：沿用 `UnifiedRemoteKeyRouterTest` 根预览层 BACK 消费用例；本地静态门禁与 GitHub Actions 编译、单测、lint、Release 构建全部重新执行。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.163`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.162

**你会感觉到**：

- 电视播放器打开设置/信息面板后，第一次按返回就关闭面板，不再先丢焦点、要按两次返回。
- 点播 TV 播放中遥控器恢复响应：控制栏隐藏时 ↑/↓/确认唤回控制栏，←/→ 快退快进且不弹控制栏；打开面板/信息后一次返回收起。
- 电视直播线路浮层里的按钮全部可见并可遥控到达（快退/快进/收藏/解码/复制 URL/查看 URL/重新测速/订阅/关闭自动换行）；直播源浮层同样可用。
- 电视直播 URL 浮层打开时焦点直接在「关闭」，返回一次收起；失败卡在场时关闭浮层后焦点回到「重试」，信息键提示显示当前频道而不是旧频道。

### 修复

- 播放器返回键（`UnifiedRemoteKeyRouter` / `PlayerChrome` / `PlayerScreen` / `PlatformLiveScreen`）：从 `PlayerChromeBackHandler` 抽出 `performPlayerChromeBack` 复用返回层级；`UnifiedRemoteKeyRouter.Callbacks` 新增 `onBack`，在根预览层消费 BACK 的按下/抬起并仅在抬起执行一次层级关闭，避免 Android TV Compose 焦点节点先消费 BACK 清焦点导致首次返回只丢焦点不关面板。
- 点播/平台直播首焦（`PlayerScreen` / `PlatformLiveScreen` / `PlayerChrome`）：TV 首焦与隐藏控制栏回焦改为逐帧重试，避免低端盒子首帧根节点未挂载时遥控器整体无响应；TV 控制栏播放键焦点请求增加重试。
- 电视直播信息提示（`LiveScreen`）：`OpenInfo` 改为读取 `rememberUpdatedState(currentChannel)`，换台后信息提示显示当前频道与节目单，不再停留在首次进入的频道。
- 电视直播浮层焦点与布局（`LiveTvChannelPanel` / `LiveScreen` / `LiveRemoteKeyRouter`）：线路/直播源浮层的遮罩与面板改用 `pointerInput` 处理点击并移除面板可聚焦节点；线路列表由 `LazyColumn` 改为可滚动 `Column`，初始焦点挂在当前线路/选中源行，线路按钮改用 `FlowRow` 自动换行避免 420dp 面板裁切；URL 浮层初始焦点改由 `rememberTvFocusRequest(key = showUrlOverlay, delayMs = 60, retries = 3)` 请求并加焦点陷阱；关闭浮层统一调用 `restorePlayerFocus()`，失败卡在场优先回到「重试」按钮，否则回到播放器根节点。
- 回归测试（`UnifiedRemoteKeyRouterTest`）：新增根预览层 BACK 按下消费、抬起仅执行一次以及无 `onBack` 时放行 `BackHandler` 的用例。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.162`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.161

**你会感觉到**：

- 电视直播默认方向键恢复「上/下换台、左/右切线路」，与 README 一致；习惯旧布局仍可在设置中切回「左/右换台」。
- 平台直播 TV 端不再出现「焦点停在底部播放按钮上，但遥控按键被快捷键抢走」的矛盾：弹幕开关与解码策略收进设置面板，左右切线路、上下切房间、确认开节目列表、菜单重连、播放暂停、信息/设置与退出全部直接可用。
- 点播控制栏隐藏时，快退/快进、媒体快退/快进、播放暂停、切集等纯播放键只执行播放操作，不再顺带弹出控制栏；只有 ↑/↓、确认键以及打开面板/停止等显式动作唤回控制栏。
- 手动「强制电视」在平板、模拟器等带触摸屏设备上也会真正使用电视播放器布局，不再被触摸屏判定抢回手机布局。
- 按键学习（scanCode / deviceId）与方向键自定义在电视直播页同样生效；返回键、浮层首焦和列表首焦更稳定。

### 修复

- 平台直播 TV 控制模型（`PlatformLiveScreen` / `PlayerChrome`）：TV 端关闭可聚焦底部控制栏（`showTvControlBar=false`），避免控制栏自动聚焦播放键却被根路由抢占按键；`PlayerSettingsPanel` 新增 `settingsActions` 承载「弹幕」「解码」入口，面板关闭后把焦点还给播放器根节点；手机端保留触摸控制栏。
- 设备模式一致性（`PlayerScreen` / `PlatformLiveScreen`）：播放器触摸/电视布局改由 `effectiveDeviceMode` 唯一裁决，移除 `hasTouch` 覆盖，确保「强制电视」在带触摸屏设备上使用电视布局；平台直播不再因触摸屏把电视模式切到手机布局。
- 电视直播默认方向键（`LiveRemoteDirectionMapping` / 设置页）：`Default` 改为 `UP_DOWN_CHANNEL`，与 README、`RemoteKeyAction` 注释及 `UnifiedRemoteKeyRouter` 注释统一；设置副标题同步说明默认语义。
- 电视直播按键解析（`LiveRemoteKeyRouter`）：接入 `resolveHardware`，学习过的 `scanCode > deviceId+keyCode` 优先于 keyCode 绑定表；方向动作统一走绑定表并按 `directionMapping` 映射为换台/切源，自定义方向键位同样生效；`liveRemoteKeyInput` 传入真实 `deviceId`/`scanCode`。
- 点播隐藏态唤醒策略（`UnifiedRemoteKeyRouter`）：新增纯函数 `remoteChromeStaysHiddenWhileDispatching`，隐藏态快退/快进、媒体快退/快进、播放暂停、切集等不再 post-bump 弹出控制栏；确认键仍由 `dispatchSeek` 在抬起时唤回，菜单/设置/信息/停止由各自回调显示控制栏。
- 返回与焦点（`LiveScreen` / `LiveTvChannelPanel` / `FocusRequest` / `PlatformLiveScreen`）：电视直播返回层级收口到 `LiveScreen` 根 `BackHandler`（数字输入 → 频道浮层 → URL 浮层 → 线路/直播源浮层 → 退出），移除各浮层重复 `BackHandler` 与按键返回分支；新增 `TvFocusRequest.requestWithRetry`，平台直播列表/节目列表/播放器首焦与 URL 浮层关闭按钮改用逐帧重试。
- 文档（`README.md`）：补充首页 0–9 全部数字快捷键、电视直播信息键实际提示语义、平台直播 TV 端控制模型与设备模式说明。

### 检查

- 新增/扩展单测：`LiveRemoteKeyRouterTest` 覆盖默认方向键映射、按键学习优先级与自定义方向键；`UnifiedRemoteKeyRouterTest` 覆盖隐藏态唤醒策略与既有方向键矩阵。
- 本地执行静态门禁（`release_checklist.py --tag v1.0.161`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

## v1.0.160

**你会感觉到**：

- TV 点播播放时，控制栏隐藏状态下按左右键恢复为快退/快进（可长按），不再直接跳去选择底部按钮。
- 控制栏可见时左右键仍用于在按钮间移动焦点；按确认键在控制栏隐藏时只唤回控制栏，不会误触刚出现的按钮。
- 平台直播遥控恢复完整语义：无论底部控制栏是否可见，左右键切线路、上下键切房间、确认键打开节目列表、播放/暂停键暂停或恢复、菜单键重连、设置/信息键打开面板、停止/退出键退出；只有节目列表、线路浮层或功能面板打开时才把按键交回焦点链。
- 补充点播/平台直播遥控策略单测，防止同类「先改状态再判断」的回归。

### 修复

- 遥控路由（`UnifiedRemoteKeyRouter`）：修正 `handle()` 在判断方向键归属前无条件 `chrome.bump()` 的问题——该调用会把隐藏的控制栏置为可见，导致点播 ←/→ 被误判为「控制栏可见，交给焦点系统」。现在先按按键到达前的 `chrome.visible` 做纯函数策略判断，再执行分发与控件状态更新；隐藏态 ←/→ 保持隐藏并快退/快进，↑/↓ 只唤回控制栏并消费，隐藏态 OK 由 `dispatchSeek` 在抬起时唤回控制栏且不触发按钮；Channel/Room 模式也不再在分发前改写可见性。
- 平台直播遥控（`UnifiedRemoteKeyRouter.dispatchRoom` / `remoteRoomKeyOutcome`）：移除控制栏可见时吞掉除左右键外全部动作的分支。平台直播控制栏初始可见且暂停时不会自动隐藏，此前上下切房、播放/暂停、菜单重连、信息/设置面板、停止/退出都会因 `chrome.visible` 为真而失效。现在由纯函数裁决按键语义，控制栏显隐不再参与门控；已识别动作在按下/抬起都消费，避免方向键 DOWN 穿透到控制栏焦点；仅功能面板打开时全部交回焦点链，节目列表/线路浮层打开时上下与确认交回焦点、左右仍切线路，失败重试卡在场时确认让给重试按钮。
- 回归测试（`UnifiedRemoteKeyRouterTest`）：覆盖点播隐藏/可见方向键、非点播模式与非方向键策略矩阵，以及平台直播动作裁决、浮层/面板焦点让位与失败重试卡确认让位。

### 检查

- 本地执行静态门禁（`release_checklist.py --tag v1.0.160`、`pending_todo_lint.py`、`check_direct_log.py`、`audit_all.py --fail-on P1`、`check_action_pins.py`、`gen_oss_notices.py --check`、`gen_nsc.py --check`、`verify_guardrails.sh`、`check_timeouts.py`、`check_schema.sh`、`release_verify.py --self-test`）；Gradle 单测/lint/Release 构建由 GitHub Actions 执行。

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
