package com.breno2840.voxal.core.peerjs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * PeerJS 1.5.4 BinaryPack codec.
 *
 * Implements the scalar, UTF-8 string, array and map types used by Voxal's
 * JSON-shaped room messages. Raw binary values and extension types are rejected
 * rather than being converted to an incompatible representation.
 */
internal object PeerJsBinaryPack {
    fun encodeJson(json: String): ByteArray {
        val element = Json.parseToJsonElement(json)
        val output = ByteArrayOutputStream()
        writeElement(output, element)
        return output.toByteArray()
    }

    fun decodeJson(bytes: ByteArray): String {
        val reader = Reader(bytes)
        val element = reader.readElement()
        require(reader.isAtEnd()) { "Trailing bytes after PeerJS BinaryPack value." }
        return element.toString()
    }

    private fun writeElement(out: ByteArrayOutputStream, value: JsonElement) {
        when (value) {
            JsonNull -> out.write(0xc0)
            is JsonObject -> {
                writeLength(out, value.size, 0x80, 0xde, 0xdf)
                value.forEach { (key, item) ->
                    writeString(out, key)
                    writeElement(out, item)
                }
            }
            is JsonArray -> {
                writeLength(out, value.size, 0x90, 0xdc, 0xdd)
                value.forEach { writeElement(out, it) }
            }
            is JsonPrimitive -> when {
                value.isString -> writeString(out, value.content)
                value.content == "true" -> out.write(0xc3)
                value.content == "false" -> out.write(0xc2)
                else -> writeNumber(out, value.content)
            }
        }
    }

    private fun writeString(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        when {
            bytes.size <= 15 -> out.write(0xb0 + bytes.size)
            bytes.size <= 0xffff -> {
                out.write(0xd8)
                writeUnsigned(out, bytes.size.toLong(), 2)
            }
            else -> {
                out.write(0xd9)
                writeUnsigned(out, bytes.size.toLong(), 4)
            }
        }
        out.write(bytes)
    }

    private fun writeNumber(out: ByteArrayOutputStream, raw: String) {
        val number = raw.toDoubleOrNull() ?: error("Unsupported BinaryPack number: $raw")
        val integer = raw.toLongOrNull()
        if (integer != null && number == integer.toDouble()) {
            when {
                integer in -32L..127L -> out.write(integer.toInt() and 0xff)
                integer in 0L..255L -> {
                    out.write(0xcc)
                    writeUnsigned(out, integer, 1)
                }
                integer in -128L..127L -> {
                    out.write(0xd0)
                    writeSigned(out, integer, 1)
                }
                integer in 0L..65535L -> {
                    out.write(0xcd)
                    writeUnsigned(out, integer, 2)
                }
                integer in -32768L..32767L -> {
                    out.write(0xd1)
                    writeSigned(out, integer, 2)
                }
                integer in 0L..0xffffffffL -> {
                    out.write(0xce)
                    writeUnsigned(out, integer, 4)
                }
                integer in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() -> {
                    out.write(0xd2)
                    writeSigned(out, integer, 4)
                }
                else -> {
                    out.write(0xcb)
                    val bits = java.lang.Double.doubleToLongBits(number)
                    writeUnsigned(out, bits, 8)
                }
            }
        } else {
            out.write(0xcb)
            writeUnsigned(out, java.lang.Double.doubleToLongBits(number), 8)
        }
    }

    private fun writeLength(out: ByteArrayOutputStream, length: Int, fixBase: Int, code16: Int, code32: Int) {
        when {
            length <= 15 -> out.write(fixBase + length)
            length <= 0xffff -> {
                out.write(code16)
                writeUnsigned(out, length.toLong(), 2)
            }
            else -> {
                out.write(code32)
                writeUnsigned(out, length.toLong(), 4)
            }
        }
    }

    private fun writeUnsigned(out: ByteArrayOutputStream, value: Long, count: Int) {
        for (shift in (count - 1) * 8 downTo 0 step 8) {
            out.write(((value ushr shift) and 0xff).toInt())
        }
    }

    private fun writeSigned(out: ByteArrayOutputStream, value: Long, count: Int) =
        writeUnsigned(out, value, count)

    private class Reader(private val bytes: ByteArray) {
        private var offset = 0

        fun isAtEnd() = offset == bytes.size

        fun readElement(): JsonElement {
            val code = readByte()
            return when {
                code < 0x80 -> JsonPrimitive(code)
                (code xor 0xe0) < 0x20 -> JsonPrimitive((code xor 0xe0) - 32)
                (code xor 0xb0) <= 15 -> JsonPrimitive(readUtf8(code xor 0xb0))
                (code xor 0x90) <= 15 -> readArray(code xor 0x90)
                (code xor 0x80) <= 15 -> readMap(code xor 0x80)
                else -> when (code) {
                    0xc0, 0xc1 -> JsonNull
                    0xc2 -> JsonPrimitive(false)
                    0xc3 -> JsonPrimitive(true)
                    0xcc -> JsonPrimitive(readUnsigned(1))
                    0xcd -> JsonPrimitive(readUnsigned(2))
                    0xce -> JsonPrimitive(readUnsigned(4))
                    0xcf -> JsonPrimitive(readUnsigned(8).toString())
                    0xd0 -> JsonPrimitive(readSigned(1))
                    0xd1 -> JsonPrimitive(readSigned(2))
                    0xd2 -> JsonPrimitive(readSigned(4))
                    0xd3 -> JsonPrimitive(readSigned(8).toString())
                    0xcb -> JsonPrimitive(java.lang.Double.longBitsToDouble(readUnsigned(8)).toString())
                    0xd8 -> JsonPrimitive(readUtf8(readUnsigned(2).toInt()))
                    0xd9 -> JsonPrimitive(readUtf8(readUnsigned(4).toInt()))
                    0xdc -> readArray(readUnsigned(2).toInt())
                    0xdd -> readArray(readUnsigned(4).toInt())
                    0xde -> readMap(readUnsigned(2).toInt())
                    0xdf -> readMap(readUnsigned(4).toInt())
                    else -> error("Unsupported PeerJS BinaryPack type 0x${code.toString(16)}.")
                }
            }
        }

        private fun readArray(count: Int): JsonArray {
            require(count >= 0 && count <= remaining()) { "Invalid BinaryPack array length." }
            return JsonArray(List(count) { readElement() })
        }

        private fun readMap(count: Int): JsonObject {
            require(count >= 0 && count <= remaining() / 2) { "Invalid BinaryPack map length." }
            val values = LinkedHashMap<String, JsonElement>(count)
            repeat(count) {
                val key = readElement()
                require(key is JsonPrimitive && key.isString) { "BinaryPack object key must be a string." }
                values[key.content] = readElement()
            }
            return JsonObject(values)
        }

        private fun readUtf8(length: Int): String {
            require(length >= 0 && length <= remaining()) { "Invalid BinaryPack string length." }
            val value = bytes.copyOfRange(offset, offset + length).toString(Charsets.UTF_8)
            offset += length
            return value
        }

        private fun readByte(): Int {
            require(offset < bytes.size) { "Unexpected end of PeerJS BinaryPack data." }
            return bytes[offset++].toInt() and 0xff
        }

        private fun readUnsigned(count: Int): Long {
            require(count in 1..8 && remaining() >= count) { "Unexpected end of BinaryPack integer." }
            var result = 0L
            repeat(count) { result = (result shl 8) or readByte().toLong() }
            return result
        }

        private fun readSigned(count: Int): Long {
            val unsigned = readUnsigned(count)
            val bits = count * 8
            return if (bits == 64) unsigned else if ((unsigned and (1L shl (bits - 1))) != 0L) {
                unsigned - (1L shl bits)
            } else unsigned
        }

        private fun remaining() = bytes.size - offset
    }
}
