# 聚合视频 · 本地开发指南（入库版）

> 本文件是**公开版**：只写可复制到任何机器上的命令。你的设备 IP、签名密钥路径、
> `local.properties` 等本机信息请放在 `LOCAL_DEV.local.md`（已 gitignore）。
>
> 新人动线：`just doctor` → 按提示补齐 → `just test` → `just smoke`。
> `doctor` 最后一行一定会给出「还差几步、预计几分钟」，不会把你丢在「然后你去查文档」。

---

## 0. 环境矩阵与「预计 4 分钟」

| 组件 | 版本 | 备注 |
| --- | --- | --- |
| JDK | 17（Temurin / Oracle 均可） | Gradle 9.x 要求 17+ |
| Android SDK | compileSdk 36、build-tools 任意近期版 | `ANDROID_HOME` 或 `local.properties` 的 `sdk.dir` |

检查命令：

```bash
./tools/doctor.sh          # Linux / macOS / Git Bash
powershell -ExecutionPolicy Bypass -File tools/doctor.ps1   # Windows
```

`doctor` 会打印每条缺失项的**可复制修复命令**，并给出「还差 N 步，预计 M 分钟」。

---

## 1. 构建快路径（T8-48，置顶）

**改一行 Compose 不要 assemble。** 本仓是单包多端（`DeviceMode` 运行时切换），没有
`TvDebug` / `MobileDebug` flavor，命令里的 `Debug` 就是唯一 UI 变体。

| 场景 | 命令 | 大致耗时 |
| --- | --- | --- |
| 只改 Compose UI | `./gradlew :app:compileDebugKotlin` + Compose Hot Reload | <10s |
| 只改 domain/data 纯 Kotlin | `./gradlew :app:testDebugUnitTest --tests "*EpKey*"` | ~20s |
| 要看真机 UI | `./gradlew installDebug` + `adb shell am start -n com.tvbox.app/.MainActivity` | ~70s |
| 改了资源/清单 | 才需要全量 `./gradlew assembleDebug` | ~180s |

本地 accelerator（**不入库**，copy 成 `gradle-local.properties` 或写进本机 `gradle.properties`）：

```properties
org.gradle.caching=true
org.gradle.parallel=true
org.gradle.jvmargs=-Xmx3g -XX:+UseParallelGC
kotlin.incremental.useClasspathSnapshot=true
android.enableGradleWorkers=true
# ⚠️ 别开 android.nonTransitiveRClass=false 之类的老技巧，会和 R8 full mode 打架
```

`tools/watch.sh` 可在 `.kt` 变更时增量编译 + 安装 + 拉起上次的 Activity（电视端抬头即见）。

---

## 2. 三条最常用的完整构建命令

```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --console=plain  # 日常门禁
./gradlew assembleDebug --console=plain                                  # 出包
```

平台直播已改为纯 Kotlin（`app/src/main/java/com/tvbox/app/platformlive`），
没有 AAR、没有 Go 绑定步骤，也不需要 NDK。

---

## 3. 平台直播排错表

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| 平台直播列表只剩虎牙/斗鱼 | 其余站点尚未迁移到 Kotlin 适配器 | 在 `PlSites` 注册新适配器后重新构建 |
| 虎牙起播 403 或十几秒断流 | anti-code 的 ctype/t 与请求头 UA/Referer 错配 | 检查 `LiveLineNormalizer.headersFor` 与 `PlSigning.buildHuyaAntiCode` |
| 斗鱼取流报「加密参数不完整」 | `getEncryption` 返回结构变化 | 对照 `PlDouyuSite.ensureEncKey` 的字段校验 |
| 斗鱼 403 且无 API 错误 | 签名 did 与 Cookie 的 did 不一致 | 同一次解析内 `deviceId` 必须复用 |
| 必备 assets 校验失败：dy_abogus.js | 安全软件删了 assets | 从版本库恢复 `app/src/main/assets/dy_abogus.js` |

## 4. 只跑单测 / 只跑一个测试类

```bash
./gradlew :app:testDebugUnitTest --tests "com.tvbox.app.data.network.RetryArbiterTest"
./gradlew :app:testDebugUnitTest --tests "com.tvbox.app.domain.*" --console=plain
```

JVM 单测里 `android.util.Log` 等框架方法返回默认值（`isReturnDefaultValues = true`），
不要依赖它们的真实行为。

---

## 5. 造一个假源做本地联调

`tools/mock_site.py`（若尚未入库，用任意 30 行 HTTP server 即可）监听 `8899`，
可吐正常 TVBox JSON，也可吐畸形响应（缺字段 / 数字变字符串 / HTML 冒充 JSON / BOM），
用来喂 `T5-34` 的脏语料测试。

```bash
python tools/mock_site.py --port 8899 --evil
# 在 App「数据源 → 自定义接口」里填 http://127.0.0.1:8899/api.php
```

---

## 6. 我改了平台直播，需要做什么

1. `./gradlew :app:testDebugUnitTest --tests "com.tvbox.app.platformlive.*"`
2. 纯函数（签名/解析/URL 拼接）必须有单测向量；网络部分用真机或抓包核对
3. 改了虎牙/斗鱼签名口径，务必与 pure_live 的 Dart 实现逐行对齐，不要回退到旧 Go 算法
4. 新增站点：实现 `PlSite` 并在 `PlSites` 注册，`getSites` 会自动出现

## 7. 发版前必跑

```bash
just doctor && just smoke && just audit --fail-on P1
```

`smoke` = `tools/verify_release_smoke.sh` 五道闸（桥接类 / serializer / 焦点资源 /
明文开关 / dex 密钥）；`audit` = T-Q21~T-Q35 探针汇总。
