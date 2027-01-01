## v1.0.155

**你会感觉到**：

- 手机版电视直播全屏 / 竖屏控制栏新增「频道管理」入口：打开后可切换分组、只看收藏、浏览全部频道，点击换台并用星标管理收藏，不再只能靠上一台 / 下一台顺序切台。

### 改进

- 手机电视直播频道管理（`MobileLiveScreen` / `PlayerChrome`）：新增 `MobileLiveChannelPanel` 浮层，支持分组筛选、只看收藏、当前频道高亮与打开时自动定位；控制栏新增 `channelList` 能力与「频道管理」按钮，横屏全屏与竖屏均可打开；与线路 / 订阅 / 节目单浮层互斥，返回键逐层关闭。
- 文档（`README`）：补充手机电视直播频道管理说明。

### 检查

- 由 GitHub Actions 发布流水线执行 `:app:testDebugUnitTest`、`:app:lintDebug`、`:app:assembleRelease` 与静态门禁。
