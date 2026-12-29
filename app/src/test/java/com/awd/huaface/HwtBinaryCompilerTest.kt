package com.awd.huaface

import com.awd.huaface.data.ble.WatchFacePayloadExtractor
import com.awd.huaface.data.ble.WatchFaceUploadMode
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.hwt.HwtBinaryCompiler
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HwtBinaryCompilerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun argbRle_roundTripsRunsLiteralsAndEscapeColor() {
        val pixels = IntArray(24)
        // Literal mix
        pixels[0] = 0xFF112233.toInt()
        pixels[1] = 0x80445566.toInt()
        // Escape color literal (A=0x23, R=0x45, G=0x67, B=0x89)
        pixels[2] = 0x23456789
        // Long run
        for (i in 3 until 20) pixels[i] = 0xFF00AAFF.toInt()
        // Transparent tail run
        for (i in 20 until 24) pixels[i] = 0x00000000

        val src = HwtBinaryCompiler.RgbaImage(6, 4, pixels)
        val encoded = HwtBinaryCompiler.encodeArgbRle(src)
        val decoded = HwtBinaryCompiler.decodeArgbRle(encoded)
        assertEquals(6, decoded.width)
        assertEquals(4, decoded.height)
        assertArrayEquals(pixels, decoded.argbPixels)
    }

    @Test
    fun faceBuilder_compilesValidV2ContainerAndDeduplicatesImages() {
        val thumb = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF000000.toInt() })
        val bg = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF062026.toInt() })
        val digitA = HwtBinaryCompiler.RgbaImage(2, 3, IntArray(6) { 0xFFFFFFFF.toInt() })

        val builder = HwtBinaryCompiler.FaceBuilder("Horizon Test", "Horizon Test", thumb)
        val bgRef = builder.addImage(bg)
        val digitRefs = (0..9).map { builder.addImage(digitA) }
        // Deduplication: all 10 identical digits must share one slot ("003")
        assertTrue(digitRefs.all { it == digitRefs.first() })

        val handImg = HwtBinaryCompiler.RgbaImage(3, 5, IntArray(15) { 0xFFF59E0B.toInt() })
        val handRef = builder.addImage(handImg)

        builder.addElement(HwtBinaryCompiler.LABEL_BACKGROUND, previewRef = "") {
            singleImage(bgRef, 0, 0, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
        }
        builder.addElement(HwtBinaryCompiler.LABEL_TIME) {
            combinedDigits(digitRefs, -4, 12, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_HOUR, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
            hand(handRef, -2, -3, 3, 5, 1, 4, HwtBinaryCompiler.VAL_HOUR_RATIO, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
        }

        val binary = builder.compile()
        assertTrue(HwtBinaryCompiler.looksLikeCompiledBinary(binary))
        val report = HwtBinaryCompiler.verifyContainer(binary)
        assertTrue("Expected valid binary, got: ${report.problems}", report.ok)
        assertEquals(2, report.version)
        assertEquals(4, report.imageCount) // thumb + bg + 1 deduped digit + hand
    }

    @Test
    fun payloadExtractor_sendsFlatCompiledBinaryDirectly() {
        val thumb = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF000000.toInt() })
        val bg = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF102030.toInt() })
        val compiled = HwtBinaryCompiler.FaceBuilder("GT5 Custom", "GT5 Custom", thumb).apply {
            val bgRef = addImage(bg)
            addElement(HwtBinaryCompiler.LABEL_BACKGROUND, previewRef = "") {
                singleImage(bgRef, 0, 0, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
            }
        }.compile()

        val hwt = tempFolder.newFile("custom_v2.hwt")
        HwtArchiveEngine.createWatchfaceArchive(
            outputFile = hwt,
            metadata = HwtMetadata(title = "GT5 Custom", version = "2.1.1", screen = "HWHD09"),
            design = WatchfaceDesign(),
            targetModel = WatchModel.GT_5_PRO,
            coverJpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()),
            iconJpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte()),
            compiledBinaryBytes = compiled
        )

        val inspection = HwtArchiveEngine.inspectArchive(hwt)
        assertTrue(inspection.isValidZip)
        assertTrue(inspection.hasWatchfaceBinary)
        assertFalse(inspection.innerWatchfaceIsZip)
        assertTrue(inspection.innerConfigPreview.contains("Compiled Watchface v2 binary"))

        val extracted = WatchFacePayloadExtractor.extract(hwt, WatchFaceUploadMode.AUTO).getOrThrow()
        assertFalse(extracted.usedInnerBin)
        assertEquals("HWHD09", extracted.screenCode)
        assertEquals("2.1.1", extracted.version)
        assertArrayEquals(compiled, extracted.bytes)
    }

    @Test
    fun faceBuilder_wrapsWidgetsInContainerAndGeneratesUniqueTitles() {
        val thumb = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF000000.toInt() })
        val digit = HwtBinaryCompiler.RgbaImage(2, 3, IntArray(6) { 0xFFFFFFFF.toInt() })
        val compiled = HwtBinaryCompiler.FaceBuilder("GT Horizon Teal", "GT Horizon Teal", thumb).apply {
            val refs = (0..9).map { addImage(digit) }
            addElement(HwtBinaryCompiler.LABEL_WIDGET) {
                container(HwtBinaryCompiler.WIDGET_DATA_STEPS, 10, 20, 100, 40) {
                    combinedDigits(refs, 60, 24, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_STEPS, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                }
                container(HwtBinaryCompiler.WIDGET_DATA_HEART_RATE, 120, 20, 100, 40) {
                    combinedDigits(refs, 170, 24, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_HEART_RATE, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                }
                container(HwtBinaryCompiler.WIDGET_DATA_POWER, 65, 80, 100, 40) {
                    combinedDigits(refs, 115, 84, HwtBinaryCompiler.ALIGN_CENTER, HwtBinaryCompiler.VAL_POWER, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
                }
            }
        }.compile()

        val report = HwtBinaryCompiler.verifyContainer(compiled)
        assertTrue("Container watchface invalid: ${report.problems}", report.ok)
        assertEquals(2, report.imageCount) // thumb + deduped digit

        assertEquals("Desain Baru 01", HwtArchiveEngine.generateUniqueTitle(emptyList()))
        assertEquals("Desain Baru 02", HwtArchiveEngine.generateUniqueTitle(listOf("Desain Baru 01")))
        assertEquals("SEDEF 1", HwtArchiveEngine.generateUniqueTitle(listOf("SEDEF"), baseName = "SEDEF"))
        assertEquals("SEDEF 2", HwtArchiveEngine.generateUniqueTitle(listOf("SEDEF", "SEDEF 1"), baseName = "SEDEF"))
    }

    @Test
    fun band10Slots_haveZeroOverlapAcrossAllWidgetCounts() {
        val w = 194
        val h = 368
        for (widgetCount in 0..3) {
            val slots = com.awd.huaface.data.hwt.WatchfaceBitmapRenderer.computeComplicationSlots(
                w = w,
                h = h,
                shape = com.awd.huaface.data.model.ScreenShape.BAND_CAPSULE,
                hasTitle = true,
                hasDate = true,
                widgetCount = widgetCount
            )
            val date = slots.dateSlot!!
            // Date box stays strictly above time zone
            assertTrue(
                "Date overlaps time zone (count=$widgetCount): dateBottom=${date.cy + date.halfH}, timeTop=${slots.timeTopSafe}",
                date.cy + date.halfH < slots.timeTopSafe
            )
            // Time zone stays strictly above all bottom widgets
            assertEquals(widgetCount, slots.widgetSlots.size)
            for (ws in slots.widgetSlots) {
                assertTrue(
                    "Widget overlaps time zone (count=$widgetCount): timeBottom=${slots.timeBottomSafe}, widgetTop=${ws.cy - ws.halfH}",
                    slots.timeBottomSafe < ws.cy - ws.halfH
                )
                assertTrue("Widget overflows left", ws.cx - ws.halfW >= 0)
                assertTrue("Widget overflows right", ws.cx + ws.halfW <= w)
                assertTrue("Widget overflows bottom", ws.cy + ws.halfH <= h)
            }
            // Ample vertical room remains for stacked hour + minute digits
            assertTrue(
                "Not enough vertical space for stacked clock (count=$widgetCount): ${slots.timeBottomSafe - slots.timeTopSafe}",
                slots.timeBottomSafe - slots.timeTopSafe >= 150
            )
        }
    }

    @Test
    fun smoothSecondHand_isExperimentalAndBinaryStaysValueType154NormalOnly() {
        // Bawaan mati; opsi hanya mengubah preview, bukan mengarang field .hwt.
        assertFalse(WatchfaceDesign().smoothSecondHand)
        assertTrue(WatchfaceDesign(smoothSecondHand = true).smoothSecondHand)
        val thumb = HwtBinaryCompiler.RgbaImage(4, 4, IntArray(16) { 0xFF000000.toInt() })
        val handImg = HwtBinaryCompiler.RgbaImage(3, 9, IntArray(27) { 0xFFF59E0B.toInt() })
        val compiled = HwtBinaryCompiler.FaceBuilder("Smooth", "Smooth", thumb).apply {
            val ref = addImage(handImg)
            addElement(HwtBinaryCompiler.LABEL_TIME) {
                hand(ref, 10, 10, 3, 9, 1, 8, HwtBinaryCompiler.VAL_SECOND_RATIO, HwtBinaryCompiler.AMBIENT_NORMAL_ONLY)
            }
        }.compile()
        assertTrue(HwtBinaryCompiler.verifyContainer(compiled).ok)
        // Hand_Res field 6 (value_type) varint 154 = 30 9A 01; ambient field 9 = 48 00 (normal only, AOD tanpa detik)
        fun contains(seq: ByteArray) = compiled.toList().windowed(seq.size).any { it == seq.toList() }
        assertTrue(contains(byteArrayOf(0x30, 0x9A.toByte(), 0x01)))
        assertTrue(contains(byteArrayOf(0x48, 0x00)))
    }
}
