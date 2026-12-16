package com.tvbox.app.spider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JS 沙箱类访问门禁（白名单 + 黑名单兜底）判定逻辑测试。
 *
 * 锁定两类行为：
 * - 危险面（网络/文件/进程/反射/类加载/系统/Android/并发）一律不可见；
 * - 纯 JS 生态脚本常用的基础 Java 类（字符串/数值/集合/日期/正则）可见。
 */
class JsClassGateTest {

    // ---- 危险面必须被拦截 ----

    @Test
    fun `阻断运行时与进程`() {
        assertFalse(jsClassGateVisible("java.lang.Runtime"))
        assertFalse(jsClassGateVisible("java.lang.Process"))
        assertFalse(jsClassGateVisible("java.lang.ProcessBuilder"))
        assertFalse(jsClassGateVisible("java.lang.Runtime\$Inner"))
    }

    @Test
    fun `阻断系统与反射`() {
        assertFalse(jsClassGateVisible("java.lang.System"))
        assertFalse(jsClassGateVisible("java.lang.Class"))
        assertFalse(jsClassGateVisible("java.lang.ClassLoader"))
        assertFalse(jsClassGateVisible("java.lang.reflect.Method"))
        assertFalse(jsClassGateVisible("java.lang.reflect.Array"))
    }

    @Test
    fun `阻断网络与文件`() {
        assertFalse(jsClassGateVisible("java.net.URL"))
        assertFalse(jsClassGateVisible("java.net.HttpURLConnection"))
        assertFalse(jsClassGateVisible("java.net.Socket"))
        assertFalse(jsClassGateVisible("java.io.File"))
        assertFalse(jsClassGateVisible("java.io.FileOutputStream"))
        assertFalse(jsClassGateVisible("java.nio.file.Paths"))
    }

    @Test
    fun `阻断线程与并发`() {
        assertFalse(jsClassGateVisible("java.lang.Thread"))
        assertFalse(jsClassGateVisible("java.lang.Thread\$State"))
        assertFalse(jsClassGateVisible("java.util.concurrent.Executors"))
        assertFalse(jsClassGateVisible("java.util.concurrent.atomic.AtomicInteger"))
    }

    @Test
    fun `阻断 android 与安全库`() {
        assertFalse(jsClassGateVisible("android.content.Context"))
        assertFalse(jsClassGateVisible("android.os.Environment"))
        assertFalse(jsClassGateVisible("dalvik.system.DexClassLoader"))
        assertFalse(jsClassGateVisible("java.security.MessageDigest"))
        assertFalse(jsClassGateVisible("java.util.zip.ZipInputStream"))
    }

    // ---- 白名单内的无害基础类必须可见 ----

    @Test
    fun `放行字符串与数值类`() {
        assertTrue(jsClassGateVisible("java.lang.String"))
        assertTrue(jsClassGateVisible("java.lang.Integer"))
        assertTrue(jsClassGateVisible("java.lang.Long"))
        assertTrue(jsClassGateVisible("java.lang.Double"))
        assertTrue(jsClassGateVisible("java.lang.Boolean"))
        assertTrue(jsClassGateVisible("java.lang.Character"))
        assertTrue(jsClassGateVisible("java.lang.Number"))
        assertTrue(jsClassGateVisible("java.lang.Math"))
    }

    @Test
    fun `放行集合与日期正则类`() {
        assertTrue(jsClassGateVisible("java.util.ArrayList"))
        assertTrue(jsClassGateVisible("java.util.HashMap"))
        assertTrue(jsClassGateVisible("java.util.LinkedHashMap"))
        assertTrue(jsClassGateVisible("java.util.HashSet"))
        assertTrue(jsClassGateVisible("java.util.List"))
        assertTrue(jsClassGateVisible("java.util.Map"))
        assertTrue(jsClassGateVisible("java.util.Date"))
        assertTrue(jsClassGateVisible("java.util.Calendar"))
        assertTrue(jsClassGateVisible("java.util.regex.Pattern"))
        assertTrue(jsClassGateVisible("java.util.regex.Matcher"))
    }

    @Test
    fun `白名单内子类与内部类按外层判断`() {
        assertTrue(jsClassGateVisible("java.lang.String\$CaseInsensitiveComparator"))
        assertTrue(jsClassGateVisible("java.util.HashMap\$Node"))
    }

    @Test
    fun `白名单外且非危险的基础类默认拦截`() {
        assertFalse(jsClassGateVisible("java.util.Random"))
        assertFalse(jsClassGateVisible("java.util.Base64"))
        assertFalse(jsClassGateVisible("java.util.UUID"))
        assertFalse(jsClassGateVisible("java.math.BigDecimal"))
    }
}
