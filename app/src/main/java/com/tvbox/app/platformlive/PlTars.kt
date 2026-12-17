package com.tvbox.app.platformlive

import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * 精简 TARS 编解码（只覆盖虎牙 WUP `getCdnTokenInfoEx` 需要的类型）。
 *
 * 对应 pure_live `core/tars/codec/tars_output_stream.dart` 与
 * `tars_input_stream.dart`：head = (tag << 4) | type，tag >= 15 时下一字节补 tag；
 * 整数按取值范围选 ZERO_TAG/BYTE/SHORT/INT/LONG，大端；字符串按长度选 STRING1/STRING4；
 * 字节数组是 SIMPLE_LIST(BYTE)；map 是 MAP + 长度 + 每项 key(tag0)/value(tag1)。
 *
 * 只做本场景所需的最小子集：不做 struct 反射，字段由调用方按 tag 顺序显式写读。
 */
internal object PlTars {

    const val TYPE_BYTE = 0
    const val TYPE_SHORT = 1
    const val TYPE_INT = 2
    const val TYPE_LONG = 3
    const val TYPE_FLOAT = 4
    const val TYPE_DOUBLE = 5
    const val TYPE_STRING1 = 6
    const val TYPE_STRING4 = 7
    const val TYPE_MAP = 8
    const val TYPE_LIST = 9
    const val TYPE_STRUCT_BEGIN = 10
    const val TYPE_STRUCT_END = 11
    const val TYPE_ZERO_TAG = 12
    const val TYPE_SIMPLE_LIST = 13

    class Writer {
        private val out = ByteArrayOutputStream(256)

        fun toByteArray(): ByteArray = out.toByteArray()

        internal fun writeHead(type: Int, tag: Int) {
            if (tag < 15) {
                out.write((tag shl 4) or type)
            } else {
                out.write((15 shl 4) or type)
                out.write(tag)
            }
        }

        fun writeInt(value: Long, tag: Int) {
            when {
                value == 0L -> writeHead(TYPE_ZERO_TAG, tag)
                value in -128L..127L -> {
                    writeHead(TYPE_BYTE, tag)
                    out.write(value.toInt() and 0xFF)
                }
                value in -32768L..32767L -> {
                    writeHead(TYPE_SHORT, tag)
                    writeBigEndian(value, 2)
                }
                value in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() -> {
                    writeHead(TYPE_INT, tag)
                    writeBigEndian(value, 4)
                }
                else -> {
                    writeHead(TYPE_LONG, tag)
                    writeBigEndian(value, 8)
                }
            }
        }

        fun writeString(value: String, tag: Int) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            if (bytes.size > 255) {
                writeHead(TYPE_STRING4, tag)
                writeBigEndian(bytes.size.toLong(), 4)
            } else {
                writeHead(TYPE_STRING1, tag)
                writeBigEndian(bytes.size.toLong(), 1)
            }
            out.write(bytes)
        }

        fun writeBytes(value: ByteArray, tag: Int) {
            writeHead(TYPE_SIMPLE_LIST, tag)
            writeHead(TYPE_BYTE, 0)
            writeInt(value.size.toLong(), 0)
            out.write(value)
        }

        fun writeMapHead(size: Int, tag: Int) {
            writeHead(TYPE_MAP, tag)
            writeInt(size.toLong(), 0)
        }

        fun writeEmptyMap(tag: Int) {
            writeHead(TYPE_MAP, tag)
            writeInt(0L, 0)
        }

        fun writeStructBegin(tag: Int) = writeHead(TYPE_STRUCT_BEGIN, tag)

        fun writeStructEnd() = writeHead(TYPE_STRUCT_END, 0)

        private fun writeBigEndian(value: Long, size: Int) {
            for (index in size - 1 downTo 0) {
                out.write(((value shr (8 * index)) and 0xFF).toInt())
            }
        }
    }

    class Reader(
        private val data: ByteArray,
        private var pos: Int = 0,
    ) {
        fun remaining(): Int = data.size - pos

        fun position(): Int = pos

        fun seek(offset: Int) {
            pos = offset
        }

        private fun readByte(): Int {
            require(pos < data.size) { "TARS 数据提前结束" }
            return data[pos++].toInt() and 0xFF
        }

        private fun readSigned(size: Int): Long {
            var value = 0L
            repeat(size) { value = (value shl 8) or readByte().toLong() }
            val shift = 64 - size * 8
            return (value shl shift) shr shift
        }

        /** 读 head，返回 type；tag 通过 [headTag] 暴露。 */
        private var lastTag = -1
        private var lastType = -1

        fun headTag(): Int = lastTag

        fun readHead(): Int {
            val first = readByte()
            val type = first and 0x0F
            var tag = (first shr 4) and 0x0F
            if (tag == 15) tag = readByte()
            lastTag = tag
            lastType = type
            return type
        }

        /** 读一个 TARS 整数（长度/数量字段用，不是固定 4 字节）。 */
        private fun readIntValue(): Int {
            return when (val type = readHead()) {
                TYPE_ZERO_TAG -> 0
                TYPE_BYTE -> readSigned(1).toInt()
                TYPE_SHORT -> readSigned(2).toInt()
                TYPE_INT -> readSigned(4).toInt()
                TYPE_LONG -> readSigned(8).toInt()
                else -> throw IllegalArgumentException("长度字段不是整数（type=$type）")
            }
        }

        /** 若下一个 head 是 STRUCT_BEGIN，消费它并进入结构体。 */
        private fun enterStructIfNeeded() {
            if (lastType == TYPE_STRUCT_BEGIN) {
                lastType = readHead()
            }
        }

        /** 跳过当前 head 对应的值。 */
        fun skipField(type: Int) {
            when (type) {
                TYPE_BYTE -> readByte()
                TYPE_SHORT -> skip(2)
                TYPE_INT -> skip(4)
                TYPE_LONG -> skip(8)
                TYPE_FLOAT -> skip(4)
                TYPE_DOUBLE -> skip(8)
                TYPE_STRING1 -> skip(readByte())
                TYPE_STRING4 -> skip(readSigned(4).toInt())
                TYPE_MAP -> {
                    val size = readIntValue()
                    repeat(size) {
                        val keyType = readHead()
                        skipField(keyType)
                        val valueType = readHead()
                        skipField(valueType)
                    }
                }
                TYPE_LIST -> {
                    val size = readIntValue()
                    repeat(size) {
                        val itemType = readHead()
                        skipField(itemType)
                    }
                }
                TYPE_SIMPLE_LIST -> {
                    readHead() // element type
                    val size = readIntValue()
                    skip(size)
                }
                TYPE_STRUCT_BEGIN -> {
                    while (true) {
                        val inner = readHead()
                        if (inner == TYPE_STRUCT_END) break
                        skipField(inner)
                    }
                }
                TYPE_ZERO_TAG -> Unit
                TYPE_STRUCT_END -> Unit
                else -> throw IllegalArgumentException("未知 TARS 类型 $type")
            }
        }

        /** 跳到指定 tag；返回 false 表示不存在。 */
        fun skipToTag(target: Int): Boolean {
            while (remaining() > 0) {
                val start = pos
                val type = readHead()
                val tag = lastTag
                if (tag == target) {
                    pos = start
                    readHead()
                    return true
                }
                if (type == TYPE_STRUCT_END || tag > target) {
                    pos = start
                    return false
                }
                skipField(type)
            }
            return false
        }

        fun readInt(tag: Int): Long {
            if (!skipToTag(tag)) return 0L
            enterStructIfNeeded()
            return when (val type = lastType) {
                TYPE_ZERO_TAG -> 0L
                TYPE_BYTE -> readSigned(1)
                TYPE_SHORT -> readSigned(2)
                TYPE_INT -> readSigned(4)
                TYPE_LONG -> readSigned(8)
                else -> throw IllegalArgumentException("tag $tag 不是整数（type=$type）")
            }
        }

        fun readString(tag: Int): String {
            if (!skipToTag(tag)) return ""
            enterStructIfNeeded()
            val type = lastType
            val size = when (type) {
                TYPE_STRING1 -> readByte()
                TYPE_STRING4 -> readSigned(4).toInt()
                else -> throw IllegalArgumentException("tag $tag 不是字符串（type=$type）")
            }
            if (size <= 0) return ""
            return takeBytes(size).toString(Charsets.UTF_8)
        }

        fun readBytes(tag: Int): ByteArray? {
            if (!skipToTag(tag)) return null
            enterStructIfNeeded()
            val type = lastType
            if (type != TYPE_SIMPLE_LIST) throw IllegalArgumentException("tag $tag 不是字节数组（type=$type）")
            readHead() // element type = BYTE
            val size = readIntValue()
            return takeBytes(size)
        }

        /** 读 map<string, byte[]>（TUP3 的 sBuffer：key "tRsp" → TARS 字节）。 */
        fun readStringBytesMap(tag: Int): Map<String, ByteArray> {
            if (!skipToTag(tag)) return emptyMap()
            enterStructIfNeeded()
            val type = lastType
            if (type != TYPE_MAP) throw IllegalArgumentException("tag $tag 不是 map（type=$type）")
            val size = readIntValue()
            val result = LinkedHashMap<String, ByteArray>(size)
            repeat(size) {
                val keyType = readHead()
                if (keyType != TYPE_STRING1 && keyType != TYPE_STRING4) {
                    throw IllegalArgumentException("map key 不是字符串（type=$keyType）")
                }
                val keyLen = if (keyType == TYPE_STRING1) readByte() else readSigned(4).toInt()
                val key = takeBytes(keyLen).toString(Charsets.UTF_8)
                val valueType = readHead()
                if (valueType != TYPE_SIMPLE_LIST) throw IllegalArgumentException("map value 不是字节数组")
                readHead()
                val valueLen = readIntValue()
                val value = takeBytes(valueLen)
                result[key] = value
            }
            return result
        }

        /**
         * 读取 [size] 字节并前移游标：畸形响应（长度为负或越过数据末尾）统一抛
         * [IOException]，避免 copyOfRange 抛 ArrayIndexOutOfBoundsException 外泄语义。
         */
        private fun takeBytes(size: Int): ByteArray {
            // 用减法比较避免 pos + size 整型溢出；pos 越界（skip 可能推过末尾）时右侧为负同样抛错。
            if (size < 0 || size > data.size - pos) throw IOException("TARS 响应越界")
            val bytes = data.copyOfRange(pos, pos + size)
            pos += size
            return bytes
        }

        private fun skip(count: Int) {
            pos += count.coerceAtLeast(0)
        }
    }
}
