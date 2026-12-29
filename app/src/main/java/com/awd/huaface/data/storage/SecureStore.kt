package com.awd.huaface.data.storage

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Penyimpanan kredensial terenkripsi untuk HuaFace Studio.
 *
 * Nilai (Huawei Account ID dan token/kunci pairing per MAC jam) dienkripsi
 * AES-256-GCM dengan kunci yang dibuat dan disimpan di Android Keystore
 * (alias [KEY_ALIAS], tidak pernah keluar dari Keystore). Ciphertext + IV
 * disimpan di SharedPreferences terpisah ([SECURE_PREFS_NAME]); tidak ada
 * nilai kredensial yang ditulis sebagai plaintext oleh kelas ini.
 *
 * Migrasi: nilai plaintext lama di prefs `gt_facelab_ble` (versi aplikasi
 * sebelumnya) dibaca, ditulis terenkripsi, diverifikasi bisa dibaca ulang,
 * baru kemudian plaintext-nya dihapus. Bila enkripsi gagal, plaintext lama
 * TIDAK dihapus (itu satu-satunya salinan) dan kegagalan dicatat di log.
 *
 * Fallback aman bila Keystore gagal: tidak crash, tidak menulis plaintext
 * baru. [putString] mengembalikan false, [getString] mengembalikan default
 * (entri rusak/tidak terbaca dihapus agar pengguna bisa pairing/isi ulang),
 * dan [isEncryptionAvailable] mengembalikan false supaya UI bisa jujur
 * menampilkan statusnya.
 */
class SecureStore(context: Context) {

    private val appContext: Context = context.applicationContext
    private val securePrefs: SharedPreferences =
        appContext.getSharedPreferences(SECURE_PREFS_NAME, Context.MODE_PRIVATE)
    private val legacyPrefs: SharedPreferences =
        appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)

    /** Pesan kegagalan terakhir (tanpa nilai kredensial), untuk diagnostik UI/log. */
    @Volatile
    var lastError: String? = null
        private set

    init {
        migrateLegacyPlaintext()
    }

    /**
     * Simpan [value] terenkripsi. Nilai null/kosong berarti hapus.
     * @return true bila tersimpan terenkripsi (atau berhasil dihapus),
     * false bila Keystore/enkripsi gagal — dalam kasus itu tidak ada
     * plaintext baru yang ditulis.
     */
    fun putString(key: String, value: String?): Boolean {
        if (value.isNullOrEmpty()) {
            remove(key)
            return true
        }
        synchronized(LOCK) {
            val encoded = encrypt(value) ?: return false
            val written = securePrefs.edit().putString(key, encoded).commit()
            if (!written) {
                lastError = "Gagal menulis penyimpanan terenkripsi."
                Log.w(TAG, "putString: commit SharedPreferences terenkripsi gagal")
                return false
            }
            // Salinan terenkripsi sudah ada; plaintext lama (bila ada) wajib hilang.
            if (legacyPrefs.contains(key)) {
                legacyPrefs.edit().remove(key).apply()
            }
            lastError = null
            return true
        }
    }

    /**
     * Baca nilai terdekripsi, atau [defaultValue] bila tidak ada / tidak
     * terbaca. Plaintext lama yang belum termigrasi (mis. migrasi awal
     * gagal) dicoba dimigrasi di sini; bila enkripsi tetap gagal, nilai
     * lama dikembalikan untuk sesi ini saja dan plaintext-nya dibiarkan
     * (tidak dihancurkan) sampai migrasi berhasil.
     */
    fun getString(key: String, defaultValue: String? = null): String? {
        synchronized(LOCK) {
            val encoded = securePrefs.getString(key, null)
            if (encoded != null) {
                return when (val result = decryptResult(encoded)) {
                    is DecryptResult.Ok -> result.value
                    DecryptResult.Corrupt -> {
                        // Ciphertext rusak / format tidak valid: jangan crash,
                        // buang entri agar pengguna bisa pairing / mengisi ulang.
                        Log.w(TAG, "getString: entri terenkripsi rusak, dihapus untuk diisi ulang")
                        securePrefs.edit().remove(key).apply()
                        defaultValue
                    }
                    DecryptResult.TransientError -> {
                        // Keystore sedang tidak tersedia sementara: JANGAN hapus
                        // kredensial yang mungkin masih valid.
                        Log.w(TAG, "getString: Keystore tidak tersedia sementara; entri dipertahankan")
                        defaultValue
                    }
                }
            }
            val legacy = legacyPrefs.getString(key, null)
            if (!legacy.isNullOrEmpty()) {
                if (putStringLocked(key, legacy, deleteLegacyAfterWrite = false) &&
                    getStringLocked(key) == legacy
                ) {
                    legacyPrefs.edit().remove(key).apply()
                    Log.i(TAG, "Migrasi kredensial lama ke penyimpanan terenkripsi berhasil")
                } else {
                    Log.w(TAG, "Migrasi kredensial lama gagal; nilai lama dipakai sesi ini saja")
                }
                return legacy
            }
            return defaultValue
        }
    }

    /** Hapus nilai dari penyimpanan terenkripsi DAN plaintext lama. */
    fun remove(key: String) {
        synchronized(LOCK) {
            securePrefs.edit().remove(key).apply()
            if (legacyPrefs.contains(key)) {
                legacyPrefs.edit().remove(key).apply()
            }
        }
    }

    /** True bila ada nilai (terenkripsi, atau plaintext lama belum termigrasi). */
    fun contains(key: String): Boolean =
        securePrefs.contains(key) || legacyPrefs.contains(key)

    /** True bila nilai benar-benar tersimpan sebagai ciphertext (bukan plaintext lama). */
    fun hasEncryptedValue(key: String): Boolean = synchronized(LOCK) {
        val encoded = securePrefs.getString(key, null) ?: return@synchronized false
        encoded.startsWith(FORMAT_PREFIX)
    }

    /**
     * True bila kunci AES di Android Keystore tersedia/dapat dibuat.
     * Dipakai UI Pengaturan untuk menampilkan status keamanan apa adanya.
     */
    fun isEncryptionAvailable(): Boolean = synchronized(LOCK) { getOrCreateKey() != null }

    /**
     * Migrasi semua kredensial plaintext lama (`huawei_account_id`,
     * `auth_token_<MAC>`, `lite_pin_<MAC>`, `lite_secret_<MAC>`) dari
     * `gt_facelab_ble`. Plaintext hanya dihapus setelah salinan terenkripsi
     * terverifikasi terbaca ulang dengan nilai yang sama.
     * @return jumlah entri yang berhasil dimigrasi pada panggilan ini.
     */
    fun migrateLegacyPlaintext(): Int {
        synchronized(LOCK) {
            val legacyEntries = try {
                legacyPrefs.all.filterKeys { isCredentialKey(it) }
            } catch (e: Exception) {
                lastError = "Gagal membaca penyimpanan lama: ${e.message}"
                Log.w(TAG, "migrateLegacyPlaintext: gagal membaca prefs lama", e)
                return 0
            }
            var migrated = 0
            for ((key, raw) in legacyEntries) {
                val value = raw as? String ?: continue
                if (value.isEmpty()) {
                    legacyPrefs.edit().remove(key).apply()
                    continue
                }
                if (securePrefs.contains(key)) {
                    // Sudah ada salinan terenkripsi; plaintext lama tidak boleh tinggal.
                    legacyPrefs.edit().remove(key).apply()
                    migrated++
                    continue
                }
                if (putStringLocked(key, value, deleteLegacyAfterWrite = false) &&
                    getStringLocked(key) == value
                ) {
                    // Plaintext baru dihapus setelah salinan terenkripsi
                    // terverifikasi terbaca ulang dengan nilai yang sama.
                    legacyPrefs.edit().remove(key).apply()
                    migrated++
                } else {
                    Log.w(TAG, "migrateLegacyPlaintext: satu kredensial lama belum termigrasi (enkripsi gagal), plaintext dipertahankan")
                }
            }
            if (migrated > 0) {
                Log.i(TAG, "Migrasi $migrated kredensial lama ke penyimpanan terenkripsi selesai")
            }
            return migrated
        }
    }

    // ---- internal (pemanggil sudah memegang LOCK) ----

    private fun putStringLocked(
        key: String,
        value: String,
        deleteLegacyAfterWrite: Boolean = true
    ): Boolean {
        val encoded = encrypt(value) ?: return false
        val written = securePrefs.edit().putString(key, encoded).commit()
        if (!written) {
            lastError = "Gagal menulis penyimpanan terenkripsi."
            Log.w(TAG, "putString: commit SharedPreferences terenkripsi gagal")
            return false
        }
        if (deleteLegacyAfterWrite && legacyPrefs.contains(key)) {
            legacyPrefs.edit().remove(key).apply()
        }
        lastError = null
        return true
    }

    private fun getStringLocked(key: String): String? {
        val encoded = securePrefs.getString(key, null) ?: return null
        return decrypt(encoded)
    }

    private fun encrypt(plain: String): String? {
        return try {
            val key = getOrCreateKey() ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv ?: run {
                lastError = "IV enkripsi tidak tersedia."
                Log.w(TAG, "encrypt: IV null dari Cipher GCM")
                return null
            }
            val ciphertext = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
            FORMAT_PREFIX +
                Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        } catch (e: Exception) {
            lastError = "Enkripsi kredensial gagal: ${e.message}"
            Log.w(TAG, "encrypt gagal; kredensial tidak disimpan sebagai plaintext", e)
            null
        }
    }

    private sealed interface DecryptResult {
        data class Ok(val value: String) : DecryptResult
        data object Corrupt : DecryptResult
        data object TransientError : DecryptResult
    }

    private fun decrypt(encoded: String): String? =
        (decryptResult(encoded) as? DecryptResult.Ok)?.value

    private fun decryptResult(encoded: String): DecryptResult {
        return try {
            if (!encoded.startsWith(FORMAT_PREFIX)) {
                lastError = "Format entri terenkripsi tidak dikenal."
                Log.w(TAG, "decrypt: format entri tidak dikenal")
                return DecryptResult.Corrupt
            }
            val parts = encoded.removePrefix(FORMAT_PREFIX).split(":")
            if (parts.size != 2) {
                lastError = "Format entri terenkripsi rusak."
                Log.w(TAG, "decrypt: format entri rusak")
                return DecryptResult.Corrupt
            }
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
            val key = getOrCreateKey() ?: return DecryptResult.TransientError
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            DecryptResult.Ok(String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8))
        } catch (e: javax.crypto.AEADBadTagException) {
            lastError = "Dekripsi kredensial gagal (tag tidak cocok): ${e.message}"
            Log.w(TAG, "decrypt gagal (kunci Keystore berubah atau ciphertext rusak)", e)
            DecryptResult.Corrupt
        } catch (e: IllegalArgumentException) {
            lastError = "Format Base64 kredensial rusak: ${e.message}"
            Log.w(TAG, "decrypt gagal (format Base64 rusak)", e)
            DecryptResult.Corrupt
        } catch (e: Exception) {
            lastError = "Dekripsi kredensial gagal sementara: ${e.message}"
            Log.w(TAG, "decrypt gagal sementara; entri tidak dihapus", e)
            DecryptResult.TransientError
        }
    }

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
            generator.init(spec)
            generator.generateKey()
        } catch (e: Exception) {
            lastError = "Android Keystore tidak tersedia: ${e.message}"
            Log.w(TAG, "getOrCreateKey gagal; fallback aman tanpa plaintext", e)
            null
        }
    }

    companion object {
        private const val TAG = "HuaFaceSecureStore"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val FORMAT_PREFIX = "v1:"

        /** Alias kunci AES-256-GCM khusus HuaFace Studio di Android Keystore. */
        const val KEY_ALIAS = "huaface_studio_secure_store_v1"

        /** SharedPreferences berisi ciphertext (bukan plaintext). */
        const val SECURE_PREFS_NAME = "gt_facelab_secure_v1"

        /** SharedPreferences lama; kredensial plaintext di sini dimigrasi lalu dihapus. */
        const val LEGACY_PREFS_NAME = "gt_facelab_ble"

        const val KEY_ACCOUNT_ID = "huawei_account_id"

        fun authTokenKey(address: String): String = "auth_token_$address"
        fun litePinKey(address: String): String = "lite_pin_$address"
        fun liteSecretKey(address: String): String = "lite_secret_$address"

        /** Kunci prefs lama yang dianggap kredensial dan wajib dimigrasi. */
        fun isCredentialKey(key: String): Boolean =
            key == KEY_ACCOUNT_ID ||
                key.startsWith("auth_token_") ||
                key.startsWith("lite_pin_") ||
                key.startsWith("lite_secret_")

        // Satu kunci untuk semua instance (HuaweiBleClient, Pengaturan, dst.)
        // agar migrasi/tulis tidak balapan antar-instance.
        private val LOCK = Any()
    }
}
