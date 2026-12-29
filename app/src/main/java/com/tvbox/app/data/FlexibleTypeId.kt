package com.tvbox.app.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * MacCMS 的 `type_id` 在不同生态里既可能是数字，也可能是字符串（如 `"movie"`/`"tv"`，
 * webtv 的 Tg 豆瓣类站点就是这样）。旧实现按 Int 强解，整包 decode 直接抛错，
 * 表现正是「源能显示、分类和影片全空」。
 *
 * 这里统一映射成稳定的正整数：数字原样使用；非数字取稳定的正 hash，
 * 保证同一分类在分类列表、屏蔽表与缓存 key 中一致。真正发给 spider 的参数
 * 由 [com.tvbox.app.spider.SpiderApi] 用原始字符串还原。
 */
object FlexibleTypeId : KSerializer<Int> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleTypeId", PrimitiveKind.INT)

    override fun deserialize(decoder: Decoder): Int {
        val input = decoder as? JsonDecoder ?: return 0
        val element = input.decodeJsonElement()
        if (element is JsonNull) return 0
        val raw = element.jsonPrimitive.content
        if (raw == "null") return 0
        return toInt(raw)
    }

    override fun serialize(encoder: Encoder, value: Int) {
        val output = encoder as? JsonEncoder
        if (output != null) output.encodeJsonElement(JsonPrimitive(value)) else encoder.encodeInt(value)
    }

    fun toInt(raw: String): Int {
        val text = raw.trim()
        if (text.isEmpty()) return 0
        text.toIntOrNull()?.let { return it }
        val hash = text.hashCode()
        return if (hash == Int.MIN_VALUE) 1 else (hash and Int.MAX_VALUE).coerceAtLeast(1)
    }
}
