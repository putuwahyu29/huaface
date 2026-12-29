package com.awd.huaface

import com.awd.huaface.data.ble.WatchFaceProtocol
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchCompatibility
import com.awd.huaface.data.model.WatchModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchCompatibilityTest {

    @Test
    fun blocksRoundFaceOnSquareAndBandWatches() {
        val roundOnFit3 = WatchCompatibility.checkAgainstModel("HWHD09", WatchModel.GT_5_PRO, WatchModel.FIT_3_4)
        assertFalse(roundOnFit3.isCompatible)
        assertTrue(roundOnFit3.reason.contains("Bulat"))
        assertTrue(roundOnFit3.reason.contains("Kotak"))

        val roundOnBand = WatchCompatibility.checkAgainstModel("HWHD09", WatchModel.GT_5_PRO, WatchModel.BAND_SERIES)
        assertFalse(roundOnBand.isCompatible)
        assertTrue(roundOnBand.reason.contains("Persegi Panjang"))

        val squareOnRound = WatchCompatibility.checkAgainstModel("HWHD13", WatchModel.FIT_3_4, WatchModel.GT_5_PRO)
        assertFalse(squareOnRound.isCompatible)
    }

    @Test
    fun blocksDifferentResolutionsWithinSameShape() {
        val gt2OnGt5 = WatchCompatibility.checkAgainstModel("HWHD02", WatchModel.GT_2, WatchModel.GT_5_PRO)
        assertFalse(gt2OnGt5.isCompatible)
        assertTrue(gt2OnGt5.reason.contains("454×454"))
        assertTrue(gt2OnGt5.reason.contains("466×466"))

        val fit2OnFit3 = WatchCompatibility.checkAgainstModel("HWHD11", WatchModel.FIT_2, WatchModel.FIT_3_4)
        assertFalse(fit2OnFit3.isCompatible)
        assertTrue(fit2OnFit3.reason.contains("336×480"))
    }

    @Test
    fun allowsMatchingFacesAcrossSwappedWidthHeightOrder() {
        val fit3Device = WatchCompatibility.checkAgainstDevice(
            screenCode = "HWHD13",
            fallbackModel = WatchModel.FIT_3_4,
            targetModel = WatchModel.FIT_3_4,
            deviceWidthPx = 480,
            deviceHeightPx = 408
        )
        assertTrue(fit3Device.isCompatible)
        assertEquals(ScreenShape.ROUNDED_SQUARE, fit3Device.targetShape)

        val gt5Device = WatchCompatibility.checkAgainstDevice(
            screenCode = "HWHD09",
            fallbackModel = WatchModel.GT_5_PRO,
            targetModel = WatchModel.GT_5_PRO,
            deviceWidthPx = 466,
            deviceHeightPx = 466
        )
        assertTrue(gt5Device.isCompatible)
        assertEquals(ScreenShape.ROUND, gt5Device.targetShape)

        val bandOnGt5 = WatchCompatibility.checkAgainstDevice(
            screenCode = "HWHD07",
            fallbackModel = WatchModel.BAND_SERIES,
            targetModel = WatchModel.GT_5_PRO,
            deviceWidthPx = 466,
            deviceHeightPx = 466
        )
        assertFalse(bandOnGt5.isCompatible)
        assertTrue(bandOnGt5.reason.startsWith("Diblokir"))
    }

    @Test
    fun protocolMapAndUnknownScreenCodeAreHandledSafely() {
        assertEquals("480*408", WatchFaceProtocol.SCREEN_RESOLUTIONS["HWHD13"])
        assertEquals("480*336", WatchFaceProtocol.SCREEN_RESOLUTIONS["HWHD11"])
        assertEquals("482*286", WatchFaceProtocol.SCREEN_RESOLUTIONS["HWHD14"])
        assertEquals("368*194", WatchFaceProtocol.SCREEN_RESOLUTIONS["HNHD02"])

        assertEquals(WatchModel.BAND_11_SERIES, WatchModel.fromScreenCodeOrNull("HWHD14"))
        val band11OnBand10 = WatchCompatibility.checkAgainstModel("HWHD14", WatchModel.BAND_11_SERIES, WatchModel.BAND_SERIES)
        assertFalse(band11OnBand10.isCompatible)
        assertTrue(band11OnBand10.reason.contains("286×482"))
        assertTrue(band11OnBand10.reason.contains("194×368"))

        val band11Match = WatchCompatibility.checkAgainstDevice(
            screenCode = "HWHD14",
            fallbackModel = WatchModel.BAND_11_SERIES,
            targetModel = WatchModel.BAND_11_SERIES,
            deviceWidthPx = 286,
            deviceHeightPx = 482
        )
        assertTrue(band11Match.isCompatible)

        assertNull(WatchModel.fromScreenCodeOrNull("MYSTERY99"))
        val unknown = WatchCompatibility.checkAgainstModel("MYSTERY99", WatchModel.GT_4, WatchModel.GT_5_PRO)
        assertFalse(unknown.isCompatible)
        assertTrue(unknown.isUnknownScreen)
    }
}
