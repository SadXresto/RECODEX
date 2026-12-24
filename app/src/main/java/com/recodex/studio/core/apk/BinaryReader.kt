package com.recodex.studio.core.apk

/** Small little-endian reader with bounds checks. Throws [ApkFormatException] on malformed input. */
internal class BinaryReader(private val data: ByteArray, var position: Int = 0) {

    fun require(count: Int) {
        if (count < 0 || position < 0 || position + count > data.size) {
            throw ApkFormatException("Unexpected end of data at offset $position (need $count bytes)")
        }
    }

    fun u8(): Int {
        require(1)
        return data[position++].toInt() and 0xFF
    }

    fun u16(): Int {
        require(2)
        val v = (data[position].toInt() and 0xFF) or ((data[position + 1].toInt() and 0xFF) shl 8)
        position += 2
        return v
    }

    fun i16(): Int = u16().toShort().toInt()

    fun u32(): Long {
        require(4)
        val v = (data[position].toLong() and 0xFF) or
            ((data[position + 1].toLong() and 0xFF) shl 8) or
            ((data[position + 2].toLong() and 0xFF) shl 16) or
            ((data[position + 3].toLong() and 0xFF) shl 24)
        position += 4
        return v
    }

    fun i32(): Int = u32().toInt()

    fun u64(): Long {
        val lo = u32()
        val hi = u32()
        return lo or (hi shl 32)
    }

    fun skip(count: Int) {
        require(count)
        position += count
    }

    fun slice(start: Int, length: Int): ByteArray {
        if (start < 0 || length < 0 || start + length > data.size) {
            throw ApkFormatException("Slice out of bounds: start=$start length=$length size=${data.size}")
        }
        return data.copyOfRange(start, start + length)
    }
}

class ApkFormatException(message: String) : Exception(message)

internal fun ByteArray.intLE(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        ((this[offset + 2].toInt() and 0xFF) shl 16) or
        ((this[offset + 3].toInt() and 0xFF) shl 24)

internal fun ByteArray.shortLE(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

internal fun ByteArray.longLE(offset: Int): Long =
    (intLE(offset).toLong() and 0xFFFFFFFFL) or (intLE(offset + 4).toLong() shl 32)

internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
