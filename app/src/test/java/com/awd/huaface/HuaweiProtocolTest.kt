package com.awd.huaface

import com.awd.huaface.data.ble.FileUploadProtocol
import com.awd.huaface.data.ble.HiChainLiteHelper
import com.awd.huaface.data.ble.HuaweiCrc16
import com.awd.huaface.data.ble.HuaweiCrypto
import com.awd.huaface.data.ble.HuaweiPacket
import com.awd.huaface.data.ble.HuaweiPacketParser
import com.awd.huaface.data.ble.HuaweiProtocolException
import com.awd.huaface.data.ble.HuaweiTLV
import com.awd.huaface.data.ble.HuaweiVarInt
import com.awd.huaface.data.ble.LinkInfo
import com.awd.huaface.data.ble.WatchFacePayloadExtractor
import com.awd.huaface.data.ble.WatchFaceProtocol
import com.awd.huaface.data.ble.WatchFaceUploadMode
import com.awd.huaface.data.hwt.HwtArchiveEngine
import com.awd.huaface.data.model.HwtMetadata
import com.awd.huaface.data.model.WatchModel
import com.awd.huaface.data.model.WatchfaceDesign
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class HuaweiProtocolTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun varInt_roundTripsSmallAndLargeValues() {
        for (v in listOf(0, 1, 127, 128, 255, 16383, 16384, 1_000_000)) {
            val enc = HuaweiVarInt.encode(v)
            val dec = HuaweiVarInt.decode(enc, 0)
            assertNotNull(dec)
            assertEquals(v, dec!!.first)
            assertEquals(enc.size, dec.second)
        }
    }

    @Test
    fun crc16_matchesKnownXmodemVector() {
        val vector = "123456789".toByteArray(Charsets.US_ASCII)
        // Standard CRC-16/XMODEM check value for "123456789" is 0x31C3
        assertEquals(0x31C3, HuaweiCrc16.compute(vector))
    }

    @Test
    fun packetUnslicedAndSliced_reassembleCorrectly() {
        val tlv = HuaweiTLV()
            .withString(0x01, "212345678_1.0.0")
            .withUInt32(0x02, 51200)
            .withByte(0x03, FileUploadProtocol.FILE_TYPE_WATCHFACE)
        val body = tlv.serialize()

        val unsliced = HuaweiPacket.serialize(FileUploadProtocol.SERVICE_ID, FileUploadProtocol.CMD_INFO, body)
        val parser = HuaweiPacketParser()
        val parsed = parser.feed(unsliced)
        assertEquals(1, parsed.size)
        val pkt = parsed.first().getOrThrow()
        assertEquals(FileUploadProtocol.SERVICE_ID, pkt.serviceId)
        assertEquals(FileUploadProtocol.CMD_INFO, pkt.commandId)
        assertEquals("212345678_1.0.0", pkt.tlv?.string(0x01))
        assertEquals(51200, pkt.tlv?.int(0x02))

        // Large sliced packet fed byte-by-byte / tiny chunks
        val largeBody = ByteArray(720) { (it % 251).toByte() }
        val frames = HuaweiPacket.serializeSliced(0x01, 0x28, largeBody, sliceSize = 100)
        assertTrue(frames.size > 5)
        parser.reset()
        val collected = mutableListOf<HuaweiPacket>()
        for (f in frames) {
            val mid = f.size / 2
            parser.feed(f.copyOfRange(0, mid)).forEach { collected.add(it.getOrThrow()) }
            parser.feed(f.copyOfRange(mid, f.size)).forEach { collected.add(it.getOrThrow()) }
        }
        assertEquals(1, collected.size)
        assertEquals(0x01, collected[0].serviceId)
        assertEquals(0x28, collected[0].commandId)
        assertArrayEquals(largeBody, collected[0].body)
    }

    @Test
    fun packetParser_rejectsCorruptCrc() {
        val frame = HuaweiPacket.serialize(0x01, 0x01, HuaweiTLV().with(0x01).serialize())
        frame[frame.lastIndex] = (frame.last().toInt() xor 0xFF).toByte()
        val results = HuaweiPacketParser().feed(frame)
        assertEquals(1, results.size)
        assertTrue(results.first().exceptionOrNull() is HuaweiProtocolException.BadChecksum)
    }

    @Test
    fun cryptoAesGcmAndCbcAndHkdf_roundTrip() {
        val key = HuaweiCrypto.randomBytes(16)
        val iv12 = HuaweiCrypto.randomBytes(12)
        val iv16 = HuaweiCrypto.randomBytes(16)
        val plain = "Huawei Watch GT Direct Upload".toByteArray()
        val aad = "hichain_iso_exchange".toByteArray()

        val gcm = HuaweiCrypto.aesGcmEncrypt(plain, key, iv12, aad)
        assertArrayEquals(plain, HuaweiCrypto.aesGcmDecrypt(gcm, key, iv12, aad))

        val cbc = HuaweiCrypto.aesCbcEncrypt(plain, key, iv16)
        assertArrayEquals(plain, HuaweiCrypto.aesCbcDecrypt(cbc, key, iv16))

        val derived = HuaweiCrypto.hkdfSha256(key, iv16, "hichain_iso_session_key".toByteArray(), 32)
        assertEquals(32, derived.size)
    }

    @Test
    fun watchFaceProtocol_parsesListConfirmAndBumpsVersion() {
        val face1 = HuaweiTLV()
            .withString(0x03, "200001111")
            .withString(0x04, "1.0.9")
            .withByte(0x05, 0x05) // current + deletable ordinary store face
            .withByte(0x07, 0x00)
            .serialize()
        val listTlv = HuaweiTLV().with(0x81, HuaweiTLV().with(0x82, face1).serialize())
        val faces = WatchFaceProtocol.parseList(listTlv)
        assertEquals(1, faces.size)
        assertTrue(faces[0].isCurrent)
        assertTrue(faces[0].isReplaceable)
        assertEquals("200001111_1.0.9", faces[0].fileName)

        assertEquals("1.0.10", WatchFaceProtocol.nextVersion("1.0.9"))
        assertEquals("1.0.1", WatchFaceProtocol.nextVersion("1.0.0"))
        assertNull(WatchFaceProtocol.nextVersion("invalid-ver"))

        val confirm = WatchFaceProtocol.parseConfirm(
            HuaweiTLV().withString(0x01, "200001111").withString(0x02, "1.0.10").withByte(0x03, 2)
        )
        assertNotNull(confirm)
        assertEquals(2, confirm!!.reportType)
        assertEquals("200001111_1.0.10", confirm.fileName)
    }

    @Test
    fun fileUpload_chunksAndPayloadExtractionWork() {
        val data = ByteArray(10) { it.toByte() }
        val chunks = FileUploadProtocol.buildChunkPayloads(data, offset = 2, length = 6, unitSize = 4, fileId = 7)
        assertEquals(2, chunks.size)
        assertEquals(7, chunks[0][0].toInt())
        assertEquals(0, chunks[0][1].toInt())
        assertEquals(1, chunks[1][1].toInt())
        assertEquals(4 + 6, chunks[0].size)

        // Build .hwt containing inner watchface.bin inside com.huawei.watchface
        val innerBaos = ByteArrayOutputStream()
        val expectedBin = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05)
        ZipOutputStream(innerBaos).use { zos ->
            zos.putNextEntry(ZipEntry("watchface.bin"))
            zos.write(expectedBin)
            zos.closeEntry()
        }
        val hwtFile = tempFolder.newFile("gt5_inner.hwt")
        ZipOutputStream(hwtFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("description.xml"))
            zos.write("<HwTheme><title>Test</title><screen>HWHD09</screen><version>1.2.3</version></HwTheme>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("com.huawei.watchface"))
            zos.write(innerBaos.toByteArray())
            zos.closeEntry()
        }

        val extractedBin = WatchFacePayloadExtractor.extract(hwtFile, WatchFaceUploadMode.AUTO).getOrThrow()
        assertTrue(extractedBin.usedInnerBin)
        assertEquals("HWHD09", extractedBin.screenCode)
        assertEquals("1.2.3", extractedBin.version)
        assertArrayEquals(expectedBin, extractedBin.bytes)

        val extractedFull = WatchFacePayloadExtractor.extract(hwtFile, WatchFaceUploadMode.FULL_PACKAGE).getOrThrow()
        assertFalse(extractedFull.usedInnerBin)
        assertTrue(extractedFull.bytes.size > expectedBin.size)
    }

    @Test
    fun hiChainLite_buildsAuthExchangeAndValidatesSupports() {
        val link = LinkInfo(authVersion = 1, deviceSupportType = 2, authAlgo = 1, encryptMethod = 0, serverNonce = ByteArray(16) { 1 })
        assertTrue(HiChainLiteHelper.supports(link, authType = 1))
        val ex = HiChainLiteHelper.buildAuth(
            pin = byteArrayOf(1, 2, 3, 4, 5, 6),
            serverNonce = link.serverNonce,
            clientNonce = ByteArray(16) { 2 },
            authAlgo = 1
        )
        assertEquals(32, ex.expectedResponse.size)
        assertEquals(16, ex.wrappingKey.size)
        val (iv, next) = HiChainLiteHelper.nextIv(5)
        assertEquals(16, iv.size)
        assertEquals(6L, next)
    }

    @Test
    fun pairingSetupAndAdvice_andUniversalModels() {
        assertEquals("90086000123456789", com.awd.huaface.data.ble.PairingSetupBuilder.normalizeAccountId(" 90086000123456789 "))
        assertNull(com.awd.huaface.data.ble.PairingSetupBuilder.normalizeAccountId("abc"))

        val accTlv = com.awd.huaface.data.ble.PairingSetupBuilder.extendedAccountTlv("90086000123456789", diffAccountPairing = true)
        assertEquals("90086000123456789", accTlv.string(0x01))
        assertEquals(1, accTlv.int(0x03))

        assertTrue(com.awd.huaface.data.ble.WatchFaceAdvice.prefersReplace("HUAWEI WATCH GT 5-123", "6.1.0.117(C00E110)"))
        assertFalse(com.awd.huaface.data.ble.WatchFaceAdvice.prefersReplace("HUAWEI WATCH GT 4", "4.2.0.103"))
        assertFalse(com.awd.huaface.data.ble.WatchFaceAdvice.prefersReplace("HUAWEI WATCH 4 Pro", "6.1.0.117"))

        assertEquals(WatchModel.BAND_SERIES, WatchModel.fromScreenCode("HWHD07"))
        assertEquals(WatchModel.FIT_3_4, WatchModel.fromScreenCode("HWHD13"))
        assertEquals(WatchModel.FIT_2, WatchModel.fromScreenCode("HWHD11"))
        assertEquals(WatchModel.GT_2, WatchModel.fromScreenCode("HWHD02"))
    }

    @Test
    fun fileUpload_realGt5Size_roundTripsSlicesExactly() {
        val data = ByteArray(46_318) { (it * 31 + 7).toByte() }
        for (sliceSize in listOf(244, 509, 514)) {
            val parser = HuaweiPacketParser()
            val reassembled = ByteArrayOutputStream()
            var offset = 0
            while (offset < data.size) {
                val reqSize = minOf(1_870, data.size - offset)
                val payloads = FileUploadProtocol.buildChunkPayloads(data, offset, reqSize, unitSize = 935, fileId = 1)
                for (p in payloads) {
                    val frames = HuaweiPacket.serializeSliced(FileUploadProtocol.SERVICE_ID, FileUploadProtocol.CMD_CHUNK, p, sliceSize)
                    val results = frames.flatMap { parser.feed(it) }
                    assertEquals("Expected 1 packet for offset=$offset slice=$sliceSize", 1, results.size)
                    val pkt = results[0].getOrThrow()
                    assertEquals(FileUploadProtocol.SERVICE_ID, pkt.serviceId)
                    assertEquals(FileUploadProtocol.CMD_CHUNK, pkt.commandId)
                    assertArrayEquals(p, pkt.body)
                    reassembled.write(pkt.body, 6, pkt.body.size - 6)
                }
                offset += reqSize
            }
            assertArrayEquals(data, reassembled.toByteArray())
        }
    }

    @Test
    fun hiChain_parseResponse_throwsRejectedKeyOnGroupError() {
        val json = """{"groupErrorMsg":32896}""".toByteArray(Charsets.UTF_8)
        val tlv = HuaweiTLV().withByte(0x04, 0x00).with(0x01, json)
        val err = try {
            com.awd.huaface.data.ble.HiChainMessageBuilder.parseResponse(tlv)
            null
        } catch (e: com.awd.huaface.data.ble.HiChainRejectedKeyException) {
            e
        }
        assertNotNull(err)
        assertEquals("32896", err!!.groupErrorCode)
        assertTrue(err.message!!.contains("Reset Kunci Pairing Jam Ini"))
    }

    @Test
    fun packetParser_resyncsAfterBadMagicAndReportsDiagnostics() {
        val valid = HuaweiPacket.serialize(0x01, 0x01, HuaweiTLV().withByte(0x01, 0x02).serialize())
        val junk = "8{\"test\"}".toByteArray(Charsets.US_ASCII)
        val combined = junk + valid

        val results = HuaweiPacketParser().feed(combined)
        assertEquals(2, results.size)

        val err = results[0].exceptionOrNull() as? HuaweiProtocolException.BadMagic
        assertNotNull(err)
        assertEquals(0x38, err!!.actual)
        assertTrue(err.message!!.contains("hex=38"))
        assertTrue(err.message!!.contains("resync=0x5A@${junk.size}"))

        val pkt = results[1].getOrThrow()
        assertEquals(0x01, pkt.serviceId)
        assertEquals(0x01, pkt.commandId)
        assertEquals(2, pkt.tlv?.int(0x01))
    }
}
