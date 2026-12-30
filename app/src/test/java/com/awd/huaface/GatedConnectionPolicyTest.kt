package com.awd.huaface

import com.awd.huaface.data.ble.GatedConnectionPolicy
import com.awd.huaface.data.ble.GatedConnectionPolicy.GatedModel
import com.awd.huaface.data.ble.HuaweiPacket
import com.awd.huaface.data.ble.HuaweiPacketParser
import com.awd.huaface.data.ble.HuaweiProtocolException
import com.awd.huaface.data.ble.HuaweiTLV
import com.awd.huaface.data.ble.SingleOutstandingWriteGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gerbang v1.0.6: hanya model bermasalah masuk jalur baru. */
class GatedConnectionPolicyTest {

    @Test
    fun gatedModels_classifiedExactly() {
        assertEquals(GatedModel.GT_6, GatedConnectionPolicy.classify("HUAWEI WATCH GT 6-A2D"))
        assertEquals(GatedModel.GT_6, GatedConnectionPolicy.classify("Watch GT 6 Pro"))
        assertEquals(GatedModel.GT_6, GatedConnectionPolicy.classify("HUAWEI WATCH GT6"))
        assertEquals(GatedModel.GT_7, GatedConnectionPolicy.classify("HUAWEI WATCH GT 7"))
        assertEquals(GatedModel.GT_7, GatedConnectionPolicy.classify("Watch GT 7 Pro (46mm)"))
        assertEquals(GatedModel.BAND_11, GatedConnectionPolicy.classify("HUAWEI Band 11-3F2"))
        assertEquals(GatedModel.BAND_11_PRO, GatedConnectionPolicy.classify("HUAWEI Band 11 Pro-512"))
        assertEquals(GatedModel.BAND_11_PRO, GatedConnectionPolicy.classify("HUAWEI Band 11 Pro-79A"))
    }

    @Test
    fun compatibleAndUnknownModels_stayOnLegacyPath() {
        // Sudah terbukti jalan: tidak boleh masuk gerbang.
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH GT 5-123"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH GT 5 Pro"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI Band 10-ABC"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI Band 9-C9A"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH FIT 4"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH FIT 3"))
        // Tak dikenal / mirip tapi bukan model gerbang.
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH GT 60"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI Band 110"))
        assertNull(GatedConnectionPolicy.classify("HUAWEI WATCH GT 4"))
        assertNull(GatedConnectionPolicy.classify("Perangkat Bluetooth"))
        assertNull(GatedConnectionPolicy.classify(""))
        assertNull(GatedConnectionPolicy.classify(null))
        assertFalse(GatedConnectionPolicy.isGated("HUAWEI WATCH GT 5"))
        assertFalse(GatedConnectionPolicy.isGated("HUAWEI Band 10"))
    }

    @Test
    fun bleReconnect_onlySavedKeyAndAdvertisementSeen() {
        assertTrue(GatedConnectionPolicy.bleReconnectAllowed(hasSavedKey = true, advertisementSeen = true))
        assertFalse(GatedConnectionPolicy.bleReconnectAllowed(hasSavedKey = true, advertisementSeen = false))
        assertFalse(GatedConnectionPolicy.bleReconnectAllowed(hasSavedKey = false, advertisementSeen = true))
        assertFalse(GatedConnectionPolicy.bleReconnectAllowed(hasSavedKey = false, advertisementSeen = false))
    }

    @Test
    fun blePayloadLimit_followsLinkAndGattMtu() {
        assertEquals(512, GatedConnectionPolicy.blePayloadLimit(mtuLinkParams = 514, mtuGatt = 517))
        assertEquals(20, GatedConnectionPolicy.blePayloadLimit(mtuLinkParams = 514, mtuGatt = 23))
        assertEquals(244, GatedConnectionPolicy.blePayloadLimit(mtuLinkParams = 244, mtuGatt = 517))
        assertEquals(512, GatedConnectionPolicy.blePayloadLimit(mtuLinkParams = null, mtuGatt = 517))
    }

    @Test
    fun healthGroupTail_recognizedAndValidFrameNot() {
        val tail = "89\",\"groupName\":\"health_group_na".toByteArray(Charsets.US_ASCII)
        assertTrue(GatedConnectionPolicy.isHealthGroupTail(tail))
        val valid = HuaweiPacket.serialize(0x01, 0x28, tail)
        assertFalse(GatedConnectionPolicy.isHealthGroupTail(valid))
        assertFalse(GatedConnectionPolicy.isHealthGroupTail(ByteArray(0)))
        assertFalse(GatedConnectionPolicy.isHealthGroupTail("hello".toByteArray()))
    }

    @Test
    fun advertisementMatch_usesBaseNameWithoutUnitSuffix() {
        assertTrue(
            GatedConnectionPolicy.advertisementMatches("HUAWEI Band 11 Pro", "HUAWEI Band 11 Pro-512")
        )
        assertTrue(
            GatedConnectionPolicy.advertisementMatches("HUAWEI WATCH GT 6-B1C", "HUAWEI WATCH GT 6-A2D")
        )
        assertFalse(
            GatedConnectionPolicy.advertisementMatches("HUAWEI Band 11", "HUAWEI Band 11 Pro-512")
        )
        assertFalse(GatedConnectionPolicy.advertisementMatches(null, "HUAWEI Band 11 Pro"))
        assertFalse(GatedConnectionPolicy.advertisementMatches("HUAWEI Band 10", "HUAWEI Band 11"))
    }

    @Test
    fun writeGate_exceptionReleasesQueue() {
        val gate = SingleOutstandingWriteGate()
        assertTrue(gate.tryAcquire())
        assertFalse(gate.tryAcquire()) // satu outstanding saja
        var reported: Exception? = null
        val started = gate.runStartAttempt(onError = { reported = it }) {
            throw IllegalStateException("stack menolak")
        }
        assertFalse(started)
        assertEquals("stack menolak", reported?.message)
        assertFalse(gate.isBusy())
        // Frame berikutnya bisa jalan: antrean tidak macet.
        assertTrue(gate.tryAcquire())
        assertTrue(gate.runStartAttempt { true })
        assertTrue(gate.isBusy()) // menunggu callback
        gate.release()
        assertFalse(gate.isBusy())
    }

    @Test
    fun parserStreamMode_preservesSliceAssemblyAcrossGarbage() {
        val body = ByteArray(300) { (it % 251).toByte() }
        val frames = HuaweiPacket.serializeSliced(0x01, 0x28, body, sliceSize = 100)
        assertTrue(frames.size > 2)
        val parser = HuaweiPacketParser().apply { streamMode = true }
        val collected = mutableListOf<HuaweiPacket>()
        // Slice pertama, lalu chunk sampah tanpa magic, lalu sisanya:
        // rakitan tidak boleh dibuang.
        parser.feed(frames[0]).forEach { it.onSuccess(collected::add) }
        val garbage = parser.feed("sampah".toByteArray(Charsets.US_ASCII))
        assertTrue(garbage.first().exceptionOrNull() is HuaweiProtocolException.BadMagic)
        frames.drop(1).forEach { frame ->
            parser.feed(frame).forEach { it.onSuccess(collected::add) }
        }
        assertEquals(1, collected.size)
        assertTrue(body.contentEquals(collected[0].body))
    }

    @Test
    fun parserStreamMode_rejectsOutOfSequenceSlice() {
        val body = ByteArray(300) { (it % 251).toByte() }
        val frames = HuaweiPacket.serializeSliced(0x01, 0x28, body, sliceSize = 100)
        val parser = HuaweiPacketParser().apply { streamMode = true }
        parser.feed(frames[0])
        // Lompat slice tengah: urutan salah harus ditolak, bukan dirakit.
        val results = parser.feed(frames[2])
        assertTrue(results.any { it.exceptionOrNull() is HuaweiProtocolException.SliceSequence })
    }

    @Test
    fun parserLegacyMode_unchangedForValidPackets() {
        val parser = HuaweiPacketParser() // streamMode default false
        val frame = HuaweiPacket.serialize(
            0x01, 0x01, HuaweiTLV().withByte(0x01, 0x02).serialize()
        )
        val results = parser.feed(frame)
        assertEquals(1, results.size)
        assertEquals(2, results.first().getOrThrow().tlv?.int(0x01))
    }
}
