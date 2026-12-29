package com.awd.huaface

import com.awd.huaface.data.ble.HiChainMessageBuilder
import com.awd.huaface.data.ble.HuaweiTLV
import com.awd.huaface.data.ble.LinkInfo
import com.awd.huaface.data.ble.PairingDiagnostics
import com.awd.huaface.data.ble.PairingIdentityPolicy
import com.awd.huaface.data.ble.SecurityNegotiationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regresi pairing Band (authType=0x5, AES-GCM, slice 244B) tanpa mengubah
 * jalur GT 5 (ISO) maupun GT 2 (Lite).
 */
class HuaweiAuthTest {

    private fun band10Link() = LinkInfo(
        sliceSize = 244,
        authVersion = 1,
        deviceSupportType = 4,
        authAlgo = 0,
        encryptMethod = 1,
        serverNonce = ByteArray(16)
    )

    @Test
    fun authType5And6_areIsoNotLite() {
        assertTrue(SecurityNegotiationHelper.isHiChainIso(0x05))
        assertTrue(SecurityNegotiationHelper.isHiChainIso(0x06))
        assertTrue(SecurityNegotiationHelper.isHiChainIso(100000))
        assertFalse(SecurityNegotiationHelper.isHiChainLiteAuthType(0x05))
        assertEquals(
            SecurityNegotiationHelper.AuthRoute.ISO,
            SecurityNegotiationHelper.authRoute(band10Link(), authType = 0x05)
        )
    }

    @Test
    fun liteRoute_unchangedForGt2Shape() {
        val gt2 = LinkInfo(
            authVersion = 1,
            deviceSupportType = 2,
            authAlgo = 1,
            encryptMethod = 0,
            serverNonce = ByteArray(16)
        )
        assertEquals(
            SecurityNegotiationHelper.AuthRoute.LITE,
            SecurityNegotiationHelper.authRoute(gt2, authType = 1)
        )
        assertEquals(
            SecurityNegotiationHelper.AuthRoute.UNSUPPORTED,
            SecurityNegotiationHelper.authRoute(band10Link(), authType = 0x03)
        )
    }

    @Test
    fun securityNegotiation_resultCodeTagDoesNotOverwriteAuthType() {
        // 0x7F = 100000 (sukses, multi-byte) tidak boleh terbaca authType=1.
        val tlv = HuaweiTLV()
            .withByte(0x02, 0x05)
            .withUInt32(0x7F, 100000)
        assertEquals(0x05, SecurityNegotiationHelper.authType(tlv))
    }

    private fun hiChainTlv(type: Int?, json: String): HuaweiTLV {
        var tlv = HuaweiTLV().withString(0x01, json)
        if (type != null) tlv = tlv.withByte(0x04, type)
        return tlv
    }

    @Test
    fun parseResponse_stepFromProofKey_whenMessageAbsentOrDifferent() {
        val payload = """{"payload":{"isoSalt":"AA","peerAuthId":"BB","token":"CC"}}"""
        // message absen: versi lama menghasilkan step 15 -> "tidak valid".
        val noMessage = HiChainMessageBuilder.parseResponse(hiChainTlv(0, payload))
        assertTrue(noMessage is HiChainMessageBuilder.HiChainResponse.Step)
        assertEquals(1, (noMessage as HiChainMessageBuilder.HiChainResponse.Step).number)
        assertEquals(null, noMessage.diagnostic.messageField)
        assertEquals(listOf("isoSalt"), noMessage.diagnostic.proofKeys)

        // message menunjuk step berikutnya / memakai bit operasi: tetap step 1.
        for (message in listOf(2, 0x11, 0)) {
            val json = """{"message":$message,"payload":{"isoSalt":"AA","peerAuthId":"BB","token":"CC"}}"""
            val parsed = HiChainMessageBuilder.parseResponse(hiChainTlv(0, json))
            assertEquals(
                1,
                (parsed as HiChainMessageBuilder.HiChainResponse.Step).number
            )
        }
    }

    @Test
    fun parseResponse_proofKeyWinsOverNonZeroTypeAndAbsentType() {
        val json = """{"payload":{"returnCodeMac":"AA"}}"""
        for (type in listOf(1, 2, null)) {
            val parsed = HiChainMessageBuilder.parseResponse(hiChainTlv(type, json))
            assertEquals(
                2,
                (parsed as HiChainMessageBuilder.HiChainResponse.Step).number
            )
        }
    }

    @Test
    fun parseResponse_finishedOnlyWithoutProofKey() {
        val finished = HiChainMessageBuilder.parseResponse(
            HuaweiTLV().withByte(0x04, 1)
        )
        assertTrue(finished is HiChainMessageBuilder.HiChainResponse.Finished)

        // Paket perantara tanpa kunci bukti: step 0 + diagnostik, agar
        // pemanggil mencatatnya dan tetap menunggu step yang diharapkan.
        val intermediate = HiChainMessageBuilder.parseResponse(
            hiChainTlv(0, """{"payload":{"errorCode":0}}""")
        )
        assertEquals(
            0,
            (intermediate as HiChainMessageBuilder.HiChainResponse.Step).number
        )
        assertTrue(intermediate.diagnostic.describe().contains("proof=[]"))
    }

    @Test
    fun parseResponse_groupErrorInsidePayload() {
        val err = try {
            HiChainMessageBuilder.parseResponse(
                hiChainTlv(0, """{"payload":{"groupErrorMsg":32896}}""")
            )
            null
        } catch (e: com.awd.huaface.data.ble.HiChainRejectedKeyException) {
            e
        }
        assertEquals("32896", err?.groupErrorCode)
    }

    @Test
    fun pairingMessages_nameStageAndChecklist() {
        val timeout = PairingDiagnostics.timeout("LinkParams (0x01/0x01)", 20_000)
        assertTrue(timeout.contains("Timeout 20 dtk"))
        assertTrue(timeout.contains("LinkParams"))
        // Timeout ringkas; checklist hanya kegagalan final.
        assertFalse(timeout.contains("Paksa Berhenti Huawei Health"))
        assertTrue(PairingDiagnostics.checklist("id").contains("Paksa Berhenti Huawei Health"))

        val step = PairingDiagnostics.unexpectedStep(1, 1, "type=0 message=absen")
        assertTrue(step.contains("op=1 step 1"))
        assertTrue(step.contains("message=absen"))
        assertTrue(step.contains("Account ID"))
    }

    @Test
    fun identityPolicy_legacyKeyKeepsGlobalIdentity_freshDeviceGetsOwn() {
        // GT 5 lama: kunci tersimpan + identitas global -> warisan persis.
        assertEquals(
            PairingIdentityPolicy.Source.LEGACY_GLOBAL,
            PairingIdentityPolicy.source(
                hasPerDeviceIdentity = false,
                hasStoredPairingKey = true,
                hasLegacyGlobalIdentity = true
            )
        )
        // Band sesudah ganti package: tanpa kunci tersimpan -> identitas
        // per perangkat segar (rebind), walau identitas global ada.
        assertEquals(
            PairingIdentityPolicy.Source.FRESH_PER_DEVICE,
            PairingIdentityPolicy.source(
                hasPerDeviceIdentity = false,
                hasStoredPairingKey = false,
                hasLegacyGlobalIdentity = true
            )
        )
        assertEquals(
            PairingIdentityPolicy.Source.PER_DEVICE_STORED,
            PairingIdentityPolicy.source(
                hasPerDeviceIdentity = true,
                hasStoredPairingKey = false,
                hasLegacyGlobalIdentity = true
            )
        )
        assertTrue(PairingIdentityPolicy.REBIND_REASON.contains("package berbeda"))
    }
}
