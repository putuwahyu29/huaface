package com.awd.huaface.data.storage

import com.awd.huaface.data.ble.WatchFaceProtocol
import com.awd.huaface.data.model.WatchfaceItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Hasil konfirmasi jam untuk satu operasi Timpa (Replace).
 *
 * Hanya [CONFIRMED_LISTED] yang boleh disebut berhasil: face baru benar-benar
 * terlihat pada baca-ulang daftar watchface di jam. [CONFIRMED_ONLY] berarti
 * jam mengonfirmasi transfer/aktivasi tetapi face baru belum terlihat di
 * daftar, dan [UNVERIFIED] berarti byte terkirim tanpa konfirmasi jam.
 * Keduanya TIDAK boleh ditampilkan sebagai sukses.
 */
enum class ReplaceOutcome {
    /** Record dibuat sebelum Timpa; hasil akhir belum tercatat. */
    PENDING,

    /** Baca-ulang daftar jam menunjukkan face baru ada (dan mungkin aktif). */
    CONFIRMED_LISTED,

    /** Transfer/aktivasi terkonfirmasi jam, tetapi belum terlihat di daftar jam. */
    CONFIRMED_ONLY,

    /** Terkirim, tapi jam belum mengonfirmasi — kemungkinan ditolak firmware. */
    UNVERIFIED,

    /** Proses gagal sebelum ada konfirmasi keberhasilan dari jam. */
    FAILED
}

/**
 * Satu record riwayat Timpa yang disimpan lokal di `replace_history.json`.
 *
 * Ini BUKAN backup isi watchface dari jam: protokol yang tersedia tidak bisa
 * mengunduh/menyalin face yang terpasang di jam ke HP. Yang disimpan hanya
 * metadata (waktu, face lama, face baru, path file sumber baru) dan — bila
 * face lama cocok dengan file lokal di koleksi — [restoreSourcePath] agar
 * aksi "Pulihkan" bisa memasang ulang file lokal tersebut. Tanpa file lokal
 * (mis. face bawaan jam / face gratis dari Huawei Health) tidak ada rollback
 * dari aplikasi; face lama hanya bisa kembali lewat Huawei Health.
 */
data class ReplaceHistoryRecord(
    val id: String,
    val timestampMillis: Long,
    /** ID/nama slot face lama di jam (InstalledWatchFace.name). */
    val oldFaceId: String,
    /** Judul tampil face lama, atau ID-nya bila jam tidak memberi judul. */
    val oldFaceName: String,
    val oldFaceVersion: String,
    val oldWasFactory: Boolean,
    val newFaceName: String,
    /** Path file .hwt sumber face baru di HP. */
    val newSourcePath: String,
    /** Nama upload di jam (slot_versi) bila sudah diketahui, mis. dari BLE client. */
    val newFaceId: String? = null,
    /**
     * Path file .hwt lokal face lama di koleksi, bila ditemukan cocok sebelum
     * Timpa. Null = tidak bisa dipulihkan dari aplikasi.
     */
    val restoreSourcePath: String? = null,
    val outcome: ReplaceOutcome = ReplaceOutcome.PENDING,
    val outcomeAtMillis: Long? = null,
    val outcomeNote: String = ""
) {
    /** True hanya bila file lokal face lama masih benar-benar ada di HP. */
    val hasRestorableFile: Boolean
        get() = !restoreSourcePath.isNullOrBlank() && File(restoreSourcePath).isFile
}

/**
 * Penyimpanan riwayat Timpa di `filesDir/replace_history.json`.
 *
 * Dipakai bersama oleh Home (record sebelum Timpa, lengkap dengan pencocokan
 * koleksi lokal), BLE client (jaring pengaman record + update hasil
 * konfirmasi), dan Pengaturan (tampil riwayat + aksi Pulihkan). Semua akses
 * diserialkan lewat satu lock proses agar instance berbeda tidak saling
 * menimpa file.
 */
class ReplaceHistoryStore(filesDir: File) {

    private val historyFile = File(filesDir, FILE_NAME)

    /** Semua record, terbaru dulu. File rusak/hilang = daftar kosong. */
    fun load(): List<ReplaceHistoryRecord> = synchronized(LOCK) { loadLocked() }

    /**
     * Catat riwayat SEBELUM Timpa dijalankan, termasuk mencari file lokal
     * face lama di [collection] untuk jalur Pulihkan.
     *
     * Bila sudah ada record PENDING yang sama (face lama + file sumber baru
     * sama, masih baru) — mis. Home sudah mencatat lalu BLE client memeriksa
     * lagi — record itu dipakai ulang, bukan diduplikat.
     */
    fun recordBeforeReplace(
        oldFace: WatchFaceProtocol.InstalledWatchFace,
        newFaceName: String,
        newSourcePath: String,
        collection: List<WatchfaceItem> = emptyList(),
        newFaceId: String? = null
    ): ReplaceHistoryRecord {
        val restoreCandidate = findLocalRestoreCandidate(
            oldFace = oldFace,
            collection = collection,
            excludePath = newSourcePath
        )
        return ensureRecordBeforeReplace(
            oldFace = oldFace,
            newFaceName = newFaceName,
            newSourcePath = newSourcePath,
            restoreSourcePath = restoreCandidate?.filePath,
            newFaceId = newFaceId
        )
    }

    /**
     * Seperti [recordBeforeReplace] tetapi path pulih diberikan eksplisit
     * (BLE client tidak tahu isi koleksi lokal, jadi ia meneruskan null dan
     * hanya menjadi jaring pengaman bila UI belum mencatat).
     */
    fun ensureRecordBeforeReplace(
        oldFace: WatchFaceProtocol.InstalledWatchFace,
        newFaceName: String,
        newSourcePath: String,
        restoreSourcePath: String? = null,
        newFaceId: String? = null
    ): ReplaceHistoryRecord = synchronized(LOCK) {
        val now = System.currentTimeMillis()
        val records = loadLocked().toMutableList()
        val existingIndex = records.indexOfFirst { record ->
            record.outcome == ReplaceOutcome.PENDING &&
                record.oldFaceId == oldFace.name &&
                record.newSourcePath == newSourcePath &&
                now - record.timestampMillis in 0..PENDING_REUSE_WINDOW_MS
        }
        if (existingIndex >= 0) {
            val existing = records[existingIndex]
            // Lengkapi metadata yang belum diketahui pencatat pertama (mis.
            // nama upload dari BLE client) tanpa menimpa judul/path pulih
            // yang sudah dicatat UI dari koleksi lokal.
            val completed = existing.copy(
                newFaceId = existing.newFaceId ?: newFaceId,
                restoreSourcePath = existing.restoreSourcePath ?: restoreSourcePath
            )
            if (completed != existing) {
                records[existingIndex] = completed
                saveLocked(records)
            }
            return@synchronized completed
        }

        val record = ReplaceHistoryRecord(
            id = UUID.randomUUID().toString(),
            timestampMillis = now,
            oldFaceId = oldFace.name,
            oldFaceName = oldFace.displayTitle?.takeIf { it.isNotBlank() } ?: oldFace.name,
            oldFaceVersion = oldFace.version,
            oldWasFactory = oldFace.isFactory,
            newFaceName = newFaceName,
            newSourcePath = newSourcePath,
            newFaceId = newFaceId,
            restoreSourcePath = restoreSourcePath
        )
        records.add(0, record)
        saveLocked(records.take(MAX_RECORDS))
        record
    }

    /** Perbarui hasil konfirmasi jam untuk record [recordId]. */
    fun updateOutcome(recordId: String, outcome: ReplaceOutcome, note: String = "") {
        synchronized(LOCK) {
            val records = loadLocked().toMutableList()
            val index = records.indexOfFirst { it.id == recordId }
            if (index < 0) return
            records[index] = records[index].copy(
                outcome = outcome,
                outcomeAtMillis = System.currentTimeMillis(),
                outcomeNote = note
            )
            saveLocked(records)
        }
    }

    /**
     * Perbarui hasil untuk operasi Timpa yang sedang berjalan. Memakai
     * [recordId] bila diketahui; bila tidak, mencari record PENDING terbaru
     * yang cocok (face lama + file sumber baru) — mis. kegagalan terjadi
     * sebelum BLE client sempat membuat record-nya sendiri, padahal UI sudah
     * mencatat. Tidak membuat record baru di sini.
     */
    fun markOutcomeForInstall(
        recordId: String?,
        oldFaceId: String?,
        newSourcePath: String,
        outcome: ReplaceOutcome,
        note: String = ""
    ) {
        synchronized(LOCK) {
            val records = loadLocked().toMutableList()
            var index = if (recordId != null) records.indexOfFirst { it.id == recordId } else -1
            if (index < 0 && oldFaceId != null) {
                index = records.indexOfFirst { record ->
                    record.outcome == ReplaceOutcome.PENDING &&
                        record.oldFaceId == oldFaceId &&
                        record.newSourcePath == newSourcePath
                }
            }
            if (index < 0) return
            records[index] = records[index].copy(
                outcome = outcome,
                outcomeAtMillis = System.currentTimeMillis(),
                outcomeNote = note
            )
            saveLocked(records)
        }
    }

    private fun loadLocked(): List<ReplaceHistoryRecord> {
        return try {
            if (!historyFile.isFile) return emptyList()
            val array = JSONArray(historyFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    add(
                        ReplaceHistoryRecord(
                            id = obj.optString("id"),
                            timestampMillis = obj.optLong("timestampMillis"),
                            oldFaceId = obj.optString("oldFaceId"),
                            oldFaceName = obj.optString("oldFaceName"),
                            oldFaceVersion = obj.optString("oldFaceVersion"),
                            oldWasFactory = obj.optBoolean("oldWasFactory"),
                            newFaceName = obj.optString("newFaceName"),
                            newSourcePath = obj.optString("newSourcePath"),
                            newFaceId = obj.optString("newFaceId").takeIf { it.isNotBlank() },
                            restoreSourcePath = obj.optString("restoreSourcePath")
                                .takeIf { it.isNotBlank() },
                            outcome = ReplaceOutcome.entries.firstOrNull {
                                it.name == obj.optString("outcome")
                            } ?: ReplaceOutcome.PENDING,
                            outcomeAtMillis = obj.optLong("outcomeAtMillis")
                                .takeIf { it > 0L },
                            outcomeNote = obj.optString("outcomeNote")
                        )
                    )
                }
            }.filter { it.id.isNotBlank() }
                .sortedByDescending { it.timestampMillis }
        } catch (e: Exception) {
            android.util.Log.w("ReplaceHistoryStore", "Gagal membaca histori replace; file dicadangkan", e)
            runCatching {
                val backup = File(historyFile.parentFile, "${historyFile.name}.corrupt")
                if (!backup.exists()) historyFile.copyTo(backup, overwrite = false)
            }
            emptyList()
        }
    }

    private fun saveLocked(records: List<ReplaceHistoryRecord>) {
        val array = JSONArray()
        records.forEach { record ->
            array.put(
                JSONObject()
                    .put("id", record.id)
                    .put("timestampMillis", record.timestampMillis)
                    .put("oldFaceId", record.oldFaceId)
                    .put("oldFaceName", record.oldFaceName)
                    .put("oldFaceVersion", record.oldFaceVersion)
                    .put("oldWasFactory", record.oldWasFactory)
                    .put("newFaceName", record.newFaceName)
                    .put("newSourcePath", record.newSourcePath)
                    .put("newFaceId", record.newFaceId ?: "")
                    .put("restoreSourcePath", record.restoreSourcePath ?: "")
                    .put("outcome", record.outcome.name)
                    .put("outcomeAtMillis", record.outcomeAtMillis ?: 0L)
                    .put("outcomeNote", record.outcomeNote)
            )
        }
        historyFile.parentFile?.mkdirs()
        // Tulis ke file sementara lalu rename agar riwayat tidak rusak bila
        // proses mati di tengah penulisan.
        val tmpFile = File(historyFile.parentFile, "$FILE_NAME.tmp")
        tmpFile.writeText(array.toString())
        if (!tmpFile.renameTo(historyFile)) {
            historyFile.writeText(array.toString())
            tmpFile.delete()
        }
    }

    companion object {
        const val FILE_NAME = "replace_history.json"
        private const val MAX_RECORDS = 50
        private const val PENDING_REUSE_WINDOW_MS = 10 * 60 * 1000L
        private val LOCK = Any()

        /**
         * Cari file lokal di [collection] yang paling mungkin adalah face
         * lama [oldFace], untuk jalur Pulihkan.
         *
         * Konservatif dan jujur: kecocokan ID persis (id item / token nama
         * file) diterima untuk semua face; kecocokan judul persis hanya
         * untuk face non-bawaan dan hanya bila tidak ambigu (atau versi
         * membedakannya). Face bawaan jam tanpa kecocokan ID persis dianggap
         * tidak punya file lokal — judul yang sama belum tentu file yang
         * sama dengan yang bertanda tangan di jam. File sumber face baru
         * ([excludePath]) tidak pernah dianggap backup face lama.
         */
        fun findLocalRestoreCandidate(
            oldFace: WatchFaceProtocol.InstalledWatchFace,
            collection: List<WatchfaceItem>,
            excludePath: String? = null
        ): WatchfaceItem? {
            val candidates = collection.filter { item ->
                item.filePath != excludePath && File(item.filePath).isFile
            }
            if (candidates.isEmpty()) return null

            val oldId = oldFace.name.trim()
            if (oldId.length >= 4) {
                val exactId = candidates.filter { item ->
                    item.id == oldId ||
                        item.fileName.substringBeforeLast('.') == oldId ||
                        item.fileName.split(Regex("[^A-Za-z0-9]+")).contains(oldId)
                }
                pickUnambiguous(exactId, oldFace.version)?.let { return it }
                if (exactId.isNotEmpty()) return null
            }

            if (oldFace.isFactory) return null
            val oldTitle = normalizeTitle(oldFace.displayTitle ?: return null)
            if (oldTitle.isEmpty()) return null
            val titleMatches = candidates.filter { item ->
                normalizeTitle(item.metadata.title) == oldTitle ||
                    normalizeTitle(item.metadata.titleCn) == oldTitle
            }
            return pickUnambiguous(titleMatches, oldFace.version)
        }

        private fun pickUnambiguous(
            matches: List<WatchfaceItem>,
            oldVersion: String
        ): WatchfaceItem? {
            if (matches.size == 1) return matches.first()
            if (matches.isEmpty()) return null
            val versionMatches = matches.filter { it.metadata.version == oldVersion }
            return versionMatches.singleOrNull()
        }

        private fun normalizeTitle(title: String): String =
            title.lowercase().filter { it.isLetterOrDigit() }
    }
}
