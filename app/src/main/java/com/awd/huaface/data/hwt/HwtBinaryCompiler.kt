package com.awd.huaface.data.hwt

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin compiler & verifier for Huawei Watch Theme v2 binary payloads (`com.huawei.watchface` / `watchface.bin`).
 *
 * Binary layout (verified against real Huawei Watch GT / Watch Fit / Band packages):
 * - Header (16 B, little-endian): u16 version (2), u16 layoutLen, u32 tableLen (8 * N), u32 binLen (8 + sum(img)), u32 reserved (0)
 * - Layout: protobuf Watchface v2 message (Element -> Layer -> Single_Res / Combined_Res / Hand_Res)
 * - Table: N entries of { u32 offsetFromBinStart, u32 size }
 * - Bin: 8-byte signature (`55 55 55 55 01 00 00 01`) followed by ARGB8888+RLE image blobs back to back
 */
object HwtBinaryCompiler {

    const val VERSION_V2 = 2
    const val HEADER_SIZE = 16
    const val SIGNATURE_SIZE = 8
    const val TABLE_ENTRY_SIZE = 8
    const val IMAGE_MAGIC_ARGB8888 = 0x88882345.toInt()
    const val IMAGE_HEADER_SIZE = 8

    val DEFAULT_SIGNATURE = byteArrayOf(0x55, 0x55, 0x55, 0x55, 0x01, 0x00, 0x00, 0x01)

    // ElementLabel enum
    const val LABEL_BACKGROUND = 0
    const val LABEL_TIME = 1
    const val LABEL_DATE = 2
    const val LABEL_WIDGET = 3

    // LayerDrawType enum
    const val DRAW_SINGLE_RES = 1
    const val DRAW_COMBINED_RES = 3
    const val DRAW_HAND_RES = 5

    // AmbientMode enum
    const val AMBIENT_NORMAL_ONLY = 0
    const val AMBIENT_ONLY = 1

    // AlignType enum
    const val ALIGN_LEFT = 0
    const val ALIGN_CENTER = 1
    const val ALIGN_RIGHT = 2

    // Verified Huawei Watchface value_type IDs
    const val VAL_STEPS = 0
    const val VAL_HEART_RATE = 2
    const val VAL_TEMPERATURE = 4
    const val VAL_POWER = 9
    const val VAL_HOUR = 12
    const val VAL_MINUTE = 13
    const val VAL_DATE = 17
    const val VAL_HOUR_HIGH = 59
    const val VAL_HOUR_LOW = 60
    const val VAL_MINUTE_HIGH = 61
    const val VAL_MINUTE_LOW = 62
    const val VAL_HOUR_RATIO = 150
    const val VAL_MINUTE_RATIO = 153
    const val VAL_SECOND_RATIO = 154

    // Verified Huawei Container data_type IDs for ELEMENT_LABEL_WIDGET
    const val WIDGET_DATA_STEPS = 10
    const val WIDGET_DATA_HEART_RATE = 11
    const val WIDGET_DATA_POWER = 17

    // Container data_type generik/tidak diketahui. Dipakai untuk cuaca (value_type
    // VAL_TEMPERATURE=4 yang terverifikasi) karena data_type container cuaca belum
    // terverifikasi; container tetap disertakan sebab firmware mewajibkannya untuk
    // layer widget. Belum teruji di jam fisik.
    const val WIDGET_DATA_UNKNOWN = 0

    data class RgbaImage(val width: Int, val height: Int, val argbPixels: IntArray) {
        init {
            require(width > 0 && height > 0) { "Invalid image size ${width}x${height}" }
            require(argbPixels.size == width * height) { "Pixel count mismatch for ${width}x${height}" }
        }
    }

    data class VerificationReport(
        val ok: Boolean,
        val version: Int,
        val layoutLen: Int,
        val tableLen: Int,
        val binLen: Int,
        val imageCount: Int,
        val problems: List<String>
    )

    /** 1-based zero-padded 3-digit layout reference for slot index (0 -> "001"). */
    fun imageRef(slotIndex: Int): String = (slotIndex + 1).toString().padStart(3, '0')

    /**
     * Encodes an ARGB IntArray (Android Bitmap.getPixels order: 0xAARRGGBB) into Huawei ARGB8888+RLE blob:
     * header (magic 0x88882345 u32le, width u16le, height u16le), followed by B,G,R,A pixels with
     * escape `89 67 45 23` + B,G,R,A + u32le count for runs >= minRun or literal escape color.
     */
    fun encodeArgbRle(image: RgbaImage, minRun: Int = 3, maxRun: Int = 0xFFFF): ByteArray {
        val total = image.width * image.height
        val out = ByteArrayOutputStream(IMAGE_HEADER_SIZE + total)
        writeU32Le(out, IMAGE_MAGIC_ARGB8888.toLong())
        writeU16Le(out, image.width)
        writeU16Le(out, image.height)

        val px = image.argbPixels
        var i = 0
        while (i < total) {
            val argb = px[i]
            val a = (argb ushr 24) and 0xFF
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF
            var run = 1
            while (run < maxRun && i + run < total && px[i + run] == argb) {
                run++
            }
            val isEscape = b == 0x89 && g == 0x67 && r == 0x45 && a == 0x23
            if (run >= minRun || isEscape) {
                out.write(0x89)
                out.write(0x67)
                out.write(0x45)
                out.write(0x23)
                out.write(b)
                out.write(g)
                out.write(r)
                out.write(a)
                writeU32Le(out, run.toLong())
            } else {
                repeat(run) {
                    out.write(b)
                    out.write(g)
                    out.write(r)
                    out.write(a)
                }
            }
            i += run
        }
        return out.toByteArray()
    }

    /** Decodes an ARGB8888+RLE blob back to [RgbaImage] (used by verifier & unit tests). */
    fun decodeArgbRle(blob: ByteArray): RgbaImage {
        require(blob.size >= IMAGE_HEADER_SIZE) { "Image blob too short (${blob.size} B)" }
        val magic = readU32Le(blob, 0).toInt()
        require(magic == IMAGE_MAGIC_ARGB8888) { "Unsupported image magic 0x${magic.toString(16)}" }
        val w = readU16Le(blob, 4)
        val h = readU16Le(blob, 6)
        val totalLong = w.toLong() * h.toLong()
        require(totalLong in 1L..(4096L * 4096L)) { "Image dimensions out of range (${w}x${h})" }
        val total = totalLong.toInt()
        val pixels = IntArray(total)
        var pos = IMAGE_HEADER_SIZE
        var idx = 0
        while (idx < total) {
            require(pos + 4 <= blob.size) { "Truncated image blob at $pos" }
            val b0 = blob[pos].toInt() and 0xFF
            val b1 = blob[pos + 1].toInt() and 0xFF
            val b2 = blob[pos + 2].toInt() and 0xFF
            val b3 = blob[pos + 3].toInt() and 0xFF
            if (b0 == 0x89 && b1 == 0x67 && b2 == 0x45 && b3 == 0x23) {
                require(pos + 12 <= blob.size) { "Truncated RLE run at $pos" }
                val b = blob[pos + 4].toInt() and 0xFF
                val g = blob[pos + 5].toInt() and 0xFF
                val r = blob[pos + 6].toInt() and 0xFF
                val a = blob[pos + 7].toInt() and 0xFF
                val countLong = readU32Le(blob, pos + 8)
                require(countLong > 0L && idx.toLong() + countLong <= totalLong) { "Invalid RLE run count $countLong at px $idx/$total" }
                val count = countLong.toInt()
                val argb = (a shl 24) or (r shl 16) or (g shl 8) or b
                for (k in 0 until count) pixels[idx + k] = argb
                idx += count
                pos += 12
            } else {
                pixels[idx++] = (b3 shl 24) or (b2 shl 16) or (b1 shl 8) or b0
                pos += 4
            }
        }
        require(pos == blob.size) { "Trailing bytes in image blob (${blob.size - pos} B)" }
        return RgbaImage(w, h, pixels)
    }

    /** Builder that deduplicates identical image blobs and compiles a valid v2 Watchface protobuf layout. */
    class FaceBuilder(
        private val titleEn: String,
        private val titleCn: String = titleEn,
        thumbnail: RgbaImage
    ) {
        private val imageBlobs = mutableListOf<ByteArray>()
        private val blobHashes = HashMap<Int, MutableList<Int>>()
        private val elements = mutableListOf<ByteArray>()

        init {
            // Slot 0 ("001") is always the watch picker thumbnail, never referenced by layers.
            addImage(thumbnail)
        }

        fun addImage(image: RgbaImage): String {
            val blob = encodeArgbRle(image)
            val hash = blob.contentHashCode()
            val candidates = blobHashes[hash]
            if (candidates != null) {
                for (idx in candidates) {
                    if (imageBlobs[idx].contentEquals(blob)) return imageRef(idx)
                }
            }
            val slot = imageBlobs.size
            imageBlobs.add(blob)
            blobHashes.getOrPut(hash) { mutableListOf() }.add(slot)
            return imageRef(slot)
        }

        fun addElement(label: Int, previewRef: String? = null, buildLayers: LayerListBuilder.() -> Unit) {
            val layerBuilder = LayerListBuilder()
            layerBuilder.buildLayers()
            val w = PbWriter()
            w.varintField(1, label.toLong())
            w.varintField(2, 0L) // is_support_option = false
            if (previewRef != null) {
                w.stringField(4, previewRef)
            }
            for (layer in layerBuilder.layers) {
                w.bytesField(5, layer)
            }
            for (container in layerBuilder.containers) {
                w.bytesField(8, container)
            }
            elements.add(w.toByteArray())
        }

        fun compile(signature: ByteArray = DEFAULT_SIGNATURE): ByteArray {
            val root = PbWriter()
            for (el in elements) {
                root.bytesField(1, el)
            }
            root.stringField(2, titleEn)
            root.stringField(3, titleCn.ifBlank { titleEn })
            val layoutBytes = root.toByteArray()
            return writeContainer(layoutBytes, imageBlobs, signature)
        }

        class LayerListBuilder {
            val layers = mutableListOf<ByteArray>()
            val containers = mutableListOf<ByteArray>()
            private var nextIndex = 0
            private var nextContainerIndex = 0

            /** Wraps widget layers in a Huawei Container (Element field 8) required by GT 4/5, Fit 3/4, Band 9–11 firmware. */
            fun container(
                dataType: Int,
                rectX: Int,
                rectY: Int,
                rectW: Int,
                rectH: Int,
                buildLayers: LayerListBuilder.() -> Unit
            ) {
                val inner = LayerListBuilder()
                inner.buildLayers()
                val cw = PbWriter().apply {
                    varintField(1, (nextContainerIndex++).toLong())
                    varintField(2, 0L) // is_support_option = false
                    bytesField(5, rectPb(rectX, rectY, rectW, rectH))
                    for (layer in inner.layers) {
                        bytesField(6, layer)
                    }
                    varintField(8, dataType.toLong())
                    varintField(9, 0L) // is_support_selected = false
                }
                containers.add(cw.toByteArray())
            }

            fun singleImage(ref: String, x: Int, y: Int, ambientMode: Int) {
                val sr = PbWriter().apply {
                    stringField(1, ref)
                    bytesField(2, pointPb(x, y))
                    varintField(5, ambientMode.toLong())
                }.toByteArray()
                val layer = PbWriter().apply {
                    varintField(1, (nextIndex++).toLong())
                    varintField(2, DRAW_SINGLE_RES.toLong())
                    bytesField(4, sr)
                }.toByteArray()
                layers.add(layer)
            }

            fun combinedDigits(
                digitRefs: List<String>,
                x: Int,
                y: Int,
                align: Int,
                valueType: Int,
                ambientMode: Int,
                xOffset: Int = 0,
                yOffset: Int = 0
            ) {
                require(digitRefs.size == 10) { "Combined_Res requires 10 digit refs (0..9)" }
                val cr = PbWriter().apply {
                    digitRefs.forEach { stringField(1, it) }
                    stringField(2, "")
                    bytesField(3, pointPb(x, y))
                    varintField(4, align.toLong())
                    varintField(5, valueType.toLong())
                    stringField(6, "")
                    int32Field(7, xOffset)
                    int32Field(8, yOffset)
                    varintField(13, ambientMode.toLong())
                }.toByteArray()
                val layer = PbWriter().apply {
                    varintField(1, (nextIndex++).toLong())
                    varintField(2, DRAW_COMBINED_RES.toLong())
                    bytesField(6, cr)
                }.toByteArray()
                layers.add(layer)
            }

            fun hand(
                ref: String,
                rectX: Int,
                rectY: Int,
                rectW: Int,
                rectH: Int,
                pivotX: Int,
                pivotY: Int,
                valueType: Int,
                ambientMode: Int,
                startAngle: Int = 0,
                endAngle: Int = 360
            ) {
                val hr = PbWriter().apply {
                    stringField(1, ref)
                    bytesField(2, rectPb(rectX, rectY, rectW, rectH))
                    bytesField(3, pointPb(pivotX, pivotY))
                    int32Field(4, startAngle)
                    int32Field(5, endAngle)
                    varintField(6, valueType.toLong())
                    varintField(9, ambientMode.toLong())
                }.toByteArray()
                val layer = PbWriter().apply {
                    varintField(1, (nextIndex++).toLong())
                    varintField(2, DRAW_HAND_RES.toLong())
                    bytesField(8, hr)
                }.toByteArray()
                layers.add(layer)
            }
        }
    }

    /** Writes a regular Huawei v2 binary container. */
    fun writeContainer(
        layout: ByteArray,
        images: List<ByteArray>,
        signature: ByteArray = DEFAULT_SIGNATURE
    ): ByteArray {
        require(layout.size <= 0xFFFF) { "Layout exceeds 65535 bytes (${layout.size})" }
        require(signature.size == SIGNATURE_SIZE) { "Signature must be $SIGNATURE_SIZE bytes" }

        val tableLen = images.size * TABLE_ENTRY_SIZE
        val binLen = SIGNATURE_SIZE + images.sumOf { it.size }
        val out = ByteArrayOutputStream(HEADER_SIZE + layout.size + tableLen + binLen)

        writeU16Le(out, VERSION_V2)
        writeU16Le(out, layout.size)
        writeU32Le(out, tableLen.toLong())
        writeU32Le(out, binLen.toLong())
        writeU32Le(out, 0L) // reserved

        out.write(layout)

        var runningOffset = SIGNATURE_SIZE.toLong()
        for (img in images) {
            writeU32Le(out, runningOffset)
            writeU32Le(out, img.size.toLong())
            runningOffset += img.size
        }

        out.write(signature)
        for (img in images) {
            out.write(img)
        }
        return out.toByteArray()
    }

    /** Parses and verifies header invariants, contiguous image offsets, and ARGB8888+RLE blobs. */
    fun verifyContainer(bytes: ByteArray): VerificationReport {
        val problems = mutableListOf<String>()
        if (bytes.size < HEADER_SIZE) {
            return VerificationReport(false, 0, 0, 0, 0, 0, listOf("Binary too short (${bytes.size} B)"))
        }
        val version = readU16Le(bytes, 0)
        val layoutLen = readU16Le(bytes, 2)
        val tableLenLong = readU32Le(bytes, 4)
        val binLenLong = readU32Le(bytes, 8)
        val reserved = readU32Le(bytes, 12)

        if (version != VERSION_V2) problems.add("Expected version=2, got $version")
        if (reserved != 0L) problems.add("Expected reserved=0, got $reserved")
        if (tableLenLong % TABLE_ENTRY_SIZE != 0L) problems.add("tableLen ($tableLenLong) not divisible by 8")

        val tableStartLong = HEADER_SIZE.toLong() + layoutLen.toLong()
        val binStartLong = tableStartLong + tableLenLong
        val fileLenLong = bytes.size.toLong()
        if (binStartLong > fileLenLong) {
            problems.add("Header exceeds file length ($binStartLong > $fileLenLong)")
            return VerificationReport(false, version, layoutLen, tableLenLong.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), binLenLong.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), 0, problems)
        }
        val tableStart = tableStartLong.toInt()
        val binStart = binStartLong.toInt()
        val tableLen = tableLenLong.toInt()
        val binLen = binLenLong.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val actualBin = fileLenLong - binStartLong
        if (binLenLong != actualBin) problems.add("binLen ($binLenLong) != actual bin size ($actualBin)")

        val count = (tableLenLong / TABLE_ENTRY_SIZE).toInt()
        var expectedOff = SIGNATURE_SIZE.toLong()
        for (i in 0 until count) {
            val offLong = readU32Le(bytes, tableStart + i * 8)
            val szLong = readU32Le(bytes, tableStart + i * 8 + 4)
            if (offLong != expectedOff) problems.add("Image $i offset=$offLong != expected $expectedOff")
            val endLong = binStartLong + offLong + szLong
            if (endLong > fileLenLong || offLong + szLong < 0L) {
                problems.add("Image $i exceeds EOF")
                break
            }
            val startIdx = (binStartLong + offLong).toInt()
            val endIdx = endLong.toInt()
            try {
                decodeArgbRle(bytes.copyOfRange(startIdx, endIdx))
            } catch (e: Exception) {
                problems.add("Image $i decode error: ${e.message}")
            }
            expectedOff += szLong
        }
        if (expectedOff != actualBin) problems.add("Images end at $expectedOff != bin size $actualBin")

        return VerificationReport(problems.isEmpty(), version, layoutLen, tableLen, binLen, count, problems)
    }

    /** True if bytes start with a valid Huawei watchface binary header (not a ZIP). */
    fun looksLikeCompiledBinary(bytes: ByteArray): Boolean {
        if (bytes.size < HEADER_SIZE) return false
        if (bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) return false
        val version = readU16Le(bytes, 0)
        val layoutLen = readU16Le(bytes, 2)
        val tableLen = readU32Le(bytes, 4).toLong()
        val binLen = readU32Le(bytes, 8).toLong()
        return version in 1..9 && HEADER_SIZE + layoutLen + tableLen + binLen == bytes.size.toLong()
    }

    private fun pointPb(x: Int, y: Int): ByteArray = PbWriter().apply {
        int32WrapField(1, x)
        int32WrapField(2, y)
    }.toByteArray()

    private fun rectPb(x: Int, y: Int, w: Int, h: Int): ByteArray = PbWriter().apply {
        int32WrapField(1, x)
        int32WrapField(2, y)
        varintField(3, w.toLong())
        varintField(4, h.toLong())
    }.toByteArray()

    private class PbWriter {
        private val out = ByteArrayOutputStream()

        fun varintField(field: Int, value: Long) {
            writeVarint(((field shl 3) or 0).toLong())
            writeVarint(value)
        }

        /** Huawei stores Point/Rect x,y as uint32 two's complement (5-byte varint for negative). */
        fun int32WrapField(field: Int, value: Int) {
            writeVarint(((field shl 3) or 0).toLong())
            writeVarint(value.toLong() and 0xFFFF_FFFFL)
        }

        /** Standard protobuf int32 (10-byte varint for negative). */
        fun int32Field(field: Int, value: Int) {
            writeVarint(((field shl 3) or 0).toLong())
            writeVarint(value.toLong())
        }

        fun stringField(field: Int, value: String) {
            bytesField(field, value.toByteArray(StandardCharsets.UTF_8))
        }

        fun bytesField(field: Int, value: ByteArray) {
            writeVarint(((field shl 3) or 2).toLong())
            writeVarint(value.size.toLong())
            out.write(value)
        }

        private fun writeVarint(raw: Long) {
            var v = raw
            while ((v and 0x7FL.inv()) != 0L) {
                out.write(((v and 0x7F) or 0x80).toInt())
                v = v ushr 7
            }
            out.write((v and 0x7F).toInt())
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private fun writeU16Le(out: ByteArrayOutputStream, v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeU32Le(out: ByteArrayOutputStream, v: Long) {
        out.write((v and 0xFF).toInt())
        out.write(((v ushr 8) and 0xFF).toInt())
        out.write(((v ushr 16) and 0xFF).toInt())
        out.write(((v ushr 24) and 0xFF).toInt())
    }

    private fun readU16Le(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun readU32Le(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)
}
