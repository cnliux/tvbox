package com.tvbox.app.spider;

import android.content.Context;

import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.crawler.SpiderNull;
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
     * 解析并加载 jar 声明。支持：
     * - url;md5;xxx / url;sha256;xxx（hash 必填才允许远程/本地）
     * - assets/... 形式由调用方先转成真实 URL 再传入（本项目不使用 webtv 本地代理）。
     */
    public void parseJar(String key, String jar) {
        if (loaders.containsKey(key)) return;
        Object lock = locks.computeIfAbsent(key, k -> new Object());
        synchronized (lock) {
            if (loaders.containsKey(key)) return;
            String[] texts = splitHash(jar);
            String url = texts[0];
            String hashType = texts[1];
            String hash = texts[2];
            if (url.startsWith("http://") || url.startsWith("https://")) {
                if (hash.isEmpty()) {
                    SpiderDebug.log("jar", "rejected remote jar without ;sha256;/;md5; key=%s url=%s", key, url);
                    return;
                }
                if (!"sha256".equalsIgnoreCase(hashType) && !"md5".equalsIgnoreCase(hashType)) {
                    SpiderDebug.log("jar", "unsupported hash type key=%s type=%s", key, hashType);
                    return;
                }
                File file = jarFile(key, url);
                try {
                    download(url, file);
                } catch (Exception e) {
                    SpiderDebug.log("jar", "download failed key=%s err=%s", key, e.getMessage());
                    return;
                }
                if (!verify(file, hashType, hash)) {
                    Path.clear(file);
                    SpiderDebug.log("jar", "hash mismatch key=%s type=%s", key, hashType);
                    return;
                }
                if (trustDecider == null || !trustDecider.confirm(url, hashType, hash, file)) {
                    SpiderDebug.log("jar", "remote jar not trusted key=%s", key);
                    return;
                }
                load(key, file);
            } else if (url.startsWith("file://")) {
                if (hash.isEmpty()) {
                    SpiderDebug.log("jar", "rejected file jar without hash key=%s", key);
                    return;
                }
                File file = new File(url.substring("file://".length()));
                if (!verify(file, hashType, hash)) {
                    SpiderDebug.log("jar", "file jar hash mismatch key=%s", key);
                    return;
                }
                if (trustDecider == null || !trustDecider.confirm(url, hashType, hash, file)) {
                    SpiderDebug.log("jar", "file jar not trusted key=%s", key);
                    return;
                }
                load(key, file);
            } else {
                SpiderDebug.log("jar", "skipped unrecognized jar key=%s url=%s", key, url);
            }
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

    private String[] splitHash(String jar) {
        String[] sha = jar.split(";sha256;", 2);
        if (sha.length > 1) return new String[]{sha[0], "sha256", sha[1].trim()};
        String[] md5 = jar.split(";md5;", 2);
        if (md5.length > 1) return new String[]{md5[0], "md5", md5[1].trim()};
        return new String[]{jar, "", ""};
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
        String jaKey = Util.md5(jar);
        parseJar(jaKey, jar);
        return loaders.get(jaKey);
    }

    /** 反射实例化站点对应的 spider 类，并注入 siteKey + ext。失败返回 SpiderNull（不缓存，允许重试）。 */
    public Spider getSpider(String key, String api, String ext, String jar) {
        String jaKey = Util.md5(jar);
        String spKey = jaKey + key;
        Spider cached = spiders.get(spKey);
        if (cached != null) return cached;
        Object lock = locks.computeIfAbsent(spKey, k -> new Object());
        synchronized (lock) {
            cached = spiders.get(spKey);
            if (cached != null) return cached;
            Spider spider = createSpider(key, api, ext, jar, jaKey);
            if (spider instanceof SpiderNull) return spider;
            spiders.put(spKey, spider);
            return spider;
        }
    }

    private Spider createSpider(String key, String api, String ext, String jar, String jaKey) {
        try {
            parseJar(jaKey, jar);
            DexClassLoader loader = loaders.get(jaKey);
            if (loader == null) return new SpiderNull();
            String className = api.startsWith("csp_") ? api.substring(4) : api;
            Class<?> clz = loader.loadClass("com.github.catvod.spider." + className);
            Spider spider = (Spider) clz.newInstance();
            spider.siteKey = key;
            try {
                spider.init(context, ext == null ? "" : ext);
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

    private DexClassLoader requireRecentLoader() {
        DexClassLoader loader = recent != null ? loaders.get(recent) : null;
        if (loader == null) throw new IllegalStateException("No jar loaded for recent key: " + recent);
        return loader;
    }

    public JSONObject jsonExt(String key, LinkedHashMap<String, String> jxs, String url) throws Throwable {
        Class<?> clz = requireRecentLoader().loadClass("com.github.catvod.parser.Json" + key);
        Method method = clz.getMethod("parse", LinkedHashMap.class, String.class);
        return (JSONObject) method.invoke(null, jxs, url);
    }

    public JSONObject jsonExtMix(String flag, String key, String name,
                                 LinkedHashMap<String, Map<String, String>> jxs, String url) throws Throwable {
        Class<?> clz = requireRecentLoader().loadClass("com.github.catvod.parser.Mix" + key);
        Method method = clz.getMethod("parse", LinkedHashMap.class, String.class, String.class, String.class);
        return (JSONObject) method.invoke(null, jxs, name, flag, url);
    }

    public Object[] proxy(Map<String, String> params) {
        Method method = recent != null ? methods.get(recent) : null;
        Object[] result = proxyInvoke(method, params);
        return result != null ? result : tryOthers(params);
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
