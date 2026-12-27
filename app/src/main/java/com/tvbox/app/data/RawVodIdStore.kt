package com.tvbox.app.data

/**
 * 字符串 `vod_id` 的代理 ID 映射。
 *
 * 域模型 `Movie.id` / 详情接口仍是 Int（UI、历史、缓存全链路按 Int 索引），
 * 但盘搜类站点和部分 App 源的 `vod_id` 是 URL / 长字符串，不能直接转 Int。
 * 解析列表时给这类 ID 生成一个稳定正数代理 ID，并记住「代理 ID → 原始 ID」；
 * 详情请求前用 [resolve] 还原原始字符串，保证 `ids=` 参数不被改坏。
 *
 * 映射只保存在进程内（有界 LRU）：列表 → 详情是同一会话内的连续操作；
 * 进程重启后从历史直接打开字符串 ID 的影片可能回落为数字串，属于可接受的降级。
 */
object RawVodIdStore {
    private const val MAX_ENTRIES = 4096

    private val ids = object : LinkedHashMap<String, String>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_ENTRIES
    }

    /** 列表阶段的片名：详情响应缺 `vod_name` 时用它兜底（`*Amns` 壳站就是这样）。 */
    private val names = object : LinkedHashMap<String, String>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > MAX_ENTRIES
    }

    private fun key(lineId: String, rawId: String): String = "${lineId.length}:$lineId:$rawId"

    /** 为字符串 ID 生成稳定正数代理 ID，并登记原始值；32-bit 碰撞时线性探测下一个空位。 */
    @Synchronized
    fun surrogate(lineId: String, rawId: String): Int {
        var proxy = fnv1a64(rawId).let { (it xor (it ushr 32)).toInt() and 0x7fffffff }
        if (proxy == 0) proxy = 1
        while (true) {
            val mapKey = key(lineId, proxy.toString())
            val existing = ids[mapKey]
            if (existing == null || existing == rawId) {
                ids[mapKey] = rawId
                return proxy
            }
            proxy = if (proxy == Int.MAX_VALUE) 1 else proxy + 1
        }
    }

    private fun fnv1a64(value: String): Long {
        var hash = -3750763034362895579L
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            hash = hash xor (byte.toLong() and 0xFF)
            hash *= 1099511628211L
        }
        return hash
    }

    /** 详情请求前还原原始 ID；没有登记（数字 ID / 跨进程）时返回 null，调用方回落 `id.toString()`。 */
    @Synchronized
    fun resolve(lineId: String, id: Int): String? = ids[key(lineId, id.toString())]

    /** 记录列表里的片名，供详情缺片名时兜底。 */
    @Synchronized
    fun rememberName(lineId: String, rawId: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        names[key(lineId, rawId)] = clean
    }

    /** 取列表阶段记下的片名；没有则 null。 */
    @Synchronized
    fun nameOf(lineId: String, rawId: String): String? =
        if (rawId.isBlank()) null else names[key(lineId, rawId)]

    @Synchronized
    fun clear() {
        ids.clear()
        names.clear()
    }
}
