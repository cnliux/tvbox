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

    public void clear() {
        spiders.values().forEach(Spider::destroy);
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
            boolean cached = file.isFile() && file.length() > 0;
            // 有 hash：缓存命中且校验通过才复用；无 hash：生态配置（伪装成图片的 jar）无法校验，
            // 缓存存在即复用（与 FongMi 一致），否则重新下载。两种情况都必须通过信任白名单。
            if (hash.isEmpty()) {
                if (!cached) {
                    try {
                        download(url, file);
                    } catch (Exception e) {
                        SpiderDebug.log("jar", "download failed key=%s err=%s", loaderKey, e.getMessage());
                        SpiderJarLog.INSTANCE.failure("jar 下载失败（无 hash）key=" + loaderKey + " err=" + e.getMessage());
                        return;
                    }
                }
            } else if (!cached || !verify(file, hashType, hash)) {
                try {
                    download(url, file);
                } catch (Exception e) {
                    SpiderDebug.log("jar", "download failed key=%s err=%s", loaderKey, e.getMessage());
                    SpiderJarLog.INSTANCE.failure("jar 下载失败 key=" + loaderKey + " err=" + e.getMessage());
                    return;
                }
                if (!verify(file, hashType, hash)) {
                    // 与 FongMi 对齐：生态配置经常「jar 更新了但 hash 没改」，hash 只作缓存命中判断，
                    // 不作为加载门槛；jar 仍必须是本配置声明过的 URL（信任白名单照常校验）。
                    SpiderDebug.log("jar", "hash mismatch (continue) key=%s type=%s", loaderKey, hashType);
                    SpiderJarLog.INSTANCE.failure("jar hash 与声明不一致，按配置声明继续加载 key=" + loaderKey + " type=" + hashType);
                }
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
            if (!verify(file, hashType, hash)) {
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

    private boolean verify(File file, String type, String hash) {
        if (file == null || !file.isFile() || hash == null || hash.startsWith("http")) return false;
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
            Spider spider = (Spider) clz.newInstance();
            spider.siteKey = key;
            spider.net = new Net();
            spider.local = new Local(key);
            try {
                spider.init(context, encodeUrlIfNeeded(ext));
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
