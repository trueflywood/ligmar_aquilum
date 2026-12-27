package com.trueflywood.ligmaraquilum.ligmar.explain

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Положение несжатой записи внутри APK. */
internal data class ApkEntry(val offset: Long, val length: Long) {
    companion object {
        fun find(apk: File, name: String): ApkEntry? = RandomAccessFile(apk, "r").use { file ->
            val size = file.length()
            val tailSize = minOf(size, 65_557L).toInt()
            val tail = read(file, size - tailSize, tailSize)
            var eocd = tailSize - 22
            while (eocd >= 0 && tail.getInt(eocd) != 0x06054b50) eocd--
            if (eocd < 0) return null
            val dirSize = tail.getInt(eocd + 12).toLong() and 0xffffffffL
            val dirOffset = tail.getInt(eocd + 16).toLong() and 0xffffffffL
            if (dirSize <= 0 || dirSize > 64L * 1024 * 1024) return null
            val dir = read(file, dirOffset, dirSize.toInt())
            val wanted = name.toByteArray(Charsets.UTF_8)
            var pos = 0
            while (pos + 46 <= dir.limit() && dir.getInt(pos) == 0x02014b50) {
                val method = dir.getShort(pos + 10).toInt() and 0xffff
                val length = dir.getInt(pos + 24).toLong() and 0xffffffffL
                val nameLen = dir.getShort(pos + 28).toInt() and 0xffff
                val extraLen = dir.getShort(pos + 30).toInt() and 0xffff
                val commentLen = dir.getShort(pos + 32).toInt() and 0xffff
                val local = dir.getInt(pos + 42).toLong() and 0xffffffffL
                if (nameLen == wanted.size && (0 until nameLen).all { dir.get(pos + 46 + it) == wanted[it] }) {
                    if (method != 0) return null
                    val header = read(file, local, 30)
                    if (header.getInt(0) != 0x04034b50) return null
                    val skip = (header.getShort(26).toInt() and 0xffff) + (header.getShort(28).toInt() and 0xffff)
                    return ApkEntry(local + 30 + skip, length)
                }
                pos += 46 + nameLen + extraLen + commentLen
            }
            null
        }

        private fun read(file: RandomAccessFile, offset: Long, length: Int): ByteBuffer {
            val bytes = ByteArray(length)
            file.seek(offset)
            file.readFully(bytes)
            return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        }
    }
}
