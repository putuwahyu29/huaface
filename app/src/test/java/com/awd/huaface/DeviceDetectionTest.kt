package com.awd.huaface

import com.awd.huaface.data.model.DeviceDetection
import com.awd.huaface.data.model.ScreenShape
import com.awd.huaface.data.model.WatchModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceDetectionTest {

    @Test
    fun band10ThenGt5_headerFollowsConnectedDevice() {
        // Pairing order: Band 10 first (manual Band profile),
        // then switch directly to GT 5 without restart.
        val band = DeviceDetection.resolve(
            isConnected = true,
            deviceName = "HUAWEI Band 10-94F",
            deviceWidthPx = 194,
            deviceHeightPx = 368,
            manualModel = WatchModel.BAND_SERIES
        )
        assertEquals(WatchModel.BAND_SERIES, band.model)
        assertEquals(ScreenShape.BAND_CAPSULE, band.shape)
        assertEquals("194×368", band.resolutionLabel)

        val gt5 = DeviceDetection.resolve(
            isConnected = true,
            deviceName = "Vili-B19F",
            deviceWidthPx = 466,
            deviceHeightPx = 466,
            manualModel = WatchModel.BAND_SERIES
        )
        assertTrue(gt5.isConnected)
        assertEquals(WatchModel.GT_5_PRO, gt5.model)
        assertEquals(ScreenShape.ROUND, gt5.shape)
        assertEquals("466×466", gt5.resolutionLabel)
    }

    @Test
    fun gt5ThenBand10_headerFollowsConnectedDevice() {
        val gt5 = DeviceDetection.resolve(true, "Vili-B19F", 466, 466, WatchModel.GT_5_PRO)
        assertEquals(WatchModel.GT_5_PRO, gt5.model)

        // DeviceParams Band bisa terbaca terbalik (368×194); profil
        // dinormalisasi ke 194×368.
        val band = DeviceDetection.resolve(true, "HUAWEI Band 10-94F", 368, 194, WatchModel.GT_5_PRO)
        assertEquals(WatchModel.BAND_SERIES, band.model)
        assertEquals(194, band.widthPx)
        assertEquals(368, band.heightPx)
        assertEquals(ScreenShape.BAND_CAPSULE, band.shape)
    }

    @Test
    fun unknownResolution_showsNameAndResolutionWithoutGuessingModel() {
        val unknown = DeviceDetection.resolve(true, "Mystery-01", 320, 320, WatchModel.GT_5_PRO)
        assertTrue(unknown.isConnected)
        assertNull(unknown.model)
        assertFalse(unknown.isKnownModel)
        assertEquals("Mystery-01", unknown.deviceName)
        assertEquals("320×320", unknown.resolutionLabel)
        assertEquals(ScreenShape.ROUND, unknown.shape)
    }

    @Test
    fun notConnected_showsManualChoiceHonestly() {
        val manual = DeviceDetection.resolve(false, null, null, null, WatchModel.BAND_SERIES)
        assertFalse(manual.isConnected)
        assertEquals(WatchModel.BAND_SERIES, manual.model)
        assertEquals("194×368", manual.resolutionLabel)
    }

    @Test
    fun connectedButParamsUnread_doesNotClaimManualModel() {
        val pending = DeviceDetection.resolve(true, "Vili-B19F", null, null, WatchModel.BAND_SERIES)
        assertTrue(pending.isConnected)
        assertNull(pending.model)
        assertEquals("Vili-B19F", pending.deviceName)
    }
}
