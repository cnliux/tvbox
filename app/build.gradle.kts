import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val localProperties = Properties().apply {
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        localPropertiesFile.inputStream().use(::load)
    }
}

fun configProperty(name: String): String {
    return providers.gradleProperty(name).orNull
        ?: localProperties.getProperty(name)
        ?: providers.environmentVariable(name).orNull
        ?: ""
}

// AI 找片的 Key / Base URL 只从构建期环境变量或 local.properties 读取，
// 缺失时注入空串；不写进偏好、不进仓库。转义避免 Key 中的引号/反斜杠破坏生成代码。
fun buildConfigString(value: String): String = "\"${value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "\\n")
    .replace("\r", "\\r")}\""

val releaseStoreFile = configProperty("TVBOX_RELEASE_STORE_FILE")
val releaseStorePassword = configProperty("TVBOX_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = configProperty("TVBOX_RELEASE_KEY_ALIAS")
val releaseKeyPassword = configProperty("TVBOX_RELEASE_KEY_PASSWORD")
// 仅本地调试需要 x86 模拟器包：-PtvboxEmulatorAbis=true
// 会给 Debug 追加 x86/x86_64；Release 永远只有 arm64-v8a。
val emulatorAbisEnabled = listOf(
    providers.gradleProperty("tvboxEmulatorAbis").orNull,
    localProperties.getProperty("tvboxEmulatorAbis"),
    providers.environmentVariable("TVBOX_EMULATOR_ABIS").orNull,
).any { it != null && it.isNotBlank() && it != "0" && !it.equals("false", ignoreCase = true) }
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).all { it.isNotBlank() }

// 版本号统一定义：defaultConfig 与 Release APK 文件名共用。
val TVBOX_VERSION_NAME = "1.0.132"
val TVBOX_VERSION_CODE = 20132

android {
    namespace = "com.tvbox.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.tvbox.app"
        minSdk = 24
        targetSdk = 36
        versionCode = TVBOX_VERSION_CODE
        versionName = TVBOX_VERSION_NAME
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // AI 找片：构建期注入，缺失为空串；UI 只读展示来源，Key 不写入偏好。
        buildConfigField("String", "AI_API_KEY", buildConfigString(configProperty("TVBOX_AI_API_KEY")))
        buildConfigField("String", "AI_BASE_URL", buildConfigString(configProperty("TVBOX_AI_BASE_URL")))
        // ABI 按构建类型分别配置：Release 只发 arm64-v8a，Debug 可选本机 x86。
    }

    androidResources {
        // 只保留中文资源，剔除 AndroidX/Media3 携带的其他语言字符串。
        // AGP 9 起 resConfigs 已弃用，语言资源改用 localeFilters。
        localeFilters += listOf("zh")
        // 不要剔除 OkHttp 的 PublicSuffixDatabase.list：爬虫 jar 与本体的 Cookie/域名匹配
        // 都走 OkHttp，缺这个资源会抛 “Unable to load PublicSuffixDatabase.list resource”，
        // 表现为 csp_ 站点能显示、一调用就失败（真机 p230 已复现）。
        // aapt 资产规则里 '!' 前缀表示「保留」，与剔除的意图相反；这里保持默认打包。
    }

    lint {
        // 历史遗留 lint error 基线化，日常 CI 只拦截新引入的问题（见 .github/workflows/ci.yml）。
        baseline = file("lint-baseline.xml")
    }

    // 单一合集发行版：同一套代码通过 DeviceMode 在运行时适配电视/手机，不再拆 flavor。

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 本地调试默认仅 arm64-v8a；需要 x86 模拟器时加 -PtvboxEmulatorAbis=true。
            ndk {
                abiFilters += if (emulatorAbisEnabled) {
                    listOf("arm64-v8a", "x86", "x86_64")
                } else {
                    listOf("arm64-v8a")
                }
            }
            if (hasReleaseSigning && configProperty("TVBOX_SIGN_DEBUG_WITH_RELEASE") == "true") {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // 「压缩优化调试版」：R8 混淆 + 资源收缩拿到接近 Release 的体积优化，
        // 但保留 isDebuggable=true 以便连 ADB 真机验证；不剥离 Log 调用（见专属 proguard 规则）。
        create("debugOptimized") {
            initWith(getByName("release"))
            // 覆盖 Release 的可调试/日志语义：调试版必须能连 ADB 调试，且保留 Log 调用。
            isDebuggable = true
            isJniDebuggable = true
            isMinifyEnabled = true
            isShrinkResources = true
            applicationIdSuffix = ".dbgopt"
            versionNameSuffix = "-dbgopt"
            // 用 debug 签名：调试版用 release key 不合适，也会污染 release 版本号历史。
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("debug", "release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-debug-optimize.pro",
            )
        }
        release {
            // 只发布 arm64-v8a：不在应用商店/Release 中附带 armv7 与 x86 原生库。
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        // 「非可调试的 release 优化版」：isDebuggable=false（避开第三方 jar 的防调试 System.exit），
        // 但用 debug 签名，保证可与设备上已装的 debug 版覆盖安装、保留已导入数据；
        // 保留 R8 优化与资源收缩以获得接近 Release 的体积。
        create("releaseNotDebuggable") {
            initWith(getByName("release"))
            isDebuggable = false
            isJniDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release", "debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-debug-optimize.pro",
            )
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
        viewBinding = false
        dataBinding = false
        aidl = false
        shaders = false
    }

    dependenciesInfo {
        // 不再向 APK/AAB 写入依赖清单（仅 Google Play 使用）。
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // JVM 单测中 android.util.Log 等框架方法返回默认值而非抛 "not mocked"，
            // 允许数据层在降级 catch 里保留 debug 日志而不破坏测试。
            isReturnDefaultValues = true
        }
    }

    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCIES",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/**/LICENSE*",
                "/META-INF/**/NOTICE*",
                "/META-INF/*.version",
                "/META-INF/version-control-info.textproto",
                "/META-INF/native-image/**",
                // Kotlin 反射元数据与调试探针在 App 中未使用。
                "/kotlin/**",
                "/DebugProbesKt.bin",
            )
        }
    }
}

// Release APK 统一命名为带版本号的 juhe-video-v<versionName>.apk，避免无版本号的 app-release.apk。
// 使用 AGP 8+ 的 androidComponents API（applicationVariants 在新版 AGP 的 Kotlin DSL 中已不可用）。
androidComponents {
    onVariants { variant ->
        if (variant.buildType == "release") {
            variant.outputs.forEach { output ->
                output.outputFileName.set("juhe-video-v${TVBOX_VERSION_NAME}.apk")
            }
        }
        // 压缩优化调试版：带版本号 + dbgopt 后缀，避免与 release/debug 混淆。
        if (variant.buildType == "debugOptimized") {
            variant.outputs.forEach { output ->
                output.outputFileName.set("juhe-video-v${TVBOX_VERSION_NAME}-dbgopt.apk")
            }
        }
    }
}


// T4-27：versionCode 单一真源门禁。
// 本仓是单包多端（运行时 DeviceMode 适配，无 tv/mobile flavor），因此
// 「三 flavor 靠人肉约定前缀导致 OTA 推错包」在这里变形为：版本号只能有一处
// 定义、versionCode 只能有一处赋值。杜绝复制粘贴出第二个真源。
val verifyVersionCode = tasks.register("verifyVersionCode") {
    group = "verification"
    description = "校验 versionCode 只有单一真源，杜绝复制粘贴导致的 OTA 错推"
    inputs.file("build.gradle.kts")
    outputs.upToDateWhen { false }
    doLast {
        val script = file("build.gradle.kts").readText()
        val definitions = Regex("""val\s+TVBOX_VERSION_CODE\s*=""").findAll(script).count()
        val assignments = Regex("""versionCode\s*=""").findAll(script).count()
        val literals = Regex("""versionCode\s*=\s*\d+""").findAll(script).count()
        check(definitions == 1 && assignments == 1 && literals == 0) {
            "❌ versionCode 真源不唯一（定义=$definitions / 赋值=$assignments / 硬编码=$literals）。\n" +
                "  → 只允许顶部 val TVBOX_VERSION_CODE 定义一次，并在 defaultConfig 中赋值一次"
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyVersionCode)
}

// v1.0.66：versionName 与 versionCode 同样只允许单一真源，避免复制粘贴导致 OTA 版本号漂移。
val verifyVersionName = tasks.register("verifyVersionName") {
    group = "verification"
    description = "校验 versionName 只有单一真源"
    inputs.file("build.gradle.kts")
    outputs.upToDateWhen { false }
    doLast {
        val script = file("build.gradle.kts").readText()
        val definitions = Regex("""val\s+TVBOX_VERSION_NAME\s*=""").findAll(script).count()
        val assignments = Regex("""versionName\s*=\s*TVBOX_VERSION_NAME""").findAll(script).count()
        check(definitions == 1 && assignments == 1) {
            "❌ versionName 真源不唯一（定义=$definitions / 赋值=$assignments）。\n" +
                "  → 只允许顶部 val TVBOX_VERSION_NAME 定义一次，并在 defaultConfig 中赋值一次"
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyVersionName)
}

// 打包前校验必备 assets。
// 背景：曾出现过 assets/dy_abogus.js（抖音 a_bogus 签名脚本）被本机安全软件静默删除，
// 而构建仍然成功，最终发出一个缺少该资源的包 —— 运行时 assets.open() 抛
// FileNotFoundException，整个平台直播初始化失败（虎牙/斗鱼/抖音一起挂）。
// 这里在 preBuild 阶段直接拦死，避免再产出残缺包。
val verifyRequiredAssets by tasks.registering {
    val assetsDir = layout.projectDirectory.dir("src/main/assets").asFile
    // 最小体积兜底：被截断成 0 字节的文件同样视为缺失。
    val required = mapOf(
        "dy_abogus.js" to 1024L,
        "platform_live_catalog.json" to 64L,
    )
    // 每次构建都检查（两个文件 stat，代价可忽略），不要因 up-to-date 跳过。
    outputs.upToDateWhen { false }
    doLast {
        val bad = required.mapNotNull { (name, minBytes) ->
            val file = assetsDir.resolve(name)
            when {
                !file.isFile -> "$name(缺失)"
                file.length() < minBytes -> "$name(仅 ${file.length()} 字节)"
                else -> null
            }
        }
        if (bad.isNotEmpty()) {
            throw GradleException(
                "必备 assets 校验失败：${bad.joinToString("，")}。" +
                    "请从版本库恢复 app/src/main/assets/ 下的同名资源后重新构建。",
            )
        }
    }
}

tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn(verifyRequiredAssets)
}

// 统一 TODO/FIXME/HACK 标记的域前缀 lint（P2-14）。
// 期望格式：`TODO(<域>-<序号>)`，如 `TODO(P0-S4)`、`TODO(P2-14)`。
// 规则：无域前缀 → warn；`P0-` 前缀 → fail（Release 分支不允许 P0- 遗留，见 §6 验收）。
val lintTodo = tasks.register("lintTodo") {
    group = "verification"
    description = "校验 TODO/FIXME/HACK 标记是否带统一域前缀"
    doLast {
        val sourceDirs = listOf(
            layout.projectDirectory.dir("src/main/java").asFile,
            layout.projectDirectory.dir("src/test/java").asFile,
        )
        val root = rootProject.rootDir
        val markerPattern = Regex("""\b(TODO|FIXME|HACK)\b""")
        val prefixPattern = Regex("""(?:TODO|FIXME|HACK)\s*\(\s*([A-Za-z0-9]+)-([A-Za-z0-9]+)\s*\)""")
        val files = mutableListOf<File>()
        sourceDirs.filter { it.isDirectory }.forEach { dir ->
            dir.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .forEach { files.add(it) }
        }
        var warnCount = 0
        var failCount = 0
        val warnings = mutableListOf<String>()
        val failures = mutableListOf<String>()
        files.forEach { file ->
            file.readLines().forEachIndexed { index, line ->
                if (markerPattern.containsMatchIn(line)) {
                    if (!prefixPattern.containsMatchIn(line)) {
                        warnings += "${file.relativeTo(root)}:${index + 1}: ${line.trim()}"
                        warnCount++
                    }
                    if (prefixPattern.find(line)?.groupValues?.get(1)?.startsWith("P0") == true) {
                        failures += "${file.relativeTo(root)}:${index + 1}: ${line.trim()}"
                        failCount++
                    }
                }
            }
        }
        warnings.forEach { logger.warn(it) }
        if (failures.isNotEmpty()) {
            failures.forEach { logger.error(it) }
            throw GradleException(
                "lintTodo 失败：$failCount 处 P0- 前缀标记（Release 分支不允许 P0- 遗留）：\n" +
                    failures.joinToString("\n"),
            )
        }
        logger.lifecycle(
            "lintTodo 完成：扫描 ${files.size} 个文件，$warnCount 处无域前缀标记（warn），$failCount 处 P0- 前缀（fail）",
        )
    }
}


// S4-23：依赖锁定——同一 commit 今天和三个月后构建出的依赖必须一致。
// 首次生成：./gradlew :app:dependencies --write-locks，提交 app/gradle.lockfile；
// CI/supply-chain.yml 用 go mod tidy 检查 Go 侧漂移，Gradle 侧由 lockfile 约束。
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    // 平台直播解析已改为纯 Kotlin（app/src/main/java/com/tvbox/app/platformlive），
    // 不再依赖 gomobile AAR。
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.runtime)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    // DASH：哔哩哔哩 csp_Bili 的 playerContent 返回 application/dash+xml（本地 MPD），
    // 缺少 exoplayer-dash 时 DefaultMediaSourceFactory 无法为 MPD 建 MediaSource。
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    // FFmpeg 软解码扩展（GPL-3.0）：SoftwareOnly 档在系统软解缺失时由 FFmpeg 兜底。
    // Auto 档同样以 EXTENSION_RENDERER_MODE_ON 接入，作为硬解失败后的最后兜底。
    implementation(libs.nextlib.media3ext)
    implementation(libs.coil.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.okhttp.dnsoverhttps)
    implementation(libs.okhttp.logging)
    // spider.jar 爬虫契约（com.github.catvod.*）：远端 jar 按这些签名编译，必须原样提供。
    implementation(libs.gson)
    implementation(libs.androidx.collection)
    implementation(libs.zxing.core)
    // JS spider 运行时（type 4 / api=.js 站点）：Rhino 执行脚本，Jsoup 提供 pdfh/pdfa 规则解析。
    implementation(libs.rhino)
    implementation(libs.jsoup)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    // Compose UI 测试（instrumentation）：验证面板焦点陷阱等真实焦点行为。
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}






