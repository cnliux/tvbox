# 更新日志（用户语言版）

> 写法约定（S7-40）：每个版本三段——**你会感觉到**（3 行人话，直接进 OTA 弹窗）、
> **修了什么**（技术条目，给贡献者看）、**已知问题**（敢写出来，信任倍增器）。
> 版本号标题必须保持 `## vX.Y.Z` 开头，`release.yml` 会校验它与 tag 一致。

## v1.0.71 - 2026-12-01 —「直播跳转崩溃根治 + 双端交互/播放器/网络层全面收口」

**你会感觉到**：
>- 修复一个平台直播闪退：虎牙/斗鱼线路服务器返回「无协议头跳转地址」（`//host/...`）时应用直接崩溃，现在按标准解析后正常跟随；
>- OTA 安装不再被应用内校验拦下：此前调试签名混装时反复出现「安装包校验未通过」，现在下载完成后直接进系统安装器，由系统兜底把关；
>- 遥控器体验集中收口：直播频道浮层按返回先回分类不整层闪退、浮层浏览不再 6 秒被自动收起、菜单键可开可关、播完卡片焦点直达「返回详情」、控制面板隐藏后重现必有焦点；手机端后台播放「仅音频/画中画」真正生效，搜索全部源失败会明确报错而不是假装没结果。

**修了什么**：
>- **崩溃修复（P0）**：`RedirectTrackingInterceptor` 把 3xx `Location` 原样传给 `Request.Builder.url()`，协议相对地址（`//tx.flv…`）无 scheme 抛 `IllegalArgumentException` 且发生在 OkHttp Dispatcher 线程无法兜底（v1.0.63/v1.0.69 实机崩溃同源）；现统一 `request.url.resolve()` 解析，解析失败原样返回 3xx，环检测改用绝对地址，补 3 组回归单测。
>- **直播交互**：BACK 在频道浮层 L2 先退回分类（PB-4）；方向键浏览续期 6s 自动收起计时（PB-3）；菜单键可收起频道列表（PB-6）；URL 查看浮层纳入按键状态机（PB-9）；线路浮层换台后重置过期索引（PB-10）；手机电视 Tab 列表页返回键不再空消费（PB-5）。
>- **播放器**：播完卡「返回详情」TV 端自动聚焦（PA-1）；控制栏隐藏时清空悬垂触发焦点引用，重现后焦点不再落空（PA-2）；后台播放 audio/pip 模式不再被会话层无条件暂停（PA-3）；线路面板测速落地不再打断浏览聚焦（PA-4）；面板初始聚焦补逐帧重试（PA-5）；手机顶部下滑复用返回层级（PA-6）。
>- **平台直播**：连续代理关闭下沉 IO 线程，换房/退出不再主线程阻塞最多 2s（PC-2）；弹幕开关关闭即断开 WebSocket 连接（PC-3）；代理就绪前不再先直连后切换的双建连（PC-4）。
>- **搜索/详情/历史**：同词重复提交修复后错误态补齐——全部源失败显示错误而非空态（PD-3）；首页空页停止无限翻页（PD-4）；续播失败「重试」打对目标（PD-5）；远程管理弹窗提升到根层，首页按 0 立即可见（PD-6）；历史空态按钮、新集跳转下标、卡片装饰缓存、AI 键盘丢字符与建议区死代码清理（PD-7/8/10/11/12）；窄屏搜索焦点恢复计入历史条目偏移（PD-9）。
>- **数据/网络**：详情主源网络异常改发降级 error 信号不再炸流（PE-2）；内容接口重试预算与源探活分离（PE-3）；不可信源响应体 20MiB 上限接线（PE-4）；多镜像超时预算按次下沉（PE-5）；重定向拦截器移到明文守卫之前逐跳计数（PE-6）；取消竞态下的响应体泄漏封堵（PE-7）；失败源不再计为成功（PE-8）；搜索流标志位改原子（PE-9）；历史过期配置加 @Volatile（PE-10）；vod_id 超 int32 不再炸整包（PE-13）；storeHouse 订阅不再误判非法（PE-14）；EPG 先截断再剥离防超大源内存放大（EPG-1）；EPG/直播源 GBK/GB18030 编码回退（PB-8）；畸形 XMLTV 重复 key 崩溃防护（PB-7）。
>- **OTA/安全**：OTA 下载拒绝 HTTPS→HTTP 降级跳转（PF-4）；下载完成校验包大小、残留半包不再复用（PF-8）；崩溃日志 fatal 路径限时 2.5s 落盘防丢（PF-7）；远程管理 POST 增加同源校验防局域网 CSRF（PF-2，维持无 token 设计）、请求头部行数/行长上限防慢速 DoS（PF-3）、屏蔽分类 JSON 改序列化器生成（PF-11）；崩溃脱敏键名白名单对齐（PF-10）；直连 `android.util.Log` 统一改 TLog 脱敏管道（PF-9）；设置保存失败回滚内存态（PF-12）。
>- **设置**：少儿锁 PIN 双端统一为单一存储（旧字段一次性迁移，任一端设置两端生效）（PF-5）；TV 字号纳入手机端偏离统计与「重置本组」（PF-6）；设置页/README 的 SHA-256 校验文案与实际实现对齐（PF-1）。
>- **安装链路**：移除安装前签名比对阻断（异签名系统安装器自会拒绝），修复调试/正式签名混装环境必现的「安装包校验未通过」。
>- **Go 侧**：B 站 WBI 密钥加 12 小时 TTL（过期不再每请求双发）；虎牙交接未消费的预建流退出路径补关闭，杜绝上游连接泄漏；快手分类树加每父类 20 页 + 全局 100 请求预算，防首开请求风暴触发风控；快手 cookie 并发回归守卫用例。

**已知问题**：
>- 少儿锁手机端支持 4~6 位 PIN、TV 端遥控器面板固定 4 位：手机设 5~6 位后 TV 端无法通过，待后续统一；
>- 三套未接线的旧搜索机制（PE-11）与源 id 32 位哈希碰撞（PE-12，生日界约 7.7 万 URL）本次未动，属架构清理项；
>- 浮层返回层级、播完聚焦、后台播放、GBK 源、OTA 降级跳转拦截等交互与时序类修复需遥控器/真机回归。

## v1.0.70 - 2026-12-01 —「全面审查修复：平台直播并发崩溃 + 直播容错/首焦 + 搜索可用性」

**你会感觉到**：
>- 修复一个可能导致整个应用闪退的隐患：快手直播在「分类页自动翻页」与「点进房间」同时进行时，底层并发冲突会直接杀死进程（Go concurrent map fatal），现在已加锁消除；
>- 电视直播更稳：单线路频道播放失败不再无限自动换台（全单线死源此前会刷遍所有频道且永不停止），现在会停在「线路用尽」提示卡；频道菜单打开后遥控方向键立即生效，不再出现「菜单打开了却按不动」；
>- 搜索更好用：重复点同一热词或再按一次「搜索」不再永远卡在加载中；从详情返回搜索页后遥控方向键不再失灵；英文片名（Frozen、IT 等）现在能正常搜到，不再被拼音首字母过滤误杀。

**修了什么**：
>- **P0 并发崩溃**：`kuaishouResolver` 为 Service 级共享单例但 cookie 状态无锁，分类翻页与进房解析并发读写 `cookieObj` 触发 Go runtime fatal；现已加 `sync.Mutex` 串行化（拆分无锁内部函数避免锁重入）。
>- **频道面板首焦锚点失效**：`LiveOverlayChannelRow`/`LiveOverlayGroupRow` 的 `focusRequester` 锚点被放在 `.focusable()` 之后，requestFocus 必抛 "FocusRequester is not initialized" 且被 runCatching 吞掉，v1.0.69 重构的「切级首焦」从不生效；已修正修饰符顺序。
>- **TV 单线频道死循环**：单线频道硬错误直接 `playNextLiveChannel()` 绕过线路耗尽判定，全单线死源时形成「报错→换台→再报错」无限循环；已与手机端 `switchLineAfterIssue` 对齐，改走统一容错门控，耗尽后进入阻断卡。
>- **搜索重复提交卡死**：搜索管道按 query 去重把「显式重复提交」也吞掉，`searchLoading` 永久为 true；去重改为仅吞「输入过程的自动搜索」（`old.query==new.query && !new.immediate`），显式提交原样放行。
>- **搜索返回无焦点**：离开搜索页时 onDispose 清空关键词与结果，返回后初始聚焦又被 `returnFocus.lastKey` 抑制、空结果兜底要求非空 query，导致方向键悬空；现「页面被清空的返回」也回焦搜索框。
>- **英文片名搜索失效**：纯字母查询的拼音过滤对非 CJK 字符全部跳过，英文片名首字母序列为空串、永不命中；现拉丁字母按字母本身参与序列（"Frozen"→"frozen"），并补三组回归单测。

**已知问题**：
>- TV 端单线死频道从「自动换下一台」改为「线路用尽阻断卡」（与手机端行为一致）；如需「阻断卡+自动跳台」的混合策略，待真机反馈后收口；
>- 频道面板首焦、搜索返回焦点的 Compose 焦点时序需真机+遥控器回归；快手并发崩溃的真机复现窗口依赖操作时序；
>- 审查报告其余 P2/P3 遗留项与待验证清单见 `待执行/审查报告_全面检查_v1.0.69.md`（v1.0.61 基线 28 项回归核对同附）。

## v1.0.69 - 2026-12-01 —「电视直播菜单真实焦点重构 + 双端播放器按钮统一（TV 点播设计）」

**你会感觉到**：
>- 电视直播频道菜单的二级分类（频道层）现在每一行都能被遥控器真正聚焦、按 OK 直接点击/播放：方向键按视觉顺序在行间移动，高亮与实际焦点不再脱节，也不会再出现「菜单打开了却按不动」的情况；触屏/鼠标现在也能直接点选分类与频道；
>- 菜单浏览更流畅：只有焦点行滚出屏幕时才滚动列表，快速连按方向键不再掉帧；
>- 手机端播放器按钮全部按 TV 端点播按钮重新设计：样式与 TV 完全同款（透明底文字按钮，播放/暂停为白底胶囊），传输排为 播放/暂停→上一集→下一集，功能按钮按「投屏→选集→线路→收藏→倍速→音轨→字幕→画面→跳过→信息→地址→设置」排列，双端一致；±10s 快进退移除（进度条拖动已覆盖）；
>- TV 端第三方解析代理与手机端一致默认开启（配置核查确认，无代码改动）。

**修了什么**：
>- **P1 崩溃修复**：频道浮层处于频道层（L2）时直播源刷新为空/分类消失，右栏节目单 `coerceIn(0, lastIndex=-1)` 抛 `IllegalArgumentException` 直接闪退；空列表时改为渲染空节目单。
>- **真实焦点重构**：`LiveChannelOverlayPanel` 由「面板根唯一可焦 + 按键解释下标」的虚拟焦点模型改为行级真实焦点——分类行/频道行 `focusable()+clickable()`，`onFocusChanged` 回写下标驱动高亮，面板根 `focusGroup()` 约束方向键遍历边界不逃逸到背景播放器；进入浮层/切级时先把焦点放到当前高亮行（逐帧重试，低端机不丢焦）。
>- **分类行可点击**：L1 分类行此前既不可聚焦也不可点，触屏完全无法选分类；现在遥控 OK 与触屏点击都触发「展开该分类」，且点击时按行下标直接计算目标分类，规避焦点同步重组前的旧列表捕获。
>- **流畅度**：焦点行滚进可视区改为「仅滚出可视区才滚动」（`layoutInfo.visibleItemsInfo` 判断），替代此前每键无条件 `scrollToItem`。
>- **双端播放器按钮统一（集合/顺序/样式）**：触摸端 `PlayerChromeTouch` 底栏全部复用 TV 点播同款 `ControlButton`（透明底文字按钮、播放/暂停白底胶囊、激活态用 primary 白底表达，蓝牙遥控在手机端同样有焦点环）；传输排重排为 播放/暂停→上一集→下一集并移除 ±10s，功能行按 TV 点播顺序重排（投屏提前到首位、收藏从顶栏移入功能行；竖屏精简模式顶栏保留收藏入口避免功能缺失），窄屏由三行网格改为与 TV compact 一致的单行横向滚动；删除触摸端专用的圆形图标播放键与宽窄布局分支。
>- 审查报告落盘 `待执行/审查报告_电视直播菜单_聚焦与UI.md`（含待真机验证项：L2 返回键与外层路由的 BACK 竞争）。

**已知问题**：
>- L2 按返回键应「回分类」，但外层遥控路由对浮层态 BACK 返回 ClosePanel，两者存在竞争——需真机确认实际行为后再收口；
>- 真实焦点模型在个别老系统（Android 5.x 盒子）上 `focusGroup` 的边界语义需真机回归。

## v1.0.68 - 2026-12-01 —「搜索精准命中优先（借鉴 webhtv）+ 遥控器下键进结果修复」

**你会感觉到**：
>- 搜索结果不再混入大量不相关影片：标题与关键词完全不沾边的模糊召回会被剔除，只保留精确/前缀/子串/拼音命中的结果；全部不命中时仍完整展示，不会误杀召回；
>- 遥控器在搜索框按「下」现在稳定进入结果列表：从详情返回后、以及手机布局下也都能进去，不再出现焦点卡死在输入框；
>- 带空格的源标题（如「庆 余年」）现在也能被搜索命中。

**修了什么**：
>- **搜索精准过滤（借鉴 webhtv/FongMi 精准命中优先）**：`SearchRelevanceRanker` 新增 `filterRelevant`，在 ViewModel 写回 UI 前剔除标题零命中的结果（扁平列表与每源分组均处理）；全部不命中时原样返回保召回。「搜索结果 N 个」即为相关命中数。
>- **空白归一化**：标题档位比较前对查询与标题去掉全部空白字符，带空格/间隔号的源标题不再漏召回。
>- **下键进结果修复**：`moveToResults` 改为三级回退——结果锚点 → 首张卡的 ReturnFocus 请求器 → `moveFocus(Down)`。根因是 `resultsFocus.anchor` 只在「本次会话没点过结果卡」时挂载，从详情返回后锚点缺失、`request()` 静默失败。
>- 单测新增 5 例：零命中剔除、全不命中保召回、空查询单条直通、空白归一化四档断言。

**已知问题**：
>- 过滤按标题字符串匹配，繁简异体（如「慶餘年」搜「庆余年」）仍视为不相关被剔除；
>- 源健康度排序钩子（`sourceHealthBonus`）仍保留但默认不启用，待接入 webhtv 式站点健康学习闭环。

## v1.0.67 - 2026-12-01 —「真机验证收口：投屏无障碍/误触、TV 弹窗回焦、平台直播 OK 让位」

**你会感觉到**：
>- 手机搜索结果的「投屏」胶囊现在是独立可点击、可聚焦的无障碍按钮，TalkBack 能单独读到；点投屏后 500ms 内不会再误进影片详情；
>- TV 设置里「遥控器快捷键 / 键位绑定 / 第三方代理 / 开源许可 / 隐私政策」弹窗关闭后，焦点会回到刚才的按钮，遥控器不再需要重新从上往下找；
>- 平台直播出现失败卡时，OK 键会优先给卡上的焦点按钮，不会被全局路由抢去打开节目列表；搜索「刚看过」加权只取最近 20 条历史。

**修了什么**：
>- **投屏胶囊无障碍（C4）**：`MediaCard` 新增 `mergeDescendants` 参数；带投屏入口的卡片关闭整卡语义合并，胶囊显式声明 `contentDescription/role/onClick`。真机 UI dump 从 `clickable=false focusable=false` 变为 `clickable=true focusable=true`。
>- **投屏误触保护（C4）**：结果卡记录投屏点击时间，500ms 内的整卡点击被抑制，避免「投屏 + 进详情」双触发。
>- **TV 弹窗回焦（C11）**：`rememberDialogReturnFocus` 扩展到第三方代理、开源许可、隐私政策弹窗；此前已覆盖快捷键、键位绑定、遥控器预设。192.168.1.37 真机验证：关闭弹窗焦点直接回触发按钮，下键进入下一项。
>- **平台直播 OK 让位（C12）**：`dispatchRoom` 的 Confirm 比照频道模式增加 `isBlockingCardVisible()` 短路。
>- **搜索加权口径（C16）**：`recentKeys` 由全部历史（最多 200 条）改为最近 20 条，贴合「最近观看」语义。
>- **真机验证结论**：TV 亮度 Slider 经遥控器可达且左右键可步进 0-100，焦点框清晰，无需改代码（C10 关闭）。

**已知问题**：
>- 直播自动切源的 `_state.value` 读改非原子（C17）本版未改：没有稳定复现场景，原子化改造风险高于收益；
>- 依赖锁定 STRICT 与两项可选补测暂缓：前者增加依赖更新维护成本，后者不影响运行时行为；
>- 投屏误触保护是 500ms 时间窗的轻量方案，极端快速连点场景仍建议在真实触屏设备复核。

## v1.0.66 - 2026-12-01 —「删除安装包 SHA 校验 + 设置重置字段对齐 + 搜索投屏取址加固」

**你会感觉到**：
>- 更新策略文案不再宣称「SHA-256 强制校验」：安装包哈希仅作记录，坏包由系统安装器兜底暴露；这是 v1.0.63 起的权衡，本版把残留校验函数也彻底删除；
>- 手机设置「重置本组」现在与「N 项已偏离」完全对齐：不会再出现重置后仍显示偏离，也不会在历史与数据分组里静默清空少儿锁 PIN（确认弹窗会明确提示）；手势、UA、EPG、历史等分组的偏离计数补齐；
>- 手机搜索投屏不再傻等所有备用源：首个拿到可播地址即返回（总超时 8 秒），连续点不同结果不会再把 A 的地址投到 B；搜索历史保留天数改完即时生效，直播频道面板点遮罩与按返回键层级一致。

**修了什么**：
>- **彻底删除安装包校验功能**：删除 `verifyUpdateApk` 及其在 `UpdateApkExporter` 导出路径的调用，重写 `UpdateApkFilesTest` 只保留 `updateApkSha256` 记录函数校验，同步手机设置文案与审查规范 D 项。
>- **设置字段单一口径**：手机端 `categoryDeviationCount` 与 `resetCategorySettings` 按同一组字段展开；Controls 兼容旧 `playerHiddenControls` 并纳入 `playerHiddenControlsBySurface`/键位绑定，Data 用实际可编辑的 10 项替换 5 项 TV 专用字段，历史与数据重置弹窗明确提示会清 PIN。
>- **投屏取址与竞态**：`ensureCastUrlForMovie` 改用 `getDetailProgressively().firstOrNull()` + 8 秒总超时，外部取消原样抛出；`SearchScreen` 新请求先取消旧 Job 并校验电影身份/对话框状态，杜绝旧回包覆盖新结果。
>- **发版亮点恢复**：`release.yml` 的 CHANGELOG 提取正则兼容 `>- ` 引用列表，`release_highlights` 不再恒为空；`PENDING_ITEMS` 基线更新到 v1.0.66。
>- **搜索历史 TTL**：`SearchHistoryStore.ttlDays` 改为可变并在设置变更后重新加载，运行时立即按新天数过滤/清理。
>- **直播面板层级**：`LiveTvChannelPanel` L2 点击遮罩改为先回 L1，与返回键一致。
>- **构建门禁**：`skipPlatformBind` 烙印覆盖所有构建类型（含 release），skipBind 分支也校验 AAR 指纹，新增 versionName 单一真源门禁。
>- **工程清理**：删除无调用点的 `PlaybackManagerPanel.kt` 并回退 `TvSettingsRow`/`TvFocusButton` 可见性；`.gitignore` 补齐日志/UI dump/APK/探针/待执行清单等规则。

**已知问题**：
>- 安装链路不做 SHA-256 阻断，坏包只在系统安装器环节暴露；如需恢复需产品侧重新决策。
>- 以下不确定项已写入 `待执行/待决策清单_2026-12-01.md`，本版未改：投屏胶囊 TalkBack/双触发、TV 亮度 Slider 焦点路径、TV 弹窗回焦、平台直播 OK 让位、搜索排序语义/性能、直播切源并发、依赖锁定 STRICT。

## v1.0.65 - 2026-11-30 —「手机搜索投屏 + 搜索相关度排序 + 双端设置分类重整」

**你会感觉到**：
>- 手机搜索结果右下角新增「投屏」入口：点开后自动发现电视设备并取该片可播地址，选中设备即可投屏；取不到地址会明确提示，不再只能先进详情再找投屏；
>- 搜索结果不再只按「谁先返回」排列：标题精确/前缀命中、刚看过的片会稳定排到前面，拼音首字母查询（如 `bz`）也能召回《宝珠传奇》这类片名；
>- 设置页按用途重新归类：手机端分成「通用与外观 / 播放 / 手势与控制 / 找片与 AI / 数据源与网络 / 直播 / 历史与数据」，电视端播放设置补齐画面比例、画面亮度、续播倒计时/首包超时/断线重连/缓冲目标，「重置本组」也会按新分类准确恢复默认。

**修了什么**：
>- **手机搜索投屏**：`MobileSearchScreen` 结果卡新增 `onCast` 插槽，复用直播页 DLNA 设备发现对话框；`TvBoxViewModel.ensureCastUrlForMovie` 优先取搜索结果自带 playSource，缺失时拉详情补首选源首集地址，不改动详情导航状态。
>- **搜索相关度排序**：新增 `SearchRelevanceRanker`（标题精确 > 前缀 > 子串 > 拼音 > 其它，最近观看仅同档加权，稳定排序），`TvBoxViewModel` 在写回 UI 前对扁平结果与按源分组结果分别排序；配套新增 6 个纯逻辑单测。
>- **设置分类与重置映射对齐**：`resetCategorySettings` 的 `General/Playback/Controls/Search/Sources/Live/Data` 分支与手机端 `MobileSettingCategory` 一一对应，修复旧分类名匹配失败导致「重置本组」部分设置不回默认值的问题。
>- **手机设置去重与补齐**：主题颜色、更新渠道、崩溃只本地/导出日志归入「通用与外观」；找片/AI、数据源与网络、直播、历史与数据参数回到各自分类；`PlaybackManagerPanel` 新增共享播放管家卡片组件（指标/徽章/证据/清空统计），本版本仅提供组件能力，尚未挂载设置入口。
>- **电视播放设置补齐**：`TvPlaybackDetail` 增加画面比例、亮度滑杆与四项网络稳定性参数，播放管家自动换线开关改到播放分类；`TvSettingsRow`/`TvFocusButton` 提升为模块内可见以便复用。

**已知问题**：
>- 手机搜索投屏在结果未自带播放地址时需额外拉一次详情，首次点击可能略慢；
>- 设置分类调整后设置项位置与旧版不同，但已保存的偏好值全部保留；
>- 共享播放管家卡片本版本未挂载入口，不会在设置页出现。

## v1.0.64 - 2026-11-30 —「移动端进播放器不再自动调暗 + 电视直播两级分类/线路面板 + 平台直播 OK 键修复 + 协议相对地址崩溃修复」

**你会感觉到**：
>- 手机（移动端）打开影视点播时不再自动把屏幕调暗——进入即跟随系统亮度，竖滑调亮度、退出恢复的行为保留；
>- 电视直播的频道列表恢复两级：先「▲▼ 选一级分类、确认 展开该分类的频道」，再「▲▼ 选频道、确认 播放、返回 回分类」；面板快速换台更跟手；
>- 电视直播按「设置键」现在打开「线路/切源」独立面板；平台直播按「OK/确认键」随时打开节目列表（控制条可见时也生效，除非已打开别的浮层）；
>- 平台直播不再因 `//host/...` 这类「无 scheme」的线路地址崩溃（FLV 续流代理/直连都补全 https）。

**修了什么**：
>- **移动端进播放器自动调暗（问题）**：`PlayerScreen` 进入时始终 `restoreScreenBrightness(初值快照)` 跟随系统，不再自动套用「画面亮度覆盖」保存百分比（旧行为值>0 时一进播放器窗口亮度就被压到该百分比）；竖滑手势改亮度仍即时生效，退出由 `DisposableEffect` 恢复。
>- **电视直播频道列表两级化 + 卡顿（问题）**：`LiveChannelOverlayPanel` 由 v1.0.63 的平铺列表改回两级——L1 分类行（「全部」+ 各分组，带频道数），确认展开该分类频道进入 L2；L2 频道列表用「立即滚动」（`scrollToItem` 替代 `animateScrollToItem`）消除快速按键卡顿，右侧节目单 L1 显示提示、L2 只渲染聚焦频道一行；返回键 L2→L1、L1→关闭。
>- **设置键打开线路面板（问题）**：`LiveScreen` 的 `OpenSettings` 由「打开功能面板」改为「打开线路/切源独立面板」（`showLineControl=true`），功能面板改由控制条「设置」按钮打开。
>- **平台直播 OK 键失效（问题）**：`UnifiedRemoteKeyRouter.dispatchRoom` 的 Confirm 不再受 `chrome.visible` 门控——浮层可见时先拦截（不抢浮层），否则 Confirm 始终 `OpenRoomList`；平台直播默认控制条常驻，OK 键现在随时打开节目列表。
>- **协议相对地址崩溃（问题）**：`LiveLineNormalizer` 新增 `ensureHttpScheme`，把协议相对地址 `//host/...` 补全 `https:` 前缀；`normalizeUrl` 不再把 `//` 地址判为无效丢弃；第三方代理候选（`withThirdPartyProxyPrepended`）与 `FlvContinuityProxy.start` 入参同步补 scheme，杜绝 `flv.proxy.start`/直连因「无 scheme」抛 `IllegalArgumentException`。

**已知问题**：
>- 电视直播「设置键」现打开线路面板（非功能面板）；功能面板请用控制条「设置」按钮；
>- 频道列表两级化后，需先在 L1 选定分类再进 L2 选频道；右侧节目单在 L2 只显示聚焦频道一行（降卡顿的取舍）。

## v1.0.63 - 2026-11-29 —「安装包验证移除 + 电视频道面板 DIYP 平铺」

**你会感觉到**：
>- 应用更新不再卡在「安装包校验失败，请重新下载」：下载完成后直接进入安装，坏包只在系统安装器环节暴露；
>- 电视直播的频道面板去掉了分组分类——「央视/卫视」分组胶囊和「◀▶ 切分组」没有了，频道列表是一条按源顺序平铺的完整列表，和 DIYP 一致；
>- 频道面板现在只按「▲▼ 选频道 / 确认 播放 / 返回 关闭」操作，左右键不再切分组。

**修了什么**：
>- **安装包验证移除（问题）**：OTA 安装链路不再做 SHA-256 阻断校验——移除 `AppUpdateRepository`（下载完成/缓存复用/导出前的 `verifyUpdateApk` 调用）、`UpdateDownloadService`（下载完成校验 + 校验失败自愈重下 + `downloadFreshInto`）、`MainActivity`（安装前重新校验）中的校验调用；系统安装器自带的签名/解析校验与「签名一致性」前置检查不受影响。清单 `apkSha256`/`apkSize` 字段保留仅作记录（导出一致性检查仍走 `UpdateApkExporter` 自身校验）。
>- **电视频道面板 DIYP 平铺（问题）**：`LiveChannelOverlayPanel` 移除分组分类——分组胶囊行（`LiveGroupPill` + `LazyRow`）、左右键切分组、确认键折叠分组、分组焦点双区（`LivePanelFocusZone`）；频道列表改为按源顺序平铺全量列表（`channelEntries`），左右键被消费但不切分组；底部按键提示简化为「▲▼ 选频道 / 确认 播放 / 返回 关闭」；删除 `LIVE_ALL_GROUP` 常量。

**已知问题**：
>- 不再校验安装包 SHA-256：下载损坏/被改的坏包会在系统安装器环节才失败（「未安装应用」类提示），删除已下载的安装包重新下载即可；
>- 频道列表平铺后源里全部频道都在一条列表里，大源（数百频道）需要上下滚动浏览。

## v1.0.62 - 2026-11-29 —「电视直播 DIYP 横向节目网格 + 直播页返回可退出 + 更新不再限 Wi-Fi」

**你会感觉到**：
>- 电视直播的节目单换成 DIYP 式横向时间轴网格：顶部整点时间刻度，聚焦频道及上下各一个频道的节目条沿时间轴横向排列，左右滚动推进时间轴，正在播的节目红底高亮；
>- 电视直播页按返回键现在能真正逐级退出：关完频道浮层再按一次返回即可回到上一页，不再「按了没反应」；
>- 应用更新下载不再受「仅 Wi-Fi」限制，蜂窝/流量网络下也能直接下载（设置里的「仅 Wi-Fi 下载更新」开关已移除）。

**修了什么**：
>- **直播页 BACK 整体退不出（问题）**：`LiveRemoteKeyRouter` 在 `onPreviewKeyEvent` 中 BACK 的 DOWN 阶段被无条件消费，全屏无浮层且 `exitLiveOnBackInFullscreen=false` 时 OnBackPressedDispatcher 收不到该键，`PlayerChromeBackHandler` 永不触发，直播页按返回退不出。改为全屏无本地浮层且交外部退出时 DOWN/UP 都放行；`LiveRemoteKeyRouterTest` 补 KeyDown 放行断言锁定该语义。
>- **电视直播 DIYP 横向时间轴节目网格（问题）**：`LiveTvChannelPanel` 右栏 `LiveEpgGuidePanel`（竖向单频道节目列表）替换为 `LiveEpgGuideGrid`——顶部整点时间刻度行 + 聚焦频道上下各一个频道共 3 行横向节目条，节目条宽度按时长占整点比例换算（140dp/小时），`horizontalScroll` 左右滚动浏览时间轴，当前节目红色底高亮，30 秒节拍推进；聚焦频道无节目单时显示空态提示。
>- **删除「仅 Wi-Fi 下载更新」（问题）**：移除 `AppSettings.updateWifiOnly` 字段、`AppUpdateRepository` 的 `isUnmeteredWifi`/`requireUnmeteredWifi` 门禁与 `OtaWifiRequiredException`、设置 UI 开关、序列化/迁移/摘要条目及对应单测；OTA 下载不再做网络类型拦截。
>- **搜索降级路径加固（问题）**：`MovieRepository.searchProgressively` 降级分支 `totalSources` 改 `runCatching { searchLines(apiLineId).size }.getOrDefault(0)`，降级分支自身不再因源列表崩溃。
>- **EPG 时区默认值（问题）**：`AppSettings.epgTimezone` 与 `LegacySettingsSnapshot` 迁移默认由 `"Asia/Shanghai"` 改为空串（跟随系统时区），避免非中国时区设备的节目单时间整体错位。

**已知问题**：
>- 电视直播源需配置 EPG（XMLTV 节目单）才能在网格中看到节目条；未配置 EPG 的频道显示「该频道暂无节目单」。
>- 横向网格右栏 520dp，很窄的分屏窗口（<707dp）下可能被裁，全屏电视无影响。

## v1.0.61 - 2026-11-29 —「手机远程管理去令牌 + 电视直播 DIYP 双栏节目单 + EPG 完善」

**你会感觉到**：
>- 手机远程管理不再要求输入令牌，同一局域网内扫码/输地址即可直接管理，电视端显示的就是局域网地址，不再有"回环连不上"的困惑；
>- 电视直播改成 DIYP 式双栏：左侧频道列表、右侧跟着频道实时更新的节目指南，正在播的节目红底高亮并自动滚到可视区；
>- 电视搜索页遥控器聚焦更跟手：无结果时方向键不会卡死；直播 EPG 设置补上了缓存时长、时区与节目越界处理，设置卡片也能看到节目单有没有。

**修了什么**：
>- **手机远程管理（问题）**：`RemoteManageServer` 移除 token 鉴权与回环监听，`RemoteManagePolicy` 恒为局域网绑定 `0.0.0.0`、展示用探测到的局域网 IP（探测不到回退 127.0.0.1）；删除 `RemoteLoginThrottle` 及其单测、`RemoteManageDialog` 的 LAN 开关与二次确认。
>- **电视搜索页（问题）**：`SearchScreen` 空结果时方向键聚焦回落到候选词面板，修复无源/空结果下遥控器"聚焦卡死"；`MovieRepository.searchProgressively` 无源时 try-catch 吞异常走空结果，杜绝无源崩溃。
>- **直播 EPG 配置补齐（问题）**：TV 设置 `TvLiveDetail` 新增 EPG 缓存时长 / EPG 时区（`TextValueEditor`）/ 节目单越界处理（`TvChoiceChips`）。
>- **电视直播 DIYP 双栏（问题）**：`LiveTvChannelPanel` 频道面板改 Row 双栏——左侧频道列表(267dp) + 右侧新 `LiveEpgGuidePanel`(440dp)，30 秒节拍推进当前节目高亮、自动滚动到当前节目、空节目单态。
>- **设置卡片 EPG 有无（问题）**：双端设置「当前配置」Hero 卡新增「EPG 节目单」统计（有（已加载）/有（已配地址）/无（未设置））。
>- **退出可用性检查（问题）**：双端退出路径复核无阻塞——所有对话框 `AlertDialog(onDismissRequest=…)` 返回键可关、`goBack()` 覆盖全部页面、播放器/直播浮层层级返回逐级收起；搜索聚焦卡死（原"无法操作"根因）已修复。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- 电视直播双栏节目指南在很窄的盒子/分屏（<707dp）下右栏可能被裁，全屏电视无影响。

## v1.0.60 - 2026-11-28 —「代码审查修复：电视端布局/焦点/回焦与更新稳定性」

**你会感觉到**：
>- 电视设置页在分屏/小窗/竖屏盒子上会自动从双列切成单列，卡片不再被挤到不可读；全屏电视仍是双列；
>- 电视端遥控器操作更跟手：搜索框一进页面就聚焦可直接输入，频道/线路面板方向键不乱跳、关闭后焦点不丢失，PIN 弹窗关闭后焦点回到刚才的按钮；
>- 更新或清单校验网络不稳时更耐等：多 CDN 有总时限、并发补齐不漏更新条数，不会因为一条坏线路把整批卡死。

**修了什么**：
>- **电视端聚焦/回焦系统性加固**：搜索页冷启动首焦；播放器频道/线路面板方向键消费不漂移；面板关闭后按门控把焦点拉回播放器根或触发按钮；PIN 弹窗/门控关闭后回焦到先前卡片；搜索回焦改为首尾+条数内容签名，避免列表重组导致焦点抖动。
>- **设置页宽度自适应（问题 44）**：`SettingsTvSplitScreen` 改 `BoxWithConstraints` 按实际窗口宽切换 2 列/单列（`900dp` 阈值按 density 转像素），分屏/小窗/竖屏盒子不再单列拥挤或双列被裁。
>- **更新/清单稳定（问题 40）**：清单多 CDN 串行加整批总预算（单源 10s × 7 最坏 70s → 25s 内收尾，剩余候选 fail-fast）；`channelFlow` 用挂起 `send` 替代 `trySend`，修复多源并发补齐时最后一条全量快照丢包。
>- **Go 循环 timer 静态门禁**：`goTimerAudit` 挂接 preBuild，生产 Go 源码循环内 `time.After`/`defer` 新增违规 fail、存量债按基线放行，杜绝 CI 全绿时继续引入。
>- **回归测试**：新增播放器面板回焦 6 用例、电影仓库取消传播回归，全量单测通过。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- V13 弱网「测速中连续换台」时序需含 Go 服务的真机构建复现，本版无法覆盖。

## v1.0.59 - 2026-11-28 —「根治安装包校验未通过 + 移除残缺下载线路」

**你会感觉到**：
>- 更新下载遇到"安装包校验未通过"时，会自动删掉坏包、换用应用内下载方式从头完整重下一次，不用再反复手动重试；
>- 移除了实测会中途断流、返回残缺安装包的 ghproxy.net 线路，升级不再被这条坏线路拖住；
>- 升级链路更稳：系统下载器拼坏包会自动降级自愈，只有真正不可用的线路才换下一个。

**修了什么**：
>- **校验失败自愈覆盖系统下载器路径（根因）**：此前"删坏包 + 禁 Range 从头重下 + 再校验"的自愈只写在应用内下载器（`UpdateDownloadService`）；但绝大多数设备 `DownloadManager.enqueue` 成功，走的是系统下载器路径（`runDownloadTask`），那里下载成功后直接校验、失败就换 CDN，从没经过自愈。系统下载器在弱网下用 Range 续传，代理拼出"长度对但 SHA-256 错"的坏包，所有线路轮完仍失败——这就是"安装包校验未通过"反复出现的真正原因。现在系统下载器校验失败会清理任务与坏包、降级到自带完整自愈的应用内下载器重下，仍失败才换 CDN。
>- **移除残缺线路 ghproxy.net**：2026-11-28 实测下载 v1.0.58 APK 到 11.5MB 即中断（缺 15MB），HTTP 层却不报错，是坏包直接来源；从默认 APK 代理与 `update.json.apkMirrors` 中一并移除，并更新相关单测。保留实测完整正确的 gh-proxy.org / gh-proxy.com。
>- **回归测试**：新增"坏包归类为可换线路且文案归到安装包校验未通过"用例，锁定坏包必须硬失败、不被静默放行。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- 若设备所在网络下 gh-proxy.org / gh-proxy.com 均不可达且官方源被墙，仍无法 OTA，需手动下载安装一次以打破循环。

## v1.0.58 - 2026-11-28 —「EPG 默认源优先 + 设置去重 + 编译告警清理」

**你会感觉到**：
>- 节目单优先使用设置里的默认地址，默认源不可用时才尝试直播源自带的 `x-tvg-url`；cnliux.github.io/tv.m3u 这类源自带死链不再挡住内置节目单；
>- EPG 地址只在「设置 → 直播」一个地方保存，局域网远程管理网页的那个重复入口已删除；「历史与数据」页面不再重复显示整段「关于」内容；
>- 打开电视直播「信息」面板时，能看到本次真正拉取成功的 EPG 地址及其来源（用户配置 / 内置默认 / 源自带）。

**修了什么**：
>- **EPG 优先级调整**：`resolveEffectiveEpgUrl()` 与候选链改为「用户配置 > 内置默认 > 源自带」，候选按顺序拉取，首个解析出节目的地址生效；全部失败才显示暂无节目单。来源标签按实际生效地址判定，不再出现「源自带死链回退到内置默认却仍标源自带」。设置页 TV / 手机版说明文案同步。
>- **移除重复保存入口**：局域网远程管理页的「节目单（EPG）」表单及其快照字段、`live-epg` action、`epgBlock()` 已删除，避免改了一处另一处不生效；底层的 `AppSettings.epgUrl` 与设置页入口保持不变。
>- **设置页重复内容**：手机版「历史与数据」详情页尾部误嵌的 `AboutDetail()` 已删除。
>- **flvProxy data race**：把 `diagEnabled` / `pacerEnabled` 的赋值移到 `serve` goroutine 启动前，消除与 HTTP handler 的并发读写；该修复在 v1.0.57 tag 之后提交，本版首次随 APK 发布。
>- **编译告警**：为搜索流用到的 `debounce` / `flatMapLatest` 添加精确的 `@OptIn`（FlowPreview / ExperimentalCoroutinesApi），消除 Kotlin 编译警告。
>- **CI 诊断**：`-race` 保留为诊断步骤不阻断发版，硬门禁仍为 `go vet` + `go test -shuffle`；若本版 CI 再次失败，将按维护者要求移除 CI 工作流。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- 内置默认与源自带地址同时不可用时，直播页仍无法显示节目单，但不影响播放。

## v1.0.57 - 2026-11-28 —「OTA 升级自愈 + EPG 设置去重 + CI 竞态根治」

**你会感觉到**：
>- 更新到新版本时，遇到网络代理下载中断/拼接出错导致的「安装包校验未通过」，会自动丢弃坏文件完整重下一次，不用再反复手动重试；
>- EPG 地址只在「设置 → 直播」里配置一次，直播源管理页那个重复入口已删除，不再不知道该改哪个；
>- GitHub 构建不再随机变红：竞态检测已纳入门禁，两处偶发失败被确定性用例锁定。

**修了什么**：
>- **OTA 校验失败自愈**：代理对 Range 请求的实现不可靠，206 响应的 `Content-Range` 起点可能与实际内容错位，拼出的 `.part` 长度恰好等于清单 size、骗过长度检查但 SHA256 失败；原逻辑失败后直接抛错。改为校验失败时删除 `.part`、不带 Range 从头完整重下一次（最多一次），仍失败才交由上层换线路。这是 v1.0.56 的 EPG 修复无法送达设备的原因——设备因校验失败一直停留在旧版。
>- **EPG 地址设置去重**：删除直播源管理页「节目单（EPG）」区块的旧入口（`EpgUrlSetting`），只保留设置→直播页的入口（TV 分栏版与手机版互斥，属同一逻辑位置）。旧入口说明还停留在「留空则暂无节目单」，与当前「留空自动回落订阅自带/内置节目单」的逻辑矛盾。底层 `epgUrl` 字段未变，已保存的设置不受影响。
>- **真实 EPG 字节回归**：新增 51zmt `.xml.gz` 真实样本作测试资源与端到端用例，覆盖 gzip magic 有符号字节、解压、BOM、外部 DTD 放行、`+0800` 时间戳；合成用例全绿但真实源空白时可直接定位字节层问题。
>- **CI 竞态根治**：ci.yml 启用 `CGO_ENABLED=1` + `go test -race -shuffle=on -count=1`（此前测试注释声称全部用 race，实际 CI 从未开启）；修复 `-race` 下会暴露的真 data race（`flvProxyProgressStallMs` 裸 int64 → atomic.Int64）；把两个靠调度运气的模糊测试升级为确定性终态不变量与恒定排序断言。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- OTA 自愈只覆盖校验失败场景；代理长时间限速导致下载超时仍会提示换线路。

## v1.0.56 - 2026-11-28 —「修复老张 EPG 读不出 + 消除 CI 偶发失败」

**你会感觉到**：
>- 内置默认节目单（老张的 EPG / 51zmt `.xml.gz`）恢复正常：此前 gzip 节目单从未被真正解压，导致直播页节目单长期空白；
>- GitHub CI 的随机红叉大幅减少：两个偶发的 Go 单测竞态已修复，构建不再因 shuffle 顺序「看运气」失败。

**修了什么**：
>- **老张 EPG 读取失败（根因）**：`EpgRepository.isGzip()` 用 `data[1].toInt() == 0x8B` 探测 gzip magic，但 Kotlin `Byte` 有符号，`0x8B` 作为字节实际是 `-117`，该比较恒为 false——`.xml.gz` 节目单始终被当明文 UTF-8 解码成乱码、解析出空节目单。改用 `and 0xFF` 无符号比较；UTF-8 BOM 三字节探测有同样问题，一并修正。补 3 条 JVM 回归测试（真实 gzip 字节 + BOM + 解析出节目）。
>- **CI 偶发失败（竞态 1）**：`cc.go` 展开网易 CC 同一画质档的 CDN 线路时按 map 迭代顺序 append，而 Go map 顺序随机，导致「首选 hs」断言在 shuffle 下偶发失败、线上默认线路抖动。改为按固定 CDN 优先级（hs/ks/ali/fws/wy）稳定排序。
>- **CI 偶发失败（竞态 2）**：`LifecycleManager.Init` 收尾用 `State.Store(Ready)` 无条件覆盖状态，并发 `Close` 已推进到 Stopping/Stopped 时会被改回 Ready；且 `Close` 在 Uninitialized 状态直接返回错误、留下可被后续 `Init` 复活的窗口。改用 CAS 保护，并让 `Close` 从 Uninitialized 也推进到终态 Stopped。压测 150 次并发用例 0 失败。
>- **发布清单去重**：`release.yml` 生成 `update.json` 时重复写了 `schema`/`kind`/`minReader`/`createdBy` 四组键，删除重复段落，避免第三方工具按首值解析时的歧义。

**已知问题**：
>- DIYP 专用按频道查询接口（`?ch=&date=`）与本项目「单地址批量拉取」模型不同，暂不支持。
>- 焦点/双端适配类修复仍需真机验证。

## v1.0.55 - 2026-11-27 —「直播信息面板展示 EPG 源地址 + 遥控面板焦点修复」

**你会感觉到**：
>- 电视直播「信息」面板新增 EPG 源地址展示：能直接看到当前生效的节目单地址及其来源（用户配置 / 源自带 / 内置默认），无节目单的频道也能看到地址存在性；
>- 平台直播按 OK 键不再误开底部按钮栏：面板打开后左右键可正常在按钮间移动焦点；
>- 电视直播方向键不再被底部按钮栏拦截。

**修了什么**：
>- **EPG 源地址展示**：电视直播「信息」面板新增「EPG 源」（来源标签）和「EPG 地址」（`middleEllipsis` 截断）两行，手机端同步。domain 层新增 `resolveEpgSourceLabel` 纯函数，按 `用户配置 > 源自带 > 内置默认 > 未设置` 判定来源；补四条 JVM 单测覆盖。
>- **平台直播遥控面板焦点修复**：`UnifiedRemoteKeyRouter.dispatchRoom` 和 `dispatchChannel` 入口移除无条件 `chrome.bump()`（此前所有绑定键都会点亮底部栏），改为 `chrome.visible` 时 `return false`——方向键交还焦点系统在按钮间移动，不再被「切房间/切候选」吃掉。
>- **电视直播频道列表方向键放行**：同步移除 `dispatchChannel` 入口无条件 `chrome.bump()`，底部栏可见时方向键交给焦点系统，频道列表内导航不再被路由器拦截。

## v1.0.54 - 2026-11-27 —「线路测速动态刷新 + 多画质展开 + 首页体验修复」

**你会感觉到**：
>- 直播线路的延迟实时刷新：测速结果不再是一次性快照，观看中每 10 秒静默重测，选线路时看到的是当前真实延迟；
>- 快手、网易 CC 直播的多个画质档展开为多条可选线路，想看高清/低清可直接切换，不用进二级菜单；
>- 手机首页顶部改为随内容滚动，播放管家开关恢复正常，直播信息面板能看出当前频道有没有节目单。

**修了什么**：
>- **线路延迟动态刷新**：线路测速改为观看中每 10 秒静默重测并更新延迟显示，不再展示容易过期的静态测速结果；测速改用 HEAD 请求，避免误拉流。
>- **多画质展开为多线路**：快手、网易 CC 的不同画质档（原画/超清/高清/流畅等）展开为多条独立可选线路（`option_id=expand_quality`），首条仍为原画档，后续档位 CDN 名带画质后缀便于区分。
>- **手机首页顶部滚动**：手机首页顶部区域改为随内容滚动，不再固定占位遮挡。
>- **播放管家开关恢复**：修复播放管家开关不生效/状态丢失的问题。
>- **直播信息面板节目单有无提示**：直播信息面板显示当前频道是否有节目单数据。

**已知问题**：
>- 多第三方代理及备用切换仍在计划中（虎牙、斗鱼），当前代理配置以设置页入口为准。

## v1.0.53 - 2026-11-27 —「内置默认节目单（开箱即用）+ 兼容 DIYP/百川/TVBox」

**你会感觉到**：
>- 直播节目单开箱即有：不再依赖订阅自带 EPG，没配置地址也能看到节目预告；
>- 兼容 DIYP影音 / 百川 / TVBox 等 IPTV 播放器常用的节目单源，老张的 EPG 等 gzip 压缩源直接可用；
>- 设置里随时可改节目单地址，填自己的源立即生效。

**修了什么**：
>- **内置默认节目单（兜底）**：新增 `DEFAULT_EPG_URL`（51zmt / 老张的 EPG 的 Gitee 镜像，标准 XMLTV `.xml.gz`）。`resolveEffectiveEpgUrl` 优先级由「用户配置 > 订阅自带 > 无」改为「用户配置 > 订阅自带 > 内置默认 > 无」，用户与订阅都没配时启用内置地址，开箱即有节目单；仍可在双端设置里更改/清除。
>- **真实 EPG 源解析修复（外部 DOCTYPE 不再误杀）**：51zmt、112114、erw 等主流源普遍带 `<!DOCTYPE tv SYSTEM "xmltv.dtd">`（外部 DTD、无内部子集、无实体），此前 `parseXmltvEpg` 见到任意 DOCTYPE 即整份拒绝、返回空节目单。改为只拒绝真正的 DTD 内部子集（`<!DOCTYPE tv [...]>`）与 `ENTITY` 声明——那才是 XXE / billion laughs 的唯一载体；外部 DOCTYPE 放行（正则解析既不联网取 DTD 也不展开实体，无 XXE 风险）。补专项单测覆盖「外部 DOCTYPE 合法源正常解析」「XXE fixture 仍拒绝」「billion laughs 仍拒绝」。
>- **DIYP / 百川 / TVBox 兼容性**：内置默认与主流源均为 XMLTV 格式，正是这些播放器消费的通用格式；gzip 应用层解压（`.xml.gz`）此前已支持，本次验证默认源（`51zmt.xml.gz`，gzip magic `0x1F 0x8B`，约 100 频道 / 7178 条节目）可正常下载、解压、解析。
>- **双端设置文案对齐**：手机端与电视端「EPG 地址」说明更新为「优先用户配置 → 订阅自带 → 内置默认」，明确可填自定义地址。

**已知问题**：
>- DIYP 专用的按频道查询接口（`?ch=频道名&date=日期`，逐频道请求）与本项目「单个节目单地址批量拉取」的模型不同，暂不支持；用户如需该模式可自建聚合服务后填入其 xmltv 出口地址。
>- 焦点 / 双端适配类修复仍需真机验证（见 v1.0.52 已知问题）。

## v1.0.52 - 2026-11-27 —「焦点框随主题换色 + CI 假绿修复」

**你会感觉到**：
- 播放器控制栏所有按钮的焦点框现在随主题换宽换色（默认主题蓝、影院主题金），与全站按钮观感一致；
- 切换主题后，播放/暂停/换线路等按钮的遥控器焦点框不再保持固定细边框。

**修了什么**：
- **播放器全站按钮焦点框收编进统一令牌**：`ControlButton`（`PlayerChrome.kt`）此前硬编码 `2dp + 固定 FocusRing`，切换主题时焦点框宽度和颜色都不跟随。改为从 `LocalTvFocus` 取 `ringWidth`/`ringColor`，与第 4 轮已修的 `PlayerInfoRowItem`/`SettingsRowItem` 口径一致，覆盖播放器 46 处按钮调用点（P2-3 收尾项）。
- **CI 假绿修复（连续失败排查收尾）**：单测失败诊断 annotation 此前用 `::error file=CI-DIAGNOSE::`，非真实路径被 GitHub 静默丢弃，定位不到具体失败测试。改为无 `file` 的 `::error::` 纯消息后定位到真正根因——`tools/apk_budget.json` 被 `.gitignore` 的 `tools/*` 忽略、从未入库，Linux runner checkout 后缺失导致 `BuildConfigGovernanceTest#T4-30` 失败而 Windows 本地假绿。已加入白名单并入库，Linux 单测转绿。

**已知问题**：
- 直播「换线路」在部分老旧遥控器上若按键只发 KeyUp，浮层返回层级可能与预期略有差异（需真机验证）。
- 平板/折叠屏展开态仍按电视形态强制横屏（WindowSizeClass 中间档未接入），竖屏体验待优化。

## v1.0.51 - 2026-11-27 —「EPG 支持压缩源、换线路按钮与节目单刷新提速」

**你会感觉到**：
- 支持 `.xml.gz` 压缩节目单（国内常见 EPG 源）；
- 手机直播控制栏新增「线路」按钮，竖屏也能一键换线路；
- 节目单刷新提速：从最长 7 天更新一次，改为 6 小时自动刷新；
- EPG 地址逻辑更直观：设置里填的地址优先，没填才用订阅自带。

**修了什么**：
- **EPG 支持 `.xml.gz` 压缩源**：`RemoteEpgRepository.download()` 按响应字节 gzip magic（`0x1F 0x8B`）探测并用 `GZIPInputStream` 解压再解析；明文 `.xml`、`.xml.gz`、`.gz` 后缀未压缩、gzip+BOM 四种情况全部正确处理；解压同样受 40MB 上限保护（防解压内存放大/zip bomb）。
- **手机直播竖屏新增「线路」按钮**：`PlayerChrome.forOrientation` 竖屏精简不再关闭 `lines` 能力；`MobileLiveScreen` 注入 `lines`/`onOpenLinePanel`（循环切下一条线路）并在多线路频道显示按钮。此前竖屏控制栏无任何换线路入口。
- **EPG 刷新窗口对齐**：`EpgCachePolicy.FRESH_TTL_MS` 由 7 天改为 6 小时。原 7 天与仓库层 30 分钟缓存语义倒挂，长驻进程一次拉取后 7 天不更新、节目单长期陈旧；6 小时保证当天刷新到新节目，又避免弱网频繁重拉。
- **删除内置兜底 EPG**：移除 `BUILTIN_FALLBACK_EPG_URL`，优先级由「订阅自带 > 用户配置 > 内置兜底」改为「用户配置 > 订阅自带 > 无」。都不配置时节目单显示「暂无节目单」，不再联网拉任何内置地址。
- **flaky 测试加固**（CI Linux 单测失败排查）：`FanOutTest.emitsInCompletionOrderWithMonotonicProgress` 不再依赖真实墙钟完成顺序（10/30/60ms 间隔在 CI 受限 CPU 上会倒置），改 `maxParallel=1` 串行使完成顺序 == 提交顺序，由调度器确定性保证。

**已知问题**：
- CI「Unit tests」步骤在 Linux runner 持续失败（Windows 本地全绿），疑似个别依赖真实时间/平台差异的测试在受限环境 flaky；已加固最可能的 `FanOutTest` 时序依赖，仍在跟踪其余候选（`ParallelDnsTest`/`DataStore` 并发测试）。

## v1.0.50 - 2026-11-26 —「直播换台与焦点修复」

**你会感觉到**：
- 直播换台时节目单（EPG）更快出来：解析失败的节目单不再被缓存 30 分钟，切网络/换频道会重新拉取；
- 遥控器操作更跟手：首页返回不再每次跳回顶部、低端盒子打开线路浮层不再「点不动/一按就退」；
- 直播频道浮层焦点行更醒目，播放器面板的阈值说明、空节目单在小屏/大字号下不再被裁切。

**修了什么**：
- **EPG 空结果不再缓存 30 分钟**：`RemoteEpgRepository` 只在解析出节目时写缓存；HTML 错误页/DTD 拒绝/无 programme 的空结果不缓存，下次进入可重拉，避免节目单「永久空白且无提示」。
- **EPG 解析不再误杀合法源**（L5）：DOCTYPE/ENTITY 检查前先剥离 XML 注释与 CDATA，注释里提到 `<!DOCTYPE`、CDATA 中出现该字面不再触发整份拒绝；真实 DTD 仍拒绝（XXE 防护不变，补专项单测）。
- **首页返回焦点不再跳顶**（F1）：`ON_RESUME` 改为「此前聚焦过网格卡片则优先恢复该卡片，失败才回落分类行」。
- **线路浮层首焦更可靠**（F2）：改用 `rememberTvFocusRequest(retries=2)`，低端机 60ms 定时抢先于组合完成时逐帧重试。
- **直播页首焦仅电视端**（H3）：`LiveScreen` 进入首焦补 `isTelevision` 门控，手机端不再被抢占焦点。
- **播放器面板可读性**（P2-4/P2-5）：阈值说明文案允许换行不再裁切；播放地址空面板加 `liveRegion` 无障碍播报。
- **焦点框随主题**（P2-3 子集）：播放器信息行/设置行边框宽度与焦点色改从 `LocalTvFocus` 令牌取值，切主题与全站一致。
- **源检测不再打满连接池**：`checkAllLiveSources` 加并发闸门（正常 8 / ANR 降级 3）。
- **OTA 断点续传**：206 起点 0 分支写完同步 `offset=0`，避免进度跳变后重复从头。
- **双端返回键**（D-03）：手机直播播放态禁用列表层 BackHandler，返回交给播放层分层处理，不再一按就整层退出。

**已知问题**：
- 平板/折叠屏形态分类、远程服务入口可达性、OTA 清单签名等需真机或产品确认的项将在后续版本处理。


**你会感觉到**：
- 直播节目单（EPG）现在优先用订阅自带地址，设置里填的地址改为「备用」，订阅没自带时才启用，命中更准；
- 手机端和电视端设置都能直接填/清「备用 EPG 地址」，不用再靠导入订阅间接配置；
- 修复部分 IPTV 订阅读不到节目单、以及换订阅后残留上一份节目单的问题。

**修了什么**：
- **EPG 地址优先级反转**：`resolveEffectiveEpgUrl` 由「用户配置 > 源自带 > 兜底」改为「订阅自带 bundled > 用户配置（备用）> 内置兜底」，与「订阅包含 EPG 就用订阅的」诉求一致；`AppSettings.epgUrl` 注释改为「备用 EPG 地址」。
- **双端备用 EPG 设置入口**：手机端 `LiveDetail` 新增「备用 EPG 地址」文本行（绑定既有 `updateEpgUrl`）；电视端 `TvLiveDetail` EPG 分组新增同名行，复用 `TextValueEditor`，未自造 D-pad 焦点逻辑。
- **订阅自带 EPG 残留修复**：`DefaultLiveRepository.getChannels()` 只在「最终成功返回频道的那个源」写入 `lastBundledEpgUrl`（多源回退不再被失败源覆盖）；全部订阅失败时清空旧值，避免误用上一份源 EPG。
- **直播换线修复（`#EXTINF=` 等号变体）**：`M3uTagLexer` 与 `collectM3uLineExtras` 对 `#EXTINF` 的判定口径统一为同时接受 `:` 与 `=`，修复等号变体下 extras 与 lexer 下标错位、台标/tvg-id/请求头挂错线路、换线能力丢失的问题。
- 顺带修复工作区遗留编译错误：`AnrWatchdog` 重复 `isConservativeMode` 声明、`LegacySettingsMigrationMarker` 缺 `warmUp()` 导致 `compileDebugKotlin` 失败。

**已知问题**：
- 多维度代码审查（聚焦/双端/UI/功能）发现的体验与健壮性问题将在后续版本按 P0→P3 顺序持续收敛，详见仓库内审查报告。

## v1.0.48 - 2026-11-26 —「电视遥控器按键统一」

**你会感觉到**：
- 电视端看直播按键不再打架：OK 直接开节目/频道列表，设置键打开功能面板（线路、播放信息、播放地址都在面板里），不会再按什么键都乱弹按钮栏；
- 播放卡顿时，电视端直播画面上直接有「解码」按钮，一键在 自适应→硬解→软解 之间切换并自动重连；
- 电视端设置页新增「导出崩溃日志」与平台直播「第三方代理解析」管理；遥控数字 4/5 可加少儿锁 PIN 门禁；节目单过期显示「~」角标并后台自动刷新。
- 直播节目单命中率大幅提升：识别 `url-epg` 声明与订阅自带 `epg` 字段，用户没配置、源也没声明时启用内置兜底节目单；点播页 MENU 键回归「选项菜单」、ESC 可直接退出。

**修了什么**：
- **按键语义统一（电视直播 / 平台直播）**：`LiveRemoteKeyRouter` / `UnifiedRemoteKeyRouter` 设置键由「直接弹线路浮层」改为打开播放器功能面板（`PlayerPanel.Settings`）；新增 `RemoteKeyAction.Exit`（默认 ESC）与 `Action.Exit`，停止键/ESC 直接退出直播页；`PlayerChrome` 新增 `settingsLine` 能力位，功能面板内保留「线路 / 切源」入口（平台直播 `lines=false` 也能用）；LiveScreen / PlatformLiveScreen 移除「任意键点亮信息条」的 root bump，功能面板打开即视为浮层态、遥控路由整体让位面板焦点链；直播两页按钮行新增「解码」循环切换。
- **TV 崩溃日志导出**：设置「通用与外观 → 更新」分组新增「导出崩溃日志」行，复用脱敏合并 + 系统分享链路，无分享目标时 Toast 提示结果。
- **TV 第三方接入管理**：设置「直播」分组新增「第三方代理解析」开关与模板编辑对话框，与手机端同一组配置字段。
- **手机端设置卡片**：分类入口卡同行等高（`IntrinsicSize.Min`）+ 统一最小高度，修复卡片大小不一。
- **T6-42 少儿锁**：遥控数字 4/5 入口 PIN 门禁（SHA-256 摘要落盘、DPAD 数字键盘弹窗、设置页开关与 PIN 设置/更换入口）。
- **S3-19 EPG**：节目单 stale-while-revalidate（7 天新鲜期、过期「~」角标、拉取失败保留旧数据、后台静默重拉）；频道列表 key 改用频道号，静默替换不跳焦点。
- **T1-09**：弹幕 / DLNA 投屏 / 订阅拉取 / OTA 下载的超时魔法数字收敛为具名常量（行为不变）。
- **T2-18**：源体检卡浮层 BACK 优先关卡片，不直接退出源管理页。
- **EPG 读取链路修复**：M3U 头部新增 `url-epg` 属性识别（`LiveParser`）；TVBox 订阅 JSON `lives[].epg` 字段不再被丢弃，导入时用户未配置则自动启用；「EPG UA」「EPG 时区」「节目单越界处理」三个设置项从死配置接线生效（`EpgRepository`/`EpgParser`/`buildLiveEpgDisplay`）；新增 `BUILTIN_FALLBACK_EPG_URL` 兜底，用户与源都未提供时节目单不再永远空白（192.168.1.37 实机验证「正在播」命中）。
- **直播 OK/菜单键 toggle**：频道列表已打开时再按 OK 收起（实机发现只开不关，`LiveRemoteKeyRouter`）。
- **三页按键语义对齐标准**：点播 MENU=功能面板（倍速收进面板）、ESC=退出播放页、STOP=暂停并保持控制栏；平台直播 PLAY/PAUSE=暂停/恢复（此前与 OK 同义开列表，暂停不可达）；`dispatchChannel` 方向键与电视直播页对齐（↑↓换台、←→切线）。
- **巡检修复**：`UpdateDownloadService` KDoc 内 `/*` 嵌套注释吞掉后续代码、`FavoriteRegistry` 调用不存在的 `getStringList`、第三方模板编辑占位符提示 `{roomId}` 纠正为 `{room}`。

**已知问题**：
- 少儿锁 PIN 为 4 位数字摘要，防儿童误入足够，不防刻意穷举（全空间仅 1 万种）；
- TV 端解码切换会重建播放器，重连期间短暂黑屏属预期。

## v1.0.47 - 2026-11-26 —「主题统一 + 手机更好用」

**你会感觉到**：
- 切换主题后，播放器控制条、平台直播页、手机直播页、搜索页、首启合规页都跟着换色了（此前这些页面「纹丝不动」）；
- 手机端设置页的少儿锁 PIN 弹的是数字键盘，保存按钮不再被输入法盖住；
- 手机端历史页 / 底栏的字体跟随你选的「超大」字号一起放大，底栏标签不再被裁成半行；
- 源管理里那个小指纹徽章，手指能正常点到了。

**修了什么**：
- **F-07 主题漏改**：PlayerChrome（15 处）、PlatformLiveScreen（15 处）、
  MobileLiveScreen（8 个颜色常量 / 31 处引用）、LiveTvChannelPanel、SearchScreen、
  TvBoxApp、MobileNavigationBar、FirstRunScreen 的硬编码十六进制色统一收敛到
  `TvColors` 语义 token；Canvas 绘制因不能调用 @Composable，改为「Composable 侧取色 →
  纯函数接收」；延迟档位配色抽 `LatencyColors` / `LiveLatencyColors`。
- **代码压缩**：新增 `SettingCategoryPalette` 作为设置页 8 组分类卡渐变的唯一真源，
  消除手机版与电视版各抄一份的 16 个重复色值。
- **M-05** 少儿锁 PIN：`NumberPassword` + `ImeAction.Done`，详情区 `imePadding()`，按钮 48dp。
- **M-07** `HistoryTokens` 的 16/13/11sp 改为从 `MaterialTheme.typography` 派生。
- **M-11** 底部导航补「Tab名+选中态」语义，历史页清除按钮/建议词补 contentDescription；
  新增 `TvA11y.toggle/input/clear`。
- **M-04** 源管理指纹徽章命中区 16dp → 48dp（视觉仍紧凑）。
- **M-06** 手机直播页 `channelIndexOf` 由 data class 全等 + `putIfAbsent` 改为
  identityHashCode 映射（修复同组重复频道号「点击跳错频道」）；相关频道/线路/历史分组
  的 LazyList key 全部唯一化。
- **F-05** 搜索页首焦增加一帧等待，窄屏下焦点稳定落在输入框。
- **S5-30** 移除启动路径上的 `runBlocking` 同步读盘，改为 IO 协程异步判定。
- **性能**：`LiveChannel` / `LiveChannelLine` / `EpgProgram` / `LiveUiState` /
  `PlatformLiveUiState` 加 `@Immutable`，直播列表滚动可跳过未变子树重组。
- **健壮性**：直播源解析加 4MB 上限防 OOM；线路测速对非法 URL 安全降级；
  备份导出对非 JSON 对象的 legacy body 用 `as?` 兜底；重定向拦截器新增 A→B→A 环检测。
- **安全**：`TvBoxApplicationRef.context` 类型收窄为 `Application`，编译期封死
  「Activity 泄漏到静态字段」路径。
- **资源**：删除全仓零引用的 `res/font/tvbox_iconfont.ttf`（2.8KB）。

**已知问题**：
- 直播面板焦点陷阱（F-03）仍未接入生产 `LiveScreen`，需真机反复验证按键穿透，留待下版专门处理；
- 手机/TV 留白与尺寸分端（F-06/M-08）涉及全量手机页重构，未在本版展开。

## v1.0.46 - 2026-11-26 —「修复启动崩溃」

**你会感觉到**：
- 安装后可以正常打开应用了（v1.0.45 存在启动即崩的问题，本版已修复）；
- 首次启动的合规确认页可以正常勾选并进入首页，不再卡在「正在保存…」。

**修了什么**：
- **修复 Release 包启动即崩（NPE）**：`proguard-rules.pro` 中
  `-keepclassmembers class * { @org.jetbrains.annotations.NotNull <methods>; }`
  会让 R8 对全工程 @NotNull 方法做注解驱动优化，导致 Compose
  `AndroidComposeView.<init>` 抛 `NullPointerException("throw with null exception")`。
  已移除该规则（gomobile JNI 边界仍由 platformlive/go 的显式 -keep 收口），
  并写下禁止回加的说明。真机 release 包二分定位，修复后完整走通冷启动 → 首页。
- **修复首启合规页卡在「正在保存…」**：`MainActivity` 的 `showLegalScreen`
  原为一次性计算的不可变 `val`，勾选落盘后不重算，导致页面永不切换。
  改为 Compose 可观察状态，`onAccepted` 同步关闭法务分支。
- **修复首启条款区嵌套滚动崩溃**（debug 包可见）：外层 `Column` 已有
  `verticalScroll` 时，内层再套 `fillMaxSize + verticalScroll` 会收到无限高约束，
  ScrollNode 直接抛 `IllegalStateException`。移除内层滚动容器，保留
  `heightIn(min=260dp)`，小屏/大字号仍可完整阅读。

**已知问题**：
- 无新增已知问题；v1.0.45 未成功发布的根因（CI 门禁脚本 + 启动崩溃）均已修复。

## v1.0.45 - 2026-11-26 —「焦点更统一，手机更好点」

**你会感觉到**：
- 遥控器焦点框随主题换色了，不再出现「忽白忽绿、切主题不换色」的错乱；
- 手机端历史页 / 搜索页 / 直播页的点按目标统一到 48dp，误触更少；
- 首次启动的《内容免责确认》在手机上也跟随系统字号与主题了，条款可以滚动看完。

**修了什么**：
- 焦点 token 契约：`focusTokensFor(themeAccent, ringColor, reduceMotion)` 按主题解析，`tvFocusScale` 消费 `ringWidth/ringColor/elevation`；`TvFocusTokensTest` 重写为「字段被消费」契约断言 + 主题×reduceMotion 矩阵（F-01）。
- 焦点色统一：`Focus.kt` 默认值 `Accent→FocusRing`；清除直播面板 / 播放器 / 平台直播 / 搜索框的散落固定白 / 薄荷绿 / 绿焦点色；设置分类卡去掉静态渐变边与 `tvFocusScale` 叠加的双边框（F-02）。
- 直播面板首焦重试：`rememberTvFocusRequest` 增 `retries`（每帧重试），面板首焦 60ms + 2 帧重试，低端机不丢焦（F-04）。
- 直播切台横幅重复绘制删除：两段相同 `switchBanner?.let` 保留一段（F-08）。
- 手机播放器自动隐藏不抢焦：`PlayerChromeState` 增 `touchMode`，`restoreFocus()` 触摸模式直接返回；四个播放页按各自设备模式传入（M-01）。
- 首启法务页：移入 `TVBoxTheme` 并按设备模式提供 `LocalTouchMode`；条款正文 `heightIn(min=260dp)+verticalScroll`；删死代码 FocusRequester（M-02）。
- 手机触摸热区统一 48dp：历史页搜索入口 / 清除✕ / HistoryChip / 建议词、手机搜索页清除✕、手机直播搜索历史 chip（M-03）。

**已知问题**：部分需真机确认的聚焦行为（直播面板焦点陷阱接线、7 处列表行焦点边框走统一缩放）待真机走查后跟进。

## v1.0.44 - 2026-11-26 —「更稳、更安全、更好用」

**你会感觉到**：
- 首次启动会弹出《内容免责与源合法性确认》，明确「你自选源、内容与平台无关」；
- 历史记录可以按隐私档位管理：完整 / 仅片名 / 关闭，搜索历史可设 TTL 自动过期；
- 网络更稳：探活超时分层（不再一刀切 10 秒）、302 跨协议降级可追踪、探针带冷却不再把源「探死」。

**修了什么**：
- M3U 解析：`M3uTagLexer.parseAttributes` 修复「`key = "value"`（等号两侧带空格）时键名被截成空串」的缺陷，`url-tvg` / `x-tvg-url` 等 EPG 头部属性恢复可读。
- 首次运行法务契约：`LegalAcknowledgement` 接入 `MainActivity` 首启流程（T6-39 / S2-10）。
- 网络层契约：`RedirectPolicy` 接入 OkHttp `RedirectTrackingInterceptor`，302 跨 protocol 降级按风险分类记录（T1-03）；`DurationConfidence` 接入 `LiveStreamProbe`，HEAD 预检 + Range 语义对齐时长可信度（T1-04）。
- 源身份与合并：`ResolvedSite` 接入 `SourceManagerUiState.resolveSourceCandidates`，同名源不再互相覆盖评分/屏蔽/线路偏好（T2-11 / T2-13）。
- 探针冷却：`ProbeCooldown` 接入 `TvBoxViewModel` 探活调度，防并发把源探死（T2-16）。
- 内存与稳定性：`MemoryGovernor` 接入 `TvBoxApplication.onTrimMemory`，TIGHT/CRITICAL 档位上报健康页（T3-21）。
- 播放诊断：`PlaybackFailureCode` 接入 `PlaybackHost` / `PlayerScreen`，结构化失败码替代裸异常；`RemoteBreadcrumb` 记录播放会话出口（T3-22 / T3-23）。
- 超时预算：`Timeouts` 按 PROBE/DETAIL/POSTER/FIRST_FRAME/OTA 分档，替代「全仓一个 10s」（T1-09）。
- 历史隐私：`AppSettings` 新增 `HistoryPolicy`（FULL/TITLE_ONLY/OFF）、`searchHistoryTtlDays`、`guestModeActive`；`SearchHistoryStore` 实现 TTL 自动过期与访客模式（S1-06）。
- 发布一致性：`release.yml` 的 README 版本校验兼容「当前为 `x.y.z`」新表述，避免误判阻断发版。

**已知问题**：部分南都红外盒子首次进入设置需按两次确认键（下个版本修复）。

## v1.0.43 - 2026-11-25 —「找片更快，看得更顺」

**你会感觉到**：
- 手机「继续观看」的卡片收紧了，一屏能看到更多片子；
- TV 搜索新增 A-Z 字母索引，按一下拼音首字母就跳到对应结果；
- 历史页的「清空」等按钮不再被横向滑动裁掉。

**修了什么**：
- 手机端历史页：卡片整体缩小（海报 128×184 → 96×136dp，保持 2:3），右侧「标题 / 上次看到 / 进度条」三项在紧凑卡片内更饱满，不再因海报过高而下半留白。
- 手机端历史页顶部收紧：搜索框 36→34dp、筛选按钮 36→32dp、行间距与留白同步压缩。
- 手机端历史页筛选按钮组改用 FlowRow 自动换行，「清空历史」等按钮不再被横向滑动裁切、完整可见。
- 手机端历史页标题允许换行到最多 2 行，长片名不再单行截断（2 行内不挤压状态行 / 进度条）。
- TV 版搜索：新增字母索引栏（A-Z + 全部），点击字母右侧结果区自动加载以该字母（拼音首字母）开头的影片并回到顶部；空态给出明确提示。
- 新增 `PinyinInitialsMatcher.firstInitial`：取片名拼音首字母，供搜索页字母索引过滤。

**已知问题**：部分南都红外盒子首次进入设置需要按两次确认键（下个版本修复）。

## v1.0.42 - 2026-11-25

手机端体验修复与平台直播稳定性改进：

- 手机端平台直播：进入播放页跳过竖屏小窗，直接进入横屏全屏，退出自动恢复方向。
- 手机端历史页：筛选 chip 文字裁切修复（高度 32→36dp）；移除右侧冗余更新 pill，解决与海报底部标签的信息重复；进度提示不再被截断；分隔线对齐海报右缘。
- 平台直播 Go 续流代理：`nil receiver` 防御，杜绝重连竞态下 SIGSEGV 整进程崩溃。

## v1.0.41 - 2026-11-25

直播播放质量、播放器按钮可配置、多主题强调色三大方向的综合修复与功能（对应 8 项任务）：

- 电视直播无声修复：新增音频输出档位 `auto / stereo / passthrough`，直通不被支持时自动回落立体声，设置页可切换。
- 直播断流 / 音画不同步 / 自动重连：建立自适应修复路径（续流代理 + 播放健康监控 + 指数退避重连），由诊断指标驱动而非固定房间/参数。
- 虎牙 / 斗鱼「一起看」同样接入上述自适应重连，不再针对单个房间硬编码；重连调优档位在共享播放器底栏统一注入。
- JAR / TVBox 仓库解析：核对并保留 TVBox 兼容的配置解析能力。
- IPTV 与视频源订阅：每次均强制从远程拉取最新内容，不再使用本地缓存优先。
- 播放器按钮位置可配置：底栏功能按钮（投屏/选集/线路/收藏/倍速/音轨/字幕/画面/跳过/信息/地址/设置）可在设置里逐个显隐；播放/暂停、上下一集、返回等核心控件始终显示。
- 多主题强调色：`默认绿 / 影院青 / 琥珀金 / 深海蓝 / 星夜紫 / 绯红` 六档成套 token（accent + focusRing），自适应深色底，TV 遥控聚焦描边随主题变化。
- 项目整体优化：修复若干既有问题并压缩代码；`compileDebugKotlin` 与 803 个单元测试全部通过。
- 平台直播第三方代理：虎牙/斗鱼等平台可配置第三方代理地址（设置 → 直播，地址框始终展开显示），支持按 `# 站点名` 分组、多地址互为备用；启用后第三方候选优先加载、官方解析退为兜底，内置默认双模板（cfss.cc 主 + mursor 备用）。已移除平台直播「管理」页的重复入口，配置统一收口在设置页。
- 平台直播线路实时延迟：线路浮层打开期间自动循环测速（每 15s 刷新），每条候选（含第三方代理）测完立即逐条显示首字节延迟，无需手动点击。

## v1.0.40 - 2026-11-24

设置页按全量方案定稿并删除首页卡片数量参数。

修复 v1.0.38 历史页编译失败（备份分支代码从未通过 CI 编译验证，本版补齐）：

- `PosterWithDecor.kt`：新版 Compose `Shape` 接口方法由 `outline()` 改为 `createOutline()` 且签名不同，删除自定义 `BookmarkShape`，改用 `RoundedCornerShape(topEnd/bottomStart)` 实现右上/左下差异化圆角；修正 `align()` 只能用于 BoxScope 子元素的调用位置；`sin()` 返回 Double 补 `.toFloat()`；补 `role` import。
- `MobileHistoryScreen.kt`：补 `TvBoxUiState`/`TvScreen`/`clickable`/`clip`/`role`/`contentDescription` import（旧代码缺 import 导致 41 个连锁 Unresolved）；实现从未定义的 `HistoryChip` composable；`animateScrollToItem` 改用 `rememberCoroutineScope`+`launch`。
- `StatusRow.kt`：补 `remember` import。
- 删除旧测试 `ui/MobileHistorySectionsTest.kt`（依赖已删除的旧历史页实现，编译失败）；新测试位于 `ui/history/` 同包内。
- 本地 `compileDebugKotlin` 与 `compileDebugUnitTestKotlin` 均 BUILD SUCCESSFUL。

## v1.0.38 - 2026-11-23

手机历史页卡片化重构正式接入（手机端）：

- 新增 `ui/history/` 包：`MobileHistoryScreen`（新列表页）+ `HistoryUtils` + `CoverDecor` + `HistoryTokens` + `component/{HistoryCardRow, PosterWithDecor, StatusRow, HistoryProgressBar, SectionHeader}`。
- 定高 86dp 单行截断卡片：标题 16.sp/maxLines=1/Ellipsis 永不缩放换行；2dp 琥珀竖条（仅 hasNew）锚点 + 封面四态角标 + 顶部遮罩保浅色封面可读。
- 琥珀"有更新"筛选 Chip、跳未读悬浮钮、长按多选批量删除。
- 路由：`MobileNavScreen.History → ui.history.MobileHistoryScreen`；TV 端历史页保持原样零变更（仍走 `TvScreen.History → HistoryScreen`）。
- 删除旧版 `ui/MobileHistoryScreen.kt`（com.tvbox.app.ui 包），由新包实现取代。

## v1.0.37 - 2026-11-23

重发版本：对齐远端 main（含 v1.0.36 后续的 slot API 复用组件、图标 import 修复、update.json 自动提交），在此基础上仅递增版本号，重新构建发布。

## v1.0.36 - 2026-11-23

自定义 User-Agent（对齐 TVBox/IPTV 生态惯例）：

- 设置 → 数据源新增「自定义 User-Agent」：应用于视频接口（MacCms）请求、直播订阅拉取与直播播放兜底 UA，优先级为「线路自带 UA（`#EXTVLCOPT` 等）> 用户自定义 > 内置默认」。
- 订阅地址支持行内头部参数：`http://host/iptv.m3u|User-Agent=okhttp/4.9`（`|UA=` 简写等价，另支持 `|Referer=`/`|Origin=`/`|Cookie=`），按源覆盖全局 UA，防止源服务器校验 UA 导致订阅无效；导入校验与「直播源健康检查」共用同一口径。
- 直播线路首包测速请求与播放使用同一 UA 口径；读取侧清洗换行等非法字符，预设四档常用 UA。
- 新增 `parseLiveSourceEndpoint` / `withFallbackUserAgent` / `UserAgentSetting` 纯函数与 16 个单测。

视频源健康管理：

- 设置 → 数据源新增「视频源健康管理」开关（默认开启）：应用运行期间启动 90 秒后首查，之后每 30 分钟后台静默测速全部视频接口（并发 3），结果持久化到测速延迟表并按延迟自动排序（快源靠前、失效靠后），不影响当前观看。
- 用户手动一键测速进行中时本轮体检自动跳过；重新打开开关立即触发一次体检。
- 「视频接口管理」页与设置页副标题展示最近一轮体检摘要（时间 + 正常数 + 是否已排序）。

重复代码收敛（设置页 / 测速 / 请求头）：

- 新增 `ui/components/SettingsBits.kt`：`SettingsGroupDivider`（原两份逐字相同的分组分割线）、`HeroStat`（参数化合并手机/TV 两份）、`DangerConfirmDialog`（两设置页 4 个清空确认弹窗）、触摸版/遥控器版 `ChoiceChips` 与 `TvChoiceChips`、`QuantityChoiceChips`（20 处「默认」标签样板收敛）、`TextValueEditor`（手机/TV 参数化合并，TV 走 fieldModifier + saveButton 插槽保留焦点行为）。
- 新增 `domain/HeaderUtils.kt`：`sanitizedForHttp`（空键/空值/CRLF 过滤，原 4 处内联谓词）与 `partitionUserAgent`（UA 拆分，原 3 个播放页三行样板）。
- 新增 `domain/SourceSpeedProbe.kt`：`measureSourceLatencies` 统一三处手写的并发测速骨架（一键测速 / 详情线路测速 / 后台健康管理），取消透传与锁内原子回调语义保持不变，配 9 个单测。
- `checkAllLiveSources` 从 TV 设置 UI 文件迁至 `data/LiveSourceHealthCheck.kt`（手机/TV 共用的网络逻辑归位 data 层）。
- `TvDimens` 新增设置页公共尺寸（图标盒 38dp、图标 20dp、分割线缩进 64dp 等）。
- 不做：直播取流块抽工厂（播放关键路径，改动风险大于收益）；TV/手机 ChoiceChips 强行合并（焦点语义不同，以插槽接入 `QuantityChoiceChips` 代替）。
- 净减约 280 行重复代码；全量 623 个单元测试通过。

UI 组件与领域逻辑收敛（slot API / 焦点 / domain）：

- 新增 `ui/components/TvFocusableSurface.kt`：用 `content` slot 收敛 `HeaderActionButton`、`CategoryPill`、`SearchKeyboardKey` 三处重复的焦点链与三档配色；modifier 顺序与焦点顺序不变。
- 新增 `ui/FocusRequest.kt`：`rememberTvFocusRequest` / `TvFocusRequest` 统一各处默认焦点请求；错误态、空态、更新弹窗、直播面板、播放器、搜索页已迁移，键盘处理与焦点顺序不变。
- 首页「继续观看」的开关、条数与加载门控收敛到 `TvBoxUiState.continueWatchingItems` / `continueWatchingLoading`，调用点不再各自拼装。
- 危险操作确认文案收敛到 `domain.DangerousAction`，新增 `ClearPlaybackStats`，三处 UI 硬编码文案改走 domain。
- 设备形态判定收敛到 `domain.classifyDeviceForm` / `detectClientType`，`PlatformLiveGoBridge` 删除本地重复判定；tv/mobile/web 三档与异常兜底保持原样。
- 版本号同步：build.gradle.kts → v1.0.36 / code 20036。

## v1.0.35 - 2026-11-23

电视直播遥控：

- `LiveRemoteKeyRouter` 正式接入 LiveScreen，替换原 `PlayerChannelKeyMap` 作为按键裁决层；之前 v1.0.34 只是新增了未接入的能力，本次开始真正生效。
- 确认键 / 菜单键两段式（KeyDown 只消费、KeyUp 才执行），面板弹出瞬间不会再误触第一个按钮。
- 三态隔离：FULLSCREEN 才解释换台 / 换线；线路浮层与频道列表打开时除 BACK 外一律交给面板内部焦点链。
- 方向键改为「上下切台 / 左右换线」，README 同步；保留 `LEFT_RIGHT_CHANNEL` 映射开关可切回旧语义。
- 数字选台期间拦截方向键防误换台，上下键仅移动候选高亮；BACK 清空输入，2 秒静默自动提交。
- 保留失败卡「重试 / 下一台」按钮的确认键、媒体播放暂停键、设置键与信息键能力。
- 全屏且无浮层时 BACK 交还 `PlayerChromeBackHandler`，避免页面级与系统返回栈双重消费。
- 单元测试扩充到 10 个用例，覆盖两段式确认、状态隔离、数字输入、弹栈、映射切换与失败卡让键。

- 版本号同步：build.gradle.kts → v1.0.35 / code 20035。

## v1.0.34 - 2026-11-23

手机历史页：

- 顶部改为沉浸式搜索框 + 横向滚动 Chip 行（最近观看 / 清理失效源 / 仅看更新 / 清空历史），随列表一起滚动，不再占用独立大标题行。
- 新增「仅看更新」过滤（基于 newEpisodeHint）；「最近观看」Chip 兼作排序入口，多选态复用同一行显示全选 / 删除 / 取消。
- 列表项降噪：移除海报底部来源遮罩，来源改为进度行前缀展示，统一设计令牌。

直播遥控（基础能力，待接入 LiveScreen 现有键位映射）：

- 新增 `UIState { FULLSCREEN, CONTROLLER, CHANNEL_LIST }` 三态隔离状态机：全屏才解释换台 / 切源，面板态除 BACK 外一律放行给内部焦点链。
- 确认键 / 菜单键改为两段式（KeyDown 只消费、KeyUp 才执行），避免面板弹出瞬间误触第一个按钮。
- 补齐面板焦点陷阱、BACK 逐级弹栈、数字选台 2 秒静默提交与输入期间方向键拦截。
- 切源副作用预留虎牙 / 斗鱼 FLV 续流提示钩子；新增 6 个状态机单元测试。

文档与版本：

- 归档《400 项实现核查报告》与《崩溃日志接入巡检报告》。
- 版本号同步：build.gradle.kts → v1.0.34 / code 20034。

## v1.0.32 - 2026-11-21

崩溃与正确性修复：

- **协程取消透传**：设置存储（DataStore）、热搜、投屏、更新 CDN 测速等路径的 `CancellationException` 不再被 `runCatching` 吞掉，取消不再被误报为失败，避免过期结果覆盖最新状态。
- **崩溃日志治理**：单份崩溃日志超 1MB 自动截断（保头尾）；同类崩溃按堆栈指纹聚类（`groups.tsv` 汇总与 groupHash 标记），便于报障定位；日志时间格式化改为线程安全。
- **换源健壮性**：详情页自动换源的候选下标规范化，消除越界/强解引用隐患。
- **外部 Intent 防注入**：启动时清洗外部 Intent 携带的关键字段。
- **证书错误独立文案**：网络层新增证书校验失败分类，错误提示不再笼统归为网络异常。
- **并发安全**：弹幕重连/发弹计数改原子变量。

数据与安全：

- **源配置备份校验**：导出备份附 SHA-256 校验和，导入时校验防篡改/截断；兼容低版本缺省字段的旧备份。
- **剪贴板敏感提示**：复制播放/直播地址后提示「含敏感链接，注意清理剪贴板」。

体验增强：

- **历史页大改**：新增最近观看/添加时间排序切换、本地搜索过滤、长按多选批量删除、一键清理失效源记录。
- **历史隐私模式**：开启后不再记录新的观看进度，旧历史保留。
- **直播**：搜索历史（手机关键词与 TV 频道号共用）；TV/手机直播分组可折叠；直播源一键健康检查；切台横幅时长可配置（默认电视 4s/手机 2s，0.5–10s）。
- **播放器**：字幕样式可调（字号 5 档 + 背景 默认/黑底/透明）；切集时黑场淡入淡出过渡；按机型硬解白名单（部分机型强制硬解）。
- **点播**：单源请求超时可配置（默认 6s）；源管理新增本地搜索框。
- **更新**：更新/安装失败提示具体化（签名冲突、空间不足等）。
- **TV**：更新弹窗默认焦点「稍后再说」；遥控器停止键映射暂停；关于页新增遥控器快捷键说明；版本号附 versionCode。

无障碍与细节：

- 加载/错误/空态组件支持无障碍播报（LiveRegion），错误页默认焦点落在操作按钮。
- 线路测速与新集徽章增加色盲友好符号前缀；TV 焦点缩放尊重系统「减少动画」。
- 清理死代码与失效 lint 基线条目。

构建与测试：

- 修复 Go 测试 `TestDouyuAdaptiveInstantRetryOnTransientSession` 在 Windows 粗时钟粒度下的偶发误判（0ms 间隔即「立即重连」预期形态，不再判为失败）。
- 补充源备份校验往返/篡改拦截与设置摘要动态条目数测试用例。
- 清理已无引用的 `ic_launcher_round` 资源。
- 版本号同步：build.gradle.kts → v1.0.32 / code 20032。

## v1.0.31 - 2026-11-21

稳定性与交互修复：

- **弹幕销毁保护**：`BaseDanmakuClient` 销毁后再次 `start()` 直接忽略并告警，防止复用已销毁实例导致连接异常。
- **设置读取锁优化**：DataStore 迁移完成后设置读取不再走写锁，高频读不被迁移/保存写操作阻塞；迁移未完成时继续展示旧快照，升级后设置不丢。
- **直播配置原子快照**：`LiveRepository` 源配置读取改为一次性快照，消除 UI 写 / IO 读的竞态（含测速分存储、远程管理、EPG 协同调整）。
- **seek 冷却兜底**：`PlaybackBufferMonitor` 增加冷却超时强制释放与恢复播放时重置，防止上一次 seek 冷却永久屏蔽缓冲判定。
- **新剧集跳转**：详情页检测到更新后自动跳转到最新一集。

代码审查高优修复：

- **遥控去重实例独立**：`RemoteKeyCache` 由进程级单例改为每个调用方 `remember` 独立实例，多播放器场景去重窗口不再互相干扰。
- **亮度手势 NaN 保护**：手势视图高度未布局时跳过亮度设置，避免写入非法亮度值。
- **网格焦点恢复防抖**：`RestoreGridFocus` 的 LaunchedEffect 改以列表长度为 key，防止每次重组实例变化导致焦点恢复循环重启、焦点抖动。
- **默认直播源下标修正**：直播源设置改为按下标取值高亮与保存，修复重复 URL 时高亮错位、编辑后默认行指向错误的问题。

- 版本号同步：build.gradle.kts → v1.0.31 / code 20031。

## v1.0.30 - 2026-11-20

发版阻断修复（v1.0.29 tag 构建与 CI 均在编译阶段失败，未发布成功，本版本一并修复后重新发布）：

- **编译错误修复**：`AppUpdateRepository.checkForUpdate` 覆写方法移除参数默认值（默认值仅保留在接口声明）；`PlayerInput` 的 `RemoteKeyCache.trimIfNeeded()` 改为无参内部判定 size，不再泄露私有 `entries`。
- **旧设置迁移补全**：`LegacySettingsSnapshot` / `SettingsPreferencesCodec` 补充 `update_channel` key 的读取与迁移，SharedPreferences 升级后稳定/测试渠道选择不丢失。
- **测试同步**：设置摘要条目数 12 → 13（新增更新渠道项）；历史更新提示文案与实现对齐（`+N 集`）。
- 版本号同步：build.gradle.kts → v1.0.30 / code 20030。

## v1.0.29 - 2026-11-20

- **稳定/测试渠道切换（#120）**：AppSettings 新增 `updateChannel` 字段；UI 设置页「设备与更新」分组提供稳定版/测试版切换入口；`AppUpdateRepository.checkForUpdate` 按渠道选用 `update.json` / `update-beta.json`，启动检查与手动检查均跟随当前选中渠道。
- **多遥控器去重（#24）**：`PlayerInput.playerKeyInput` 引入 `RemoteKeyCache`，以 `(deviceId, keyCode)` 为键记录最近处理时间，80ms 内同一设备的重复按键直接丢弃，避免双遥控器同时按下时事件翻倍触发。
- 版本号同步：build.gradle.kts → v1.0.29 / code 20029。

## v1.0.28 - 2026-11-20

聚焦交互与稳定性（域A–K 逐项落地）：

- **遥控器与焦点（TV）**：列表项显式 `focusable`、焦点高亮描边、数字键映射补全、长按加速滚动、弹窗焦点陷阱、Tab 切换焦点复位、焦点跨行跳转保留列位。
- **播放器**：倍速/比例/字幕/音轨切换入口补齐、代理与直连退化切换复用实例、切集释放旧 Surface、缓冲提示、错误码中文映射。
- **直播**：主备源切换提示、左右切台节流、节目列表焦点记忆、频道搜索/收藏/最近观看、EPG 节目单、切台信息层、静音记忆、弱网降码率。
- **源与搜索**：并行搜索硬超时、订阅地址校验、JSON 导入原子性、源健康度标记、片名模糊度收紧、源分组命名冲突处理。
- **历史**：续播钳位、跨天分组、失效源换源、数据保护、LRU、写入节流、多线路区分、删除二次确认、来源筛选。
- **OTA/安全**：SHA256 完整性校验、断点续传、通知权限引导、崩溃日志本地留存与导出、明文 HTTP 限制、日志脱敏、隐私政策入口。
- **设置/UX**：设置页两级分类结构、首次引导、历史下拉刷新（#222）、导出崩溃日志（#226）、隐私政策（#200）。
- **域L 部分落地**：OTA 下载前存储空间检查（#312）。

## v1.0.24 - 2026-11-19

代码审查修复（历史/弹幕/直播源/详情/健康/续播/历史分组健壮性）：

- **历史数据丢失保护（最高优先级）**：`HistoryRepository.readHistory` 原在历史 JSON 解码失败（数据损坏/版本升级新增必填字段）时静默返回空表，随后任意一次 `saveProgress`/`removeHistoryItem` 会把空表写回 → 整段观看历史被永久清空。改为解码失败返回失败标记，写路径拒绝用空表覆盖非空存量。
- **弹幕可复用重连**：`DanmakuClient.close()` 原取消顶层协程 scope，同一实例（UI 按房间 remember 复用）再次 `start()` 时心跳/重连永久失效。改为 `close()` 只停连接不动 scope，新增 `dispose()` 彻底释放；修复同房间弹幕开关后无法恢复。
- **弹幕重连上限与退避**：断线原固定 3s 无限重连，房间不存在/风控时无限打平台服务器。改为连续重连上限 8 次 + 指数退避（3s→48s，封顶 60s），连接成功后重置计数。
- **直播源配置跨线程竞态**：`LiveRepository` 源配置字段（`customSourceUrls`/`defaultGroup`/`defaultIndex`/`selectionIndex`）原为普通 var，设置页（UI）写、`getChannels`（IO）读无同步。改为 `@Volatile` + `getChannels` 开头一次性快照，避免读到不一致组合。
- **详情主源失败降级提示**：`getDetailProgressively` 主源失败原静默结束，详情页永久 loading。改为发 `error` 降级信号，UI 展示「获取失败」而非空白。
- **历史并发检查写回归并**：`checkHistoryUpdates` 多条并发完成时原各用旧表整体替换 `historyItems`，会相互覆盖。改为只 patch 本条，避免覆盖并发写入的其他条目。
- **片名模糊匹配收紧**：`findSameMovie` 原纯子串 `contains` 模糊匹配，易把「XX2023」误判成「XX2024」污染探测集数。改为覆盖率 >= 0.85 + 较短名 >= 4 字符。
- **健康快照跳过冗余写盘**：`PlaybackHealthRepository.getSnapshot` 每次读都全量重写 SharedPreferences，改为内容无变化时跳过。
- **续播越界钳到片尾余量**：`resolveResumePosition` 非切源且进度超过片长时钳到片尾（可能贴片尾误触发自动下一集），改为钳到片尾 98% 余量。
- **历史分组格式化增强**：`buildHistorySections` 每次重建 `SimpleDateFormat`，改为 ThreadLocal 复用；跨年日期补年份（`yyyy年M月d日`）。
- 验证：`compileDebugKotlin` + `testDebugUnitTest` 通过。

## v1.0.23 - 2026-11-19

审查修复与历史更新检查健壮性：

- **历史更新检查逐源失败隔离**：`probeLatestEpisodeCount` 单源全 baseUrl 抛错只让该源计 0，不再中止整批检查；`CancellationException` 仍原样上抛。
- **探测并发限流**：`probeLatestEpisodeCount` 内部用 `Semaphore(3)` 限制每条的源并发，避免绕过 `HISTORY_UPDATE_PARALLELISM` 一次性打满全部源。
- **整批总预算**：`checkHistoryUpdates` 增加整批 15s 兜底（`HISTORY_UPDATE_BATCH_TIMEOUT_MS`）+ 失败留日志（`TVBoxHistory`）。
- **续播兜底**：`getResumeDetail` 原在「历史源被移除/禁用」时 `require` 抛 `IllegalArgumentException` 崩溃，改为回退第一个可用源，取不到才返回 null 降级提示。

## v1.0.22 - 2026-11-18

手机版播放控件与历史列表优化：

- **手机历史页**：新增 `MobileHistoryScreen.kt` 移动端专属列表页（单列卡片、按今天/昨天/日期分组、单条删除、空态引导去首页），替代手机端复用电视网格与焦点体系的旧实现。
- **历史数据增强**：`WatchHistoryItem` 增加跨源更新检查字段（`latestEpisodeCount`/`lastUpdateCheckEpochMs`），派生 `updateHint`（「更新至 N 集」/「还有 N 集」），历史页展示更新徽标；仓储新增 `updateEpisodeCheck`/`removeHistoryItem`，删除与进度保存共用写锁避免竞态。
- **历史更新检查改用最快响应源**：新增 `MovieRepository.probeLatestEpisodeCount`，并发扇出到全部已启用源、任一源返回有效集数即采纳（先到先得），不再被「原记录源先按 id 取详情拿片名」这条阻塞链卡住——原源慢/挂时也能靠最快的可用源判定是否更新。
- **更新检查健壮性（审查修复）**：`probeLatestEpisodeCount` 逐源失败隔离——某源整条链路抛错（全 baseUrl 失败）只让该源计 0，不再中止整批；内部用 `Semaphore(3)` 限制每条的源并发，避免绕过 `HISTORY_UPDATE_PARALLELISM` 打满全部源；`checkHistoryUpdates` 增加整批 15s 总预算兜底 + 失败留日志（`TVBoxHistory`）。
- **续播健壮性（审查修复）**：`getResumeDetail` 原在「历史源被移除/禁用」时 `require` 抛 `IllegalArgumentException` 导致续播崩溃，改为与 `requireLine` 同款兜底（回退第一个可用源，取不到才返回 null 降级提示）。
- **手机播放控件**：点播页移动端返回退出统一走 `exitPlayer()` 单入口（先保存进度再返回），与硬件返回键/屏幕返回按钮保持一致。
- **历史分组跨天修复**：分组标签「今天/昨天」纳入本地自然日 key，页面跨午夜后任一重组即按新日期重新分组；分组头改用序号 key，避免跨年日期标签重复碰撞。
- **历史分组单测**：新增 `MobileHistorySectionsTest` 锁定「今天/昨天/更早」归类、同日合并、空列表与跨午夜刷新语义。
- 验证：`compileDebugKotlin` + `testDebugUnitTest` 通过。

## v1.0.21 - 2026-11-18

手机历史跨源更新提示与播放控件优化：

- **历史跨源更新提示**：历史记录新增「还有 N 集 / 更新至 N 集」徽标，依据本机保存的线路总集数与跨源检查结果，无需进详情即可发现新更新。
- **播放控件优化**：手机端播放控件交互细节完善（竖屏精简保留调试/重连档位等关键入口）。

## v1.0.20 - 2026-11-18

斗鱼房间级自适应重连、TV 焦点修复与 Go 崩溃栈落盘：

- **斗鱼房间级自适应重连**：重连策略按房间运行情况自适应，避免固定参数误伤稳定线路。
- **TV 焦点修复**：修复电视端遥控焦点移动错位。
- **Go 崩溃栈落盘**：`platform_live_go` 侧崩溃栈写入本地文件，便于现场定位续流代理异常。

## v1.0.19 - 2026-11-18

工程清理：删除已废弃的 Python 解析服务，移除从未可用的 Kotlin 兜底中继，重写 README。

### 删除
- **`platform_live_server/`（14 个文件、约 4400 行）**：Python 版解析服务。功能已由
  `platform_live_go` 完整接管（`cmd/platform-live-server` 覆盖其全部路由，另多
  `resolve-link`），且 `app/build.gradle.kts`、`settings.gradle.kts`、`.github/` 均无引用。
  同源 `douyin_sign.js` 在 `platform_live_go/platformassets/` 仍有副本。
- **Kotlin 兜底中继（约 1180 行）**：`LiveContinuityRelay`、`FlvSplicer`、`FlvTagReader`
  及对应测试。该路径 JVM 端到端测试可过，但 Android 真机必定在 250ms 内报
  `ERROR_CODE_IO_UNSPECIFIED`，从未验证可用——保留它等于把"兜底"做成"一定失败"。
  现在 `FlvContinuityProxy` 只有 Go 代理一条路径，失败时退回直连（直连只是每两分钟
  重连一次，仍可播放）。线路归一化测试拆到 `LiveLineNormalizerTest` 保留。
- 一次性脚本 `tools/_fix_settings.py`、`_fix_settings2.py`（硬编码本机绝对路径）。

### 修正的设计问题
- `tools/live_longrun_monitor.py` 原本 `subprocess` 启动已删除的
  `platform_live_server/renew_server.py`，工具会静默失效；改为自行编译并拉起
  `cmd/platform-live-server`，接口切到 `/v1/live/resolve` 与 `streams` 字段。
- **`flv_proxy.go` 真实缺陷**：回放跨度 `replaySpanMin/Max` 从不清零，跨会话无限累积，
  使"跨度达窗口 60%"恒成立，窗口一路顶到 24s 上限后不再回落，自适应退化为"永久最大
  窗口"。新增 `resetReplaySpan()`，按上游会话重置，改为单段统计。
- 删除无调用代码：`flvProxyFileHeader`、`liveHostSupported`、`showroomStreamsFromLive`、
  `sortedStable`，以及未使用的 `audioResyncDrops` 字段。
- `FlvContinuityProxy` 头注释把优先级写反（实际 Go 优先），已修正。
- `.gitignore`、`LOCAL_DEV.md`、`PlatformLiveRepository.kt` 中指向 Python 服务的残留引用。

### 文档
- README 重写为按实际代码组织：功能、遥控键位、架构（同一份 Go 源码的 AAR 与 HTTP
  两种形态）、连续播放代理（指纹去重 / 自适应窗口 / 音频回拉 / 三档互斥调参）、
  构建与 AAR 绑定、解析服务接口表、长跑监控、发布流程。原 README 的版本号停留在
  1.0.5、仍指向 Python 服务、且写着已被替换的"5 秒指纹窗口"。

### 验证
- Go：`go build ./...`、`go vet ./...`、`go test ./...` 全部通过（142 个用例）。
- Kotlin：`compileDebugKotlin` + `testDebugUnitTest` 通过；`LiveLineNormalizerTest` 9 个用例
  0 失败。
- 长跑工具对接 Go 服务实测：`ensure_service()` 返回 True，`sign()` 取到 3 条真实 CDN 线路。

## v1.0.18 - 2026-11-18

平台直播「一起看」自适应修复搬到**生产路径（Go 代理）**，并补 TV 遥控房间列表导航。

### 根因与改动
- v1.0.17 后的自适应改动只落在 Kotlin 兜底中继（`FlvSplicer`），而虎牙/斗鱼实际走
  Go 代理（`FlvContinuityProxy.start` 先返回 Go 句柄），因此对线上无效。本次把两处
  机制移植进 `platform_live_go/flv_proxy.go`：
  - **自适应回放窗口**：命中回放时按源时间轴跨度放宽指纹窗口（起始为各平台默认，
    达窗口 60% 时翻倍，封顶 24s）。固定 12s/8s 装不下更长的回吐缓冲（实测 133 帧回放）。
  - **音频回拉**：音频领先视频超过 700ms 时整体回拉，落到已交付音频之前则钳位而非丢帧。
    针对实测 1636/1960/2247ms 的音画偏移，避免逐帧丢音频造成的断续。
- **TV 遥控**：确认键打开的「节目列表」改为在按下时就消费方向键，避免可聚焦的房间
  行先执行默认焦点移动，导致选中行与焦点错位。

### 验证
- Go：`go build ./...`、`go test ./...` 全通过；新增 9 个用例覆盖扩窗、回拉、端到端
  续段音画收敛（`flv_proxy_adaptive_test.go`）。
- Kotlin：`compileDebugKotlin` + `testDebugUnitTest` 通过。
- 已重新 `gomobile bind` 产出 `app/libs/platformlive.aar`（arm64）。

## v1.0.17 - 2026-11-17

虎牙/斗鱼「一起看」断流专项：**用 10 分钟 × 6 房间实跑定位根因**，修复 5 个已确证缺陷。

### 关键实测结论（真机/真实 CDN，非推断）

- **虎牙 anti-code URL 是一次性的**：房间 11336726 的 AL 线路，第一次请求拉到
  `100667ms / 9.2MB` 后正常 EOF；**用同一个 URL 第二次请求，135ms 就返回 403**。
  这是此前「同地址快速续拉」策略在虎牙上失效的直接原因。
- **虎牙单次会话上限**实测 `120.7s`（房间 11342412，50.7MB 后被服务端正常关闭）。
- **斗鱼**两个房间可连续拉满 10 分钟（`599418ms` / `600547ms`）零重连，机理与虎牙不同。

### 修复的缺陷

- **线路修复层（新增 `LiveLineNormalizer`，纯客户端，不改 Go/AAR）**：
  - `codec` 参数**唯一化**：先删同名再写入，绝不追加。实测在已带 `codec` 的地址后
    再拼 `&codec=264`，虎牙直接返回 HTML/403（表现为「无法连接」）。
  - 虎牙 FLV 强制 `codec=264`，避免下发 HEVC 导致「有声音没画面」。
  - 按签名里的 `ctype/t` 配对应 `User-Agent/Referer/Origin`（`tars_mobile/t=103`
    必须配移动端 UA + `m.huya.com`，错配会 403 或十几秒被掐流）。
  - 候选按规范化地址去重：解析层生成的「移动端」候选与 PC 候选实际是同一路流
    （页面 antiCode 本身即 `ctype=tars_mobile`，字符串替换匹配不到），等于少一条备线。
- **连续代理**：
  - HTTP 响应头曾被写进 chunked 分帧，播放器报 `Invalid Http response` → 完全无法起播；
    改为响应头直写 socket、正文才进 chunked。
  - 中继监听地址显式绑 `127.0.0.1`：`getLoopbackAddress()` 在部分 Android 上返回 IPv6
    `::1`，播放器连 IPv4 被拒（`ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`）。
  - 虎牙地址不可复用：`reusableAddress()` 对 huya 返回 false，每次续流必须重签；
    计划内预建连接也必须用**新签名**，否则第二条连接立刻 403。
- **FLV 续接（新增 `FlvSplicer`，12s 指纹窗 + 7200 帧硬顶）**：
  - 序列头改为只比**标签体**：原先比整条标签，标签头时间戳每段不同 → 每段重发 config，
    解码器反复重建。
  - 「同轴」判定增加**回退容差**：原先只按距离判断，时间戳归零的新段可能被误判同轴，
    随后整段被单调性检查逐条丢光，表现为换段后长时间黑屏。
  - 换段到首个关键帧之间**音视频一起丢**（只丢视频会让声音领先）；
    音轨只做单调约束、不做指纹去重（AAC 静音帧内容相同，按指纹丢会误删正常音频）。

### 10 分钟 × 6 房间实跑结果（修复后）

| 房间 | 会话数 | 中位会话 | 回放帧 | 最大 A/V 偏移 | 错误 |
|---|---|---|---|---|---|
| huya:11336726 | 5 | 120624ms | 4 | 40ms | 0 |
| huya:11342412 | 5 | 120550ms | 4 | 42ms | 0 |
| huya:30590779 | 5 | 120550ms | 4 | 35ms | 0 |
| douyu:4549169 | 1 | 600547ms | 0 | 37ms | 0 |
| douyu:1487654 | 1 | 599418ms | 0 | 33ms | 0 |
| douyu:4184217 | 2+ | 300233ms | 0 | 32ms | SSL 失败（见下） |

虎牙从修复前的 **278~420 个会话 / 中位 152~168ms**（403 重连风暴）收敛到
**5 个会话 / 中位 ~120.6s**，即 10 分钟里恰好 5 次计划内续流，无 403、无重连风暴。

### 已知问题（未修复，如实记录）

- `douyu:4184217` 的第二条 CDN 候选（`*.edgesrv.com:443`）出现连续 `SSLError`，
  探针在连接失败时不会轮换候选（`renew(0)` 恒取第一条），因此重试同一坏线 149 次。
  续流侧的候选轮换逻辑待补。
- Kotlin 中继在真机上仍会在 250ms 内让播放器报 `ERROR_CODE_IO_UNSPECIFIED`
  （JVM 端到端测试通过，差异在 Android 的 HTTP 处理上）。因此**Go 代理保持为默认路径**，
  Kotlin 中继仅作兜底。

### 同版新增：一起看监控自愈 + 播放器/详情/历史 UI 改造

- **监控工具 `tools/live_longrun_monitor.py`（新增，可复用）**：签名服务探活失败即重启子进程并重试，
  单房间失败不拖垮整轮；每轮从虎牙/斗鱼「一起看」池随机抽 10 个房间并行跑 600 秒。
  同时修掉监控长期"零产出"的三个真因：读循环缺截止判断导致挂死、文件缓冲不刷盘、
  签名服务永久缓存导致把已失效 URL 当新签名（此前 278~420 会话的坏数据即由此而来）。
- **播放器调试信息移到顶部**：原压在左下角会挡住控制条与进度条，改为右上角并压到 30~34% 高度。
- **换源跟随同一集（修 bug）**：`selectPlaySource` 原写死 `selectedEpisodeIndex = 0`，
  每次换源都跳回第 1 集；改为用 `correspondingEpisodeIndex` 按编号/标题对应到同一集。
- **剧集标题去掉编号**：编号正则扩展到 `12`/`第12集`/`EP12`/`12.`/`[12]`/`12集` 等各站风格；
  新增 `displayEpisodeTitle()` 剥离前缀，纯编号标题保留编号避免出现空标题。
- **减少播放器弹层**：「线路面板 → 查看完整 URL」原要连开两层全屏浮层、返回键按两次，
  改为面板内行内展开，删除整块全屏 URL 浮层及对应 BACK 层级。
- **线路延迟副标题**：新增 `LiveLineLatency`，并发测首字节（`Range: bytes=0-2047`、3s 超时、
  并发 6、保持平台优先级顺序）；线路列表按绿≤300ms / 黄≤800ms / 红>800ms 显示，无障碍描述同步带上。
- **历史更新提示**：`WatchHistoryItem` 新增 `episodeCount` → `updateHint`（「还有 N 集」）；
  手机在观看时间后显示徽标，电视接在副标题末尾（不额外占行，避免压小海报）。
- **详情页位置记忆**：按「影片 id + 线路」记住选集滚动位置，`snapshotFlow` 实时回写，
  返回详情页优先恢复而不是被"滚到选中集"拉回去。

## v1.0.16 - 2026-11-17

斗鱼 + 虎牙「一起看」断流/重连专项修复（第二弹），参考 livepurer / pure_live 思路：

- **虎牙重连参数运行时可调**：虎牙断流机理与斗鱼不同（一次性 anti-code 签名 + CDN 约 120s
  会话上限，靠预建双连接关键帧交接），原先 6 个参数写死在 Go 常量。现改为默认值 + 可写全局，
  经 gomobile 新增 `SetHuya*`（预建提前量/标称会话/空闲读超时/短段退避 base+max/换线阈值），
  每档范围钳制；通过**使用点读取**使档位切换对**在播会话下一段立即生效**（斗鱼现有实现只影响
  新建会话）。仅影响虎牙，其它平台不变。
- **双站点档位按钮**：原「斗鱼重连调优」泛化为 `LiveTuningDebugPrefs`（按站点分档，兼容旧 key）。
  播放页控制条（竖屏保留）与「设置→播放」按当前房间站点显示对应三档按钮；虎牙三档 =
  稳健(预建20s/空闲10s/1→8s/少换线) / 默认(12s/8s/0.5→5s) / 耐心(8s/9s/2→12s/多换线)。
- **两段式卡顿误判修复**（pure_live 思路）：走代理的直播页不再"静止 4s 就重建播放器"——
  曾推进过的流静止 4s 只提示"正在重连"（StallSoft，不触发恢复），12s 才判硬卡死；新增渲染帧
  对账与缓冲 slack 判定（位置在动/缓冲充足即视为健康，忽略引擎 buffering 标志）。真卡死兜底
  不变（硬阈值 12s > Go 虎牙空闲读 8s，代理先自愈；真卡死仍触发 `recoverPlatformLiveChannel`）。
- **上游坏 FLV 标签改为软重连**：真机监控复现虎牙上游偶发 14~16MB 非法 tag 长度（正常几十 KB），
  旧实现按「硬失败」处理（600ms 等待 + 失败计数），并让 `lastError` 长时间停留在误导性的线路故障
  文本上；与半开连接叠加时会放大卡顿。现改为专用软错误：立即清空快速续拉候选、
  重新解析新签名续流，不计硬失败、不换线，并新增 `malformedTags` 统计与
  `malformedFlvTag`/`malformedTagSoftReconnect` 事件便于现场核对；预建连接遇到坏 tag 同样计入。
- **上游会话中途截断按干净 EOF 处理**：房间 2 真机数据出现 `unexpected EOF`（CDN 在一个 FLV
  tag 数据/尾部字段中途关连接）被记成硬失败，白等 600ms 且累计失败次数，实测 10s 无画面。
  现把 FLV 头、tag 数据、PreviousTagSize 三处的 `io.EOF`/`io.ErrUnexpectedEOF` 统一视为正常
  会话结束，交给 `streamLoop` 走既有的快速续拉/短段退避，不计硬失败、不换线。
- **虎牙空闲读超时压到看门狗阈值以下（关键修复）**：真机 20 分钟监控发现卡顿不是随机发生，
  而是稳定出现在**每次代理生命周期的第 3 次计划交接之后**（08:08/08:14/08:20 三次完全一致）。
  此时预备连接进入半开（HTTP 不断、但不再吐数据），代理 `upstreamSessions`/`tagsWritten` 完全冻结；
  而虎牙空闲读超时是 15s，Kotlin 硬卡顿看门狗 12s 就先重建了播放器/代理，代理永远来不及自愈。
  现把虎牙空闲超时默认改为 8s、可调范围收紧到 3~20s，三档分别 10s/8s/9s，保证代理软重连
  早于 Kotlin 硬恢复；半开连接触发 `upstreamIdleTimeout` 后走原有软重连路径，不再产生可见断流。
- **代理侧进度看门狗（最终兜底）**：修复后首轮真机复测仍出现「代理不报错、不吐数据、`lastError`
  为空、`malformedTags`/`idleTimeouts` 都为 0」的冻结——交接后底层读既不返回 EOF 也不超时，
  只能靠 Kotlin 12s 硬恢复。现新增与故障类型无关的进度看门狗：每段开始重置基准，连续 8s 没有
  任何标签写出就取消本段连接（普通段取消 HTTP context，预建段取消预备连接），强制走既有软重连。
  8s 严格小于 Kotlin 12s 硬阈值，保证代理先自愈；`progressStallReconnect` 事件写入统计便于核对。
- **丢帧 / 画面声音不同步修复**：正式复测房间 2 出现「代理持续转发 24fps 视频，播放器 10 秒只渲染
  5 帧、音频位置照常前进」的音画失步。定位到两个时间轴问题：① 虎牙归零续段仍用「两轨最大时间戳
  +1」做全局钳制，同刻的音视频帧被逐帧错开；改为只在本轨内钳到上一帧，保留上游相对偏移。
  ② 回放去重把正常重复的静音 AAC 帧当旧缓冲删除并压缩时间轴；改为「视频严格按指纹去重、
  音频按连续历史序列判定（前驱帧匹配才算回放）」，避免误删正常音频。③ 回放压缩量原先按两轨
  共用一个累计值，视频回放比音频长时会连带把音频时间戳拉回，实测 A/V 偏移一度累积到 2.1s；
  现改为按音/视频轨道分别统计丢弃时长并分别压缩。④ 续段等新关键帧的“视频黑窗”里仍继续转发音频，
  实测 `videoDroppedAwaitKey=41` 时声音已领先约 1.7s；现改为黑窗期音频同步丢弃，视频关键帧写出后
  两轨一起恢复，避免画面回来时声音跑在前面。统计新增 `lastAudioOutTs` /
  `lastVideoOutTs` / `avOutOffsetMs`，播放健康日志新增 `decoderIn`/`decoderOut`/`skippedOut`/
  `maxDropped`（当前 Media3 版本无 decoderIn/decoderOut 字段），便于现场确认 A/V 偏移与渲染状态。
  Go 单测锁定同刻音视频不被错开、静音帧不误删、
  真回放仍能全部拦截。
- **验证**：Go 单测（虎牙 setter/clamp/跨站点隔离/in-use 即时生效 + 坏 tag 软重连 + 会话截断软重连
  + 空闲超时必须小于 Kotlin 看门狗 + 进度看门狗冻结恢复）+ 全部 Kotlin 单测 + lint 通过；
  真机（斐讯 p230）斗鱼/虎牙各 3 房间 × 20 分钟监控采集 `TVBoxPlatformLive` 统计，见下方数据。

### v1.0.16 真机监控数据（斐讯 p230，最终修复版）

虎牙 3 房 × 20 分钟（`huya_v1016_final2`）：

| 房间 | 软卡顿 | 硬看门狗 | 平台恢复 | 重连 | 坏 tag | 渲染中位数/10s | 最大 A/V 偏移 | 备注 |
|---|---|---|---|---|---|---|---|---|
| room_1 (huya:11336726) | 7 | 1 | 4 | 8 | 2 | 250 帧 | 444ms（仅播放器重建瞬间） | 重建后立即回落到 26ms |
| room_2 (huya:11342412) | 1 | 0 | 0 | 6 | 2 | 240 帧 | 40ms | 1 次低渲染窗口 |
| room_3 (huya:11342412) | 2 | 0 | 0 | 6 | 1 | 240 帧 | 35ms | 日志采集中断过，手动补测 |

对照：旧版同组房间基线合计 9 次硬看门狗、17 个坏 tag 形态；修复后仅 1 次硬恢复，且
A/V 偏移从最高 2135ms 收敛到 35~444ms（唯一 444ms 出现在播放器重建瞬间，随后回落）。
`progressStallReconnect` 与 `malformedTagSoftReconnect` 均在代理层完成自愈，未触发播放器重建。

斗鱼 3 房 × 20 分钟（`douyu_v1016_final2`）：

| 房间 | 软卡顿 | 硬看门狗 | 平台恢复 | 重连 | 坏 tag | 渲染中位数/10s | 最大 A/V 偏移 | 备注 |
|---|---|---|---|---|---|---|---|---|
| room_1 (douyu:4184217) | 0 | 0 | 0 | 4 | 0 | 300 帧 | 31ms | 4 次计划内租约续期 |
| room_2 | 0 | 0 | 0 | 0 | 0 | 250 帧 | 29ms | 20 分钟零重连 |
| room_3 | 0 | 0 | 0 | 0 | 0 | 245 帧 | 34ms | 20 分钟零重连 |

合计：双站点 6 房 × 20 分钟，仅虎牙 room_1 出现 1 次硬恢复；全部房间 A/V 偏移
常态维持在 30~40ms，无低渲染窗口扩散，斗鱼三房全程无可见卡顿。

## v1.0.15 - 2026-11-16

斗鱼「一起看」重连问题专项修复与现场可调参数：

- **重连参数从硬编码改为运行时可调**：斗鱼续流的租约续期提前量、上游空闲读超时、短段退避
  基数/上限原先写死在 Go 常量里，现场无法调整。现改为「默认值 + 可写全局」，通过 gomobile
  新增 `SetDouyuLeaseRefreshLeadMs/SetDouyuIdleReadTimeoutMs/SetDouyuShortBackoffBaseMs/
  SetDouyuShortBackoffMaxMs` 暴露给 Kotlin；每档做范围钳制，非法值被忽略。仅影响斗鱼，
  虎牙/其它平台行为不变。
- **手机端新增「斗鱼重连调优」按钮**：三档策略「稳健 / 默认 / 耐心」一键循环切换，即时写回
  Go 并持久化（独立 SharedPreferences）：稳健=提前60s/空闲30s/退避3→12s，默认=45s/15s/2→8s
  （历史行为），耐心=30s/25s/4→16s。播放页控制条（竖屏也保留）与「设置→播放→斗鱼重连调优」
  均可调整，方便不同网络环境下现场定位最佳组合，无需重新发版。
- **租约边界修正**：`douyuLeaseDeadline` 的提前量改用运行时值；提前量大于租约总时长时按原语义
  回退被动路径，避免异常 deadline。
- **验证**：Go 单测（含新增调优 setter/clamp 与续期时刻跟随测试）与 Kotlin 编译/单测均通过。
  真机（斐讯 p230 / Android 7.1.2）安装调试版，对 5 个斗鱼热门房间各播放 10 分钟并采集
  `TVBoxPlatformLive` 统计：5 房间 `reconnects=0`、`upstreamSessions=1`、
  `idleTimeouts=0`、`candidateSwitches=0`，Kotlin 侧看门狗/恢复/流结束均为 0，唯一事件为进房
  初始化的 `pacerRebased`。基线在当前网络与热门房间下未复现「总是重连」，说明该问题与具体
  CDN 线路/网络环境相关；本版将关键参数改为现场可调 + 调试面板可见，便于对症调整，无需发版。

## v1.0.14 - 2026-11-16

手机搜索按源重做与 OTA 升级 CDN 动态择优（含上一版之后未发布的两组改动）：

- **手机搜索 UI 重做：按源筛选 + 按源分组**：结果改为按用户自定义源顺序分组展示，每组一个
  可折叠分组头（源名 + 结果数）；顶部新增「全部 / 各源」筛选条，默认「全部」，点选某源只看该源
  分组。底层仍搜全部源，切换筛选只改变展示视角、不重复发请求。同一部片在每个命中的源下都会显示
  （不再跨源折叠）。`MultiSourceSearchUpdate` 新增 `moviesBySource` 带出每源原始结果，TV 端仍用原
  去重扁平列表，互不影响；新增 `buildSearchSourceGroups` 分组纯函数与单测。
- **OTA 升级 CDN 改为按实测速度动态择优**：探活从 HEAD 可达性升级为 Range 下载 64KB 计时，
  排序以实测速率为主导（已测速可达 > 未测速未知 > 不可达），不再静态写死谁第一。删除失效节点
  `ghproxy.link`、`cf.ghproxy.cn`（返回 HTML）与极慢的 `ghfast.top`，新增当前最快的 `gh-proxy.org`；
  同步 `update.json`、release.yml 生成模板、README 与单测。设置页线路展示改用历史最快耗时排序。
- **修复 Elvis 警告**：`PlatformLiveScreen` 播放健康采样中多余的 Elvis 判断（`player` 已智能转换为
  非空），编译输出现已无警告。
- **验证**：`compileDebugKotlin` 与 `testDebugUnitTest` 通过（离线）；发布构建由 Actions 触发。

## v1.0.13 - 2026-11-16

手机端投屏、历史记录重设计与专项问题修复（本版聚焦手机体验，TV 端行为保持不变）：

- **修复手机端电视直播/平台直播不能投屏**：项目原本只在点播页 `PlayerScreen` 接入了投屏能力，
  两个手机直播页从未启用；且 `PlayerChrome.forOrientation` 在竖屏裁剪时会强制清掉 `cast`，
  手机竖屏连投屏按钮都看不到。现新增共享 `CastSupport.kt`（DLNA 发现/投屏/停止），两个直播页
  接入投屏按钮与设备选择对话框，竖屏裁剪保留投屏能力。平台直播投屏使用平台源地址 `stream.url`，
  不用本机续流代理地址，避免投放失败；停止投屏后本机自动恢复播放。
- **手机端历史记录重新设计**：手机端原先直接复用 TV 网格页，带 TV 焦点残留、重复的顶部提示条
  「观看记录：继续上次的线路、集数和播放进度」，空态按钮还是语义错误的「返回」。现新增
  `MobileHistoryScreen.kt` 移动端专属列表页：横向卡片（封面/标题/集数/进度/更新时间）、按
  今天/昨天/日期分组、支持单条删除、**无顶部提示**、空态按钮改为「去首页」。仓储与 ViewModel
  扩展 `removeHistory`，与进度保存共用写锁避免竞态；TV 端历史页不变。
- **修复搜索 Tab 状态丢失**：切 Tab 或点结果进详情再返回时，关键词/结果/滚动位置不再被清空，
  仅用户主动点 ✕ 时清除。
- **修复单线路频道无限换台死循环**：全为单线路频道时不再「报错→换台→再报错」无限循环，
  改走带退避门控的容错，耗尽后进入阻断重试态。
- **平台直播全屏方向失步修复**：全屏按钮改用真实屏幕方向判断，不再因本地布尔量不同步而锁反方向。
- **手机直播补齐交互一致性**：补分层返回（信息/地址面板打开时先收起而非直接退出）、
  离开页面时取消测速任务；平台直播补竖滑左半屏调亮度/右半屏调音量手势与提示，退出恢复亮度。
- **设置页清理**：移除 4 个仅 TV 生效、手机上点了无效的项（EPG 节目条数、数字选台候选行数、
  数字选台匹配上限、相关频道数量）。
- **布局细节**：首页骨架屏列数改为按屏宽与用户设置推导，消除加载完成时的列数闪跳；
  详情页无剧集空态列宽手机端改用 92dp。另清理手机导航中不可达的 `PlatformLive` 分支死代码。
- **验证**：`compileDebugKotlin` 与 `testDebugUnitTest` 通过（离线）；发布构建由 Actions 触发。

## v1.0.12 - 2026-11-13

手机端控制条改版与虎牙计划内交接残余卡顿修复（v1.0.11 之后未发布的两组改动）：

- **手机端移除「缓冲档位」按钮**：`PlayerChromeCapabilities` 不再下发 `pacerBufferMs / onCyclePacerBuffer`，
  「一起看」手机布局与普通直播手机版都不会再出现「缓冲Ns / 缓冲·关」循环按钮。电视端底部按钮行
  保留该按钮，仍可在遥控器上实时调续流缓冲档位。
- **新增手机端「调试」按钮**：作为专用能力注入，竖屏精简清空普通按钮后依然保留，与其它功能按钮
  同排同一样式。「一起看」点击后打开实时播放健康浮层（续流代理统计、重连/换线、丢帧、双轨拒绝、
  pacer 等待与重连事件，1s 刷新），面板宽度按手机竖屏从 0.62f 放宽到 0.9f；普通直播手机版点击后
  打开新的调试浮层（频道/线路/地址、缓冲时长、分辨率、解码计数、解码策略、首帧耗时与失败原因），
  横屏与竖屏播放区均可用。电视端「监控」按钮保持仅调试包可见。
- **修复虎牙计划内交接后第二条连接被级联取消**：`streamLoop` 在交接成功后 `stopPrepare()`，
  而预建 HTTP 请求原挂在同一个 context 下，刚接手的连接立刻失效。现请求只挂代理生命周期，
  等待预建/解析仍用短生命周期 context；交接返回与通道取出时提前标记「已取用」，防止 20s
  hold timeout 误关连接。
- **修复回放丢弃量重复扣减**：续段在 `spliceBase` 锁定偏移前累计的 `droppedSourceMs`
  又被后续帧扣一遍，输出时间戳被拉回上一段交付位置之前、只能靠每帧 +1ms 兜住，画面会卡住数秒。
  现记录 `droppedAtBase`，只扣基准之后的增量；斗鱼连续时间轴与通用档自适应路径不受影响。
- **修复 pacer 每段重新预填**：预填状态原本是 `consume` 局部变量，虎牙每约 2 分钟交接一次就把
  5 秒数据突发灌给播放器。现状态提升为 `flvProxy.pacer` 跨上游会话保持，预填只在开播做一次；
  交接积压旧帧落后超过 250ms 时重新对齐基准、只放行当前帧。`statsJSON` 新增 `pacerRebases`，
  事件区分 `pacerRebased` / `pacerCatchUpRebased`，便于真机确认交接点。
- **约束**：三档 tuning 参数、斗鱼租约/连续时间轴、通用档自适应路径逐字未动；本轮为 FLV 续流
  与 pacer 的通用正确性修复，不是把虎牙假设外借给其它平台。另清理电视端按钮行两处恒真条件
  与冗余安全调用，编译警告由 6 条降至 1 条（余下为无关的历史 Elvis 提示）。
- **验证**：变异测试把修复改回旧实现后分别复现 `context canceled` 与「输出时间轴只前进 1ms」；
  `go vet` 干净、`go test -count=1 ./...` 全绿（121 用例，主包覆盖率 45.6%），新增用例重复 5 次稳定；
  `assembleDebug` BUILD SUCCESSFUL，AAR 按源码指纹判定 `bindPlatformLive SKIPPED`；
  `.37` 真机 `install -r` Success、启动正常、无崩溃日志。仍待真机盯一次虎牙约 2 分钟交接点
  （`plannedHandovers` 上升时是否仍有顿挫、`pacerRebases` 是否只在交接点出现）。

## v1.0.11 - 2026-11-13

FLV 连续代理工程护栏加固、三档策略彻底分离与计划内切换（含 v1.0.10 之后未发布的三组改动）：

- **斗鱼「一起看」独立重做（不复用虎牙思路）**：从 `pure_live` 提取 `expire=300` 与同轴时间轴线索，
  新增斗鱼专属 `patchDouyuURL`（ws 短租线改写为 `expire=0`）、`douyuLeaseDeadline`（到期前主动
  计划内重解析）、`douyuContinuityOffset`（同房间两次连接共享同一媒体时间轴）。`douyu-yqk`
  使用 continuous 时间轴，不再套用虎牙的归零式 splice。
- **其它平台独立通用档 `generic-live`**：自适应 `auto` 时间轴（动态容差 `min(1000ms, lastOut/2)`）、
  独立 `generic*` 常量族，不改写 URL、不解析租约、不套虎牙全局 `controlledTs` 钳制。
  `FlvContinuityProxy` 白名单仍只放虎牙/斗鱼，通用档作为防御性回退保留，其它平台不进代理、
  也就不会误用任何一家的假设。
- **修复代理单客户端致命缺陷**：旧 `ServeHTTP` 直接覆盖 `p.client`，第二个连接（解码器切换、
  播放器重连、外部录制）会让旧连接饿死且新连接缺 AVC 序列头导致黑屏。现改为按连接代次
  「新连接接管、旧连接退出」，并缓存真实 `onMetaData` / AVC / AAC 序列头按需补发；
  FLV header flags 按实际轨道推导，支持 HEAD 与 `Accept-Ranges: none`。
- **上游 15s 空闲读超时**：参考 livepurer 的 idle deadline，每次 `Read` 前刷新截止时间，
  半开连接自动软重连（不计硬失败、不换线），避免虎牙/通用档永久阻塞；租约 timer 用完即 `Stop`。
- **修正 pacer 目标缓冲语义**：旧实现只是给整条流加 5 秒直播延迟，并不会增加播放器 `bufferedMs`，
  这正是「代理蓄流 5s、播放器只有 1.5–2.8s」的根因。现改为「首段预填窗口内按上游到达速度
  立即转发，窗口之后实时匀速」，缓冲调试按钮才真正改变播放器侧缓冲；目标缓冲 per-proxy 化，
  调整会写回所有在播实例并在下一帧重对齐，不再出现全局 atomic 造成的瞬时灌入或长等待。
- **虎牙计划内预建双连接 + 关键帧切换**：提前 12s 预解析并预建第二条上游连接、缓冲到首个关键帧，
  当前段在自己的关键帧处交接，消除 EOF 后解析/握手空窗（对标 PureLive `FlvSplicer`）。
  刻意不按上一段时长学习，避免 125s→113s→101s 的正反馈；斗鱼租约与通用档 `lead=0`，
  三档仍互不借用。新增 `prepareReady`/`plannedHandover` 等统计字段便于真机确认。
- **写入与时间戳原子性**：`writeTag` 由 3 次 `Write` + `Flush` 合并为单次 `Write`；
  `acceptTs` 拆成 `validateTs` + `commitTs`，写成功才推进时间轴，避免写失败留下时间轴空洞。
- **Kotlin 超时对齐**：本地代理 `readTimeout` 20s→60s，看门狗首帧 12s→20s、stall 4s→15s，
  避免代理静默续流被误判卡死而重建播放器，抵消「不重新 prepare」的设计目标。
- **AAR 重绑守卫修复**：旧 `onlyIf { !platformLiveAar.exists() }` 导致 AAR 存在时改 Go 代码
  也不会重绑、打进旧 `.so`。现按 `platform_live_go/**` 内容 SHA-256 指纹判定，
  指纹落 `app/libs/platformlive.fingerprint`（CI 两处 cache path 同步），
  strip 原地改写不再破坏 up-to-date 判定。
- **工程清理**：移除 `handlers.go` 的 UTF-8 BOM（此前使 server 包 `go test -cover` 失败）；
  更新 `FLV_CONTINUITY_VALIDATION.md` 两处过时说明；修正测试夹具把普通音频帧误写成 AAC 序列头。
- 验证：`go vet` 干净、`go test -count=1 -cover ./...` 全绿（118 用例，覆盖率 43.1%→45.5%）、
  新增 10 个用例重复 5 次稳定；`assembleDebug` BUILD SUCCESSFUL 并自动触发 AAR 重绑；
  `.so` 内含 `prepareReady`/`plannedHandover`/`upstreamIdleTimeout`/`clientTakeover`/`pacerTargetRebased`；
  指纹守卫两方向验证（源码变→重绑、未变→SKIPPED）；真机 192.168.1.37 安装启动无崩溃。
  未覆盖：`-race` 因本机缺 gcc 未运行；adb over TCP 掉线，未做房间内长时监控。

## v1.0.10 - 2026-11-13

斗鱼「一起看」重连策略与虎牙正式分道：

- **斗鱼 CDN 稳定，不再走虎牙的激进重连逻辑**：重连策略从全局常量改为按站点分档
  （`flvSiteTuning` 新增 `maxFastReconnectStreak`/`shortSessionMs`/`maxShortStreak`/
  `shortBackoffBase`/`shortBackoffMax`，`streamLoop` 全部改为读各站配置）。
  - 斗鱼 `douyu-yqk`：EOF 后最多同地址续拉 1 次，随后一律重新解析拿新签名
    （斗鱼签名按会话发放）；短段（<4s）耐心退避 2s→8s；**永不因短段自动换线**，
    信任当前 CDN 线路，真正坏掉的线路由硬失败（HTTP 错误）路径兜底换线。
  - 虎牙 `huya-yqk` / 默认档：逐字保留历史策略（续拉 ×3、短段 <5s、退避 500ms→5s、
    连续 4 次短段换线），已有实测结论不回退。
- **修复退避移位溢出隐患**：斗鱼不换线时短段计数会持续增长，`1<<(n-1)` 移位超过
  63 位会溢出为负导致退避失效，已加封顶。
- **监控可观测性**：`statsJSON` 新增 `fastReconnectMax`/`shortSessionMs`/
  `shortStreakMax`/`shortBackoffMs`，真机监控可直接确认两个平台各走各的策略。
- 验证：Go 全套测试通过（含新增 `TestDouyuReconnectPolicyCalmerThanHuya`，
  断言斗鱼策略必须比虎牙更克制）；真机 192.168.1.37 斗鱼房间实测
  `tuning:"douyu-yqk"` 生效、播放稳定。



## v1.0.9 - 2026-11-12

直播「一起看」续流稳定性、播放器缓冲调试、OTA CDN 与交互优化：

- **斗鱼 / 虎牙「一起看」续流逻辑正式分档**：此前 `flv_proxy` 的关键参数（回放去重窗口、去重保护帧数、splice 步长、pacer 上限）是一套全局常量，实际是按虎牙「一起看」的回放形态调出来的，斗鱼「一起看」被迫共用同一套。
  现在新增按平台分档的 `flvSiteTuning`：`huya` 档位**逐字保留历史常量**（不回退已有实测结论），`douyu` 档位针对其更短、更稳的回放缓冲把指纹去重窗口从 12s 收紧到 8s（更快遗忘陈旧指纹、减少误伤新帧、降内存），其余安全参数保持一致；未知平台回退到与历史默认相等的保护档。代理按 `site` 装载对应档位，并在 `statsJSON` 暴露 `site`/`tuning` 字段，便于真机监控确认生效（如 `tuning:"douyu-yqk"`）。
- **OTA 升级「先探活再优选」**：此前 CDN 排序只依赖历史健康度（失败计数），从未真正检查线路当下是否可达，`buildCdnProbePlan` 探活计划一直未被接线。
  现在 `rankOtaCdnCandidates` 增加 `availability` 参数（不可达线路大幅降权），并在 `checkForUpdate`/`downloadUpdate` 的真实取数路径前先用 `probeCdnAvailability` 对前若干候选做轻量 HEAD 探活（短连接/读取超时、整体超时保护、异常安全降级为空→回退纯健康度排序，绝不因探活失败误杀可用线路）。设置页状态展示保持不联网。
- **OTA CDN 候选扩容**：实测探针确认 `ghfast.top` 主源当时不可达后，新增两条实测可用镜像 `ghproxy.link`、`cf.ghproxy.cn`（同时进入 APK 代理列表与清单源列表），探活计划覆盖数 3→5；发布工作流 `release.yml` 的 `apkMirrors` 同步加入这两条镜像。
- **修复上游重连风暴（真机复现根因）**：旧版上游 EOF 后零退避、且不计失败的立即重连，坏线路被高速反复重连（真机 3 分钟 48 次 reconnects、解码丢帧 0→119）。
  现在会话时长 <5s 视为短段，连续短段按 500ms·2^n（上限 5s）指数退避；连续 4 次短段自动切换下一条 CDN 线路（`短段频发已切换线路`）。真机复测：重连风暴彻底消除，`reconnects=0`、解码丢帧 `dropped=0` 全程保持。
- **pacer 目标缓冲 5s**：pacer 故意比实时慢约 5s 推送，让下游始终保有约 5s 已接收数据抗上游抖动；单帧等待上限 2s→6s，仅用于长空窗后追帧时重置基准。真机实测播放缓冲稳定、无饥饿。
- **新增「缓冲」调试按钮（电视端 + 手机端）**：pacer 目标缓冲改为运行时可调（Go 导出 `setPacerTargetBufferMs`/`getPacerTargetBufferMs`），播放器按钮行新增循环按钮「缓冲 5s → 3s → 1s → 0(关) → 8s → 5s」，选择持久化到本地、App 启动自动恢复，手机横竖屏均可调，方便用户按网络状况自行调试。
- **播放器交互调整**：确认键不再弹出线路切换浮层，改为打开与电视直播一致的「节目列表」（带房间封面，列出当前分类全部房间）；线路切换改为按钮触发；弹幕/监控按钮并入播放器统一按钮行（与其它按钮同排同样式，移除右上角悬浮组）。
- **修复搜索页状态残留**：搜索完成后跳转其他页面再返回，搜索词未正确清除的问题（`savedQuery`/输入框值改为 `rememberSaveable` + 单向同步）。
- 验证：Go `build`/`vet`/`test` 全绿（含分档、退避、pacer setter 新用例）；Kotlin 单测全绿；真机 192.168.1.37 实测重连风暴消除、缓冲稳定。
## v1.0.8 - 2026-11-12

直播续流与弹幕流畅度修复（针对 192.168.1.37 上「一起看」掉帧）：

- **修复代理把音视频两轨混在同一条时间轴上比较**：旧版用单一全局 `lastTs` 判断时间戳回退，
  而 FLV 的音/视频时间戳本来就是交错的，落后几十毫秒的那一轨会被整帧丢掉。
  现在音/视频各维护一条输出时间轴，只在同轨内部拒绝回退；`spliceBase` 改以两轨最大值
  为锚点。新增 `tsRejectedVideo/tsRejectedAudio` 计数便于现场确认。
- **新增 pacer 平滑输出**：上游 HTTP-FLV 常以突发方式一次送来数秒数据，旧版立即全量灌给
  播放器，容易出现快进/跳帧感。现在按输出媒体时间对齐墙钟发送，时间戳跳变超过 2s
  自动重置基准而不空等；`TVBOX_LIVE_PROXY_NO_PACER=1` 可关闭（离线测试用）。
  新增 `pacerWaitMs` 计数。
- **弹幕层降低低端设备绘制负担**：同屏上限 60→24 条；文字阴影去掉模糊
  （`blurRadius 4f → 0f` 偏移描边），避免几十条弹幕每帧走 MaskFilter 模糊。
- **补齐打包前 assets 校验**：`verifyRequiredAssets` 在 `preBuild` 检查
  `dy_abogus.js` / `platform_live_catalog.json`，缺文件直接构建失败。
  上一版本机产物因安全软件静默删掉源文件而漏打包抖音签名脚本，导致平台直播初始化失败。
- 验证：Go `build`/`vet`/`test` 全绿（含虎牙回放形态、会话中途回放等回归用例）；
  Kotlin 单测全绿；真机 192.168.1.37 虎牙「一起看」6 分钟 4 个上游会话 / 3 次续流，
  `tsRejected*=0`、`videoDroppedReplay=0`、`pacerWaitMs` 持续增长，解码丢帧仅 5 帧。

## v1.0.7 - 2026-11-11

手机版专项修复（错误提示不可见 / 搜索页双层头部 / 选集不定位 / 状态丢失等）：

- **修复手机版「错误提示完全看不见」**：`ErrorState` / `EmptyState` / `LoadingState` 的文字直接用了 `LocalContentColor`（Compose 默认是黑色）或 `colorScheme.onSurface*`，在没有 `Surface` 包裹的深色页面上（如手机搜索页）渲染成黑底黑字——用户只看到一个「重试」按钮，看不到任何失败原因。现在统一显式使用 `TvColors.TextPrimary/TextSecondary`。
- **修复手机搜索页叠了两层头部**：公共顶栏（含一个点了没反应的假搜索框）与页内真实搜索框同时渲染，白占约 120dp 且键盘一弹就顶掉结果区。现在搜索页不再渲染公共顶栏。
- **修复手机搜索输入被反复打断**：输入框 `remember(state.searchQuery)` 作 key，每敲一个字符 key 变化就重建 `TextFieldValue`，拼音组合区被反复清空、光标永远跳末尾。改为空 key + 单向同步；同时输入过程不再回写 `searchQuery`（该值语义改为「已提交的搜索词」），避免一边打字一边把结果列表滚回顶部。
- **手机搜索补「✕ 清空」与提交后收键盘**：此前改关键词只能长按全选删除；提交后 IME 常驻把结果压掉大半屏。
- **修复播放器「选集」永远从第 1 集开始**：`LazyRow` 没有状态也不定位，百集剧要横滑几十次才能找到正在看的集。现在打开面板即滚动到当前集（左侧留两格上下文）。
- **修复手机底部导航多出一条黑色空条**：`NavigationBar` 外层又加了一次 `windowInsetsPadding(navigationBars)`，与 Material3 自带的避让叠加，多出的高度没有 `containerColor` 显黑。改为只通过 `windowInsets` 参数避让一次。
- **修复源管理/直播源管理/视频源管理/历史页底部按钮被系统导航栏压住**：这几页只吸了 `statusBars`，底部那颗「返回」贴屏幕最底，三键导航机型被压住、手势机型落入上滑热区。改为 `systemBars`。
- **手机历史页去掉多余的「返回」**：它是底部 Tab 的一级页面，没有"返回上一页"语义，误点会把用户莫名送回首页。
- **手机直播筛选状态与滚动位置不再丢**：`remember` 改为 `rememberSaveable`（含 Saver）+ `rememberLazyListState`，切到「首页」再切回来不再把关键词/分组/只看收藏全部归零。
- **手机直播相关频道点击卡顿**：`channels.indexOf(related)` 在 item 内做 O(n) 深比较（`LiveChannel` 是 data class），上千频道时滚动必掉帧；改为预建索引表，O(1) 查询。
- **平台直播手机页补「‹ 返回」并收敛悬浮开关**：标题滚出后整页只剩网格、没有任何返回入口；「弹幕·开 / 调试监控」改为仅在控制条可见时显示、下移到顶栏下方（不再和右上角「全屏」抢点击），且「调试监控」只在 Debug 包出现。
- **手机首页空态补刷新**：分类被全部屏蔽或源无数据时，此前只剩一行「共 0 部」加一片空白，没有任何可点操作；现在给出说明 + 刷新按钮。
- 弹幕开关改 `rememberSaveable`，重组/切后台不再被重置为「开」。
- 真机验证（192.168.1.37 模拟 1080×1920 竖屏）：搜索页单层头部、输入与 ✕ 清空正常、错误提示可见、历史页无返回按钮、底部导航无黑条、首页连续下滑可加载完全部 208 部并出现「已经到底了」。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.6 - 2026-11-11

数量参数按大屏体验重新调优 + 搜索并发拉满 + 修复首页「加载更多」被裁切卡死 + 斗鱼弹幕修复：

- **修复「首页滑到底加载不出更多」的残留根因**：桌面 `MovieGrid` 与手机 `MobileHomeFeed` 在豆瓣热播模式下都做了 `doubanHotMovies.take(homeHotContentCount)`，并把 `hotCapReached`（已显示条数 ≥ 设置值）当作加载更多的开关——一旦首屏铺满设置条数，既不再显示「加载更多」按钮、也不再触发滚动自动加载，看起来就是「下滑没反应」。现在该值只作为**首屏展示条数**，用户触发过一次「加载更多」（`page > 1`）后自动解除上限，列表随已加载内容持续增长。
- **数量类参数默认值按 1080p 电视 / 现代手机的实测体验重新调优**（设置里仍可逐项改小）：继续观看 6→8、EPG 节目单行数 4→5、数字换台匹配行数 6→8、数字换台搜索上限 50→100、相关频道 12→16、搜索热词 18→24、搜索联想 3→6、首页热播首屏 20→30、豆瓣分页 20→30、豆瓣回退线路 6→8、历史保留 100→200。
- **多源搜索并发默认拉满到 12（等于上限）**：此前默认 6，尾源要排队两轮才轮到；现一次扇出全部已启用线路，最大程度避免「多个源只搜到 1~2 个内容」。
- **修复斗鱼弹幕永远不显示**：`DouyuDanmakuClient` 用 `dms`（历史弹幕时间轴，现网 `chatmsg` 根本不带该字段）判空过滤，导致每条弹幕都被丢弃——连接、进房、收帧全部正常，画面上却一条没有。已删除该过滤，多消息切分由错误的 `split("//")` 改为按 `\u0000`，并补前 5 条 chatmsg 的日志便于现场确认。
- 真机验证（192.168.1.37 / p230 / Android 7.1.2）：斗鱼「一起看」房间连续播放 **420 秒**，`dropped=0`、`bufferedMs` 稳定 3.4s、`reconnects=0`、`segGap=0`、`segReset=false`、无重复帧；弹幕日志与画面渲染均正常。
- 验证：`testDebugUnitTest` + `assembleRelease` BUILD SUCCESSFUL。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.5 - 2026-11-11

直播播放器诊断日志 + 画面比例修复 + 搜索并发修复 + 更多显示设置：

- **直播平台播放器增加调控日志（监控虎牙/斗鱼问题）**：新增每 10 秒播放健康采样（分辨率、解码帧/丢弃帧、缓冲时长、当前线路、连续代理统计），单独记录「视频尺寸变化」（虎牙/斗鱼重连换流的常见征兆）与「画面比例切换」；`PlayerSurface` 每次应用画面比例都打印生效模式与比例框，便于确认「画面比例设置」确实生效。
- **修复画面比例设置无效**：固定比例档位（16:9 / 4:3 / 1:1 / 21:9 / 9:16）原先误用 `RESIZE_MODE_FILL`，会把非同比例源拉伸变形、且在 16:9 源上看起来「没变」；现改为在目标比例框内用 `FIT` 保持视频原始比例（居中留黑边），四种比例档位终于真正生效且互不混淆。该修复同时覆盖电视直播、手机直播与点播四个播放页（共用 `PlayerSurface`）。
- **修复多源搜索并发只返回 1~2 个源内容**：搜索改为覆盖**全部已启用线路**（不再剔除冷却中的线路，冷却只服务于播放自动换线）；统一 6 秒超时预算（去掉按权重递减到 600ms 的饥饿分配），默认并发数由 3 提升到 6（上限 12）；搜索失败不再计入冷却，避免尾源被临时超时踢出后又进冷却、后续搜索再也搜不到它——这正是「多个源只搜到 1~2 个内容」的根因；并新增每源与汇总日志便于排查。
- **设置新增更多显示项**：新增「首页海报数量」「直播海报数量」（默认 36，可选「不限制」~ 120 / 200，参数可自由最大化），贯穿数据层、手机与电视设置 UI、以及首页与平台直播网格的实际渲染；同时把「多源搜索并发数」上限放宽到 12、默认 6。
- 验证：`go build ./...` / `go vet ./` / `go test -count=1 ./...` 全绿；`testDebugUnitTest` + `assembleDebug` BUILD SUCCESSFUL；新 APK 已安装至 192.168.1.45 真机验证。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.4 - 2026-11-11

虎牙 / 斗鱼连续代理续流修复 + 手机设置页文字遮挡修复：

- **修复虎牙续流重复画面 1~2 秒（根因不是时间戳断层）**：代理输出时间轴由 `spliceBase` / `acceptTs` 保证严格单调，用时间戳测不出重复；真正原因是 CDN 重连时带回上一段末尾的旧缓冲，旧 `skipReplay` 用「偏移后的时间戳」与「偏移前的时间戳」比较导致条件永不成立，且回放段自带的关键帧会误解除「等待关键帧」。现改为按 `tagType + data` 做 FNV-1a 帧指纹去重，AVC 序列头用受控时间戳转发、只等「没见过的关键帧」。模拟流检测从「30 帧 / 957ms 重复」降为「0 帧 / 0ms」。
- **按「虎牙·一起看」入口做真实 CDN 复核并二次加固**：用户反馈该入口更贴近实际使用场景，复核发现第一轮修复在真实流上仍输出 **153 帧 / 6.08 秒**重复（模拟用例的 1.5 秒回放覆盖不到）。三个叠加原因：① `dropReplay` 一遇到「全新关键帧」就解除去重，而真实 CDN 是「先给新关键帧、再跟 6 秒旧缓冲」；② 5 秒指纹窗口短于 6.08 秒回放；③ 丢弃回放后未补偿源时间轴，会撕出 6 秒时间戳空洞。修复：拆出独立的 `guardActive` 去重保护期（连续 120 帧无命中才解除，1200 帧硬上限）、窗口放宽到 12 秒、累加 `droppedSourceMs` 让新内容紧接上一帧输出并做严格不回退兜底（仅续段，避免把首帧 0 抬成 1）。真实流 200 秒复核：`reconnects=1`、`lastSessionMs=120574`、`lastError=""`、**0 重复帧 / 0ms**，`TVBOX_LIVE_ASSERT=1` PASS。
- **第三轮：去重贯穿整个续段 + 快速续拉空转保护**：把最终代码再复核时，CDN 侧转为短会话重连风暴（200 秒 51 次会话、`lastSessionMs=82`），测出 **330 帧 / 5.16 秒**重复 —— 回放不只发生在续段开头，会话中途也会零散重发旧缓冲。现改为 `guardActive` 在整个续段内持续做指纹检查（硬上限 7200 帧），并给同地址快速续拉加连续 3 次上限与失败退避（`flvProxyMaxFastReconnectStreak`）。新增 `TestFlvProxyReplayMidSession` 回归（150 个全新帧之后插入 60 帧旧缓冲，断言 0 重复）。最终真实流 200 秒 **0 重复帧 / 0ms**、`TVBOX_LIVE_ASSERT=1` PASS；真机在「一起看」房间跨 120.5 秒关流播放 170 秒，`reconnects=1`、`lastError=""`、**0 次看门狗 Stalled / 0 次播放器重建**。
- **修复斗鱼断流重连感**：正常 EOF 且本段有数据输出时，复用同一地址快速续拉，跳过斗鱼重新拉签名 JS + goja 执行 + 逐 CDN 取流；快速续拉 403 / 签名过期时回退重新解析，且不计入硬失败、不误切候选线路。
- **新增三个检测程序**：`flv_proxy_replay_detect_test.go`（真实 `newFlvProxy` + httptest，含 1.5 秒回放检测与 `TestFlvProxyReplayAfterFreshKeyframe`「新关键帧 + 6 秒旧缓冲」真实形态回归，`TVBOX_REPLAY_ASSERT=1` 作为守卫）、`flv_proxy_live_test.go`（可选联网，连真实平台 CDN 录制 200 秒按帧指纹复核，默认跳过不影响 CI）。离线单文件诊断器 `web/flv_replay_analyzer.html` 同步保留在本地。完整根因、检测口径、实测数据与真机记录见 `platform_live_go/FLV_CONTINUITY_VALIDATION.md`。
- **AAR 重绑定**：`app/libs/platformlive.aar` 已用修复后的 Go 代码重新 `gomobile bind` 生成（新 `.so` 内含 `rememberFrame` / `isReplayedFrame` / `flvFrameFingerprint` / `controlledTs`）。此前 `bindPlatformLive` 只在 AAR 不存在时执行、旧 AAR 被持续复用，导致「改了 Go 但真机还是旧代码」；`gomobile init` 需设置 `GOPROXY=https://goproxy.cn,direct`。详见 `platform_live_go/FLV_CONTINUITY_VALIDATION.md`。
- **修复 IPTV 保存直播源后出现遮挡层且无法退出**：保存/清空后主动收起软键盘并清除焦点；三个源管理页由 `safeDrawing` 改为显式 `WindowInsets.statusBars`，页内接管系统返回键并补底部「返回设置」兜底按钮。
- **修复手机设置页字体被遮挡 / 无法显示**：`SettingsRow` 改为「标题与说明占满整行自然换行 + 选项组独占下一整行」，取消标题/副标题/chip 的强制单行省略（共 19 个选项行）；`ChoiceChips` 提亮未选中项文字、放大字号与触摸目标；分类卡副标题、配置摘要值、跳过秒数行、底部版本信息一并取消裁切或提亮；`SettingsActionButton` 长文案不再被截成前半截；视频源管理页的源地址由 `labelSmall` 单行改为 `bodySmall` 两行。真机在正常字号与「超大」字号下均复核通过。
- 验证：`go build ./...` / `go vet ./` / `go test -count=1 ./...` 全绿；`testDebugUnitTest` + `assembleDebug` BUILD SUCCESSFUL；新 AAR 已打入 `app-debug.apk` 并在 192.168.1.45 真机安装验证。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.3 - 2026-11-10

历史内容清理 + 本地残留整理（无功能改动）：

- **CHANGELOG 只保留 1.0 起点之后**：移除 66 个 1.0 之前的版本小节（v1.3.61 回溯至 v1.0.0-2026-06-06），其中大量条目存在 UTF-8 乱码；文件由 348 行精简至 24 行。
- **README 去掉旧版本引用**：`update.json` 示例改用 1.0.x 真实值（versionCode/versionName/apkUrl/`apkSha256`/`apkSize`），发布流程示例的 `v1.3.27` 改为 `v1.0.3`，OTA 兼容说明改为「1.0.0 及之后版本可直接升级」。
- **移除 AI 能力下线后的遗留配置**：`app/build.gradle.kts` 删除 `TVBOX_AI_API_KEY` 读取与 `BuildConfig.AI_API_KEY` 注入，以及随之失效、已无调用点的 `toBuildConfigString()`。v1.0.0 起已不含任何 AI / 智能推荐能力，这些字段是空壳。
- **单测版本号归一**：`AppUpdateManifestTest`、`OtaCdnTest`、`BatchStateTest`、`PlaybackParserTest` 中 1.2.0 / 1.3.5x 的用例数据改为 1.0.x，并替换掉指向已删除 Release 的 URL。
- **本地残留清理**：删除根目录第 62–69 轮遗留的 28 个一次性临时文件（构建日志、提交信息草稿、CI 运行记录、`verify62.ps1` 等脚本）；`.gitignore` 补 `.workbuddy/` 与 `platform_live_go/flv_proxy_diag_test.go`（本地联网诊断测试，与已忽略的 `zz_debug_test.go` 同类）。
- 验证：`testDebugUnitTest` + `assembleDebug` BUILD SUCCESSFUL，76 个测试类 / 495 例全绿（0 失败 0 错误 0 跳过）。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.2 - 2026-11-10

OTA 更新下载弱网兜底 + 仓库过程文档清洗：

- **更新清单单源超时**：`AppUpdateRepository.checkForUpdate` 给每个清单源加 10 秒整体 `withTimeout`，慢 CDN 快速失败并切下一条，启动检查不再被单个挂起连接长时间拖住；超时按线路失败记账并降权。
- **下载假死快速失败**：新增 domain 纯函数 `isOtaDownloadStalled`（阈值 `DEFAULT_OTA_DOWNLOAD_STALL_TIMEOUT_MS` = 90 秒），已收字节持续无变化即判定线路假死、切换下一条线路，不再干等 15 分钟整体截止；0 字节长期 PENDING/RUNNING 的任务同样被截断。系统 `DownloadManager` 与应用内下载服务两条路径都接入。
- **用户可取消下载**：新增 `AppUpdateRepository.cancelDownload`（终止系统下载任务、清理各线路半成品与持久化任务记录）与 `UpdateDownloadService` 的 `ACTION_CANCEL` 分支；`TvBoxViewModel.cancelUpdateDownload` / `dismissUpdateCard` 配合 `UpdateUiState.cardDismissed`，悬浮卡片下载中 X 即取消、失败态 X 只关卡片不打断返回导航。
- **弱网提示**：进度停在 0/未知超过 10 秒时卡片提示「网络较慢，长时间无进展，可取消后重试」，此时返回键映射为取消下载；正常推进时不拦截返回键。
- **失败归类**：`summarizeOtaCdnFailures` 增加「下载长时间无进展」归类，多线路失败汇总不再一律报超时。
- **仓库过程文档清洗**：`.docs/`、`docs/`、`plan/` 下的代码审查、缺陷修复报告、改造台账与方案计划全部移出版本库（本地保留），`.gitignore` 补 `docs/`、`.docs/`、`plan/` 规则；仓库文档只保留 `README.md`、`CHANGELOG.md`、`platform_live_server/*.md`，README 增加「仓库文档约定」并去掉失效的文档/图片引用。
- **历史内容清理（1.0 之前）**：CHANGELOG 只保留 `1.0.x` 小节，移除 66 个 1.0 之前的版本记录；README 的 `update.json` 示例与发布示例改用当前版本；构建脚本移除 AI 能力下线后遗留的 `TVBOX_AI_API_KEY` / `BuildConfig.AI_API_KEY` 与随之失效的 `toBuildConfigString`；单测与注释中的旧版本号改为 1.0.x 或中性表述。
- 不含任何 AI / 智能推荐 / 大模型能力。

## v1.0.0 - 2026-11-10（全新版本起点，应用更名为「聚合视频」）

紧急修复启动崩溃 + 品牌更名为聚合视频：

- **修复启动崩溃（根因不在删除 Hero，Hero 删除本身干净无残留）**：给 `MediaCard` 窄卡文字区加固定高度时，对 typography 的 `lineHeight` 直接 `toDp()`；而自定义 `TvTypography` 只设置了 `fontSize` 未设 `lineHeight`（M3 Typography 具名参数是整体替换，不是合并默认值），`lineHeight` 为 `Unspecified`，`TextUnit.toDp()` 对非 Sp 类型直接抛 `IllegalStateException`——手机首页渲染第一张窄卡即崩溃，表现为「APK 无法启动」。单测不渲染 Compose 故未拦截。
  - `Theme.kt`：全部 13 个 typography 样式显式补齐 `lineHeight`（保守 ~1.15-1.25 倍字号），字号缩放 `scaled()` 同步缩放 lineHeight。
  - `Common.kt`：新增 `effectiveLineHeight()` 防御回退（lineHeight 未指定时按字号 ×1.25 推导），保证进入 `toDp()` 的永远是合法 Sp。
- **更名为「聚合视频」**：启动器名称（`app_name`）、手机/TV 设置「关于」页应用名、OTA 更新通知标题、远程管理页标题、GitHub Release 名称与描述、Release APK 文件名（`juhe-video-v*.apk`）、README 全部更名。包名 `com.tvbox.app` 与数据结构不变，老版本可直接 OTA 升级（`versionCode=20000`）。
- 版本号重置为全新起点 `1.0.0`（versionCode 20000），删除此前全部历史 tag 与 Release。
- 不含任何 AI / 智能推荐 / 大模型能力。
