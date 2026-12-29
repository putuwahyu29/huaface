package com.awd.huaface

import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HwtArchiveEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun createInspectAndRepackHwt_roundTripsMetadata() {
        val originalFile = tempFolder.newFile("gt_sample.hwt")
        val meta = HwtMetadata(
            title = "Horizon GT5",
            author = "Tester",
            designer = "GT Studio",
            version = "1.5.0",
            screen = "HWHD09",
            briefInfo = "Unit test watchface"
        )
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

        HwtArchiveEngine.createWatchfaceArchive(
            outputFile = originalFile,
            metadata = meta,
            design = WatchfaceDesign(),
            targetModel = WatchModel.GT_5_PRO,
            coverJpegBytes = fakeJpeg,
            iconJpegBytes = fakeJpeg
        )

        val inspected = HwtArchiveEngine.inspectArchive(originalFile)
        assertTrue(inspected.isValidZip)
        assertTrue(inspected.hasDescriptionXml)
        assertTrue(inspected.hasWatchfaceBinary)
        assertTrue(inspected.hasPreviewCover)
        assertTrue(inspected.innerWatchfaceIsZip)
        assertEquals("Horizon GT5", inspected.metadata.title)
        assertEquals("Tester", inspected.metadata.author)
        assertEquals(WatchModel.GT_5_PRO.screenCode, inspected.detectedModel.screenCode)

        val repackedFile = tempFolder.newFile("gt_repacked.hwt")
        HwtArchiveEngine.repackArchive(
            sourceFile = originalFile,
            outputFile = repackedFile,
            metadata = meta.copy(title = "Horizon GT5 Mod", version = "2.0.0"),
            design = WatchfaceDesign(),
            targetModel = WatchModel.GT_4,
            coverJpegBytes = fakeJpeg,
            iconJpegBytes = fakeJpeg,
            preserveOriginalBinary = true
        )

        val reInspected = HwtArchiveEngine.inspectArchive(repackedFile)
        assertTrue(reInspected.isValidZip)
        assertEquals("Horizon GT5 Mod", reInspected.metadata.title)
        assertEquals("2.0.0", reInspected.metadata.version)
        assertTrue(reInspected.hasWatchfaceBinary)
    }

    @Test(expected = IllegalArgumentException::class)
    fun sanitizeEntryName_blocksPathTraversal() {
        HwtArchiveEngine.sanitizeEntryName("../../etc/passwd")
    }

    @Test
    fun parseMalformedXml_usesSafeFallback() {
        val xml = "<HwTheme><title>Community GT2</title><screen>HWHD02</screen><broken></HwTheme>"
        val parsed = HwtArchiveEngine.parseDescriptionXml(xml)
        assertEquals("Community GT2", parsed.title)
        assertEquals("HWHD02", parsed.screen)
        assertEquals(WatchModel.GT_2, WatchModel.fromScreenCode(parsed.screen))
    }

    @Test
    fun corruptFile_reportsInvalidZip() {
        val bad = tempFolder.newFile("broken.hwt")
        bad.writeText("not a zip archive")
        val inspected = HwtArchiveEngine.inspectArchive(bad)
        assertFalse(inspected.isValidZip)
        assertTrue(inspected.issues.isNotEmpty())
    }
}
