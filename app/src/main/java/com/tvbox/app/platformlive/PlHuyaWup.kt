package com.tvbox.app.platformlive

/**
 * 虎牙 WUP `getCdnTokenInfoEx` 客户端——pure_live 长租约的来源。
 *
 * 网页 anti-code 的 FLV 地址在 CDN 侧约 125 秒就会被服务端正常关闭；WUP 返回的
 * `sFlvToken` 是平台签发的长租约签名材料，pure_live 用它做「持续单次打开」验证，
 * 因此不会出现两分钟一断。请求体是 TUP3 封装（4 字节长度 + RequestPacket TARS），
 * 响应 sBuffer 是 map<string, byte[]>，取 "tRsp" 再解 `GetCdnTokenExResp`。
 */
internal object PlHuyaWup {

    data class Token(
        /** 服务端签发的 anti-code 模板（含 fm 占位符）。 */
        val antiCode: String,
        val expireSeconds: Int,
    )

    private const val WUP_URL = "https://wup.huya.com"
    private const val SERVANT = "liveui"
    private const val FUNCTION = "getCdnTokenInfoEx"

    suspend fun fetchToken(streamName: String, userAgent: String): Token? {
        if (streamName.isBlank()) return null
        val payload = buildRequest(streamName, userAgent)
        val body = PlHttp.postBytes(
            WUP_URL,
            payload,
            "application/x-wup",
            mapOf(
                "Origin" to "https://www.huya.com",
                "Referer" to "https://www.huya.com/",
                "User-Agent" to userAgent,
            ),
        )
        return parseResponse(body)
    }

    private fun buildRequest(streamName: String, userAgent: String): ByteArray {
        // GetCdnTokenExReq：sStreamName(1)、tId(3, HuyaUserId{sHuYaUA=3})、iAppId(4)。
        // TUP3 的 tReq 值是「以 tag0 开头的 struct」：必须带 STRUCT_BEGIN/END 包装，
        // 否则服务端会按 struct 解析时在 tag0 读到 string 并报 type mismatch。
        val inner = PlTars.Writer().apply {
            writeStructBegin(0)
            writeString("", 0)
            writeString(streamName, 1)
            writeInt(0L, 2)
            writeStructBegin(3)
            writeString(userAgent, 3)
            writeStructEnd()
            writeInt(66L, 4)
            writeStructEnd()
        }.toByteArray()

        // RequestPacket：iVersion=3(TUP3)、servant、func、sBuffer(TUP3 newData)。
        val newData = PlTars.Writer().apply {
            writeHeadMapWithBytes("tReq", inner)
        }.toByteArray()

        val packet = PlTars.Writer().apply {
            writeInt(3L, 1)
            writeInt(0L, 2)
            writeInt(0L, 3)
            writeInt(0L, 4)
            writeString(SERVANT, 5)
            writeString(FUNCTION, 6)
            writeBytes(newData, 7)
            writeInt(0L, 8)
            writeEmptyMap(9)
            writeEmptyMap(10)
        }.toByteArray()

        // TUP3 头：4 字节大端总长度（含自身）。
        val total = packet.size + 4
        val out = ByteArray(total)
        out[0] = ((total ushr 24) and 0xFF).toByte()
        out[1] = ((total ushr 16) and 0xFF).toByte()
        out[2] = ((total ushr 8) and 0xFF).toByte()
        out[3] = (total and 0xFF).toByte()
        packet.copyInto(out, 4)
        return out
    }

    private fun parseResponse(body: ByteArray): Token? {
        // 这里只校验「4 字节长度头 + 至少 4 字节包体」的最小长度；后续 readBytes/readString/
        // readInt 的字段级越界防御统一依赖 [PlTars.Reader] 内部边界校验（畸形响应抛 IOException，
        // 由调用方 runCatching 兜底），无需在此重复校验。
        if (body.size < 8) return null
        val packet = PlTars.Reader(body, 4)
        val sBuffer = packet.readBytes(7) ?: return null
        val map = PlTars.Reader(sBuffer).readStringBytesMap(0)
        val rsp = map["tRsp"] ?: return null
        val reader = PlTars.Reader(rsp)
        val antiCode = reader.readString(0)
        val expire = reader.readInt(1).toInt()
        if (antiCode.isBlank()) return null
        return Token(antiCode = antiCode, expireSeconds = expire)
    }

    /** TUP3 newData 是 map<string, byte[]>：head(MAP, tag) + size + key(tag0) + value(tag1)。 */
    private fun PlTars.Writer.writeHeadMapWithBytes(key: String, value: ByteArray) {
        writeMapHead(1, 0)
        writeString(key, 0)
        writeBytes(value, 1)
    }
}
