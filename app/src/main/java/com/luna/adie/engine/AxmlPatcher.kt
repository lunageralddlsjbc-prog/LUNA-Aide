package com.luna.adie.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object AxmlPatcher {

    fun patchManifest(
        axmlBytes: ByteArray,
        oldPkg: String,
        newPkg: String,
        keepActivityClass: String,
        oldLabel: String,
        newLabel: String
    ): ByteArray {
        if (axmlBytes.size < 36) return axmlBytes
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)

        val fileType = buf.getShort(0).toInt() and 0xFFFF
        val spType = buf.getShort(8).toInt() and 0xFFFF
        if (fileType != 0x0003 || spType != 0x0001) return axmlBytes

        val spStart = 8
        val spHeaderSize = buf.getShort(spStart + 2).toInt() and 0xFFFF
        val spChunkSize = buf.getInt(spStart + 4)
        val stringCount = buf.getInt(spStart + 8)
        val styleCount = buf.getInt(spStart + 12)
        val flags = buf.getInt(spStart + 16)
        val stringsStart = buf.getInt(spStart + 20)
        val stylesStart = buf.getInt(spStart + 24)
        val isUtf8 = (flags and 0x100) != 0

        val oldOffsets = IntArray(stringCount) { i ->
            buf.getInt(spStart + spHeaderSize + i * 4)
        }

        val strings = MutableList(stringCount) { i ->
            val absOff = spStart + stringsStart + oldOffsets[i]
            val decoded = if (isUtf8) readUtf8(axmlBytes, absOff) else readUtf16(axmlBytes, absOff)
            when {
                decoded == oldLabel -> newLabel
                decoded == oldPkg -> newPkg
                decoded == keepActivityClass -> decoded
                decoded.startsWith("$oldPkg.") -> newPkg + decoded.removePrefix(oldPkg)
                else -> decoded
            }
        }

        val newStringData = ByteArrayOutputStream()
        val newOffsets = IntArray(stringCount)
        for (i in 0 until stringCount) {
            newOffsets[i] = newStringData.size()
            if (isUtf8) writeUtf8(newStringData, strings[i]) else writeUtf16(newStringData, strings[i])
        }
        while (newStringData.size() % 4 != 0) newStringData.write(0)

        val newStringsBytes = newStringData.toByteArray()
        val newStringsStart = spHeaderSize + (stringCount + styleCount) * 4
        val oldStylesAbsStart = if (styleCount > 0 && stylesStart > 0) spStart + stylesStart else spStart + spChunkSize
        val stylesLength = (spStart + spChunkSize - oldStylesAbsStart).coerceAtLeast(0)
        val newStylesStart = if (styleCount > 0 && stylesStart > 0) newStringsStart + newStringsBytes.size else 0
        val newSpChunkSize = newStringsStart + newStringsBytes.size + stylesLength

        val afterSpOffset = spStart + spChunkSize
        val tailLength = axmlBytes.size - afterSpOffset
        val newTotalSize = 8 + newSpChunkSize + tailLength

        val out = ByteBuffer.allocate(newTotalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(0x0003)
        out.putShort(8)
        out.putInt(newTotalSize)

        out.putShort(0x0001)
        out.putShort(spHeaderSize.toShort())
        out.putInt(newSpChunkSize)
        out.putInt(stringCount)
        out.putInt(styleCount)
        out.putInt(flags and 1.inv())
        out.putInt(newStringsStart)
        out.putInt(newStylesStart)

        newOffsets.forEach { out.putInt(it) }
        for (i in 0 until styleCount) {
            out.putInt(buf.getInt(spStart + spHeaderSize + (stringCount + i) * 4))
        }
        out.put(newStringsBytes)
        if (stylesLength > 0) out.put(axmlBytes, oldStylesAbsStart, stylesLength)
        if (tailLength > 0) out.put(axmlBytes, afterSpOffset, tailLength)
        return out.array()
    }

    private fun readUtf8(data: ByteArray, offset: Int): String {
        var pos = offset
        val c1 = data[pos++].toInt() and 0xFF
        if ((c1 and 0x80) != 0) pos++
        var byteLen = data[pos++].toInt() and 0xFF
        if ((byteLen and 0x80) != 0) {
            byteLen = ((byteLen and 0x7F) shl 8) or (data[pos++].toInt() and 0xFF)
        }
        return String(data, pos, byteLen, Charsets.UTF_8)
    }

    private fun writeUtf8(out: ByteArrayOutputStream, str: String) {
        val bytes = str.toByteArray(Charsets.UTF_8)
        writeUtf8Len(out, str.length)
        writeUtf8Len(out, bytes.size)
        out.write(bytes)
        out.write(0)
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len > 0x7F) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len)
        }
    }

    private fun readUtf16(data: ByteArray, offset: Int): String {
        var pos = offset
        var len = ((data[pos + 1].toInt() and 0xFF) shl 8) or (data[pos].toInt() and 0xFF)
        pos += 2
        if ((len and 0x8000) != 0) {
            val low = ((data[pos + 1].toInt() and 0xFF) shl 8) or (data[pos].toInt() and 0xFF)
            pos += 2
            len = ((len and 0x7FFF) shl 16) or low
        }
        return String(data, pos, len * 2, Charsets.UTF_16LE)
    }

    private fun writeUtf16(out: ByteArrayOutputStream, str: String) {
        val len = str.length
        if (len > 0x7FFF) {
            val hi = ((len shr 16) and 0x7FFF) or 0x8000
            val lo = len and 0xFFFF
            out.write(hi and 0xFF); out.write((hi shr 8) and 0xFF)
            out.write(lo and 0xFF); out.write((lo shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF); out.write((len shr 8) and 0xFF)
        }
        out.write(str.toByteArray(Charsets.UTF_16LE))
        out.write(0); out.write(0)
    }
}
