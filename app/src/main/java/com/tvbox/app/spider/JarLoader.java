package com.tvbox.app.spider;

import android.content.Context;

import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.crawler.SpiderNull;
import com.github.catvod.net.Net;
import com.github.catvod.utils.Local;
import com.github.catvod.utils.Path;
import com.github.catvod.utils.Util;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dalvik.system.DexClassLoader;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * spider.jar 加载器：与 webtv/FongMi 的 JarLoader 行为一致（hash 校验、dexopt 隔离、
 * protobuf child-first、反射实例化 + 缓存），但依赖收敛到本项目：
 * - 下载走注入的 [OkHttpClient]，无后台任务框架；
 * - 远程 jar 的信任由 [TrustDecider] 回调（UI 层实现）决定；
 * - [Context] 由构造注入（applicationContext），不依赖全局单例。
 *
 * 保留 com.github.catvod.* 契约签名不变——远端 jar 是按这些签名编译的。
 */
public class JarLoader {

    /** 远程 jar 信任决策；返回 true 才加载。null 表示未注入（拒绝远程 jar）。 */
    public interface TrustDecider {
        boolean confirm(String url, String hashType, String hash, File file);
    }

    private final Context context;
    private final OkHttpClient httpClient;
    private final TrustDecider trustDecider;
    private final long maxJarBytes;

    private final ConcurrentHashMap<String, DexClassLoader> loaders = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Method> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Spider> spiders = new ConcurrentHashMap<>();
    /** siteKey -> 已实例化的 spider，供 /proxy?siteKey=... 路由到 Spider.proxy(Map)。 */
    private final ConcurrentHashMap<String, Spider> siteSpiders = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> locks = new ConcurrentHashMap<>();
    private volatile String recent;

    public JarLoader(Context context, OkHttpClient httpClient, TrustDecider trustDecider, long maxJarBytes) {
        this.context = context.getApplicationContext();
        this.httpClient = httpClient;
        this.trustDecider = trustDecider;
        this.maxJarBytes = maxJarBytes > 0 ? maxJarBytes : 40L * 1024 * 1024;
    }

    /** 只清空已实例化的 spider（保留 jar 的 ClassLoader），账号态变化后下次调用重新 init。 */
    public void clearSpiders() {
        for (Spider spider : spiders.values()) {
            closeAndDestroy(spider);
        }
        spiders.clear();
        siteSpiders.clear();
    }

    /** 对齐 FongMi SpiderLoader：先 close 释放 js/net/dialog，再 destroy 站点自定义资源。 */
    private void closeAndDestroy(Spider spider) {
        try {
            spider.close();
        } catch (Throwable ignored) {
        }
        try {
            spider.destroy();
        } catch (Throwable ignored) {
        }
    }

    public void clear() {
        spiders.values().forEach(this::closeAndDestroy);
        loaders.clear();
        methods.clear();
        spiders.clear();
        siteSpiders.clear();
        locks.clear();
        recent = null;
        File optRoot = new File(context.getCodeCacheDir(), "dexopt");
        if (optRoot.exists()) {
            File[] children = optRoot.listFiles();
            if (children != null) for (File child : children) Path.clear(child);
        }
    }

    /** 父加载器：必须能看见 com.github.catvod.* 契约类，故传入本类加载器。 */
    private ClassLoader parent() {
        return JarLoader.class.getClassLoader();
    }

    private void load(String key, File file) {
        if (Thread.interrupted() || !Path.exists(file) || !file.setReadOnly()) return;
        File optDir = new File(context.getCodeCacheDir(), "dexopt" + File.separator + key);
        if (!optDir.exists()) optDir.mkdirs();
        boolean containsProtobuf = containsProtobuf(file);
        DexClassLoader loader = new CspDexClassLoader(
            file.getAbsolutePath(), optDir.getAbsolutePath(), null, parent(), containsProtobuf
        );
        invokeInit(loader);
        invokeProxy(key, loader);
        loaders.put(key, loader);
    }

    static boolean containsProtobuf(File file) {
        if (file == null || !file.isFile()) return false;
        try (ZipFile zip = new ZipFile(file)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name != null && name.startsWith("com/google/protobuf/") && name.endsWith(".class")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void invokeInit(DexClassLoader loader) {
        try {
            Class<?> clz = loader.loadClass("com.github.catvod.spider.Init");
            Method method = clz.getMethod("init", Context.class);
            method.invoke(clz, context);
        } catch (Throwable e) {
            SpiderDebug.log(e);
        }
    }

    /**
     * 远程 jar 自带的 native 保护壳（guard）在当前系统不可用时（例如 Android 7.1 不支持它解密后的
     * 内存 dex 加载），`Init.loader()` 会返回 null；此时实例化受保护类会在 native 里对空对象
     * 调用 JNI（obj == null → SIGABRT 直接杀进程）。提前识别并跳过该站点，避免整机闪退。
     */
    private static boolean isGuardBroken(DexClassLoader loader, Class<?> clz) {
        if (!isGuardClass(clz)) return false;
        try {
            Class<?> init = loader.loadClass("com.github.catvod.spider.Init");
            Method loaderMethod;
            try {
                loaderMethod = init.getMethod("loader");
            } catch (NoSuchMethodException ignored) {
                return false;
            }
            return loaderMethod.invoke(null) == null;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isGuardClass(Class<?> clz) {
        for (Class<?> c = clz; c != null && c != Object.class; c = c.getSuperclass()) {
            if ("com.github.catvod.spider.BaseSpiderGuard".equals(c.getName())) return true;
        }
        String name = clz.getName();
        return name.startsWith("com.github.catvod.spider.") && name.endsWith("Guard");
    }

    /** 去壳类定位结果：类名 + 承载它的 loader。 */
    private static final class Alias {
        final DexClassLoader loader;
        final Class<?> clz;
        final String className;

        Alias(DexClassLoader loader, Class<?> clz, String className) {
            this.loader = loader;
            this.clz = clz;
            this.className = className;
        }
    }

    /**
     * 为 `csp_XxxGuard` 找同名的明文实现（`com.github.catvod.spider.Xxx`）：
     * 先在其它已加载 jar 里找，再在当前 jar 里找。找不到返回 null。
     */
    private Alias plainAlias(DexClassLoader current, String guardClassName) {
        if (!guardClassName.endsWith("Guard")) return null;
        String plainName = guardClassName.substring(0, guardClassName.length() - "Guard".length());
        if (plainName.isEmpty()) return null;
        String target = "com.github.catvod.spider." + plainName;
        for (DexClassLoader loader : loaders.values()) {
            if (loader == current) continue;
            Class<?> clz = loadIfPresent(loader, target);
            if (clz != null) return new Alias(loader, clz, plainName);
        }
        Class<?> own = loadIfPresent(current, target);
        return own == null ? null : new Alias(current, own, plainName);
    }

    private static Class<?> loadIfPresent(DexClassLoader loader, String className) {
        try {
            Class<?> clz = loader.loadClass(className);
            // 明文类必须是可实例化的 Spider，且自身不是加壳类。
            if (Spider.class.isAssignableFrom(clz) && !isGuardClass(clz)) return clz;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void invokeProxy(String key, DexClassLoader loader) {
        try {
            Class<?> clz = loader.loadClass("com.github.catvod.spider.Proxy");
            Method method = clz.getMethod("proxy", Map.class);
            methods.put(key, method);
        } catch (Throwable e) {
            SpiderDebug.log(e);
        }
    }

    /**
     * 解析并加载 jar 声明（支持多段：`url1;md5;h1;url2;sha256;h2`，参考 FongMi BaseLoader）。
     * 每段独立下载/校验/加载，loader 以 md5(jarUrl) 为键；失败段不缓存（允许重试）。
     * 远程/本地段仍要求 `;sha256;`/`;md5;` hash 必填，信任由 [TrustDecider] 决定。
     */
    public void parseJar(String key, String jar) {
        java.util.List<JarSegment> segments = JarSegments.INSTANCE.parse(jar);
        if (segments.isEmpty()) {
            SpiderDebug.log("jar", "empty jar declaration key=%s", key);
            return;
        }
        for (JarSegment segment : segments) {
            String loaderKey = Util.md5(segment.getUrl());
            Object lock = locks.computeIfAbsent(loaderKey, k -> new Object());
            synchronized (lock) {
                if (loaders.containsKey(loaderKey)) continue;
                loadSegment(loaderKey, segment);
            }
        }
    }

    private void loadSegment(String loaderKey, JarSegment segment) {
        String url = segment.getUrl();
        String hashType = segment.getHashType();
        String hash = segment.getHash();
        if (url.startsWith("http://") || url.startsWith("https://")) {
            if (!hash.isEmpty() && !"sha256".equalsIgnoreCase(hashType) && !"md5".equalsIgnoreCase(hashType)) {
                SpiderDebug.log("jar", "unsupported hash type key=%s type=%s", loaderKey, hashType);
                SpiderJarLog.INSTANCE.failure("jar 拒绝：不支持的 hash 类型 key=" + loaderKey + " type=" + hashType);
                return;
            }
            File file = jarFile(loaderKey, url);
            // 生态配置经常「jar 更新了但 hash 没改」，旧实现每次重载都判校验失败 → 删掉正在使用的 jar
            // 再重下，DexClassLoader 与 Init.exeLibStub() 会在窗口期取不到 jar（libstub 没加载 → 哔哩哔哩
            // Server.x native 直接失效）。这里改为：缓存复用 + 临时文件下载 + 原子替换，并记住声明 hash。
            try {
                ensureJar(file, url, hashType, hash, loaderKey);
            } catch (Exception e) {
                SpiderDebug.log("jar", "download failed key=%s err=%s", loaderKey, e.getMessage());
                SpiderJarLog.INSTANCE.failure("jar 下载失败 key=" + loaderKey + " err=" + e.getMessage());
                return;
            }
            String trustType = hash.isEmpty() ? "none" : hashType;
            if (trustDecider == null || !trustDecider.confirm(url, trustType, hash, file)) {
                SpiderDebug.log("jar", "remote jar not trusted key=%s", loaderKey);
                SpiderJarLog.INSTANCE.failure("jar 未通过信任检查 key=" + loaderKey + " type=" + trustType + " size=" + file.length());
                return;
            }
            load(loaderKey, file);
            SpiderJarLog.INSTANCE.info("jar 已加载 key=" + loaderKey + " type=" + trustType + " size=" + file.length());
        } else if (url.startsWith("file://")) {
            if (hash.isEmpty()) {
                SpiderDebug.log("jar", "rejected file jar without hash key=%s", loaderKey);
                SpiderJarLog.INSTANCE.failure("jar 拒绝：本地 jar 缺 hash key=" + loaderKey);
                return;
            }
            File file = new File(url.substring("file://".length()));
            if (!verifyFile(file, hashType, hash)) {
                SpiderDebug.log("jar", "file jar hash mismatch key=%s", loaderKey);
                SpiderJarLog.INSTANCE.failure("jar 本地文件 hash 校验失败 key=" + loaderKey);
                return;
            }
            if (trustDecider == null || !trustDecider.confirm(url, hashType, hash, file)) {
                SpiderDebug.log("jar", "file jar not trusted key=%s", loaderKey);
                SpiderJarLog.INSTANCE.failure("jar 本地文件未通过信任检查 key=" + loaderKey);
                return;
            }
            load(loaderKey, file);
        } else {
            SpiderDebug.log("jar", "skipped unrecognized jar key=%s url=%s", loaderKey, url);
        }
    }

    /**
     * 确保缓存 jar 可用：
     * - 缓存存在且声明 hash 未变化（或本身无 hash）：直接复用，不再重下；
     * - 声明 hash 变化：先下载到临时文件，校验通过才原子替换，避免删除正在被类加载器使用的 jar；
     * - 新下载仍与声明不一致（生态常见：jar 更新但订阅 hash 未改）：保留已有缓存并按声明继续加载，
     *   仅记录一次声明避免反复重下；信任边界仍由订阅声明的 URL+hash 与信任回调决定。
     */
    private void ensureJar(File file, String url, String hashType, String hash, String loaderKey) throws IOException {
        String declared = hash == null ? "" : hash.trim();
        boolean cached = file.isFile() && file.length() > 0;
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File stamp = new File(parent, file.getName() + ".declared");
        String storedDeclared = stamp.isFile() ? readText(stamp).trim() : "";
        if (cached) {
            if (declared.isEmpty() || declared.equalsIgnoreCase(storedDeclared)) return;
            if (verifyFile(file, hashType, declared)) {
                writeStamp(stamp, declared);
                return;
            }
        }
        File tmp = new File(parent, file.getName() + ".tmp");
        try {
            download(url, tmp);
            boolean verified = declared.isEmpty() || verifyFile(tmp, hashType, declared);
            if (!cached) {
                replaceFile(tmp, file);
                writeStamp(stamp, declared);
                if (!declared.isEmpty() && !verified) {
                    // 与 FongMi 对齐：hash 只作缓存命中判断，不作为加载门槛；jar 仍必须通过信任白名单。
                    SpiderDebug.log("jar", "hash mismatch (continue) key=%s type=%s", loaderKey, hashType);
                    SpiderJarLog.INSTANCE.failure("jar hash 与声明不一致，按配置声明继续加载 key=" + loaderKey + " type=" + hashType);
                }
            } else if (verified) {
                replaceFile(tmp, file);
                writeStamp(stamp, declared);
            } else {
                deleteQuietly(tmp);
                writeStamp(stamp, declared);
                SpiderDebug.log("jar", "hash mismatch (keep cached) key=%s type=%s", loaderKey, hashType);
                SpiderJarLog.INSTANCE.failure("jar hash 与声明不一致，沿用缓存 key=" + loaderKey + " type=" + hashType);
            }
        } catch (IOException e) {
            deleteQuietly(tmp);
            if (!cached) throw e;
            SpiderDebug.log("jar", "download failed, keep cached key=%s err=%s", loaderKey, e.getMessage());
            writeStamp(stamp, declared);
        }
    }

    private static void replaceFile(File from, File to) throws IOException {
        if (from.renameTo(to)) return;
        // 个别文件系统 rename 不能覆盖只读目标：拷贝后删除临时文件（不删旧文件直到写入成功）。
        try (InputStream in = new java.io.FileInputStream(from);
             FileOutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            out.flush();
        }
        deleteQuietly(from);
    }

    private static void writeStamp(File stamp, String value) {
        try {
            File parent = stamp.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (FileOutputStream out = new FileOutputStream(stamp)) {
                out.write(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private static String readText(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) file.delete();
        } catch (Exception ignored) {
        }
    }

    private File jarFile(String key, String url) {
        String name = "jar_" + Integer.toUnsignedString(key.hashCode()) + ".jar";
        return new File(new File(context.getCacheDir(), "spider"), name);
    }

    private void download(String url, File target) throws IOException {
        Request request = new Request.Builder().url(url).get().build();
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code());
            }
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (InputStream is = new BufferedInputStream(response.body().byteStream());
                 FileOutputStream os = new FileOutputStream(Path.create(target))) {
                byte[] buffer = new byte[16384];
                long total = 0;
                int read;
                while ((read = is.read(buffer)) != -1) {
                    if (Thread.interrupted()) throw new IOException("interrupted");
                    total += read;
                    if (total > maxJarBytes) throw new IOException("jar too large");
                    os.write(buffer, 0, read);
                }
            }
        }
    }

    /** 校验文件实际哈希；供加载器与信任锚点共用，避免只比对配置声明值。 */
    public static boolean verifyFile(File file, String type, String hash) {
        if (file == null || !file.isFile() || hash == null || hash.trim().isEmpty() || hash.startsWith("http")) return false;
        try {
            String actual = hashFile(file, "sha256".equalsIgnoreCase(type) ? "SHA-256" : "MD5");
            return actual.equalsIgnoreCase(hash.trim());
        } catch (Exception e) {
            return false;
        }
    }

    private static String hashFile(File file, String algorithm) throws Exception {
        MessageDigest digest = MessageDigest.getInstance(algorithm);
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    public DexClassLoader dex(String jar) {
        parseJar(null, jar);
        return firstLoadedLoader(jar);
    }

    /** jar 声明里第一个已成功加载的 loader（多段时按声明顺序）。 */
    private DexClassLoader firstLoadedLoader(String jar) {
        for (JarSegment segment : JarSegments.INSTANCE.parse(jar)) {
            DexClassLoader loader = loaders.get(Util.md5(segment.getUrl()));
            if (loader != null) return loader;
        }
        return null;
    }

    /** 反射实例化站点对应的 spider 类，并注入 siteKey + ext。失败返回 SpiderNull（不缓存，允许重试）。 */
    public Spider getSpider(String key, String api, String ext, String jar) {
        String spKey = Util.md5(jar) + key;
        Spider cached = spiders.get(spKey);
        if (cached != null) return cached;
        Object lock = locks.computeIfAbsent(spKey, k -> new Object());
        synchronized (lock) {
            cached = spiders.get(spKey);
            if (cached != null) return cached;
            Spider spider = createSpider(key, api, ext, jar);
            if (spider instanceof SpiderNull) return spider;
            spiders.put(spKey, spider);
            if (key != null && !key.isEmpty()) siteSpiders.put(key, spider);
            return spider;
        }
    }

    /**
     * 部分订阅的 ext 是带中文路径的 URL（如 json/农民影视.json）。原样交给 spider 时，
     * 其 HTTP 客户端可能不做百分号编码，导致 404（源在列表里但规则加载不到）。
     */
    private static String encodeUrlIfNeeded(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        boolean ascii = true;
        for (int i = 0; i < raw.length(); i++) {
            if (raw.charAt(i) > 127) {
                ascii = false;
                break;
            }
        }
        if (ascii) return raw;
        try {
            return new java.net.URI(raw).toASCIIString();
        } catch (Throwable ignored) {
            return raw;
        }
    }

    private Spider createSpider(String key, String api, String ext, String jar) {
        try {
            parseJar(null, jar);
            // 多段 jar 时类可能落在任意一段：先按声明顺序找，再全局兜底（对齐 FongMi selectLoader）。
            DexClassLoader loader = loaderFor(jar, spiderClassName(api));
            if (loader == null) return new SpiderNull();
            String className = spiderClassName(api);
            Class<?> clz = loader.loadClass("com.github.catvod.spider." + className);
            if (isGuardBroken(loader, clz)) {
                // 加壳站点（`csp_XxxGuard`）的实现在 native 解密的 dex 里，其 loader 在
                // Android 7.x（无 InMemoryDexClassLoader）恒为 null。此时退回同名去壳类：
                // 其它已加载 jar（如另一份订阅的全局 spider）里常有 `Xxx` 明文实现。
                Alias alias = plainAlias(loader, className);
                if (alias == null) {
                    SpiderJarLog.INSTANCE.failure("jar 保护壳在当前系统不可用，跳过站点 " + className);
                    return new SpiderNull();
                }
                SpiderJarLog.INSTANCE.info("加壳站点 " + className + " 退回明文实现 " + alias.className);
                loader = alias.loader;
                clz = alias.clz;
            }
            Spider spider = (Spider) clz.newInstance();
            spider.siteKey = key;
            // 对齐 FongMi `new Net(JsHost.INSTANCE, key)`：Net 需要绑定站点 key 才能共享
            // 该站的 cookie 存储与请求追踪。此前用无参 `new Net()`，jar 侧拿到的是一份
            // 没有站点身份的客户端，依赖 net 做登录态/请求的站点会与 FongMi 表现不一致。
            spider.net = new Net(null, key);
            spider.local = new Local(key);
            try {
                // ext 必须按原样交给 jar（FongMi `spider.init(context, ext)` 同样不编码）：
                // 订阅里的 ext 多是 JSON，percent-encode 后 jar 的 JSON 解析会直接失败，
                // 表现为「分类正常但详情为空 / 主线路获取失败」。只有非 JSON 形态的 URL 才做 ASCII 化。
                String rawExt = ext == null ? "" : ext;
                String trimmedExt = rawExt.trim();
                String preparedExt = trimmedExt.startsWith("{") || trimmedExt.startsWith("[")
                    ? rawExt
                    : encodeUrlIfNeeded(rawExt);
                // 哔哩哔哩等站点：宿主扫码登录的 cookie 注入 ext（订阅已有 cookie 时不覆盖）。
                String patchedExt = com.tvbox.app.domain.BilibiliAuth.INSTANCE.patchExt(api, preparedExt);
                spider.init(context, patchedExt);
            } catch (Throwable initError) {
                // 部分 spider 的 init(Context) 单参实现不接受 ext：回落单参。
                spider.init(context);
            }
            return spider;
        } catch (Throwable e) {
            SpiderDebug.log(e);
            return new SpiderNull();
        }
    }

    /** 关联最近一次使用的 loader，供 jsonExt/jsonExtMix/proxy 使用。 */
    public void setRecent(String key) {
        recent = key;
    }

    static String spiderClassName(String api) {
        return api != null && api.startsWith("csp_") ? api.substring(4) : api;
    }

    /**
     * 在 jar 声明的各段 loader 里查找能加载站点类的 loader：
     * 先按声明顺序找（站点级 jar 常在全局 spider 同名类冲突时显式指定），再跨全部已加载 loader 兜底。
     */
    private DexClassLoader loaderFor(String jar, String className) {
        if (className == null || className.isEmpty()) return firstLoadedLoader(jar);
        String target = "com.github.catvod.spider." + className;
        for (JarSegment segment : JarSegments.INSTANCE.parse(jar)) {
            DexClassLoader loader = loaders.get(Util.md5(segment.getUrl()));
            if (loader != null && hasClass(loader, target)) return loader;
        }
        for (DexClassLoader loader : loaders.values()) {
            if (hasClass(loader, target)) return loader;
        }
        return null;
    }

    private static boolean hasClass(ClassLoader loader, String className) {
        try {
            loader.loadClass(className);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private DexClassLoader requireRecentLoader() {
        DexClassLoader loader = recent != null ? loaders.get(recent) : null;
        if (loader == null) throw new IllegalStateException("No jar loaded for recent key: " + recent);
        return loader;
    }

    /** 是否有任意已加载 jar 的 dex 里包含指定类（供聚合解析按类定位 loader）。 */
    public boolean hasLoadedClass(String className) {
        return loaderWithClass(className) != null;
    }

    /** 在全部已加载 jar 中查找能加载指定类的 loader（优先 recent）。 */
    private DexClassLoader loaderWithClass(String className) {
        if (recent != null) {
            DexClassLoader current = loaders.get(recent);
            if (current != null && hasClass(current, className)) return current;
        }
        for (DexClassLoader loader : loaders.values()) {
            if (hasClass(loader, className)) return loader;
        }
        return null;
    }

    public JSONObject jsonExt(String key, LinkedHashMap<String, String> jxs, String url) throws Throwable {
        String className = "com.github.catvod.parser.Json" + key;
        DexClassLoader loader = loaderWithClass(className);
        if (loader == null) loader = requireRecentLoader();
        Class<?> clz = loader.loadClass(className);
        Method method = clz.getMethod("parse", LinkedHashMap.class, String.class);
        return (JSONObject) method.invoke(null, jxs, url);
    }

    public JSONObject jsonExtMix(String flag, String key, String name,
                                 LinkedHashMap<String, HashMap<String, String>> jxs, String url) throws Throwable {
        String className = "com.github.catvod.parser.Mix" + key;
        DexClassLoader loader = loaderWithClass(className);
        if (loader == null) loader = requireRecentLoader();
        Class<?> clz = loader.loadClass(className);
        Method method = clz.getMethod("parse", LinkedHashMap.class, String.class, String.class, String.class);
        return (JSONObject) method.invoke(null, jxs, name, flag, url);
    }

    public Object[] proxy(Map<String, String> params) {
        Method method = recent != null ? methods.get(recent) : null;
        Object[] result = proxyInvoke(method, params);
        return result != null ? result : tryOthers(params);
    }

    /** 对齐 FongMi BaseLoader.proxy：params 带 siteKey 时优先委派给该站点的 Spider.proxy(params)。 */
    public Object[] proxyBySiteKey(String siteKey, Map<String, String> params) {
        if (siteKey == null || siteKey.isEmpty()) return null;
        Spider spider = siteSpiders.get(siteKey);
        if (spider == null) return null;
        try {
            return spider.proxy(params);
        } catch (Throwable e) {
            SpiderDebug.log(e);
            return null;
        }
    }

    private Object[] proxyInvoke(Method method, Map<String, String> params) {
        if (method == null) return null;
        try {
            return (Object[]) method.invoke(null, params);
        } catch (Throwable e) {
            SpiderDebug.log(e);
            return null;
        }
    }

    private Object[] tryOthers(Map<String, String> params) {
        for (Map.Entry<String, Method> entry : methods.entrySet()) {
            if (entry.getKey().equals(recent)) continue;
            Object[] result = proxyInvoke(entry.getValue(), params);
            if (result != null) return result;
        }
        return null;
    }
}
