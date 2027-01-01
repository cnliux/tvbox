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
