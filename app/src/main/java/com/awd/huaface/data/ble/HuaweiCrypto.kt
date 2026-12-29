package com.awd.huaface.data.ble

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic primitives & pairing helpers for Huawei Link HiChain / HiChain Lite
 * (matching Gadgetbridge HuaweiCrypto.java / HiChain protocol).
 */
object HuaweiCrypto {
    private val rng = SecureRandom()

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { rng.nextBytes(it) }

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message)
    }

    /** RFC 5869 HKDF-SHA256. */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(actualSalt, ikm)
        val okm = ByteArrayOutputStream(length)
        var t = ByteArray(0)
        var counter = 1
        while (okm.size() < length) {
            val input = ByteArrayOutputStream()
            input.write(t)
            input.write(info)
            input.write(counter)
            t = hmacSha256(prk, input.toByteArray())
            okm.write(t)
            counter++
        }
        return okm.toByteArray().copyOf(length)
    }

    fun pbkdf2HmacSha256(password: CharArray, salt: ByteArray, iterations: Int, keyLengthBytes: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, keyLengthBytes * 8)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    fun aesGcmEncrypt(plain: ByteArray, key: ByteArray, nonce: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    fun aesGcmDecrypt(cipherWithTag: ByteArray, key: ByteArray, nonce: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(cipherWithTag)
    }

    fun aesCbcEncrypt(plain: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    fun aesCbcDecrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }
}

object PinCodeHelper {
    const val COMMAND_ID = 0x2C

    private val SECRET_V1 = byteArrayOf(
        0x70, 0xFB.toByte(), 0x6C, 0x24, 0x03, 0x5F, 0xDB.toByte(), 0x55,
        0x2F, 0x38, 0x89.toByte(), 0x8A.toByte(), 0xEE.toByte(), 0xDE.toByte(), 0x3F, 0x69
    )
    private val SECRET_V2 = byteArrayOf(
        0x93.toByte(), 0xAC.toByte(), 0xDE.toByte(), 0xF7.toByte(), 0x6A, 0xCB.toByte(), 0x09, 0x85.toByte(),
        0x7D, 0xBF.toByte(), 0xE5.toByte(), 0x26, 0x1A, 0xAB.toByte(), 0xCD.toByte(), 0x78
    )
    private val SECRET_V3 = byteArrayOf(
        0x9C.toByte(), 0x27, 0x63, 0xA9.toByte(), 0xCC.toByte(), 0xE1.toByte(), 0x34, 0x76,
        0x6D, 0xE3.toByte(), 0xFF.toByte(), 0x61, 0x18, 0x20, 0x05, 0x53
    )

    fun digestSecret(authVersion: Int): ByteArray = when (authVersion) {
        1, 4 -> SECRET_V1
        2 -> SECRET_V2
        else -> SECRET_V3
    }

    fun decryptPin(tlv: HuaweiTLV, link: LinkInfo, lang: String = "id"): ByteArray {
        val message = tlv.value(0x01) ?: throw IllegalStateException(
            if (lang == "en") "PIN reply is missing tag 0x01" else "PIN reply tidak berisi tag 0x01"
        )
        val iv = tlv.value(0x02) ?: throw IllegalStateException(
            if (lang == "en") "PIN reply is missing tag 0x02" else "PIN reply tidak berisi tag 0x02"
        )
        val key = digestSecret(link.authVersion)
        return if (link.encryptMethod == 1) {
            HuaweiCrypto.aesGcmDecrypt(message, key, iv)
        } else {
            HuaweiCrypto.aesCbcDecrypt(message, key, iv)
        }
    }
}

object SecurityNegotiationHelper {
    const val COMMAND_ID = 0x33

    fun request(authMode: Int, deviceId: ByteArray, phoneModel: String, encryptMethod: Int): HuaweiTLV {
        var tlv = HuaweiTLV().withByte(0x01, authMode)
        if (authMode == 0x02 || authMode == 0x04) {
            tlv = tlv.withByte(0x02, 0x01)
        }
        tlv = tlv.with(0x05, deviceId).withByte(0x03, 0x01).withByte(0x04, 0x00)
        if (authMode == 0x04) {
            tlv = tlv.with(0x06).withString(0x07, phoneModel)
        }
        if (encryptMethod == 1) {
            tlv = tlv.withByte(0x0D, 0x01)
        }
        return tlv
    }

    fun authType(tlv: HuaweiTLV): Int {
        var authType = -1
        var pw = -1
        tlv.value(0x01)?.firstOrNull()?.toInt()?.and(0xFF)?.let { b ->
            if (b == 0x01) authType = 0x186A0
            if (b == 0x04) pw = 4
        }
        tlv.value(0x02)?.firstOrNull()?.toInt()?.and(0xFF)?.let { b ->
            authType = b
            if (pw != -1) authType = authType xor pw
        }
        // Tag 0x7F pada sebagian firmware berisi authType satu byte, tetapi
        // pada firmware lain berisi result code multi-byte (mis. 100000 =
        // sukses). Hanya byte tunggal yang boleh menimpa authType; result
        // code sukses tidak boleh terbaca sebagai authType=1 (Lite).
        val resultTag = tlv.value(0x7F)
        if (resultTag != null && resultTag.size == 1) {
            authType = resultTag[0].toInt() and 0xFF
        }
        return authType
    }

    /**
     * authType HiChain ISO / HiChain3. Nilai 5 dan 6 BUKAN HiChain Lite:
     * Gadgetbridge menyebutnya isHiChain3 ((authType xor 1) == 4 atau
     * (authType xor 2) == 4) dan mengarahkannya ke handshake ISO op=1/op=2;
     * pola yang sama terlihat pada aplikasi pendamping Band lain
     * (iso = authType 100000/5/6). Huawei Band 10 reports authType=0x5
     * dengan AES-GCM, jadi jalur ISO memang jalur yang benar untuknya —
     * jangan dialihkan ke Lite (authType 1/2, AES-CBC, bond 0x0E/0x0F).
     */
    fun isHiChainIso(authType: Int): Boolean =
        authType == 0x186A0 || authType == 0x05 || authType == 0x06

    /** Nama lama; dipertahankan agar pemanggil lama tidak berubah arti. */
    fun isHiChain(authType: Int): Boolean = isHiChainIso(authType)

    fun isHiChainLiteAuthType(authType: Int): Boolean = authType == 0x01 || authType == 0x02

    enum class AuthRoute { ISO, LITE, UNSUPPORTED }

    /**
     * Pemilihan jalur ter-gate eksplisit per authType + LinkInfo.
     * Lite hanya bila seluruh syarat lama terpenuhi (lihat
     * [HiChainLiteHelper.supports]); ISO untuk authType 5/6/100000
     * termasuk Band BLE AES-GCM. Jalur GT 5 (ISO) dan GT 2 (Lite)
     * tidak berubah.
     */
    fun authRoute(link: LinkInfo, authType: Int): AuthRoute = when {
        HiChainLiteHelper.supports(link, authType) -> AuthRoute.LITE
        isHiChainIso(authType) -> AuthRoute.ISO
        else -> AuthRoute.UNSUPPORTED
    }
}

/**
 * Kebijakan identitas pairing (peerAuthId/androidId) per perangkat.
 *
 * Akar regresi v1.1.0: package berubah com.gtfacelab.watchface ->
 * com.awd.huaface, sehingga data aplikasi lama (kunci pairing +
 * local_device_id) tidak ikut berpindah. Jam/band masih mengikat
 * identitas lama, sedangkan instalasi baru memulai op=1 segar dengan
 * identitas baru — rebind, bukan pairing biasa. WatchShutter tidak
 * kena karena identitas + kunci tersimpannya tetap ada (op=2).
 *
 * Identitas kini per alamat perangkat agar rotasi identitas satu
 * perangkat (rebind Band) tidak merusak pairing perangkat lain
 * (GT 5). Perangkat dengan kunci tersimpan dari skema lama tetap
 * memakai identitas global lama persis seperti sebelumnya.
 */
object PairingIdentityPolicy {
    enum class Source { PER_DEVICE_STORED, LEGACY_GLOBAL, FRESH_PER_DEVICE }

    fun source(
        hasPerDeviceIdentity: Boolean,
        hasStoredPairingKey: Boolean,
        hasLegacyGlobalIdentity: Boolean
    ): Source = when {
        hasPerDeviceIdentity -> Source.PER_DEVICE_STORED
        // Kunci tersimpan terikat identitas global lama: wajib dipertahankan.
        hasStoredPairingKey && hasLegacyGlobalIdentity -> Source.LEGACY_GLOBAL
        else -> Source.FRESH_PER_DEVICE
    }

    const val REBIND_REASON: String =
        "Jam/band ini kemungkinan masih terikat identitas pairing aplikasi sebelumnya " +
            "(mis. HuaFace versi lama dengan package berbeda, WatchShutter, atau Huawei Health), " +
            "sedangkan instalasi HuaFace ini tidak memiliki kunci pairing tersimpan untuknya. " +
            "Pairing ulang (rebind) membuat identitas baru untuk perangkat ini saja dan dapat " +
            "mengubah cara jam/band terhubung ke aplikasi lain. Lanjutkan hanya bila Anda siap " +
            "mengonfirmasi pairing di layar jam/band. Jangan ketuk \"Ya\" pada peringatan hapus " +
            "data di jam/band — batalkan bila peringatan itu muncul."

    const val REBIND_REASON_EN: String =
        "This watch/band is likely still bound to a previous app's pairing identity " +
            "(e.g. an older HuaFace version with a different package, WatchShutter, or Huawei Health), " +
            "while this HuaFace installation has no saved pairing key for it. " +
            "Pairing again (rebind) creates a new identity for this device only and may " +
            "change how the watch/band connects to other apps. Continue only if you are ready to " +
            "confirm pairing on the watch/band screen. Do not tap \"Yes\" on any data-erasure " +
            "warning on the watch/band — cancel if that warning appears."
}

/**
 * Pemulihan reconnect dalam satu sesi Hubungkan (pola WatchShutter:
 * loop connect-nya mengulang seluruh sesi otomatis dengan backoff,
 * dan kunci tersimpan yang ditolak dihapus lalu percobaan berikutnya
 * langsung pairing segar). HuaFace lama hanya sekali coba: op=2
 * timeout 15 dtk -> dinding checklist + dialog rebind, padahal
 * pairing pertama terbukti bisa. Kebijakan murni ini memutuskan
 * langkah berikutnya tanpa menyentuh transport.
 */
object ReconnectRecoveryPolicy {
    enum class Failure { TIMEOUT, CONNECTION_CLOSED, KEY_REJECTED, OTHER }
    enum class Action { RETRY_SAVED_KEY_ON_NEW_CHANNEL, FRESH_PAIRING, RECONNECT_CHANNEL, GIVE_UP }

    /** Timeout langkah op=2: singkat agar retry terasa cepat, bukan membeku 15 dtk. */
    const val OP2_STEP_TIMEOUT_MS = 8_000L
    const val OP2_FINAL_TIMEOUT_MS = 10_000L
    /** Jeda sebelum menyambung ulang transport (pola backoff WatchShutter 1 dtk). */
    const val RECONNECT_DELAY_MS = 800L
    /** Maksimal percobaan kunci tersimpan per sesi Hubungkan. */
    const val MAX_SAVED_KEY_ATTEMPTS = 2

    fun classify(message: String?, rejectedKey: Boolean): Failure = when {
        rejectedKey -> Failure.KEY_REJECTED
        message == null -> Failure.OTHER
        message.startsWith("Timeout") -> Failure.TIMEOUT
        message.contains("connection closed", ignoreCase = true) ||
            message.contains("Koneksi terputus", ignoreCase = true) ||
            message.contains("RFCOMM terputus", ignoreCase = true) ||
            message.contains("Connection lost", ignoreCase = true) -> Failure.CONNECTION_CLOSED
        else -> Failure.OTHER
    }

    /**
     * @param usedSavedKey percobaan yang gagal memakai kunci tersimpan
     * @param savedKeyAttempts jumlah percobaan kunci tersimpan yang sudah gagal
     * @param freshPairingTried pairing segar (PIN+op=1) sudah dicoba di sesi ini
     * @param channelReconnects reconnect transport yang sudah dilakukan
     */
    fun decide(
        failure: Failure,
        usedSavedKey: Boolean,
        savedKeyAttempts: Int,
        freshPairingTried: Boolean,
        channelReconnects: Int
    ): Action = when {
        // Kunci terbukti ditolak: jangan diulang, langsung pairing segar
        // (identitas yang sama, seperti WatchShutter menghapus kunci saja).
        failure == Failure.KEY_REJECTED && usedSavedKey && !freshPairingTried ->
            Action.FRESH_PAIRING
        // Timeout/putus dengan kunci tersimpan: satu retry di kanal baru.
        usedSavedKey && failure != Failure.OTHER &&
            savedKeyAttempts < MAX_SAVED_KEY_ATTEMPTS && channelReconnects < 2 ->
            Action.RETRY_SAVED_KEY_ON_NEW_CHANNEL
        // Kunci tersimpan tetap gagal sesudah retry: buang kunci basi,
        // lanjut pairing segar dalam sesi yang sama tanpa dialog.
        usedSavedKey && !freshPairingTried -> Action.FRESH_PAIRING
        // Putus di tengah pairing segar: sambung ulang kanal sekali.
        failure == Failure.CONNECTION_CLOSED && channelReconnects < 2 ->
            Action.RECONNECT_CHANNEL
        else -> Action.GIVE_UP
    }
}

/** Pesan pairing yang manusiawi + diagnostik teredaksi (tanpa PIN/kunci/ID). */
object PairingDiagnostics {
    const val CHECKLIST: String =
        "Coba: (1) Paksa Berhenti Huawei Health (jangan unpair/lupakan jam di sana), " +
            "(2) dekatkan jam/band ke HP dan nyalakan layarnya, " +
            "(3) pastikan Huawei Account ID yang tersimpan benar, " +
            "(4) bila tetap gagal, reset kunci pairing jam ini di HuaFace lalu pair ulang; " +
            "lupakan/reset pairing hanya sebagai langkah terakhir."

    const val CHECKLIST_EN: String =
        "Try: (1) Force Stop Huawei Health (do not unpair/forget the watch there), " +
            "(2) bring the watch/band close to your phone and wake its screen, " +
            "(3) make sure the saved Huawei Account ID is correct, " +
            "(4) if it still fails, reset this watch's pairing key in HuaFace and pair again; " +
            "forgetting/resetting pairing only as a last resort."

    fun checklist(lang: String): String = if (lang == "en") CHECKLIST_EN else CHECKLIST

    fun timeout(
        stageLabel: String,
        timeoutMs: Long,
        lastIntermediate: String? = null,
        lang: String = "id"
    ): String {
        val secs = (timeoutMs + 999) / 1000
        return if (lang == "en") {
            val extra = if (lastIntermediate.isNullOrBlank()) "" else " Last intermediate packet from the watch: $lastIntermediate."
            "Timeout ${secs}s at stage $stageLabel: the watch did not reply to this stage.$extra"
        } else {
            val extra = if (lastIntermediate.isNullOrBlank()) "" else " Paket perantara terakhir dari jam: $lastIntermediate."
            "Timeout ${secs} dtk di tahap $stageLabel: jam tidak membalas tahap ini.$extra"
        }
    }

    fun unexpectedStep(
        expected: Int,
        operation: Int,
        diagnostic: String,
        lang: String = "id"
    ): String = if (lang == "en") {
        "HiChain op=$operation step $expected was not accepted by the watch/band (reply: $diagnostic). " +
            "This is not proof the Account ID is wrong — this stage runs before account setup. ${checklist(lang)}"
    } else {
        "HiChain op=$operation step $expected tidak diterima jam/band (balasan: $diagnostic). " +
            "Ini bukan bukti Account ID salah — tahap ini berjalan sebelum setup akun. ${checklist(lang)}"
    }
}

/**
 * Raised when the watch rejects a previously saved HiChain pairing key (e.g. groupErrorMsg 32896).
 */
class HiChainRejectedKeyException(
    val groupErrorCode: String,
    message: String
) : IllegalStateException(message)

/**
 * HiChain 4-step ISO handshake (DeviceConfig 0x01/0x28).
 * Operation 1 exchanges permanent pairing token using PIN; operation 2 derives sessionKey.
 */
class HiChainMessageBuilder(
    private val operationCode: Int,
    private val requestId: Long,
    private val selfAuthId: ByteArray
) {
    companion object {
        const val COMMAND_ID = 0x28
        const val GROUP_ID = "7B0BC0CBCE474F6C238D9661C63400B797B166EA7849B3A370FC73A9A236E989"

        /**
         * Langkah ditentukan dari kunci bukti di payload (isoSalt=step 1,
         * returnCodeMac=step 2, encAuthToken=step 3), BUKAN dari field
         * envelope "message". Gadgetbridge dan aplikasi pendamping Band
         * lain sama-sama memakai kunci bukti; "message" hanya metadata
         * echo yang bisa absen/berbeda antar-firmware. Versi lama HuaFace
         * mewajibkan (message and 0x0F) == nomor step, sehingga balasan
         * Band yang sah tetapi message-nya absen/berbeda (atau type tag
         * 0x04 bukan 0) jatuh sebagai "HiChain step 1 tidak valid" tanpa
         * diagnostik apa pun. Perluasan ini hanya menerima paket yang
         * sebelumnya ditolak; balasan GT 5 yang sudah terbukti (message
         * cocok + kunci bukti ada) menghasilkan step yang sama.
         */
        fun parseResponse(tlv: HuaweiTLV, lang: String = "id"): HiChainResponse {
            val type = tlv.value(0x04)?.firstOrNull()?.toInt()?.and(0xFF)
            val raw = tlv.value(0x01)
            val tlvDiag = tlv.items.joinToString(",") {
                "%02X=%dB".format(it.tag, it.value.size)
            }
            fun diagnostic(
                messageField: Int?,
                proofKeys: List<String>,
                payloadKeys: List<String>,
                jsonBytes: Int
            ) = HiChainDiagnostic(
                typeTag = type,
                messageField = messageField,
                proofKeys = proofKeys,
                payloadKeys = payloadKeys,
                jsonBytes = jsonBytes,
                tlvTags = tlvDiag
            )

            val code = tlv.int(0x7F)
            if (code != null && code != 0 && code != HuaweiPacket.RESULT_SUCCESS) {
                throw IllegalStateException(
                    if (lang == "en") {
                        "The watch rejected HiChain with code $code (0x${code.toString(16).uppercase()}; " +
                            "${diagnostic(null, emptyList(), emptyList(), raw?.size ?: 0).describe(lang)}). " +
                            PairingDiagnostics.checklist(lang)
                    } else {
                        "Jam menolak HiChain dengan kode $code (0x${code.toString(16).uppercase()}; " +
                            "${diagnostic(null, emptyList(), emptyList(), raw?.size ?: 0).describe(lang)}). " +
                            PairingDiagnostics.checklist(lang)
                    }
                )
            }
            if (raw == null) {
                // Tanpa JSON: type bukan 0 adalah penanda selesai lama;
                // selain itu paket perantara/kosong untuk didiagnosis.
                return if (type != null && type != 0x00) {
                    HiChainResponse.Finished(diagnostic(null, emptyList(), emptyList(), 0))
                } else {
                    HiChainResponse.Step(
                        0,
                        JSONObject(),
                        diagnostic(null, emptyList(), emptyList(), 0)
                    )
                }
            }
            val text = String(raw, StandardCharsets.UTF_8).trim { it <= ' ' || it == '\u0000' }
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                // Balasan langkah akhir (step 4) dari GT 5/Band memang
                // bukan JSON: payload mentah pendek (teramati 17B) dengan
                // type tag 0x04 != 0. WatchShutter menerima balasan ini
                // sebagai penanda selesai; HuaFace lama melemparnya
                // sebagai error sehingga op=1 yang sebenarnya sudah
                // berhasil (step 1-3 OK, authToken diterima) jatuh ke
                // dialog rebind tanpa prompt apa pun di jam. Samakan:
                // non-JSON + type != 0 = Finished. Untuk step 1-3 paket
                // ini tetap tidak diterima sebagai step (pemanggil hanya
                // menerima Finished saat menunggu step akhir).
                if (type != null && type != 0x00) {
                    return HiChainResponse.Finished(
                        diagnostic(null, emptyList(), emptyList(), raw.size)
                    )
                }
                throw IllegalStateException(
                    if (lang == "en") {
                        "HiChain reply is not valid JSON (${raw.size}B; tlv=[$tlvDiag]). " +
                            PairingDiagnostics.checklist(lang)
                    } else {
                        "Balasan HiChain bukan JSON yang valid (${raw.size}B; tlv=[$tlvDiag]). " +
                            PairingDiagnostics.checklist(lang)
                    }
                )
            }
            val payload = json.optJSONObject("payload") ?: json
            // Sebagian firmware menaruh kunci bukti di envelope, bukan payload.
            val proofSource = when {
                PROOF_KEYS.any { payload.has(it) } -> payload
                PROOF_KEYS.any { json.has(it) } -> json
                else -> payload
            }
            val proofKeys = PROOF_KEYS.filter { proofSource.has(it) }
            val payloadKeys = proofSource.keys().asSequence().toList().sorted()
            val messageField = when {
                json.has("message") -> json.optInt("message", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
                payload.has("message") -> payload.optInt("message", Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }
                else -> null
            }
            val diag = diagnostic(messageField, proofKeys, payloadKeys, raw.size)

            for (source in listOf(json, payload)) {
                if (source.has("groupErrorMsg")) {
                    val groupCode = source.opt("groupErrorMsg")?.toString().orEmpty()
                    if (groupCode.isNotEmpty() && groupCode != "0") {
                        throw HiChainRejectedKeyException(
                            groupErrorCode = groupCode,
                            message = if (lang == "en") {
                                "Previous pairing was rejected by the watch/band ($groupCode; ${diag.describe(lang)}). " +
                                    "Tap 'Reset This Watch's Pairing Key', then pair again. " +
                                    PairingDiagnostics.checklist(lang)
                            } else {
                                "Pairing sebelumnya ditolak jam/band ($groupCode; ${diag.describe(lang)}). " +
                                    "Ketuk 'Reset Kunci Pairing Jam Ini' lalu Pair ulang. " +
                                    PairingDiagnostics.checklist(lang)
                            }
                        )
                    }
                }
                val errCode = source.opt("errorCode")?.toString().orEmpty()
                if (errCode.isNotEmpty() && errCode != "0") {
                    throw IllegalStateException(
                        if (lang == "en") {
                            "The watch/band rejected HiChain with errorCode $errCode (${diag.describe(lang)}). " +
                                PairingDiagnostics.checklist(lang)
                        } else {
                            "Jam/band menolak HiChain dengan errorCode $errCode (${diag.describe(lang)}). " +
                                PairingDiagnostics.checklist(lang)
                        }
                    )
                }
            }

            val proofStep = when {
                proofSource.has("isoSalt") -> 1
                proofSource.has("returnCodeMac") -> 2
                proofSource.has("encAuthToken") -> 3
                else -> null
            }
            if (proofStep != null) {
                return HiChainResponse.Step(proofStep, proofSource, diag)
            }
            if (type != null && type != 0x00) {
                return HiChainResponse.Finished(diag)
            }
            // Tanpa kunci bukti: laporkan nomor dari message bila ada
            // (0 bila absen) agar pemanggil bisa mencatat paket perantara
            // ini dan tetap menunggu step yang diharapkan.
            return HiChainResponse.Step((messageField ?: 0) and 0x0F, proofSource, diag)
        }

        private val PROOF_KEYS = listOf("isoSalt", "returnCodeMac", "encAuthToken")
    }

    /** Diagnostik teredaksi: hanya nama field, ukuran, dan kode — tanpa nilai rahasia. */
    data class HiChainDiagnostic(
        val typeTag: Int?,
        val messageField: Int?,
        val proofKeys: List<String>,
        val payloadKeys: List<String>,
        val jsonBytes: Int,
        val tlvTags: String
    ) {
        fun describe(lang: String = "id"): String {
            val absent = if (lang == "en") "absent" else "absen"
            return "type=${typeTag?.toString() ?: absent} message=${messageField?.toString() ?: absent} " +
                "proof=[${proofKeys.joinToString(",")}] keys=[${payloadKeys.joinToString(",")}] " +
                "json=${jsonBytes}B tlv=[$tlvTags]"
        }
    }

    sealed class HiChainResponse {
        abstract val diagnostic: HiChainDiagnostic

        data class Step(
            val number: Int,
            val payload: JSONObject,
            override val diagnostic: HiChainDiagnostic
        ) : HiChainResponse()

        data class Finished(
            override val diagnostic: HiChainDiagnostic
        ) : HiChainResponse()
    }

    fun stepOne(isoSalt: ByteArray, seed: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionJson())
            put("isoSalt", isoSalt.toHexCompact())
            put("peerAuthId", selfAuthId.toHexCompact())
            put("operationCode", operationCode)
            put("seed", seed.toHexCompact())
            put("peerUserType", 0)
            if (operationCode == 2) {
                put("pkgName", "com.huawei.devicegroupmanage")
                put("serviceType", GROUP_ID)
                put("keyLength", 0x20)
            }
        }
        return wrap(1, payload, deviceLevel = operationCode == 2)
    }

    fun stepTwo(token: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionJson())
            put("peerAuthId", selfAuthId.toHexCompact())
            put("token", token.toHexCompact())
        }
        return wrap(2, payload, deviceLevel = operationCode == 2)
    }

    fun stepThree(nonce: ByteArray, encData: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionJson())
            put("nonce", nonce.toHexCompact())
            put("encData", encData.toHexCompact())
        }
        return wrap(3, payload, deviceLevel = false)
    }

    fun stepFour(nonce: ByteArray, encResult: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionJson())
            put("nonce", nonce.toHexCompact())
            put("encResult", encResult.toHexCompact())
            put("operationCode", operationCode)
        }
        val msgNum = if (operationCode == 1) 4 else 3
        return wrap(msgNum, payload, deviceLevel = false)
    }

    private fun versionJson(): JSONObject = JSONObject().apply {
        put("minVersion", "1.0.0")
        put("currentVersion", "2.0.16")
    }

    private fun wrap(message: Int, payload: JSONObject, deviceLevel: Boolean): HuaweiTLV {
        val envelope = JSONObject().apply {
            put("authForm", 0)
            put("payload", payload)
            put("groupAndModuleVersion", "2.0.1")
            put("message", if (operationCode == 2) message or 0x10 else message)
            if (operationCode == 1) {
                val devIdStr = String(selfAuthId, StandardCharsets.UTF_8)
                put("requestId", requestId.toString())
                put("groupId", GROUP_ID)
                put("groupName", "health_group_name")
                put("groupOp", 2)
                put("groupType", 256)
                put("peerDeviceId", devIdStr)
                put("connDeviceId", devIdStr)
                put("appId", "com.huawei.health")
                put("ownerName", "")
            }
            if (deviceLevel) put("isDeviceLevel", false)
        }
        return HuaweiTLV()
            .withString(0x01, envelope.toString())
            .withByte(0x02, operationCode)
            .withUInt64(0x03, requestId)
    }
}

/**
 * HiChain Lite (Auth v1 / AES-CBC) used on older Huawei Watch GT 2 / GT 2 Pro firmware.
 */
object HiChainLiteHelper {
    const val PIN_COMMAND = 0x2C
    const val AUTH_COMMAND = 0x13
    const val BOND_PARAMS_COMMAND = 0x0F
    const val BOND_COMMAND = 0x0E

    data class AuthExchange(
        val request: HuaweiTLV,
        val expectedResponse: ByteArray,
        val wrappingKey: ByteArray
    )

    fun supports(link: LinkInfo, authType: Int): Boolean =
        link.authVersion == 1 && link.deviceSupportType == 2 && !link.usesGcm &&
            link.authAlgo in listOf(0, 1) && authType in listOf(1, 2)

    fun buildAuth(
        pin: ByteArray,
        serverNonce: ByteArray,
        clientNonce: ByteArray,
        authAlgo: Int,
        lang: String = "id"
    ): AuthExchange {
        require(pin.isNotEmpty() && serverNonce.size == 16 && clientNonce.size == 16) {
            if (lang == "en") "Invalid HiChain Lite PIN or nonces" else "PIN atau nonce HiChain Lite tidak valid"
        }
        val nonce = serverNonce + clientNonce
        val challenge = digest(byteArrayOf(0x01, 0x00), pin, nonce, authAlgo)
        val expected = digest(byteArrayOf(0x01, 0x10), pin, nonce, authAlgo)
        val req = HuaweiTLV()
            .with(0x01, challenge.copyOfRange(0, 32))
            .with(0x02, byteArrayOf(0x00, 0x01) + clientNonce)
            .withByte(0x03, authAlgo)
        return AuthExchange(
            request = req,
            expectedResponse = expected.copyOfRange(0, 32),
            wrappingKey = challenge.copyOfRange(32, 48)
        )
    }

    private fun digest(message: ByteArray, pin: ByteArray, nonce: ByteArray, authAlgo: Int): ByteArray {
        val pinHash = HuaweiCrypto.sha256(pin.toHexCompact().toByteArray(StandardCharsets.UTF_8))
        val secret = PinCodeHelper.digestSecret(1)
        val key = ByteArray(secret.size) { i -> (secret[i].toInt() xor pinHash[i].toInt()).toByte() } + message
        val first = if (authAlgo == 1) {
            HuaweiCrypto.pbkdf2HmacSha256(
                password = key.toHexCompact().toCharArray(),
                salt = nonce.toHexCompact().toByteArray(StandardCharsets.UTF_8),
                iterations = 1000,
                keyLengthBytes = 32
            )
        } else {
            HuaweiCrypto.hmacSha256(key, nonce)
        }
        return HuaweiCrypto.hmacSha256(first, nonce) + first
    }

    fun nextIv(counter: Long): Pair<ByteArray, Long> {
        val next = if (counter >= 0xFFFFFFFFL) 1L else counter + 1L
        val iv = ByteArray(16)
        val cBytes = intToBE32(next.toInt())
        System.arraycopy(cBytes, 0, iv, 12, 4)
        return iv to next
    }

    fun identity(seed: ByteArray): Pair<ByteArray, ByteArray> {
        val bytes = HuaweiCrypto.sha256(seed).copyOf(6)
        bytes[0] = ((bytes[0].toInt() or 0x02) and 0xFE).toByte()
        val serial = bytes.copyOfRange(3, 6).toHexCompact().toByteArray(StandardCharsets.UTF_8)
        val mac = bytes.joinToString(":") { "%02X".format(it) }.toByteArray(StandardCharsets.UTF_8)
        return serial to mac
    }

    fun bondParameters(serial: ByteArray, mac: ByteArray): HuaweiTLV =
        HuaweiTLV()
            .with(0x01)
            .with(0x03, serial)
            .withByte(0x04, 0x02)
            .with(0x05)
            .with(0x07, mac)
            .with(0x09)

    fun bond(serial: ByteArray, secret: ByteArray, wrappingKey: ByteArray, iv: ByteArray): HuaweiTLV =
        HuaweiTLV()
            .with(0x01)
            .withByte(0x03, 0x00)
            .with(0x05, serial)
            .with(0x06, HuaweiCrypto.aesCbcEncrypt(secret, wrappingKey, iv))
            .with(0x07, iv)
}
