package com.tvbox.app.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.tvbox.app.data.network.HttpClients
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 为 TV 设备优化的 Coil ImageLoader，限制内存与磁盘缓存上限，
 * 避免低内存 TV 盒子 OOM，同时保留合理的磁盘缓存命中率。
 *
 * 必须是进程级单例：列表卡片内部也会调用本函数，若按 item 各自 `remember`
 * 会为每张海报新建一份内存缓存/磁盘缓存与请求引擎，低内存设备容易 OOM，
 * 同一目录重复打开 DiskCache 也可能触发锁冲突。
 */
@Composable
fun rememberTvImageLoader(): ImageLoader {
    val context = LocalContext.current.applicationContext
    return remember(context) { TvImageLoaderHolder.get(context) }
}

private object TvImageLoaderHolder {
    @Volatile
    private var instance: ImageLoader? = null

    fun get(context: Context): ImageLoader = instance ?: synchronized(this) {
        instance ?: buildTvImageLoader(context.applicationContext).also { instance = it }
    }

    /** #118：低内存回调时清空图片内存缓存；未初始化时不创建实例。 */
    fun clearMemoryCache() {
        instance?.memoryCache?.clear()
    }

    private fun buildTvImageLoader(context: Context): ImageLoader {
        // 爬虫源图片 CDN 普遍校验 UA + 防盗链 Referer：沿用全局 OkHttp 口径并统一注入请求头，
        // 否则默认 okhttp/x.y UA 会被大量站点图床 403（表现为「源能出数据但海报全灰」）。
        val client = HttpClients.default.newBuilder()
            .addInterceptor(ImageHeaderInterceptor)
            .build()
        return ImageLoader.Builder(context)
            .callFactory(client)
            // 海报 CDN 常带 no-cache/短缓存头：忽略响应缓存头，统一按本地磁盘缓存策略复用，
            // 首页/历史/搜索重复出现的海报不再重复下载。
            .respectCacheHeaders(false)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                // S5-28：内存缓存降到可用内存的 15%（硬上限 64MB），TV 盒子 2~4GB 时
                // 避免首页 30 张 1000×1500 海报在焦点缩放时缓存 2 份把 Graphics 顶到 150MB+。
                val memoryClass = (context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)
                    ?.memoryClass ?: 256
                val maxBytes = (memoryClass * 1024 * 1024 * 0.15).toInt().coerceAtMost(64 * 1024 * 1024)
                MemoryCache.Builder(context)
                    .maxSizeBytes(maxBytes)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache"))
                    .maxSizeBytes(200 * 1024 * 1024) // S5-28：磁盘缓存降到 200MB
                    .build()
            }
            .crossfade(false) // TV 场景关闭 crossfade，减少 GPU 压力
            .build()
    }
}

/** #118：低内存回调（onTrimMemory）时清空 Coil 图片内存缓存；未初始化时不创建实例。 */
fun trimTvImageMemoryCache() {
    TvImageLoaderHolder.clearMemoryCache()
}

/**
 * 图片请求头拦截器：统一注入 UA 与 Referer。
 *
 * - UA 走 [com.tvbox.app.data.network.GlobalUserAgent] 的按域口径（与业务接口一致）；
 * - Referer 取图片自身站点根路径——爬虫图源防盗链普遍只校验「referer 同源」，
 *   这是生态客户端（FongMi Glide 配置）的通行做法；
 * - 调用方已显式设置请求头（如豆瓣特判、spider header 白名单）时不覆盖。
 */
private object ImageHeaderInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val explicitUa = request.header("User-Agent")
        val explicitReferer = request.header("Referer")
        // 设置未推入前 GlobalUserAgent 可能为空：空 UA 会被图床直接拒，回退内置默认。
        val ua = explicitUa ?: com.tvbox.app.data.network.GlobalUserAgent.valueForHost(url.host)
            .ifBlank { com.tvbox.app.domain.UserAgentSetting.Default }
        var builder = request.newBuilder().header("User-Agent", ua)
        if (explicitReferer == null) {
            builder = builder.header("Referer", "${url.scheme}://${url.host}/")
        }
        val response = chain.proceed(builder.build())
        if (response.isSuccessful || explicitReferer != null) return response
        if (response.code != 401 && response.code != 403 && response.code != 404) return response
        // 同源 Referer 被 CDN 防盗链拒绝（白名单只收空参考或站点域）时，去 Referer 再试一次；
        // UA 仍保留，避免第二轮又因 UA 被抓。解决「封面加载不出来 / 海报全灰」。
        response.close()
        val retry = request.newBuilder().header("User-Agent", ua).build()
        return chain.proceed(retry)
    }
}
