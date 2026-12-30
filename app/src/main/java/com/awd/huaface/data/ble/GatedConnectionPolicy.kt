package com.awd.huaface.data.ble

/**
 * Gerbang perbaikan koneksi v1.0.6.
 *
 * Hanya model yang terbukti bermasalah di log pengguna yang masuk jalur
 * baru: Watch GT 6/GT 6 Pro, Watch GT 7/GT 7 Pro, Band 11, dan
 * Band 11 Pro. Model lain — termasuk Watch GT 5, Band 10, Fit 4, dan
 * Band 9 yang sudah terbukti jalan, serta model tak dikenal — tetap
 * memakai jalur koneksi v1.0.5 persis seperti sebelumnya.
 */
object GatedConnectionPolicy {

    enum class GatedModel { GT_6, GT_7, BAND_11, BAND_11_PRO }

    // "GT 6", "GT6", "GT 6 Pro", "WATCH GT 6-A2D"; bukan "GT 60"/"GT 6X".
    private val gt6Pattern = Regex("""\bGT\s?6(?:\s+PRO)?(?=$|[\s\-/()])""")
    private val gt7Pattern = Regex("""\bGT\s?7(?:\s+PRO)?(?=$|[\s\-/()])""")
    // "Band 11", "Band 11 Pro-512"; bukan "Band 110"/"Band 11X".
    private val band11ProPattern = Regex("""\bBAND\s?11\s+PRO(?=$|[\s\-/()])""")
    private val band11Pattern = Regex("""\bBAND\s?11(?=$|[\s\-/()])""")

    fun classify(deviceName: String?): GatedModel? {
        val name = deviceName?.uppercase()?.trim().orEmpty()
        if (name.isEmpty()) return null
        return when {
            band11ProPattern.containsMatchIn(name) -> GatedModel.BAND_11_PRO
            band11Pattern.containsMatchIn(name) -> GatedModel.BAND_11
            gt6Pattern.containsMatchIn(name) -> GatedModel.GT_6
            gt7Pattern.containsMatchIn(name) -> GatedModel.GT_7
            else -> null
        }
    }

    fun isGated(deviceName: String?): Boolean = classify(deviceName) != null

    /**
     * BLE untuk model gerbang hanya reconnect kunci tersimpan (HiChain
     * op=2) dan hanya bila iklan perangkat benar-benar terlihat hasil
     * scan. Pairing pertama (op=1) selalu lewat RFCOMM: balasan op=1
     * ±835 byte tiba sebagai notifikasi 514+321 byte dan Android 14+
     * membuang notifikasi di atas 512 byte, sehingga kepala frame
     * tidak pernah sampai ke aplikasi.
     */
    fun bleReconnectAllowed(hasSavedKey: Boolean, advertisementSeen: Boolean): Boolean =
        hasSavedKey && advertisementSeen

    /** Batas payload satu write BLE untuk jalur gerbang. */
    fun blePayloadLimit(mtuLinkParams: Int?, mtuGatt: Int): Int {
        val linkLimit = mtuLinkParams?.takeIf { it > 0 } ?: 512
        return minOf(linkLimit, (mtuGatt - 3).coerceAtLeast(20), 512).coerceAtLeast(20)
    }

    /**
     * Ekor balasan HiChain op=1 yang kepala frame-nya dibuang stack
     * Android: chunk tidak diawali magic 0x5A dan berisi potongan JSON
     * groupName health_group_name.
     */
    fun isHealthGroupTail(chunk: ByteArray): Boolean {
        if (chunk.isEmpty()) return false
        if ((chunk[0].toInt() and 0xFF) == HuaweiPacket.MAGIC) return false
        val text = String(chunk, Charsets.US_ASCII)
        return text.contains("groupName") && text.contains("health_group")
    }

    /**
     * Nama dasar iklan tanpa sufiks unit "-XXX": "HUAWEI Band 11
     * Pro-512" dan "HUAWEI Band 11 Pro" adalah perangkat yang sama,
     * sedangkan "HUAWEI Band 11" berbeda dari "HUAWEI Band 11 Pro".
     */
    fun advertisementBaseName(name: String?): String {
        val normalized = name?.trim()?.uppercase().orEmpty()
        return normalized.replace(Regex("""-[A-Z0-9]{3,}$"""), "").trim()
    }

    fun advertisementMatches(candidateName: String?, targetName: String): Boolean {
        val candidate = advertisementBaseName(candidateName)
        val target = advertisementBaseName(targetName)
        return candidate.isNotEmpty() && target.isNotEmpty() && candidate == target
    }
}

/**
 * Gerbang satu write BLE outstanding. Perilaku jalur sukses sama
 * seperti AtomicBoolean lama; bedanya, kegagalan memulai write
 * (exception apa pun dari stack) selalu melepas gerbang sehingga
 * antrean tidak macet diam-diam.
 */
class SingleOutstandingWriteGate {
    private var busy = false

    @Synchronized
    fun tryAcquire(): Boolean {
        if (busy) return false
        busy = true
        return true
    }

    @Synchronized
    fun release() {
        busy = false
    }

    @Synchronized
    fun isBusy(): Boolean = busy

    /** Lepas hanya bila masih sibuk (timeout watchdog), atomik. */
    @Synchronized
    fun releaseIfBusy(): Boolean {
        if (!busy) return false
        busy = false
        return true
    }

    /**
     * Jalankan percobaan memulai write yang gerbangnya sudah dipegang.
     * Mengembalikan true bila write benar-benar dimulai (gerbang tetap
     * dipegang sampai callback/timeout); false bila gagal/exception
     * (gerbang sudah dilepas, antrean boleh lanjut ke frame berikut).
     */
    fun runStartAttempt(onError: (Exception) -> Unit = {}, start: () -> Boolean): Boolean {
        val started = try {
            start()
        } catch (e: Exception) {
            onError(e)
            false
        }
        if (!started) release()
        return started
    }
}
