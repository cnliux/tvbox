package com.tvbox.app.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull

/**
 * 兼容 MacCMS / spider 返回的 `vod_id` 两种形态：
 * - 数字：`"vod_id": 12345`；
 * - 字符串：`"vod_id": "12345"` 或 `"vod_id": "https://..."`（盘搜、部分 App 源）。
 *
 * 旧实现用 `Long`，遇到字符串 ID 会让整个响应反序列化失败，表现为「源有分类、
 * 列表/详情全空」。这里统一收成字符串，再由 [VodDto] 决定数字 ID 还是代理 ID。
 */
object FlexibleVodId : KSerializer<String> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleVodId", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): String {
        val jsonDecoder = decoder as? JsonDecoder ?: return decoder.decodeString()
        return when (val element: JsonElement = jsonDecoder.decodeJsonElement()) {
            is JsonNull -> ""
            is JsonPrimitive -> element.content
            else -> element.toString()
        }
    }

    override fun serialize(encoder: Encoder, value: String) {
        encoder.encodeString(value)
    }
}
