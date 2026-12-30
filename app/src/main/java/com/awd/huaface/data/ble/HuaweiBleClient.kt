package com.awd.huaface.data.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import java.io.IOException
import androidx.core.content.ContextCompat
import com.awd.huaface.data.storage.ReplaceHistoryStore
import com.awd.huaface.data.storage.ReplaceOutcome
import com.awd.huaface.data.storage.SecureStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class BleWatchDevice(
    val address: String,
    val name: String,
    val rssi: Int?,
    val isBonded: Boolean,
    val advertisesHuaweiService: Boolean
)

enum class BlePairingStage(val label: String, val labelEn: String) {
    IDLE("Belum terhubung", "Not connected"),
    SCANNING("Memindai jam...", "Scanning for watch..."),
    CONNECTING("Menghubungkan GATT FE86...", "Connecting GATT FE86..."),
    CHANNEL_READY("Kanal FE86 siap — tekan Pair", "FE86 channel ready — tap Pair"),
    NEGOTIATING("Negosiasi keamanan (LinkParams)...", "Security negotiation (LinkParams)..."),
    PIN_PROCESSING("Meminta PIN — konfirmasi di jam jika muncul", "Requesting PIN — confirm on the watch if prompted"),
    HICHAIN("Autentikasi HiChain terenkripsi...", "Encrypted HiChain authentication..."),
    FINISHING_SETUP("Mengirim waktu & setup akun...", "Sending time & account setup..."),
    PAIRED("Terhubung & Terenkripsi", "Connected & Encrypted"),
    FAILED("Gagal Pairing", "Pairing Failed")
}

/** Tahap pemasangan watchface yang jujur untuk indikator UI (3 langkah utama + hasil akhir). */
enum class UploadStage {
    IDLE,
    /** Menyiapkan: ekstrak payload, cek kecocokan, minta mode Timpa/FileInfo. */
    PREPARING,
    /** Mengirim: chunk data ke jam (uploadProgress = persen terkirim). */
    SENDING,
    /** Menerapkan: transfer 100%, menunggu konfirmasi jam. */
    APPLYING,
    /** Memverifikasi: membaca ulang daftar watchface di jam. */
    VERIFYING,
    /**
     * SATU-SATUNYA hasil yang boleh disebut berhasil: baca-ulang daftar jam
     * menunjukkan face baru ada/aktif (tetap cek visual di layar jam).
     */
    DONE_LISTED,
    /**
     * Jam mengonfirmasi transfer/aktivasi, tetapi face baru belum terlihat
     * di daftar jam. BUKAN sukses — jangan tampilkan hijau/berhasil.
     */
    DONE_CONFIRMED_ONLY,
    /**
     * Byte terkirim tetapi jam belum mengonfirmasi (timeout) dan face baru
     * belum terlihat di daftar jam. BUKAN sukses — kemungkinan ditolak
     * firmware; jangan tampilkan hijau/berhasil.
     */
    DONE_UNVERIFIED,
    FAILED
}

data class BleLogEntry(
    val timeLabel: String,
    val message: String,
    val isError: Boolean = false
)

data class BleManagerState(
    val hasPermissions: Boolean = false,
    val isBluetoothEnabled: Boolean = false,
    val isScanning: Boolean = false,
    val devices: List<BleWatchDevice> = emptyList(),
    val connectedAddress: String? = null,
    val connectedName: String? = null,
    val stage: BlePairingStage = BlePairingStage.IDLE,
    val statusNote: String = "Tutup Huawei Health sementara agar koneksi Bluetooth FE86 tidak berebut.",
    val mtuNegotiated: Int = 23,
    val protocolLabel: String = "",
    val batteryLevel: Int? = null,
    val deviceModelName: String? = null,
    val firmwareVersion: String? = null,
    val prefersReplaceMode: Boolean = false,
    val watchParams: WatchFaceProtocol.DeviceParams? = null,
    val installedFaces: List<WatchFaceProtocol.InstalledWatchFace> = emptyList(),
    val isUploading: Boolean = false,
    val uploadProgress: Float = 0f,
    val uploadStage: UploadStage = UploadStage.IDLE,
    val uploadStageLabel: String = "",
    val lastUploadError: String? = null,
    /** False bila Android Keystore tidak tersedia; kredensial baru tidak disimpan plaintext. */
    val credentialStorageEncrypted: Boolean = true,
    val sendSetupAfterPairing: Boolean = true,
    /**
     * True bila pairing segar (op=1, tanpa kunci tersimpan) atau kunci
     * tersimpan ditolak jam/band — pola khas sesudah ganti package
     * aplikasi (data lama tidak ikut, jam masih mengikat identitas
     * lama). UI wajib menampilkan dialog konfirmasi rebind eksplisit
     * sebelum memanggil confirmRebindAndPair(); lihat [rebindReason].
     */
    val rebindConfirmationRequired: Boolean = false,
    /** Penjelasan rebind untuk dialog UI (tanpa nilai rahasia). */
    val rebindReason: String? = null,
    val huaweiAccountId: String = "",
    /** Perangkat terakhir yang berhasil terhubung: satu ketukan menyambung lagi. */
    val lastDeviceAddress: String? = null,
    val lastDeviceName: String? = null,
    val uploadMode: WatchFaceUploadMode = WatchFaceUploadMode.AUTO,
    val logs: List<BleLogEntry> = emptyList()
)

private data class PendingWaiter(
    val serviceId: Int,
    val commandId: Int,
    val deferred: CompletableDeferred<HuaweiPacket>,
    /**
     * Bila ada, paket yang cocok service/command tetapi ditolak predikat
     * ini dianggap paket perantara/basi: dicatat oleh predikat, waiter
     * tetap terdaftar, dan penantian berlanjut sampai deadline tahap.
     * Dipakai handshake HiChain agar paket konfirmasi perantara dari
     * Band tidak dikonsumsi sebagai balasan step yang diharapkan.
     */
    val accept: ((HuaweiPacket) -> Boolean)? = null
)

private class ActiveUploadState(
    val data: ByteArray,
    val sha256: ByteArray,
    val result: CompletableDeferred<Unit>,
    var fileId: Int = 0,
    var unitSize: Int = 0,
    var maxApplyData: Int = 0,
    var intervalMs: Int = 0,
    var encrypt: Boolean = true,
    var chunkRequests: Int = 0,
    var lastOffset: Int = 0,
    var lastSentEnd: Int = 0,
    var loggedStep: Int = -1,
    @Volatile var stage: String = "menunggu persetujuan FileInfo (0x28/0x02)",
    @Volatile var lastActivityMs: Long = System.currentTimeMillis()
)

/**
 * Direct BLE GATT client implementing the Gadgetbridge-style Huawei Link protocol
 * for Watch GT, Watch Fit, and Huawei Band series (FE86/FE01/FE02, HiChain / HiChain Lite, Service 0x27 & 0x28).
 */
@SuppressLint("MissingPermission")
class HuaweiBleClient(private val context: Context) {

    /** Kode bahasa UI aktif ("id"/"en"); diset MainViewModel dari bahasa aktif. */
    var uiLanguageCode: String = "id"

    private fun t(id: String, en: String): String = if (uiLanguageCode == "en") en else id

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("gt_facelab_ble", Context.MODE_PRIVATE)

    // Account ID + token/kunci pairing disimpan terenkripsi (AES-256-GCM,
    // Android Keystore). SecureStore otomatis memigrasi plaintext lama dari
    // gt_facelab_ble lalu menghapusnya. Prefs biasa hanya untuk pengaturan
    // non-kredensial (mode upload, setup, device id lokal).
    private val secureStore = SecureStore(context)
    // Riwayat Timpa (metadata backup saja): record sebelum Replace + hasil
    // konfirmasi jam. Protokol tidak bisa mengunduh face dari jam, jadi
    // tidak ada backup isi face di sini.
    private val replaceHistoryStore = ReplaceHistoryStore(context.filesDir)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _state = MutableStateFlow(
        BleManagerState(
            sendSetupAfterPairing = prefs.getBoolean("send_setup_after_pairing", true),
            statusNote = t(
                "Tutup Huawei Health sementara agar koneksi Bluetooth FE86 tidak berebut.",
                "Close Huawei Health for now so the FE86 Bluetooth connection is not contested."
            ),
            huaweiAccountId = secureStore.getString(SecureStore.KEY_ACCOUNT_ID, "").orEmpty(),
            lastDeviceAddress = prefs.getString("last_device_address", null),
            lastDeviceName = prefs.getString("last_device_name", null),
            credentialStorageEncrypted = secureStore.isEncryptionAvailable(),
            uploadMode = WatchFaceUploadMode.entries.firstOrNull {
                it.name == prefs.getString("upload_mode", WatchFaceUploadMode.AUTO.name)
            } ?: WatchFaceUploadMode.AUTO
        )
    )
    val state: StateFlow<BleManagerState> = _state.asStateFlow()
    private var lastConnectDevice: BleWatchDevice? = null
    private var retriedGatt133 = false
    // Sesi Hubungkan satu ketukan (pola WatchShutter userWantConnected):
    // pemulihan otomatis hanya di dalam sesi yang pengguna mulai,
    // tidak ada auto-connect saat aplikasi dibuka/boot.
    @Volatile private var userWantConnected = false
    private var savedKeyAttempts = 0
    private var freshPairingTried = false
    private var channelReconnects = 0
    private var pairingJob: Job? = null
    private var lastAttemptUsedSavedKey = false
    @Volatile private var channelOpen = false

    private val parser = HuaweiPacketParser()
    private val writeQueue = ConcurrentLinkedQueue<ByteArray>()
    private val writeGate = SingleOutstandingWriteGate()
    // Sesi model gerbang v1.0.6 (GT 6/GT 7/Band 11/11 Pro). Di luar
    // model ini semua jalur koneksi tetap persis v1.0.5.
    @Volatile private var gatedModel: GatedConnectionPolicy.GatedModel? = null
    private val isGatedSession: Boolean get() = gatedModel != null
    @Volatile private var gatedBlePhaseActive = false
    @Volatile private var gatedGattConnected = false
    @Volatile private var gatedHealthGroupTailSeen = false
    private var gatedBleTimeoutJob: Job? = null
    @Volatile private var gatedBleAttemptCount = 0
    @Volatile private var currentWriteSize = 0
    private val waiters = CopyOnWriteArrayList<PendingWaiter>()

    @Volatile private var gatt: BluetoothGatt? = null
    @Volatile private var rfcommSocket: BluetoothSocket? = null
    private var rfcommReadJob: Job? = null
    private val rfcommWriteExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "huaface-rfcomm-write").apply { isDaemon = true }
    }
    @Volatile private var isUsingRfcomm = false
    @Volatile private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var notifyChar: BluetoothGattCharacteristic? = null
    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var mtuFallbackJob: Job? = null
    private var discoveryJob: Job? = null
    private var discoveryTimeoutJob: Job? = null
    private var cccdTimeoutJob: Job? = null
    private var writeTimeoutJob: Job? = null
    private val discoveryStarted = AtomicBoolean(false)
    private val serviceRefreshTried = AtomicBoolean(false)
    private val cachedScannedDevices = ConcurrentHashMap<String, Pair<BluetoothDevice, Long>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var connectStartedAtMs = 0L
    @Volatile private var linkInfo: LinkInfo? = null
    @Volatile private var sessionKey: ByteArray? = null
    private val liteCounterLock = Any()
    @Volatile private var liteCounter: Long? = null
    @Volatile private var isPaired = false
    @Volatile private var activeUpload: ActiveUploadState? = null
    @Volatile private var confirmDeferred: CompletableDeferred<WatchFaceProtocol.ConfirmReport>? = null

    private val timeFmt = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    }

    init {
        refreshEnvironment()
    }

    private fun log(message: String, isError: Boolean = false) {
        val ts = timeFmt.get()?.format(Date()) ?: "00:00:00"
        val entry = BleLogEntry(ts, message, isError)
        _state.update { s ->
            s.copy(logs = (s.logs + entry).takeLast(150))
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPerm(android.Manifest.permission.BLUETOOTH_SCAN) &&
                hasPerm(android.Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun hasPerm(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun refreshEnvironment() {
        val perm = hasBlePermissions()
        val enabled = bluetoothAdapter?.isEnabled == true
        val bonded = if (perm && enabled) readBondedDevices() else emptyList()
        _state.update { s ->
            val merged = mergeDevices(s.devices, bonded)
            s.copy(
                hasPermissions = perm,
                isBluetoothEnabled = enabled,
                devices = merged
            )
        }
    }

    private fun readBondedDevices(): List<BleWatchDevice> {
        return try {
            bluetoothAdapter?.bondedDevices.orEmpty()
                .map { dev ->
                    val name = dev.name.orEmpty().ifBlank { t("Perangkat Bluetooth", "Bluetooth device") }
                    BleWatchDevice(
                        address = dev.address,
                        name = name,
                        rssi = null,
                        isBonded = true,
                        advertisesHuaweiService = looksLikeHuaweiName(name)
                    )
                }
                .sortedWith(compareByDescending<BleWatchDevice> { it.advertisesHuaweiService }.thenBy { it.name })
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun looksLikeHuaweiName(name: String): Boolean {
        val u = name.uppercase()
        if (u.contains("FREEBUDS") || u.contains("FREECLIP") || u.contains("FREEARC") ||
            u.contains("FREELACE") || u.contains("EARBUD")
        ) return false
        return u.contains("HUAWEI") || u.contains("WATCH GT") || u.contains("HONOR") ||
            u.contains("BAND") || u.contains("WATCH FIT") || u.contains("GT 2") ||
            u.contains("GT 3") || u.contains("GT 4") || u.contains("GT 5") || u.contains("GT 6")
    }

    private fun isLikelyBleOnlyBand(name: String): Boolean {
        val u = name.uppercase()
        return u.contains("BAND") || Regex("\\bB(6|7|8|9|10|11)-").containsMatchIn(u)
    }

    private fun sameWatchNamePrefix(candidate: String?, targetName: String): Boolean {
        if (candidate.isNullOrBlank()) return false
        val c = candidate.trim().uppercase()
        val t = targetName.trim().uppercase()
        if (c == t) return true
        val cPrefix = c.substringBeforeLast('-').trim()
        val tPrefix = t.substringBeforeLast('-').trim()
        return cPrefix.length >= 6 && cPrefix == tPrefix
    }

    private fun mergeDevices(existing: List<BleWatchDevice>, incoming: List<BleWatchDevice>): List<BleWatchDevice> {
        val map = LinkedHashMap<String, BleWatchDevice>()
        existing.forEach { map[it.address] = it }
        incoming.forEach { d ->
            val prev = map[d.address]
            map[d.address] = if (prev == null) d else d.copy(
                name = if (d.name != "Perangkat Bluetooth" && d.name != "Bluetooth device") d.name else prev.name,
                rssi = d.rssi ?: prev.rssi,
                isBonded = d.isBonded || prev.isBonded,
                advertisesHuaweiService = d.advertisesHuaweiService || prev.advertisesHuaweiService
            )
        }
        return map.values.sortedWith(
            compareByDescending<BleWatchDevice> { it.advertisesHuaweiService }
                .thenByDescending { it.isBonded }
                .thenByDescending { it.rssi ?: -200 }
        )
    }

    fun setSendSetupAfterPairing(enabled: Boolean) {
        prefs.edit().putBoolean("send_setup_after_pairing", enabled).apply()
        _state.update { it.copy(sendSetupAfterPairing = enabled) }
    }

    fun setHuaweiAccountId(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(32)
        val stored = if (digits.isEmpty()) {
            secureStore.remove(SecureStore.KEY_ACCOUNT_ID)
            true
        } else {
            secureStore.putString(SecureStore.KEY_ACCOUNT_ID, digits)
        }
        if (!stored) {
            // Jujur ke pengguna: ID dipakai sesi ini saja, tidak tersimpan
            // permanen, dan tidak ditulis sebagai plaintext.
            log(
                t(
                    "Account ID tidak tersimpan terenkripsi (Keystore gagal); hanya dipakai sesi ini.",
                    "Account ID was not stored encrypted (Keystore failed); it is only used for this session."
                ),
                isError = true
            )
        }
        _state.update {
            it.copy(
                huaweiAccountId = digits,
                credentialStorageEncrypted = secureStore.isEncryptionAvailable(),
                statusNote = if (!stored && digits.isNotEmpty()) {
                    t(
                        "Account ID terisi untuk sesi ini, tetapi belum tersimpan terenkripsi (Android Keystore gagal). Coba restart HP lalu simpan lagi.",
                        "Account ID is set for this session but not yet stored encrypted (Android Keystore failed). Try restarting your phone, then save again."
                    )
                } else {
                    it.statusNote
                }
            )
        }
    }

    fun setUploadMode(mode: WatchFaceUploadMode) {
        prefs.edit().putString("upload_mode", mode.name).apply()
        _state.update { it.copy(uploadMode = mode) }
    }

    /**
     * Reset pairing satu perangkat: hapus kunci tersimpan DAN identitas
     * per perangkatnya (pola WatchShutter.resetPairing), agar pairing
     * berikutnya benar-benar identitas baru untuk perangkat ini saja.
     * Identitas global lama tidak disentuh (perangkat lain yang masih
     * memakai skema lama tetap utuh).
     */
    fun forgetPairingKey(address: String, rotateIdentity: Boolean = true) {
        // Hapus dari penyimpanan terenkripsi sekaligus plaintext lama (bila ada).
        secureStore.remove(SecureStore.authTokenKey(address))
        secureStore.remove(SecureStore.litePinKey(address))
        secureStore.remove(SecureStore.liteSecretKey(address))
        if (rotateIdentity) {
            prefs.edit().remove(deviceIdKey(address)).apply()
        }
        log(
            t(
                "Kunci pairing lokal untuk $address dihapus${if (rotateIdentity) " dan identitas perangkat ini direset" else ""}.",
                "Local pairing key for $address removed${if (rotateIdentity) " and this device's identity was reset" else ""}."
            )
        )
    }

    /**
     * Pengguna menyetujui dialog rebind eksplisit di UI: rotasi identitas
     * perangkat ini saja, hapus kunci lama, lalu pair ulang (PIN + op=1).
     * Tanpa persetujuan ini pairing segar yang ditolak tidak diulang
     * diam-diam dengan identitas baru.
     */
    fun confirmRebindAndPair() {
        val address = _state.value.connectedAddress ?: return
        log(
            t(
                "Rebind disetujui pengguna untuk $address: identitas perangkat ini dirotasi, pairing ulang dimulai.",
                "Rebind approved by the user for $address: this device's identity is being rotated and pairing is restarting."
            )
        )
        forgetPairingKey(address, rotateIdentity = true)
        userWantConnected = true
        savedKeyAttempts = 0
        freshPairingTried = false
        channelReconnects = 0
        _state.update { it.copy(rebindConfirmationRequired = false, rebindReason = null) }
        val target = lastConnectDevice
        if (target != null) {
            connect(target, isRetry = true)
        } else if (channelOpen) {
            startPairing()
        }
    }

    /** Pengguna membatalkan dialog rebind; tidak ada yang diubah di jam/band. */
    fun cancelRebind() {
        userWantConnected = false
        _state.update {
            it.copy(
                rebindConfirmationRequired = false,
                rebindReason = null,
                stage = if (it.connectedAddress != null) BlePairingStage.CHANNEL_READY else BlePairingStage.IDLE,
                statusNote = t(
                    "Rebind dibatalkan. Tidak ada perubahan pairing di jam/band.",
                    "Rebind cancelled. No pairing changes were made on the watch/band."
                )
            )
        }
        log(t("Rebind dibatalkan pengguna.", "Rebind cancelled by the user."))
    }

    private fun deviceIdKey(address: String): String = "local_device_id_$address"

    private fun hasStoredPairingKey(address: String): Boolean =
        secureStore.getString(SecureStore.authTokenKey(address), null) != null ||
            secureStore.getString(SecureStore.liteSecretKey(address), null) != null

    /**
     * Identitas pairing per perangkat (lihat [PairingIdentityPolicy]).
     * Perangkat lama berkunci tersimpan (GT 5) tetap memakai identitas
     * global lama persis seperti sebelumnya; perangkat tanpa kunci
     * (Band sesudah ganti package) mendapat identitas per perangkat
     * yang bisa dirotasi saat rebind tanpa merusak perangkat lain.
     */
    private fun getOrCreateDeviceId(address: String): ByteArray {
        val perDevice = prefs.getString(deviceIdKey(address), null)
        val legacyGlobal = prefs.getString("local_device_id", null)
        // Kunci tersimpan tanpa identitas apa pun tidak mungkin selaras:
        // token terikat identitas saat op=1, identitas segar pasti
        // ditolak/timeout di op=2. Buang kunci basi itu aman per
        // perangkat; pairing segar akan membuat pasangan yang selaras.
        if (perDevice.isNullOrBlank() && legacyGlobal.isNullOrBlank() &&
            hasStoredPairingKey(address)
        ) {
            log(
                t(
                    "Kunci pairing lama tanpa identitas pasangan ditemukan — dibuang agar pairing segar bersih.",
                    "An old pairing key without its matching identity was found — discarding it for a clean fresh pairing."
                ),
                isError = true
            )
            forgetPairingKey(address, rotateIdentity = false)
        }
        val source = PairingIdentityPolicy.source(
            hasPerDeviceIdentity = !perDevice.isNullOrBlank(),
            hasStoredPairingKey = hasStoredPairingKey(address),
            hasLegacyGlobalIdentity = !legacyGlobal.isNullOrBlank()
        )
        val identity = when (source) {
            PairingIdentityPolicy.Source.PER_DEVICE_STORED -> perDevice!!
            PairingIdentityPolicy.Source.LEGACY_GLOBAL -> {
                // Kunci identitas warisan ke alamat ini agar rotasi
                // perangkat lain tidak lagi memengaruhinya.
                prefs.edit().putString(deviceIdKey(address), legacyGlobal).apply()
                legacyGlobal!!
            }
            PairingIdentityPolicy.Source.FRESH_PER_DEVICE -> {
                val created = HuaweiCrypto.randomBytes(16).toHexCompact()
                prefs.edit().putString(deviceIdKey(address), created).apply()
                created
            }
        }
        log(
            t(
                "Identitas pairing: sumber=$source kunciTersimpan=${hasStoredPairingKey(address)} " +
                    "(nilai identitas tidak dicatat)",
                "Pairing identity: source=$source storedKey=${hasStoredPairingKey(address)} " +
                    "(identity value not logged)"
            )
        )
        return identity.toByteArray(StandardCharsets.UTF_8)
    }

    // ---- Scan & Connect ----

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: device.name ?: t("Perangkat BLE", "BLE Device")
            val uuids = result.scanRecord?.serviceUuids.orEmpty().map { it.uuid }
            val hasFe86 = uuids.any { it == HuaweiBleUUIDs.SERVICE } || looksLikeHuaweiName(name)
            cachedScannedDevices[device.address.uppercase(Locale.US)] = device to System.currentTimeMillis()
            val entry = BleWatchDevice(
                address = device.address,
                name = name,
                rssi = result.rssi,
                isBonded = device.bondState == BluetoothDevice.BOND_BONDED,
                advertisesHuaweiService = hasFe86
            )
            _state.update { s -> s.copy(devices = mergeDevices(s.devices, listOf(entry))) }
        }

        override fun onScanFailed(errorCode: Int) {
            log(t("Scan BLE gagal (kode $errorCode)", "BLE scan failed (code $errorCode)"), isError = true)
            _state.update {
                it.copy(
                    isScanning = false,
                    statusNote = t("Scan BLE gagal (kode $errorCode).", "BLE scan failed (code $errorCode).")
                )
            }
        }
    }

    fun startScan() {
        refreshEnvironment()
        val adapter = bluetoothAdapter
        if (!hasBlePermissions()) {
            _state.update {
                it.copy(statusNote = t("Izin Bluetooth belum diberikan.", "Bluetooth permission has not been granted."))
            }
            return
        }
        if (adapter == null || !adapter.isEnabled) {
            _state.update {
                it.copy(
                    statusNote = t(
                        "Aktifkan Bluetooth di ponsel Anda terlebih dahulu.",
                        "Please turn on Bluetooth on your phone first."
                    )
                )
            }
            return
        }
        stopScan()
        if (!isPaired) {
            connectJob?.cancel()
            connectJob = null
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            _state.update {
                it.copy(
                    statusNote = t(
                        "Perangkat ini tidak mendukung Bluetooth LE Scanner.",
                        "This device does not support the Bluetooth LE Scanner."
                    )
                )
            }
            return
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, scanCallback)
        _state.update {
            it.copy(
                isScanning = true,
                stage = if (it.connectedAddress == null) BlePairingStage.SCANNING else it.stage,
                statusNote = t(
                    "Memindai Huawei Watch GT (layanan FE86)...",
                    "Scanning for Huawei Watch GT (FE86 service)..."
                )
            )
        }
        log(t("Memulai pemindaian BLE...", "Starting BLE scan..."))
        scanJob = scope.launch {
            delay(12_000)
            stopScan()
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        try {
            if (hasBlePermissions()) {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
            }
        } catch (_: Exception) {
        }
        _state.update {
            it.copy(
                isScanning = false,
                stage = if (it.stage == BlePairingStage.SCANNING) BlePairingStage.IDLE else it.stage
            )
        }
    }

    private fun bondStateLabel(state: Int): String = when (state) {
        BluetoothDevice.BOND_BONDED -> "BONDED"
        BluetoothDevice.BOND_BONDING -> "BONDING"
        BluetoothDevice.BOND_NONE -> "NONE"
        else -> "UNKNOWN($state)"
    }

    private fun deviceTypeLabel(type: Int): String = when (type) {
        BluetoothDevice.DEVICE_TYPE_LE -> "LE"
        BluetoothDevice.DEVICE_TYPE_CLASSIC -> "CLASSIC"
        BluetoothDevice.DEVICE_TYPE_DUAL -> "DUAL"
        else -> "UNKNOWN($type)"
    }

    private fun isConnectedInOsGatt(address: String): Boolean = try {
        bluetoothManager?.getConnectedDevices(BluetoothProfile.GATT)
            ?.any { it.address.equals(address, ignoreCase = true) } == true
    } catch (_: Exception) {
        false
    }

    private fun refreshGattCache(target: BluetoothGatt): Boolean = try {
        val method = target.javaClass.getMethod("refresh")
        (method.invoke(target) as? Boolean) == true
    } catch (_: Exception) {
        false
    }

    fun connect(device: BleWatchDevice, isRetry: Boolean = false) {
        stopScan()
        connectJob?.cancel()
        connectJob = null
        disconnect(keepLastDevice = isRetry)
        val adapter = bluetoothAdapter ?: run {
            val msg = t(
                "Bluetooth tidak tersedia di perangkat ini.",
                "Bluetooth is unavailable on this device."
            )
            log(msg, isError = true)
            _state.update { it.copy(connectedAddress = null, stage = BlePairingStage.FAILED, statusNote = msg) }
            return
        }
        val remote = try {
            adapter.getRemoteDevice(device.address)
        } catch (e: Exception) {
            val msg = t("Alamat MAC tidak valid: ${e.message}", "Invalid MAC address: ${e.message}")
            log(msg, isError = true)
            _state.update { it.copy(connectedAddress = null, stage = BlePairingStage.FAILED, statusNote = msg) }
            return
        }
        if (!isRetry) {
            // Satu ketukan Hubungkan memulai sesi pemulihan baru —
            // wajib diset SESUDAH disconnect() agar tidak ikut terhapus.
            userWantConnected = true
            lastConnectDevice = device
            retriedGatt133 = false
            savedKeyAttempts = 0
            freshPairingTried = false
            channelReconnects = 0
        } else {
            userWantConnected = true
            if (lastConnectDevice == null) lastConnectDevice = device
        }
        _state.update {
            it.copy(
                connectedAddress = device.address,
                connectedName = device.name,
                stage = BlePairingStage.CONNECTING,
                statusNote = if (isRetry) {
                    t("Mencoba ulang ke ${device.name}...", "Retrying ${device.name}...")
                } else {
                    t("Menghubungkan ke ${device.name}...", "Connecting to ${device.name}...")
                },
                batteryLevel = null,
                deviceModelName = null,
                firmwareVersion = null,
                prefersReplaceMode = false,
                watchParams = null,
                installedFaces = emptyList()
            )
        }

        // Gerbang v1.0.6: hanya GT 6/GT 7/Band 11/11 Pro masuk jalur
        // baru. Model lain (termasuk GT 5/Band 10) lanjut ke jalur
        // v1.0.5 di bawah tanpa perubahan perilaku.
        gatedModel = GatedConnectionPolicy.classify(device.name)
        parser.streamMode = isGatedSession
        if (isGatedSession) {
            gatedHealthGroupTailSeen = false
            connectGated(adapter, remote, device, isRetry)
            return
        }

        val isHonor = device.name.contains("HONOR", ignoreCase = true)
        val isBleOnlyBand = isLikelyBleOnlyBand(device.name) || remote.type == BluetoothDevice.DEVICE_TYPE_LE
        val tryClassicFirst = !isRetry && !isBleOnlyBand && remote.bondState == BluetoothDevice.BOND_BONDED
        connectJob = scope.launch {
            try {
                delay(350)
                if (!currentCoroutineContext().isActive || !userWantConnected) return@launch

                val osGattConnected = isConnectedInOsGatt(device.address)
                log(
                    "Diagnostik HP/perangkat: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • " +
                        "type=${deviceTypeLabel(remote.type)} bond=${bondStateLabel(remote.bondState)} osGattConnected=$osGattConnected retry=$isRetry"
                )
            if (osGattConnected) {
                log(
                    t(
                        "Peringatan: ${device.name} terdeteksi masih terhubung di GATT sistem OS (kemungkinan dipegang Huawei Health / aplikasi lain). Ini sering menyebabkan status=147 atau callback MTU ganda.",
                        "Warning: ${device.name} appears already connected in OS GATT (likely held by Huawei Health / another app). This often causes status=147 or duplicate MTU callbacks."
                    ),
                    isError = true
                )
            }

            if (tryClassicFirst) {
                val sdp = if (isHonor) HuaweiBleUUIDs.HONOR_SDP else HuaweiBleUUIDs.HUAWEI_SDP
                log(
                    t(
                        "Mencoba Bluetooth Classic RFCOMM (${if (isHonor) "Honor" else "Huawei"} SDP) ke ${device.name}...",
                        "Trying Bluetooth Classic RFCOMM (${if (isHonor) "Honor" else "Huawei"} SDP) to ${device.name}..."
                    )
                )
                val opened = tryOpenRfcomm(adapter, remote, sdp)
                if (!currentCoroutineContext().isActive || !userWantConnected) return@launch
                if (opened) {
                    isUsingRfcomm = true
                    _state.update { it.copy(mtuNegotiated = 517) }
                    onChannelReady()
                    return@launch
                }
                log(
                    t(
                        "Classic RFCOMM tidak merespons — mencari iklan BLE FE86 lalu beralih ke GATT...",
                        "Classic RFCOMM did not respond — looking for the FE86 BLE advertisement, then falling back to GATT..."
                    )
                )
            } else if (isBleOnlyBand && !isRetry) {
                log(
                    t(
                        "${device.name} terdeteksi sebagai perangkat BLE — langsung memakai BLE GATT (FE86)...",
                        "${device.name} detected as a BLE device — using BLE GATT (FE86) directly..."
                    )
                )
            }
            isUsingRfcomm = false
            val serviceUuid = if (isHonor) HuaweiBleUUIDs.HONOR_SERVICE else HuaweiBleUUIDs.SERVICE
            val cached = cachedScannedDevices[device.address.uppercase(Locale.US)]
                ?.takeIf { (_, ts) -> System.currentTimeMillis() - ts <= 60_000L }
                ?.first
            val knownDevice = hasStoredPairingKey(device.address) ||
                _state.value.lastDeviceAddress == device.address
            val leTarget = when {
                !isRetry && cached != null -> {
                    log(
                        t(
                            "Memakai perangkat BLE segar dari hasil pindai (${cached.address}).",
                            "Using fresh BLE device from scan results (${cached.address})."
                        )
                    )
                    cached
                }
                (isRetry || !knownDevice) && hasBlePermissions() -> {
                    findBleAdvertiserTarget(adapter, remote, device.name, serviceUuid)
                }
                else -> remote
            }
            if (!currentCoroutineContext().isActive || !userWantConnected) return@launch
            if (leTarget.address != remote.address) {
                log(
                    t(
                        "Alamat iklan BLE berbeda dari Classic (${remote.address} → ${leTarget.address}). Memakai alamat BLE.",
                        "BLE advertisement address differs from Classic (${remote.address} → ${leTarget.address}). Using the BLE address."
                    )
                )
            }
            log(
                t(
                    "Menghubungkan BLE GATT ke ${device.name} (${leTarget.address})...",
                    "Connecting BLE GATT to ${device.name} (${leTarget.address})..."
                )
            )
            connectStartedAtMs = System.currentTimeMillis()
            discoveryStarted.set(false)
            serviceRefreshTried.set(false)
            val transport = if (isRetry && !isBleOnlyBand) BluetoothDevice.TRANSPORT_AUTO else BluetoothDevice.TRANSPORT_LE
            gatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                leTarget.connectGatt(context, false, gattCallback, transport, BluetoothDevice.PHY_LE_1M_MASK, mainHandler)
            } else {
                leTarget.connectGatt(context, false, gattCallback, transport)
            }
                if (gatt == null) {
                    val msg = t(
                        "Gagal memulai koneksi BLE GATT (connectGatt null). Pastikan Bluetooth aktif lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                        "Failed to start BLE GATT connection (connectGatt returned null). Make sure Bluetooth is enabled and try again. No need to Reset Pairing Key."
                    )
                    log(msg, isError = true)
                    _state.update { it.copy(connectedAddress = null, stage = BlePairingStage.FAILED, statusNote = msg) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = t(
                    "Gagal memulai koneksi ke ${device.name}: ${e.message ?: e.javaClass.simpleName}. Tidak perlu Reset Kunci Pairing.",
                    "Failed to start connecting to ${device.name}: ${e.message ?: e.javaClass.simpleName}. No need to Reset Pairing Key."
                )
                log(msg, isError = true)
                _state.update { it.copy(connectedAddress = null, stage = BlePairingStage.FAILED, statusNote = msg) }
            }
        }
    }


    // ---- Jalur model gerbang v1.0.6: GT 6/GT 7/Band 11/11 Pro ----
    // Model di luar gerbang tidak pernah masuk fungsi-fungsi ini.

    private fun gatedUnpairInstruction(): String = t(
        "Jam/band ini hanya bisa terikat ke satu aplikasi. Langkah berikutnya: lepas pasangan (unpair/unbind) jam ini di Huawei Health, lalu ketuk Hubungkan lagi di HuaFace dan konfirmasi pairing di layar jam bila diminta. Jangan setujui peringatan hapus data di jam — batalkan bila peringatan itu muncul. Sesudah selesai memakai HuaFace, jam bisa dipasangkan lagi ke Huawei Health. Paksa Berhenti Huawei Health saja tidak cukup untuk model ini. Tidak perlu Reset Kunci Pairing.",
        "This watch/band can only be bound to one app. Next step: unpair/unbind this watch in Huawei Health, then tap Connect again in HuaFace and confirm pairing on the watch screen if prompted. Do not accept any data-erasure warning on the watch — cancel if that warning appears. After using HuaFace, the watch can be paired back to Huawei Health. Force Stopping Huawei Health alone is not enough for this model. No need to Reset Pairing Key."
    )

    private fun failGatedConnect(logMessage: String, userMessage: String) {
        gatedBlePhaseActive = false
        gatedBleTimeoutJob?.cancel()
        gatedBleTimeoutJob = null
        userWantConnected = false
        channelOpen = false
        isPaired = false
        sessionKey = null
        val oldGatt = gatt
        gatt = null
        writeChar = null
        notifyChar = null
        try {
            oldGatt?.disconnect()
            oldGatt?.close()
        } catch (_: Exception) {
        }
        log(logMessage, isError = true)
        _state.update {
            it.copy(
                connectedAddress = null,
                stage = BlePairingStage.FAILED,
                statusNote = userMessage,
                isUploading = false,
                uploadStage = UploadStage.IDLE
            )
        }
    }

    private fun connectGated(
        adapter: BluetoothAdapter,
        remote: BluetoothDevice,
        device: BleWatchDevice,
        isRetry: Boolean
    ) {
        connectJob = scope.launch {
            try {
                delay(350)
                if (!currentCoroutineContext().isActive || !userWantConnected) return@launch
                val osGattConnected = isConnectedInOsGatt(device.address)
                log(
                    "Diagnostik HP/perangkat: ${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • " +
                        "type=${deviceTypeLabel(remote.type)} bond=${bondStateLabel(remote.bondState)} osGattConnected=$osGattConnected retry=$isRetry " +
                        "modelGerbang=$gatedModel rute=RFCOMM-dulu"
                )
                // RFCOMM secure saja, satu stage 20 detik. Tidak ada
                // insecure, tidak ada fallback GATT alamat tersimpan,
                // tidak ada TRANSPORT_AUTO untuk model gerbang.
                val sdp = if (device.name.contains("HONOR", ignoreCase = true)) {
                    HuaweiBleUUIDs.HONOR_SDP
                } else {
                    HuaweiBleUUIDs.HUAWEI_SDP
                }
                log(
                    t(
                        "Model ini memakai Bluetooth Classic RFCOMM (secure) ke ${device.name}...",
                        "This model uses Bluetooth Classic RFCOMM (secure) to ${device.name}..."
                    )
                )
                val opened = tryOpenRfcommGated(adapter, remote, sdp)
                if (!currentCoroutineContext().isActive || !userWantConnected) return@launch
                if (opened) {
                    isUsingRfcomm = true
                    _state.update { it.copy(mtuNegotiated = 517) }
                    onChannelReady()
                    return@launch
                }
                // BLE hanya reconnect kunci tersimpan (op=2) dari iklan
                // yang benar-benar terlihat. Pairing pertama (op=1)
                // tidak pernah lewat BLE untuk model gerbang.
                if (!hasStoredPairingKey(device.address)) {
                    failGatedConnect(
                        t(
                            "RFCOMM tidak dijawab dan belum ada kunci pairing tersimpan — pairing pertama model ini harus lewat Classic, bukan BLE.",
                            "RFCOMM was not answered and there is no saved pairing key yet — first pairing for this model must use Classic, not BLE."
                        ),
                        gatedUnpairInstruction()
                    )
                    return@launch
                }
                log(
                    t(
                        "RFCOMM tidak dijawab, tetapi kunci pairing tersimpan ada — memindai iklan BLE 6 dtk untuk reconnect (op=2)...",
                        "RFCOMM was not answered, but a saved pairing key exists — scanning 6s for the BLE advertisement to reconnect (op=2)..."
                    )
                )
                val advertiser = findGatedAdvertiser(adapter, remote, device.name)
                if (!currentCoroutineContext().isActive || !userWantConnected) return@launch
                if (advertiser == null) {
                    failGatedConnect(
                        t(
                            "Iklan BLE ${device.name} tidak terlihat dalam 6 dtk — tidak menghubungi alamat tersimpan yang diam.",
                            "BLE advertisement for ${device.name} was not seen within 6s — not connecting to a silent saved address."
                        ),
                        gatedUnpairInstruction()
                    )
                    return@launch
                }
                gatedBleAttempt(device, advertiser, attempt = 1, autoConnect = false)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failGatedConnect(
                    t(
                        "Gagal memulai koneksi ke ${device.name}: ${e.message ?: e.javaClass.simpleName}",
                        "Failed to start connecting to ${device.name}: ${e.message ?: e.javaClass.simpleName}"
                    ),
                    gatedUnpairInstruction()
                )
            }
        }
    }

    private suspend fun tryOpenRfcommGated(
        adapter: BluetoothAdapter,
        remote: BluetoothDevice,
        sdp: java.util.UUID
    ): Boolean {
        return try {
            try {
                if (adapter.isDiscovering) adapter.cancelDiscovery()
            } catch (_: SecurityException) {
            }
            val socket = remote.createRfcommSocketToServiceRecord(sdp)
            rfcommSocket = socket
            val connected = CompletableDeferred<Unit>()
            Thread {
                try {
                    socket.connect()
                    connected.complete(Unit)
                } catch (t: Throwable) {
                    connected.completeExceptionally(t)
                }
            }.apply {
                isDaemon = true
                start()
            }
            withTimeout(20_000L) { connected.await() }
            if (socket.isConnected) {
                log(t("Bluetooth Classic RFCOMM (secure) terhubung!", "Bluetooth Classic RFCOMM (secure) connected!"))
                startRfcommReader(socket)
                true
            } else {
                try { socket.close() } catch (_: Exception) {}
                rfcommSocket = null
                false
            }
        } catch (e: Exception) {
            log(
                t(
                    "RFCOMM (secure, 20 dtk) gagal (${e.message ?: "timeout"})",
                    "RFCOMM (secure, 20s) failed (${e.message ?: "timeout"})"
                ),
                isError = true
            )
            try { rfcommSocket?.close() } catch (_: Exception) {}
            rfcommSocket = null
            val cachedUuids = try { remote.uuids?.map { it.uuid.toString().take(8) } } catch (_: Exception) { null }
            if (!cachedUuids.isNullOrEmpty()) {
                val hasSdp = cachedUuids.any { it.equals(sdp.toString().take(8), ignoreCase = true) }
                log(
                    "SDP cache di HP: ${cachedUuids.joinToString(", ")} " +
                        "(${if (hasSdp) "SDP Huawei ada" else "SDP Huawei TIDAK ditemukan"})"
                )
            }
            false
        }
    }

    /** Satu scan tanpa filter 6 detik; cocok alamat atau nama dasar. */
    private suspend fun findGatedAdvertiser(
        adapter: BluetoothAdapter,
        fallbackDevice: BluetoothDevice,
        targetName: String
    ): BluetoothDevice? {
        val scanner = adapter.bluetoothLeScanner ?: return null
        val found = CompletableDeferred<BluetoothDevice>()
        var seenCount = 0
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                seenCount++
                val name = result.scanRecord?.deviceName
                    ?: try { result.device.name } catch (_: SecurityException) { null }
                val sameAddr = result.device.address.equals(fallbackDevice.address, ignoreCase = true)
                if (sameAddr || GatedConnectionPolicy.advertisementMatches(name, targetName)) {
                    cachedScannedDevices[result.device.address.uppercase(Locale.US)] =
                        result.device to System.currentTimeMillis()
                    if (!found.isCompleted) {
                        log(
                            t(
                                "Iklan BLE ditemukan: ${name ?: result.device.address} (rssi=${result.rssi}).",
                                "BLE advertisement found: ${name ?: result.device.address} (rssi=${result.rssi})."
                            )
                        )
                        found.complete(result.device)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                if (!found.isCompleted) {
                    log(
                        t("Pindai iklan BLE gagal (kode=$errorCode).", "BLE advertisement scan failed (code=$errorCode)."),
                        isError = true
                    )
                    found.completeExceptionally(IOException("scan failed $errorCode"))
                }
            }
        }
        return try {
            scanner.startScan(
                null,
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                cb
            )
            val matched = withTimeoutOrNull(6_000L) { found.await() }
            try { scanner.stopScan(cb) } catch (_: Exception) {}
            if (matched == null) {
                log(
                    t(
                        "Iklan BLE $targetName tidak terlihat (tanpa-filter=$seenCount paket dalam 6 dtk).",
                        "BLE advertisement for $targetName was not seen (unfiltered=$seenCount pkts in 6s)."
                    ),
                    isError = true
                )
            } else {
                delay(250)
            }
            matched
        } catch (_: Exception) {
            try { scanner.stopScan(cb) } catch (_: Exception) {}
            null
        }
    }

    /**
     * BLE model gerbang: direct connect dipotong 8 detik, maks dua
     * kali, lalu satu autoConnect (20 detik). Selalu TRANSPORT_LE.
     */
    private fun gatedBleAttempt(
        device: BleWatchDevice,
        target: BluetoothDevice,
        attempt: Int,
        autoConnect: Boolean
    ) {
        gatedBlePhaseActive = true
        gatedGattConnected = false
        gatedBleAttemptCount = attempt
        isUsingRfcomm = false
        log(
            t(
                "Menghubungkan BLE GATT ke ${device.name} (percobaan $attempt${if (autoConnect) ", autoConnect" else ""}, TRANSPORT_LE)...",
                "Connecting BLE GATT to ${device.name} (attempt $attempt${if (autoConnect) ", autoConnect" else ""}, TRANSPORT_LE)..."
            )
        )
        connectStartedAtMs = System.currentTimeMillis()
        discoveryStarted.set(false)
        serviceRefreshTried.set(false)
        val newGatt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            target.connectGatt(
                context, autoConnect, gattCallback,
                BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, mainHandler
            )
        } else {
            target.connectGatt(context, autoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }
        gatt = newGatt
        if (newGatt == null) {
            gatedBleNextAttempt(device, target, attempt, autoConnect, "connectGatt null")
            return
        }
        val timeoutMs = if (autoConnect) 20_000L else 8_000L
        gatedBleTimeoutJob?.cancel()
        gatedBleTimeoutJob = scope.launch {
            delay(timeoutMs)
            if (gatt === newGatt && gatedBlePhaseActive && !gatedGattConnected && userWantConnected) {
                log(
                    t(
                        "BLE percobaan $attempt tidak tersambung dalam ${timeoutMs / 1000} dtk — memotong percobaan ini.",
                        "BLE attempt $attempt did not connect within ${timeoutMs / 1000}s — cutting this attempt."
                    ),
                    isError = true
                )
                gatt = null
                try {
                    newGatt.disconnect()
                    newGatt.close()
                } catch (_: Exception) {
                }
                gatedBleNextAttempt(device, target, attempt, autoConnect, "timeout")
            }
        }
    }

    private fun gatedBleNextAttempt(
        device: BleWatchDevice,
        target: BluetoothDevice,
        attempt: Int,
        autoConnect: Boolean,
        reason: String
    ) {
        if (!userWantConnected) {
            gatedBlePhaseActive = false
            return
        }
        when {
            attempt < 2 -> gatedBleAttempt(device, target, attempt + 1, autoConnect = false)
            !autoConnect -> gatedBleAttempt(device, target, attempt + 1, autoConnect = true)
            else -> failGatedConnect(
                t(
                    "BLE ${device.name} tetap tidak tersambung sesudah 2x direct connect + 1x autoConnect ($reason).",
                    "BLE for ${device.name} still did not connect after 2 direct connects + 1 autoConnect ($reason)."
                ),
                gatedUnpairInstruction()
            )
        }
    }

    private suspend fun findBleAdvertiserTarget(
        adapter: BluetoothAdapter,
        fallbackDevice: BluetoothDevice,
        targetName: String,
        serviceUuid: java.util.UUID
    ): BluetoothDevice {
        val scanner = adapter.bluetoothLeScanner ?: return fallbackDevice

        suspend fun runScanPass(filters: List<ScanFilter>?, timeoutMs: Long, phaseLabel: String): Pair<BluetoothDevice?, Int> {
            val found = CompletableDeferred<BluetoothDevice>()
            var seenCount = 0
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    seenCount++
                    val rec = result.scanRecord
                    val name = rec?.deviceName ?: try { result.device.name } catch (_: SecurityException) { null }
                    val sameAddr = result.device.address.equals(fallbackDevice.address, ignoreCase = true)
                    val sameName = sameWatchNamePrefix(name, targetName)
                    if (sameAddr || sameName) {
                        val hasSvc = rec?.serviceUuids.orEmpty().any { it.uuid == serviceUuid }
                        cachedScannedDevices[result.device.address.uppercase(Locale.US)] = result.device to System.currentTimeMillis()
                        if (!found.isCompleted) {
                            log(
                                t(
                                    "Iklan BLE ditemukan ($phaseLabel): ${name ?: result.device.address} (${result.device.address}, rssi=${result.rssi}, fe86=$hasSvc).",
                                    "BLE advertisement found ($phaseLabel): ${name ?: result.device.address} (${result.device.address}, rssi=${result.rssi}, fe86=$hasSvc)."
                                )
                            )
                            found.complete(result.device)
                        }
                    }
                }

                override fun onScanFailed(errorCode: Int) {
                    if (!found.isCompleted) {
                        log(t("Pindai iklan BLE gagal ($phaseLabel, kode=$errorCode).", "BLE advertisement scan failed ($phaseLabel, code=$errorCode)."), isError = true)
                        found.completeExceptionally(IOException("scan failed $errorCode"))
                    }
                }
            }
            return try {
                scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
                val matched = withTimeoutOrNull(timeoutMs) { found.await() }
                try { scanner.stopScan(cb) } catch (_: Exception) {}
                matched to seenCount
            } catch (_: Exception) {
                try { scanner.stopScan(cb) } catch (_: Exception) {}
                null to seenCount
            }
        }

        val filters = buildList {
            add(ScanFilter.Builder().setServiceUuid(ParcelUuid(serviceUuid)).build())
            add(ScanFilter.Builder().setDeviceAddress(fallbackDevice.address).build())
            if (targetName.isNotBlank() && targetName != "Perangkat Bluetooth" && targetName != "Bluetooth device") {
                add(ScanFilter.Builder().setDeviceName(targetName).build())
            }
        }
        val (filteredMatch, filteredSeen) = runScanPass(filters, 2_500L, "filtered")
        if (filteredMatch != null) {
            delay(250)
            return filteredMatch
        }
        if (!currentCoroutineContext().isActive || !userWantConnected) return fallbackDevice
        val (unfilteredMatch, unfilteredSeen) = runScanPass(null, 3_500L, "unfiltered")
        if (unfilteredMatch != null) {
            delay(250)
            return unfilteredMatch
        }
        log(
            t(
                "Iklan BLE untuk $targetName tidak terlihat (filter=$filteredSeen paket, tanpa-filter=$unfilteredSeen paket). Jika masih terhubung ke Huawei Health / HP lain, jam berhenti beriklan — mencoba alamat tersimpan ${fallbackDevice.address}.",
                "BLE advertisement for $targetName was not seen (filtered=$filteredSeen pkts, unfiltered=$unfilteredSeen pkts). If still connected to Huawei Health or another phone, the watch stops advertising — trying saved address ${fallbackDevice.address}."
            )
        )
        return fallbackDevice
    }

    private suspend fun tryOpenRfcomm(adapter: BluetoothAdapter, remote: BluetoothDevice, sdp: java.util.UUID): Boolean {
        val modes = listOf(
            "secure" to { remote.createRfcommSocketToServiceRecord(sdp) },
            "insecure" to { remote.createInsecureRfcommSocketToServiceRecord(sdp) }
        )
        for ((label, factory) in modes) {
            try {
                try {
                    if (adapter.isDiscovering) adapter.cancelDiscovery()
                } catch (_: SecurityException) {
                }
                val socket = factory()
                rfcommSocket = socket
                val connected = CompletableDeferred<Unit>()
                val connector = Thread {
                    try {
                        socket.connect()
                        connected.complete(Unit)
                    } catch (t: Throwable) {
                        connected.completeExceptionally(t)
                    }
                }.apply {
                    isDaemon = true
                    start()
                }
                withTimeout(7_000L) { connected.await() }
                if (socket.isConnected) {
                    log(t("Bluetooth Classic RFCOMM ($label) terhubung!", "Bluetooth Classic RFCOMM ($label) connected!"))
                    startRfcommReader(socket)
                    return true
                }
                connector.interrupt()
                socket.close()
                rfcommSocket = null
            } catch (e: Exception) {
                log(t("RFCOMM ($label) gagal (${e.message ?: "timeout"})", "RFCOMM ($label) failed (${e.message ?: "timeout"})"))
                try {
                    rfcommSocket?.close()
                } catch (_: Exception) {
                }
                rfcommSocket = null
            }
        }
        val cachedUuids = try { remote.uuids?.map { it.uuid.toString().take(8) } } catch (_: Exception) { null }
        if (!cachedUuids.isNullOrEmpty()) {
            val hasSdp = cachedUuids.any { it.equals(sdp.toString().take(8), ignoreCase = true) }
            log(
                t(
                    "SDP cache di HP: ${cachedUuids.joinToString(", ")} (${if (hasSdp) "SDP Huawei ada" else "SDP Huawei TIDAK ditemukan"})",
                    "SDP cache on phone: ${cachedUuids.joinToString(", ")} (${if (hasSdp) "Huawei SDP present" else "Huawei SDP NOT found"})"
                )
            )
        }
        return false
    }

    private fun startRfcommReader(socket: BluetoothSocket) {
        rfcommReadJob?.cancel()
        rfcommReadJob = scope.launch {
            val buf = ByteArray(4096)
            try {
                val input = socket.inputStream
                while (socket.isConnected) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    handleIncomingBytes(buf.copyOf(read))
                }
            } catch (e: IOException) {
                channelOpen = false
                if (isUsingRfcomm) {
                    log(t("RFCOMM terputus: ${e.message}", "RFCOMM disconnected: ${e.message}"), isError = true)
                    cancelPendingOperations(t("RFCOMM terputus", "RFCOMM disconnected"))
                    isPaired = false
                    sessionKey = null
                    _state.update {
                        it.copy(
                            connectedAddress = null,
                            stage = BlePairingStage.IDLE,
                            statusNote = t(
                                "Koneksi Bluetooth Classic terputus.",
                                "Bluetooth Classic connection lost."
                            ),
                            isUploading = false,
                            uploadStage = UploadStage.IDLE
                        )
                    }
                }
            }
        }
    }

    private fun cancelGattJobs() {
        mtuFallbackJob?.cancel(); mtuFallbackJob = null
        discoveryJob?.cancel(); discoveryJob = null
        discoveryTimeoutJob?.cancel(); discoveryTimeoutJob = null
        cccdTimeoutJob?.cancel(); cccdTimeoutJob = null
        writeTimeoutJob?.cancel(); writeTimeoutJob = null
        discoveryStarted.set(false)
        serviceRefreshTried.set(false)
    }

    fun disconnect(keepLastDevice: Boolean = false) {
        if (!keepLastDevice) {
            // Pengguna mengetuk Putus: sesi pemulihan berhenti total.
            userWantConnected = false
            lastConnectDevice = null
            retriedGatt133 = false
            connectJob?.cancel()
            connectJob = null
        }
        channelOpen = false
        cancelPendingOperations(t("Koneksi Bluetooth diputus", "Bluetooth connection closed"))
        parser.reset()
        writeQueue.clear()
        writeGate.release()
        gatedBlePhaseActive = false
        gatedGattConnected = false
        gatedBleTimeoutJob?.cancel()
        gatedBleTimeoutJob = null
        isUsingRfcomm = false
        rfcommReadJob?.cancel()
        rfcommReadJob = null
        cancelGattJobs()
        try {
            rfcommSocket?.close()
        } catch (_: Exception) {
        }
        rfcommSocket = null
        val oldGatt = gatt
        gatt = null
        val oldNotify = notifyChar
        writeChar = null
        notifyChar = null
        linkInfo = null
        sessionKey = null
        liteCounter = null
        isPaired = false
        try {
            if (oldGatt != null && oldNotify != null) {
                oldGatt.setCharacteristicNotification(oldNotify, false)
            }
            oldGatt?.disconnect()
            oldGatt?.close()
        } catch (_: Exception) {
        }
        _state.update {
            it.copy(
                connectedAddress = null,
                connectedName = null,
                stage = BlePairingStage.IDLE,
                statusNote = t("Terputus dari jam.", "Disconnected from the watch."),
                batteryLevel = null,
                watchParams = null,
                installedFaces = emptyList(),
                isUploading = false,
                uploadProgress = 0f,
                uploadStage = UploadStage.IDLE,
                uploadStageLabel = ""
            )
        }
    }

    private fun cancelPendingOperations(reason: String) {
        val err = IllegalStateException(reason)
        waiters.forEach { it.deferred.completeExceptionally(err) }
        waiters.clear()
        activeUpload?.result?.completeExceptionally(err)
        activeUpload = null
        confirmDeferred?.completeExceptionally(err)
        confirmDeferred = null
    }

    private fun failGattStage(logMessage: String, userMessage: String) {
        log(logMessage, isError = true)
        cancelGattJobs()
        channelOpen = false
        isPaired = false
        sessionKey = null
        val oldGatt = gatt
        gatt = null
        writeChar = null
        notifyChar = null
        try {
            oldGatt?.disconnect()
            oldGatt?.close()
        } catch (_: Exception) {
        }
        _state.update {
            it.copy(
                connectedAddress = null,
                stage = BlePairingStage.FAILED,
                statusNote = userMessage,
                isUploading = false,
                uploadStage = UploadStage.IDLE
            )
        }
    }

    private fun startServiceDiscovery(target: BluetoothGatt, reason: String) {
        if (target !== this@HuaweiBleClient.gatt) return
        if (!discoveryStarted.compareAndSet(false, true)) {
            log(
                t(
                    "Pencarian layanan sudah berjalan — abaikan pemicu ganda ($reason).",
                    "Service discovery already started — ignoring duplicate trigger ($reason)."
                )
            )
            return
        }
        discoveryJob?.cancel()
        discoveryJob = scope.launch {
            // Jeda singkat agar stack BLE Android/OEM stabil setelah koneksi/MTU.
            delay(350L)
            if (target !== this@HuaweiBleClient.gatt || !userWantConnected) return@launch
            if (retriedGatt133 && serviceRefreshTried.compareAndSet(false, true)) {
                val refreshed = refreshGattCache(target)
                log("Refresh GATT cache (retry): ok=$refreshed")
                if (refreshed) delay(200L)
                if (target !== this@HuaweiBleClient.gatt || !userWantConnected) return@launch
            }
            var started = try {
                target.discoverServices()
            } catch (e: Exception) {
                log(t("discoverServices exception: ${e.message}", "discoverServices exception: ${e.message}"), isError = true)
                false
            }
            if (!started) {
                log(
                    t(
                        "discoverServices() mengembalikan false ($reason) — mencoba sekali lagi dalam 600 ms...",
                        "discoverServices() returned false ($reason) — retrying once in 600 ms..."
                    ),
                    isError = true
                )
                delay(600L)
                if (target !== this@HuaweiBleClient.gatt || !userWantConnected) return@launch
                started = try {
                    target.discoverServices()
                } catch (_: Exception) {
                    false
                }
            }
            if (!started) {
                val msg = t(
                    "Gagal memulai pencarian layanan jam (discoverServices ditolak stack Bluetooth HP). Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "Failed to start watch service discovery (discoverServices rejected by phone Bluetooth stack). Force Stop Huawei Health, toggle Bluetooth off and on, then try again. No need to Reset Pairing Key."
                )
                failGattStage("discoverServices() gagal 2x ($reason).", msg)
                return@launch
            }
            log(t("Mencari layanan GATT FE86 ($reason)...", "Discovering FE86 GATT services ($reason)..."))
            discoveryTimeoutJob?.cancel()
            discoveryTimeoutJob = scope.launch {
                delay(12_000L)
                if (target === this@HuaweiBleClient.gatt && writeChar == null) {
                    val msg = t(
                        "Timeout 12 dtk saat mencari layanan FE86 di jam/band. Tutup/Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, dekatkan jam, lalu hubungkan lagi (ketuk 1x saja). Tidak perlu Reset Kunci Pairing.",
                        "12s timeout discovering FE86 service on the watch/band. Force Stop Huawei Health, toggle Bluetooth off and on, bring the watch close, then connect once. No need to Reset Pairing Key."
                    )
                    failGattStage("Timeout 12 dtk onServicesDiscovered ($reason).", msg)
                }
            }
        }
    }

    private fun writeCccdDescriptor(target: BluetoothGatt, cccd: BluetoothGattDescriptor, isRetry: Boolean = false) {
        if (target !== this@HuaweiBleClient.gatt) return
        val started = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                target.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                    android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                target.writeDescriptor(cccd)
            }
        } catch (e: Exception) {
            log(t("writeDescriptor(CCCD) exception: ${e.message}", "writeDescriptor(CCCD) exception: ${e.message}"), isError = true)
            false
        }
        if (!started) {
            if (!isRetry) {
                log(
                    t(
                        "writeDescriptor(CCCD) mengembalikan false — mencoba sekali lagi dalam 300 ms...",
                        "writeDescriptor(CCCD) returned false — retrying once in 300 ms..."
                    ),
                    isError = true
                )
                scope.launch {
                    delay(300L)
                    if (target === this@HuaweiBleClient.gatt && !channelOpen) {
                        writeCccdDescriptor(target, cccd, isRetry = true)
                    }
                }
            } else {
                val msg = t(
                    "Gagal mengaktifkan notifikasi FE02 (writeDescriptor ditolak stack Bluetooth). Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "Failed to enable FE02 notifications (writeDescriptor rejected by Bluetooth stack). Force Stop Huawei Health, toggle Bluetooth off and on, then try again. No need to Reset Pairing Key."
                )
                failGattStage("writeDescriptor(CCCD) gagal 2x.", msg)
            }
            return
        }
        cccdTimeoutJob?.cancel()
        cccdTimeoutJob = scope.launch {
            delay(8_000L)
            if (target === this@HuaweiBleClient.gatt && !channelOpen) {
                val msg = t(
                    "Timeout 8 dtk saat mengaktifkan notifikasi FE02 (CCCD). Jam kemungkinan masih terhubung ke Huawei Health / HP lain. Paksa Berhenti Huawei Health lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "8s timeout enabling FE02 notifications (CCCD). The watch may still be connected to Huawei Health or another phone. Force Stop Huawei Health and try again. No need to Reset Pairing Key."
                )
                failGattStage("Timeout 8 dtk onDescriptorWrite (CCCD).", msg)
            }
        }
    }

    // ---- GATT Callback ----

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== this@HuaweiBleClient.gatt) {
                if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    try { gatt.close() } catch (_: Exception) {}
                }
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                if (isGatedSession) {
                    gatedGattConnected = true
                    gatedBlePhaseActive = false
                    gatedBleTimeoutJob?.cancel()
                    gatedBleTimeoutJob = null
                }
                cancelGattJobs()
                val elapsed = if (connectStartedAtMs > 0L) System.currentTimeMillis() - connectStartedAtMs else -1L
                log(
                    t(
                        "GATT terhubung (status=$status, ${elapsed}ms). Meminta MTU 517...",
                        "GATT connected (status=$status, ${elapsed}ms). Requesting MTU 517..."
                    )
                )
                val mtuReqOk = try {
                    gatt.requestMtu(517)
                } catch (_: Exception) {
                    false
                }
                if (!mtuReqOk) {
                    log(
                        t(
                            "requestMtu(517) ditolak — langsung mencari layanan GATT...",
                            "requestMtu(517) rejected — proceeding directly to GATT service discovery..."
                        )
                    )
                    startServiceDiscovery(gatt, "mtu-rejected")
                } else {
                    mtuFallbackJob = scope.launch {
                        delay(8_000L)
                        if (this@HuaweiBleClient.gatt === gatt && !discoveryStarted.get()) {
                            log(
                                t(
                                    "Callback MTU tidak datang dalam 8 dtk — lanjut mencari layanan GATT...",
                                    "MTU callback did not arrive within 8s — proceeding to GATT service discovery..."
                                )
                            )
                            startServiceDiscovery(gatt, "mtu-timeout")
                        }
                    }
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val elapsed = if (connectStartedAtMs > 0L) System.currentTimeMillis() - connectStartedAtMs else -1L
                cancelGattJobs()
                channelOpen = false
                val devAddr = _state.value.connectedAddress ?: lastConnectDevice?.address
                val extraDiag = if (status != 0 && devAddr != null) {
                    val bond = try { bluetoothAdapter?.getRemoteDevice(devAddr)?.bondState } catch (_: Exception) { null }
                    " • ${elapsed}ms • bond=${bond?.let(::bondStateLabel) ?: "?"} • osGattConnected=${isConnectedInOsGatt(devAddr)}"
                } else ""
                log(
                    t("GATT terputus (status=$status)$extraDiag.", "GATT disconnected (status=$status)$extraDiag."),
                    isError = status != 0
                )
                cancelPendingOperations(t("Koneksi terputus (status=$status)", "Connection lost (status=$status)"))
                isPaired = false
                sessionKey = null
                val retryTarget = lastConnectDevice
                if (isGatedSession && gatedBlePhaseActive && !gatedGattConnected && retryTarget != null) {
                    // Percobaan BLE gerbang gagal sebelum tersambung:
                    // lanjut urutan 8 dtk x2 lalu autoConnect, tanpa
                    // TRANSPORT_AUTO dan tanpa mengulang 30 detik.
                    gatedBleTimeoutJob?.cancel()
                    gatedBleTimeoutJob = null
                    val target = try {
                        bluetoothAdapter?.getRemoteDevice(gatt.device.address)
                    } catch (_: Exception) {
                        null
                    }
                    this@HuaweiBleClient.gatt = null
                    try { gatt.close() } catch (_: Exception) {}
                    if (target != null) {
                        // Nomor percobaan diturunkan dari log fase: direct
                        // pertama gagal -> direct kedua -> autoConnect.
                        when {
                            gatedBleAttemptCount < 2 ->
                                gatedBleAttempt(retryTarget, target, gatedBleAttemptCount + 1, autoConnect = false)
                            gatedBleAttemptCount == 2 ->
                                gatedBleAttempt(retryTarget, target, 3, autoConnect = true)
                            else -> failGatedConnect(
                                t(
                                    "BLE ${retryTarget.name} tetap tidak tersambung (status=$status).",
                                    "BLE for ${retryTarget.name} still did not connect (status=$status)."
                                ),
                                gatedUnpairInstruction()
                            )
                        }
                    } else {
                        failGatedConnect(
                            t("BLE terputus (status=$status).", "BLE disconnected (status=$status)."),
                            gatedUnpairInstruction()
                        )
                    }
                    return
                }
                if (isGatedSession && status != 0 && pairingJob?.isActive != true) {
                    gatedBlePhaseActive = false
                    failGatedConnect(
                        t("GATT model gerbang terputus (status=$status).", "Gated-model GATT disconnected (status=$status)."),
                        gatedUnpairInstruction()
                    )
                    return
                }
                if ((status == 133 || status == 147) && retryTarget != null && !retriedGatt133) {
                    retriedGatt133 = true
                    val isBand = isLikelyBleOnlyBand(retryTarget.name)
                    log(
                        t(
                            "Status $status terdeteksi — mencoba ulang koneksi otomatis (${if (isBand) "TRANSPORT_LE" else "TRANSPORT_AUTO"})...",
                            "Status $status detected — retrying the connection automatically (${if (isBand) "TRANSPORT_LE" else "TRANSPORT_AUTO"})..."
                        )
                    )
                    this@HuaweiBleClient.gatt = null
                    try {
                        gatt.close()
                    } catch (_: Exception) {
                    }
                    connect(retryTarget, isRetry = true)
                    return
                }
                if (userWantConnected && !isPaired && pairingJob?.isActive == true) {
                    // Pemulihan sesi (reconnect/pairing segar) yang memutuskan
                    // langkah berikutnya; jangan timpa status jadi terputus.
                    _state.update {
                        it.copy(
                            stage = BlePairingStage.CONNECTING,
                            statusNote = t(
                                "Koneksi terputus — menyambung ulang otomatis...",
                                "Connection dropped — reconnecting automatically..."
                            )
                        )
                    }
                    return
                }
                if (status == 0 && !userWantConnected) {
                    _state.update {
                        it.copy(
                            connectedAddress = null,
                            stage = BlePairingStage.IDLE,
                            statusNote = t("Terputus dari jam.", "Disconnected from the watch."),
                            isUploading = false,
                            uploadStage = UploadStage.IDLE
                        )
                    }
                    return
                }
                val friendlyNote = when (status) {
                    147 -> t(
                        "Timeout koneksi GATT (kode 147): jam tidak merespons dalam 30 dtk. Tidak perlu Reset Kunci Pairing. Pastikan: (1) Putus koneksi jam sementara di Pengaturan Bluetooth HP (tanpa unpair) & Paksa Berhenti Huawei Health, (2) Matikan lalu nyalakan ulang Bluetooth HP, (3) Pastikan tidak terhubung ke HP lain & nyalakan layar jam, (4) Ketuk Pindai lalu ketuk Hubungkan 1x saja. Jika tetap gagal, ketuk Bagikan Log Diagnostik.",
                        "GATT connection timeout (code 147): the watch did not respond within 30s. No need to Reset Pairing Key. Make sure to: (1) Disconnect the watch temporarily in phone Bluetooth settings (without unpairing) & Force Stop Huawei Health, (2) toggle Bluetooth off and back on, (3) ensure it is not connected to another phone and wake the watch screen, (4) tap Find Watch then Connect once. If it still fails, tap Share Diagnostic Log."
                    )
                    133 -> t(
                        "Gagal terhubung GATT (kode 133). Tidak perlu Reset Kunci Pairing. Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, tunggu 5 detik lalu coba lagi (ketuk 1x saja).",
                        "GATT connection failed (code 133). No need to Reset Pairing Key. Force Stop Huawei Health, toggle Bluetooth off and on, wait 5 seconds and try again (tap once)."
                    )
                    8 -> t(
                        "Koneksi terputus karena timeout (kode 8). Tidak perlu Reset Kunci Pairing. Dekatkan jam ke HP lalu coba lagi.",
                        "Connection dropped due to timeout (code 8). No need to Reset Pairing Key. Bring the watch closer to your phone and try again."
                    )
                    19 -> t(
                        "Jam menolak atau memutus koneksi (kode 19). Pastikan Huawei Health sudah di-Paksa Berhenti dan tidak terhubung ke HP lain. Jika gagal setelah HiChain, baru coba Reset Kunci Pairing.",
                        "The watch rejected or dropped the connection (code 19). Make sure Huawei Health is Force Stopped and not connected to another phone. Only try Reset Pairing Key if it fails after HiChain."
                    )
                    else -> t(
                        "Koneksi terputus (status=$status). Tidak perlu Reset Kunci Pairing bila gagal sebelum terhubung. Coba matikan-nyalakan Bluetooth HP.",
                        "Connection lost (status=$status). No need to Reset Pairing Key if it failed before connecting. Try toggling phone Bluetooth."
                    )
                }
                _state.update {
                    it.copy(
                        connectedAddress = null,
                        stage = if (status == 0) BlePairingStage.IDLE else BlePairingStage.FAILED,
                        statusNote = friendlyNote,
                        isUploading = false,
                        uploadStage = UploadStage.IDLE
                    )
                }
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            if (gatt !== this@HuaweiBleClient.gatt) return
            mtuFallbackJob?.cancel()
            mtuFallbackJob = null
            val effectiveMtu = if (status == BluetoothGatt.GATT_SUCCESS && mtu >= 23) mtu else 23
            log(
                t(
                    "MTU dinegosiasikan: $mtu byte (status=$status, dipakai=$effectiveMtu byte)",
                    "MTU negotiated: $mtu bytes (status=$status, effective=$effectiveMtu bytes)"
                )
            )
            if (isGatedSession && status != BluetoothGatt.GATT_SUCCESS) {
                log(
                    t(
                        "Status MTU tidak sukses (status=$status) — MTU dianggap 23 byte, payload write dibatasi 20 byte.",
                        "MTU status was not successful (status=$status) — treating MTU as 23 bytes, write payload capped at 20 bytes."
                    ),
                    isError = true
                )
            }
            _state.update { it.copy(mtuNegotiated = effectiveMtu) }
            startServiceDiscovery(gatt, "onMtuChanged")
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== this@HuaweiBleClient.gatt || channelOpen) return
            discoveryTimeoutJob?.cancel()
            discoveryTimeoutJob = null
            if (status != BluetoothGatt.GATT_SUCCESS) {
                val msg = t(
                    "Gagal membaca layanan jam (GATT status=$status). Tidak perlu Reset Kunci Pairing. Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, lalu coba lagi.",
                    "Failed to discover watch services (GATT status=$status). No need to Reset Pairing Key. Force Stop Huawei Health, toggle Bluetooth off and on, then try again."
                )
                failGattStage("Pencarian layanan GATT gagal (status=$status).", msg)
                return
            }
            val huaweiSvc = gatt.getService(HuaweiBleUUIDs.SERVICE)
            val honorSvc = gatt.getService(HuaweiBleUUIDs.HONOR_SERVICE)
            val svc = huaweiSvc ?: honorSvc
            if (svc == null) {
                val svcList = try {
                    gatt.services.joinToString(",") { it.uuid.toString().take(8) }
                } catch (_: Exception) { "?" }
                if (serviceRefreshTried.compareAndSet(false, true)) {
                    val refreshed = refreshGattCache(gatt)
                    log(
                        "Layanan FE86 tidak ditemukan (ada: [$svcList]). Refresh cache=$refreshed, mencoba discoverServices ulang...",
                        isError = true
                    )
                    discoveryStarted.set(false)
                    startServiceDiscovery(gatt, "missing-fe86-refresh")
                    return
                }
                val msg = t(
                    "Layanan jam Huawei/Honor (FE86) tidak tersedia (ditemukan: [$svcList]). Pastikan Huawei Health sudah di-Paksa Berhenti lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "Huawei/Honor watch service (FE86) is unavailable (found: [$svcList]). Make sure Huawei Health is Force Stopped, then try again. No need to Reset Pairing Key."
                )
                failGattStage("Layanan FE86/Honor tidak ditemukan setelah refresh ([$svcList]).", msg)
                return
            }
            val isHonor = svc.uuid == HuaweiBleUUIDs.HONOR_SERVICE
            writeChar = svc.getCharacteristic(if (isHonor) HuaweiBleUUIDs.HONOR_WRITE else HuaweiBleUUIDs.WRITE)
            notifyChar = svc.getCharacteristic(if (isHonor) HuaweiBleUUIDs.HONOR_NOTIFY else HuaweiBleUUIDs.NOTIFY)
            val notify = notifyChar
            if (writeChar == null || notify == null) {
                val msg = t(
                    "Karakteristik write/notify FE01/FE02 tidak lengkap. Matikan-nyalakan Bluetooth HP lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "Write/notify characteristics FE01/FE02 are incomplete. Toggle phone Bluetooth off and on, then try again. No need to Reset Pairing Key."
                )
                failGattStage("Karakteristik write/notify tidak lengkap.", msg)
                return
            }
            val notifyEnabled = try {
                gatt.setCharacteristicNotification(notify, true)
            } catch (_: Exception) {
                false
            }
            if (!notifyEnabled) {
                log(
                    t(
                        "Peringatan: setCharacteristicNotification(FE02) mengembalikan false.",
                        "Warning: setCharacteristicNotification(FE02) returned false."
                    ),
                    isError = true
                )
            }
            val cccd = notify.getDescriptor(HuaweiBleUUIDs.CCCD)
            if (cccd != null) {
                scope.launch {
                    // Jeda singkat 200ms agar stack OEM (Honor/EMUI/MIUI) stabil sebelum menulis CCCD.
                    delay(200L)
                    if (gatt === this@HuaweiBleClient.gatt && !channelOpen) {
                        writeCccdDescriptor(gatt, cccd)
                    }
                }
            } else {
                onChannelReady()
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (gatt !== this@HuaweiBleClient.gatt) return
            cccdTimeoutJob?.cancel()
            cccdTimeoutJob = null
            if (descriptor.uuid == HuaweiBleUUIDs.CCCD && status == BluetoothGatt.GATT_SUCCESS) {
                onChannelReady()
            } else {
                val hint = when (status) {
                    5, 15 -> t(" (izin/enkripsi GATT kurang)", " (insufficient GATT auth/encryption)")
                    133 -> t(" (stack Bluetooth sibuk/error 133)", " (Bluetooth stack busy/error 133)")
                    else -> ""
                }
                val msg = t(
                    "Gagal mengaktifkan notifikasi FE02 (status=$status$hint). Paksa Berhenti Huawei Health, matikan-nyalakan Bluetooth HP, lalu coba lagi. Tidak perlu Reset Kunci Pairing.",
                    "Failed to enable FE02 notifications (status=$status$hint). Force Stop Huawei Health, toggle Bluetooth off and on, then try again. No need to Reset Pairing Key."
                )
                failGattStage("Gagal mengaktifkan notifikasi FE02 (status=$status$hint)", msg)
            }
        }

        override fun onCharacteristicWrite(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (gatt !== this@HuaweiBleClient.gatt) return
            writeTimeoutJob?.cancel()
            writeTimeoutJob = null
            writeGate.release()
            if (isGatedSession) {
                log("TX BLE selesai: ${currentWriteSize}B status=$status")
            }
            if (status != BluetoothGatt.GATT_SUCCESS) {
                log("Write FE01 error status=$status", isError = true)
            }
            drainWriteQueue()
        }

        @Deprecated("Legacy API < 33")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (gatt !== this@HuaweiBleClient.gatt) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            handleIncomingBytes(value, characteristic.uuid.toString().take(8))
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (gatt !== this@HuaweiBleClient.gatt) return
            handleIncomingBytes(value, characteristic.uuid.toString().take(8))
        }
    }

    private fun onChannelReady() {
        val linkLabel = if (isUsingRfcomm) "Classic RFCOMM" else "BLE GATT"
        log(t("Kanal $linkLabel siap!", "$linkLabel channel ready!"))
        _state.update {
            it.copy(
                stage = BlePairingStage.CHANNEL_READY,
                statusNote = t(
                    "Kanal $linkLabel terbuka! Tekan 'Pair Sekarang'.",
                    "$linkLabel channel open! Tap 'Pair Now'."
                )
            )
        }
        channelOpen = true
        val addr = _state.value.connectedAddress
        if (addr != null && userWantConnected) {
            // Satu ketukan Hubungkan = connect + pairing sampai selesai,
            // seperti WatchShutter; tidak ada ketukan Pair kedua.
            if (secureStore.getString(SecureStore.authTokenKey(addr), null) != null) {
                log(
                    t(
                        "Token pairing tersimpan ditemukan — reconnect otomatis...",
                        "Saved pairing token found — reconnecting automatically..."
                    )
                )
            }
            startPairing()
        }
    }

    private fun enqueueWrite(frame: ByteArray) {
        enqueueWriteBatch(listOf(frame))
    }

    private fun enqueueWriteBatch(frames: List<ByteArray>, interChunkDelayMs: Long = 0L) {
        if (frames.isEmpty()) return
        if (isUsingRfcomm) {
            val socket = rfcommSocket ?: return
            if (!socket.isConnected) return
            rfcommWriteExecutor.execute {
                if (!isUsingRfcomm || rfcommSocket !== socket || !socket.isConnected) return@execute
                try {
                    val out = socket.outputStream
                    for (frame in frames) {
                        if (isGatedSession) log("TX RFCOMM: ${frame.size}B")
                        out.write(frame)
                        out.flush()
                        if (interChunkDelayMs > 0L) {
                            Thread.sleep(interChunkDelayMs)
                        }
                    }
                } catch (e: Exception) {
                    if (isUsingRfcomm && rfcommSocket === socket) {
                        log(t("Gagal menulis RFCOMM: ${e.message}", "Failed to write RFCOMM: ${e.message}"), isError = true)
                    }
                }
            }
            return
        }
        val maxChunk = maxBleAttributePayload()
        for (frame in frames) {
            if (frame.size <= maxChunk) {
                writeQueue.add(frame)
            } else {
                var offset = 0
                while (offset < frame.size) {
                    val end = minOf(offset + maxChunk, frame.size)
                    writeQueue.add(frame.copyOfRange(offset, end))
                    offset = end
                }
            }
        }
        drainWriteQueue()
    }

    private fun drainWriteQueue() {
        val g = gatt ?: return
        val wc = writeChar ?: return
        if (!writeGate.tryAcquire()) return
        val next = writeQueue.poll()
        if (next == null) {
            writeGate.release()
            return
        }
        currentWriteSize = next.size
        val writeType = if (wc.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        if (isGatedSession) {
            log("TX BLE mulai: ${next.size}B writeType=$writeType mtu=${_state.value.mtuNegotiated}")
        }
        // Exception apa pun dari stack melepas gerbang (dulu hanya
        // IllegalArgumentException yang ditangkap; exception lain
        // mengunci antrean diam-diam). Jalur sukses tidak berubah.
        val started = writeGate.runStartAttempt(onError = { e ->
            log(
                t(
                    "Frame BLE ditolak stack Android (${next.size}B, MTU=${_state.value.mtuNegotiated}): ${e.message}",
                    "BLE frame rejected by Android stack (${next.size}B, MTU=${_state.value.mtuNegotiated}): ${e.message}"
                ),
                isError = true
            )
        }) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(wc, next, writeType) == android.bluetooth.BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                wc.value = next
                wc.writeType = writeType
                @Suppress("DEPRECATION")
                g.writeCharacteristic(wc)
            }
        }
        if (!started) {
            log(
                t("Gagal mengirim frame BLE (${next.size}B)", "Failed to send BLE frame (${next.size}B)"),
                isError = true
            )
            drainWriteQueue()
            return
        }
        writeTimeoutJob?.cancel()
        writeTimeoutJob = scope.launch {
            delay(10_000L)
            if (g === this@HuaweiBleClient.gatt && writeGate.releaseIfBusy()) {
                log(
                    t(
                        "Timeout 10 dtk menunggu onCharacteristicWrite (${next.size}B) — melepas antrean tulis.",
                        "10s timeout waiting for onCharacteristicWrite (${next.size}B) — releasing write queue."
                    ),
                    isError = true
                )
                drainWriteQueue()
            }
        }
    }

    private fun maxBleAttributePayload(): Int =
        if (isGatedSession) {
            GatedConnectionPolicy.blePayloadLimit(linkInfo?.mtu, _state.value.mtuNegotiated)
        } else {
            minOf((_state.value.mtuNegotiated - 3).coerceAtLeast(20), 512)
        }

    private fun effectiveSliceSize(): Int {
        // Reserve 8 bytes for 0x5A framing/CRC so each BLE write stays <= max attribute length.
        val maxFramedPayload = (maxBleAttributePayload() - 8).coerceAtLeast(20)
        return minOf(linkInfo?.sliceSize ?: 0xF4, maxFramedPayload)
    }

    private fun encryptRaw(bytes: ByteArray): ByteArray {
        val key = sessionKey ?: throw IllegalStateException(
            t("Belum terenkripsi (sessionKey kosong)", "Not encrypted yet (sessionKey is empty)")
        )
        val link = linkInfo ?: throw IllegalStateException(
            t("LinkInfo belum tersedia", "LinkInfo is not available yet")
        )
        val iv: ByteArray = synchronized(liteCounterLock) {
            val currentCounter = liteCounter
            if (currentCounter != null) {
                val (nextIv, updated) = HiChainLiteHelper.nextIv(currentCounter)
                liteCounter = updated
                nextIv
            } else {
                HuaweiCrypto.randomBytes(16)
            }
        }
        val cipher = if (link.usesGcm) {
            HuaweiCrypto.aesGcmEncrypt(bytes, key, iv)
        } else {
            HuaweiCrypto.aesCbcEncrypt(bytes, key, iv)
        }
        return HuaweiTLV().withByte(0x7C, 0x01).with(0x7D, iv).with(0x7E, cipher).serialize()
    }

    private fun sendPacket(serviceId: Int, commandId: Int, tlv: HuaweiTLV, encrypted: Boolean = true, sliced: Boolean = false) {
        val body = if (encrypted) encryptRaw(tlv.serialize()) else tlv.serialize()
        val frames = if (sliced) {
            HuaweiPacket.serializeSliced(serviceId, commandId, body, effectiveSliceSize())
        } else {
            listOf(HuaweiPacket.serialize(serviceId, commandId, body))
        }
        frames.forEach(::enqueueWrite)
    }

    private suspend fun requestPacket(
        serviceId: Int,
        commandId: Int,
        tlv: HuaweiTLV,
        encrypted: Boolean = true,
        sliced: Boolean = false,
        // Default lama 10 dtk terlalu pendek untuk Band BLE yang lambat
        // bangun / menunggu konfirmasi; tahap pairing memberi nilai
        // eksplisitnya sendiri, tahap lain yang eksplisit tidak berubah.
        timeoutMs: Long = 15_000L,
        stageLabel: String = "",
        accept: ((HuaweiPacket) -> Boolean)? = null,
        lastIntermediate: (() -> String?)? = null
    ): HuaweiPacket {
        val effectiveStageLabel = stageLabel.ifEmpty {
            t(
                "permintaan 0x%02X/0x%02X".format(serviceId, commandId),
                "request 0x%02X/0x%02X".format(serviceId, commandId)
            )
        }
        val deferred = CompletableDeferred<HuaweiPacket>()
        val waiter = PendingWaiter(serviceId, commandId, deferred, accept)
        waiters.add(waiter)
        return try {
            sendPacket(serviceId, commandId, tlv, encrypted, sliced)
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            if (!currentCoroutineContext().isActive) throw e
            throw IllegalStateException(
                PairingDiagnostics.timeout(
                    effectiveStageLabel, timeoutMs, lastIntermediate?.invoke(), uiLanguageCode
                )
            )
        } finally {
            waiters.remove(waiter)
        }
    }

    private fun handleIncomingBytes(raw: ByteArray, sourceUuid: String = "RFCOMM") {
        if (isGatedSession) {
            val head = raw.take(2).joinToString("") { "%02X".format(it) }
            log("RX $sourceUuid: ${raw.size}B awal=0x$head")
            if (!isUsingRfcomm && GatedConnectionPolicy.isHealthGroupTail(raw)) {
                // Kepala frame op=1 dibuang stack Android (>512B);
                // mengulang op=1 lewat BLE menghasilkan ekor yang sama.
                gatedHealthGroupTailSeen = true
                val msg = t(
                    "Balasan pairing pertama (HiChain op=1) terpotong batas notifikasi BLE Android: kepala frame dibuang sistem, hanya ekor ${raw.size}B yang tiba. Pairing pertama model ini harus lewat Bluetooth Classic. " +
                        gatedUnpairInstruction(),
                    "The first-pairing reply (HiChain op=1) was cut by the Android BLE notification limit: the system discarded the frame head and only a ${raw.size}B tail arrived. First pairing for this model must use Bluetooth Classic. " +
                        gatedUnpairInstruction()
                )
                log(msg, isError = true)
                cancelPendingOperations(msg)
                return
            }
        }
        for (res in parser.feed(raw)) {
            res.onSuccess { pkt -> onPacketReceived(pkt) }
                .onFailure { err -> log("Packet error: ${err.message}", isError = true) }
        }
    }

    private fun onPacketReceived(rawPacket: HuaweiPacket) {
        var packet = rawPacket
        if (packet.isEncrypted) {
            val tlv = packet.tlv
            val key = sessionKey
            val link = linkInfo
            val iv = tlv?.value(0x7D)
            val cipher = tlv?.value(0x7E)
            if (key != null && link != null && iv != null && cipher != null) {
                try {
                    val plain = if (link.usesGcm) {
                        HuaweiCrypto.aesGcmDecrypt(cipher, key, iv)
                    } else {
                        HuaweiCrypto.aesCbcDecrypt(cipher, key, iv)
                    }
                    packet = HuaweiPacket(packet.serviceId, packet.commandId, plain)
                } catch (e: Exception) {
                    log(
                        t(
                            "Gagal mendekripsi paket 0x${packet.serviceId.toString(16)}/0x${packet.commandId.toString(16)}: ${e.message}",
                            "Failed to decrypt packet 0x${packet.serviceId.toString(16)}/0x${packet.commandId.toString(16)}: ${e.message}"
                        ),
                        isError = true
                    )
                    return
                }
            }
        }

        val matching = waiters.firstOrNull { it.serviceId == packet.serviceId && it.commandId == packet.commandId }
        if (matching != null) {
            val accepted = try {
                matching.accept?.invoke(packet) ?: true
            } catch (_: Exception) {
                // Predikat yang gagal menilai tidak boleh menelan paket;
                // serahkan ke pemanggil agar error aslinya yang muncul.
                true
            }
            if (!accepted) return // paket perantara/basi; waiter tetap menunggu
            waiters.remove(matching)
            matching.deferred.complete(packet)
            return
        }

        handleUnsolicited(packet)
    }

    private fun handleUnsolicited(packet: HuaweiPacket) {
        if (!isPaired) return
        val tlv = packet.tlv ?: return
        when {
            packet.serviceId == FileUploadProtocol.SERVICE_ID -> handleUploadCommand(packet.commandId, tlv)
            packet.serviceId == WatchFaceProtocol.SERVICE_ID && packet.commandId == WatchFaceProtocol.CMD_CONFIRM -> {
                val report = WatchFaceProtocol.parseConfirm(tlv) ?: return
                sendPacket(
                    WatchFaceProtocol.SERVICE_ID,
                    WatchFaceProtocol.CMD_CONFIRM,
                    WatchFaceProtocol.confirmReply(report.fileName)
                )
                log(
                    t(
                        "Jam mengonfirmasi watchface ${report.fileName} (tipe ${report.reportType}). ACK terkirim.",
                        "Watch confirmed watchface ${report.fileName} (type ${report.reportType}). ACK sent."
                    )
                )
                confirmDeferred?.complete(report)
            }
        }
    }

    // ---- Pairing Flow (HiChain + HiChain Lite) ----

    fun startPairing() {
        val address = _state.value.connectedAddress ?: return
        if (pairingJob?.isActive == true) return
        pairingJob = scope.launch {
            try {
                isPaired = false
                sessionKey = null
                liteCounter = null
                _state.update {
                    it.copy(
                        stage = BlePairingStage.NEGOTIATING,
                        statusNote = t(
                            "Meminta parameter link 0x01/0x01...",
                            "Requesting link parameters 0x01/0x01..."
                        )
                    )
                }

                // LinkParams adalah permintaan pertama setelah kanal siap;
                // Band yang baru bangun / masih dipegang Huawei Health bisa
                // melewatkan permintaan pertama. Satu retry terbatas dengan
                // tahap yang jelas, bukan menggantung tanpa nama tahap.
                val linkResp = try {
                    requestPacket(
                        LinkParams.SERVICE_ID, LinkParams.COMMAND_ID, LinkParams.request(),
                        encrypted = false, timeoutMs = 8_000L,
                        stageLabel = t(
                            "LinkParams (parameter link 0x01/0x01)",
                            "LinkParams (link parameters 0x01/0x01)"
                        )
                    )
                } catch (e: IllegalStateException) {
                    if (e.message?.startsWith("Timeout") != true) throw e
                    log(
                        t(
                            "LinkParams belum dibalas dalam 8 dtk — mencoba sekali lagi. Pastikan Huawei Health sudah di-Paksa Berhenti (jangan unpair) dan layar band menyala.",
                            "LinkParams was not answered within 8s — trying once more. Make sure Huawei Health has been Force Stopped (do not unpair) and the band screen is awake."
                        ),
                        isError = true
                    )
                    delay(600)
                    requestPacket(
                        LinkParams.SERVICE_ID, LinkParams.COMMAND_ID, LinkParams.request(),
                        encrypted = false, timeoutMs = 10_000L,
                        stageLabel = t(
                            "LinkParams percobaan ke-2 (parameter link 0x01/0x01)",
                            "LinkParams attempt 2 (link parameters 0x01/0x01)"
                        )
                    )
                }
                val linkTlv = linkResp.tlv ?: error(t("LinkParams TLV kosong", "LinkParams TLV is empty"))
                val link = LinkInfo.parse(linkTlv)
                linkInfo = link
                val protoLabel = "Auth v${link.authVersion} • ${if (link.usesGcm) "AES-GCM" else "AES-CBC"} • Slice ${link.sliceSize}B"
                _state.update { it.copy(protocolLabel = protoLabel) }
                // Diagnostik teredaksi untuk membedakan Band/GT pada log
                // berikutnya: hanya parameter protokol, tanpa ID/kunci.
                log(
                    "LinkParams OK: $protoLabel • deviceSupportType=${link.deviceSupportType} " +
                        "authAlgo=${link.authAlgo} encryptMethod=${link.encryptMethod} " +
                        "bondState=${link.bondState} protocolVersion=${link.protocolVersion} " +
                        "mtuLink=${link.mtu} mtuGatt=${_state.value.mtuNegotiated} " +
                        "serverNonce=${link.serverNonce.size}B tlv=[${linkTlv}]"
                )

                val deviceId = getOrCreateDeviceId(address)
                val authMode = if (link.deviceSupportType == 4) 0x04 else 0x02
                // Negosiasi ini dapat memunculkan konfirmasi di jam/band,
                // jadi beri waktu manusia (25 dtk), bukan 12 dtk lama.
                // Tanpa retry otomatis: mengulang bisa memunculkan prompt ganda.
                val negResp = requestPacket(
                    0x01,
                    SecurityNegotiationHelper.COMMAND_ID,
                    SecurityNegotiationHelper.request(authMode, deviceId, Build.MODEL ?: "Android", link.encryptMethod),
                    encrypted = false,
                    timeoutMs = 25_000L,
                    stageLabel = t(
                        "SecurityNegotiation (negosiasi keamanan 0x01/0x33; konfirmasi di jam/band bila muncul)",
                        "SecurityNegotiation (security negotiation 0x01/0x33; confirm on the watch/band if prompted)"
                    )
                )
                val negTlv = negResp.tlv ?: error(
                    t("SecurityNegotiation TLV kosong", "SecurityNegotiation TLV is empty")
                )
                val authType = SecurityNegotiationHelper.authType(negTlv)
                val route = SecurityNegotiationHelper.authRoute(link, authType)
                log(
                    "SecurityNegotiation authMode=$authMode authType=0x${authType.toString(16).uppercase()} " +
                        "route=$route tlv=[${negTlv}]"
                )

                when (route) {
                    SecurityNegotiationHelper.AuthRoute.LITE -> pairHiChainLite(address, link, deviceId)
                    // authType 0x5/0x6 (Band 10) adalah HiChain ISO/HiChain3,
                    // bukan Lite — lihat SecurityNegotiationHelper.isHiChainIso.
                    SecurityNegotiationHelper.AuthRoute.ISO -> pairHiChainIso(address, link, deviceId)
                    SecurityNegotiationHelper.AuthRoute.UNSUPPORTED -> error(
                        t(
                            "Metode autentikasi jam/band ini belum didukung HuaFace " +
                                "(authType=0x${authType.toString(16).uppercase()}, deviceSupportType=${link.deviceSupportType}, " +
                                "authVersion=${link.authVersion}, encryptMethod=${link.encryptMethod}). " +
                                "Kirim log diagnostik ini ke pengembang. ",
                            "This watch/band authentication method is not supported by HuaFace yet " +
                                "(authType=0x${authType.toString(16).uppercase()}, deviceSupportType=${link.deviceSupportType}, " +
                                "authVersion=${link.authVersion}, encryptMethod=${link.encryptMethod}). " +
                                "Send this diagnostic log to the developer. "
                        ) + PairingDiagnostics.checklist(uiLanguageCode)
                    )
                }

                isPaired = true
                if (_state.value.sendSetupAfterPairing) {
                    _state.update {
                        it.copy(
                            stage = BlePairingStage.FINISHING_SETUP,
                            statusNote = t(
                                "Mengirim waktu & akun Huawei...",
                                "Sending time & Huawei account..."
                            )
                        )
                    }
                    sendPostPairingSetup()
                }

                _state.update {
                    it.copy(
                        rebindConfirmationRequired = false,
                        rebindReason = null,
                        stage = BlePairingStage.PAIRED,
                        statusNote = t(
                            "Terhubung & terenkripsi! Siap membaca daftar & mengirim .hwt langsung.",
                            "Connected & encrypted! Ready to read the list & send .hwt files directly."
                        )
                    )
                }
                prefs.edit()
                    .putString("last_device_address", address)
                    .putString("last_device_name", _state.value.connectedName ?: address)
                    .apply()
                _state.update {
                    it.copy(
                        lastDeviceAddress = address,
                        lastDeviceName = _state.value.connectedName ?: address
                    )
                }
                refreshWatchInfo()
            } catch (e: Exception) {
                if (recoverPairingFailure(address, e)) return@launch
                val detail = e.message ?: e.javaClass.simpleName
                val human = when {
                    detail.contains("Paksa Berhenti") || detail.contains("Force Stop") -> detail
                    isGatedSession -> "$detail ${gatedUnpairInstruction()}"
                    else -> "$detail ${PairingDiagnostics.checklist(uiLanguageCode)}"
                }
                log(t("Pairing gagal: $human", "Pairing failed: $human"), isError = true)
                _state.update {
                    it.copy(
                        stage = BlePairingStage.FAILED,
                        statusNote = t("Pairing gagal: $human", "Pairing failed: $human")
                    )
                }
            }
        }
    }


    /**
     * Pemulihan otomatis satu sesi Hubungkan. Mengembalikan true bila
     * langkah berikutnya sudah dijadwalkan (status UI ringkas, tanpa
     * dinding checklist); false berarti benar-benar menyerah dan
     * pemanggil menampilkan checklist + dialog rebind jalan terakhir.
     */
    private suspend fun recoverPairingFailure(address: String, e: Exception): Boolean {
        // Ekor health_group: op=1 BLE tidak boleh diulang dan kunci
        // tidak boleh dihapus; pesan unpair/Classic sudah ditampilkan.
        if (isGatedSession && gatedHealthGroupTailSeen) return false
        if (!userWantConnected || _state.value.rebindConfirmationRequired) return false
        val device = lastConnectDevice ?: return false
        if (lastAttemptUsedSavedKey) savedKeyAttempts++
        val failure = ReconnectRecoveryPolicy.classify(
            e.message, e is HiChainRejectedKeyException
        )
        val action = ReconnectRecoveryPolicy.decide(
            failure = failure,
            usedSavedKey = lastAttemptUsedSavedKey,
            savedKeyAttempts = savedKeyAttempts,
            freshPairingTried = freshPairingTried,
            channelReconnects = channelReconnects
        )
        log(
            t(
                "Pemulihan otomatis: kegagalan=$failure tindakan=$action (percobaan kunci tersimpan=$savedKeyAttempts, reconnect kanal=$channelReconnects).",
                "Automatic recovery: failure=$failure action=$action (saved-key attempts=$savedKeyAttempts, channel reconnects=$channelReconnects)."
            ),
            isError = true
        )
        // Model gerbang: gagal transport (timeout/putus) tidak pernah
        // menghapus kunci pairing. Pairing segar hanya bila kunci
        // terbukti ditolak jam.
        if (isGatedSession &&
            action == ReconnectRecoveryPolicy.Action.FRESH_PAIRING &&
            failure != ReconnectRecoveryPolicy.Failure.KEY_REJECTED
        ) {
            log(
                t(
                    "Kunci pairing dipertahankan: kegagalan ini soal transport, bukan kunci ditolak.",
                    "Pairing key kept: this failure is about transport, not a rejected key."
                ),
                isError = true
            )
            return false
        }
        when (action) {
            ReconnectRecoveryPolicy.Action.GIVE_UP -> {
                // Pairing segar pun gagal: dialog rebind jalan terakhir.
                if (freshPairingTried && !lastAttemptUsedSavedKey) {
                    markRebindRequired(address, e.message ?: failure.name)
                }
                return false
            }
            ReconnectRecoveryPolicy.Action.FRESH_PAIRING -> {
                // Kunci basi dibuang, identitas dipertahankan (pola
                // WatchShutter), pairing segar tanpa dialog menakutkan.
                forgetPairingKey(address, rotateIdentity = false)
                _state.update {
                    it.copy(
                        stage = BlePairingStage.CONNECTING,
                        statusNote = t(
                            "Kunci lama tidak diterima — pairing ulang otomatis, konfirmasi di jam bila diminta...",
                            "Old key not accepted — re-pairing automatically, confirm on the watch if prompted..."
                        )
                    )
                }
                channelReconnects++
                delay(ReconnectRecoveryPolicy.RECONNECT_DELAY_MS)
                connect(device, isRetry = true)
                return true
            }
            ReconnectRecoveryPolicy.Action.RETRY_SAVED_KEY_ON_NEW_CHANNEL,
            ReconnectRecoveryPolicy.Action.RECONNECT_CHANNEL -> {
                channelReconnects++
                _state.update {
                    it.copy(
                        stage = BlePairingStage.CONNECTING,
                        statusNote = t(
                            "Belum tersambung — mencoba lagi otomatis...",
                            "Not connected yet — retrying automatically..."
                        )
                    )
                }
                delay(ReconnectRecoveryPolicy.RECONNECT_DELAY_MS)
                connect(device, isRetry = true)
                return true
            }
        }
    }

    private fun markRebindRequired(address: String, cause: String) {
        log(t("Rebind diperlukan untuk $address: $cause", "Rebind required for $address: $cause"), isError = true)
        _state.update {
            it.copy(
                rebindConfirmationRequired = true,
                rebindReason = t(
                    PairingIdentityPolicy.REBIND_REASON,
                    PairingIdentityPolicy.REBIND_REASON_EN
                )
            )
        }
    }

    private suspend fun pairHiChainIso(address: String, link: LinkInfo, deviceId: ByteArray) {
        var authToken = secureStore.getString(SecureStore.authTokenKey(address), null)?.hexToBytesOrNull()
        if (isGatedSession && !isUsingRfcomm && authToken == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            // Balasan op=1 ±835B dibuang sebagian oleh stack Android
            // 14+ di BLE; jangan mulai PIN/op=1 di jalur ini.
            gatedHealthGroupTailSeen = true
            error(
                t(
                    "Pairing pertama model ini tidak bisa lewat BLE di Android 14+ (balasan HiChain op=1 terpotong batas notifikasi). Hubungkan lewat Bluetooth Classic. ",
                    "First pairing for this model cannot use BLE on Android 14+ (the HiChain op=1 reply is cut by the notification limit). Connect via Bluetooth Classic. "
                ) + gatedUnpairInstruction()
            )
        }
        val usedSavedToken = authToken != null
        lastAttemptUsedSavedKey = usedSavedToken
        if (authToken == null) {
            freshPairingTried = true
            _state.update {
                it.copy(
                    stage = BlePairingStage.PIN_PROCESSING,
                    statusNote = t(
                        "Konfirmasi pairing / PIN di layar jam/band Anda (maks 60 detik)...",
                        "Confirm the pairing / PIN on your watch/band screen (within 60 seconds)..."
                    )
                )
            }
            val pinResp = requestPacket(
                0x01, PinCodeHelper.COMMAND_ID, HuaweiTLV().with(0x01),
                encrypted = false, timeoutMs = 60_000L,
                stageLabel = t(
                    "PIN pairing (0x01/0x2C; konfirmasi di jam/band)",
                    "Pairing PIN (0x01/0x2C; confirm on the watch/band)"
                )
            )
            val pinTlv = pinResp.tlv ?: error(t("PIN TLV kosong", "PIN TLV is empty"))
            val pin = PinCodeHelper.decryptPin(pinTlv, link, uiLanguageCode)
            log(
                t(
                    "PIN didekripsi (${pin.size} byte). Memulai HiChain op=1...",
                    "PIN decrypted (${pin.size} bytes). Starting HiChain op=1..."
                )
            )
            _state.update {
                it.copy(
                    stage = BlePairingStage.HICHAIN,
                    statusNote = t(
                        "HiChain ISO 4-tahap berjalan...",
                        "HiChain ISO 4-step handshake in progress..."
                    )
                )
            }
            val pinKey = HuaweiCrypto.sha256(pin.toHexCompact().toByteArray(StandardCharsets.UTF_8))
            authToken = runHiChainHandshake(operation = 1, key = pinKey, deviceId = deviceId)
            // Simpan authToken segera sesudah op=1, seperti WatchShutter:
            // bila op=2 sesudahnya gagal, pairing berikutnya cukup op=2
            // dan tidak mengulang PIN/op=1 dari nol.
            if (!secureStore.putString(SecureStore.authTokenKey(address), authToken!!.toHexCompact())) {
                log(
                    t(
                        "Token pairing tidak tersimpan terenkripsi (Keystore gagal); pairing berikutnya mungkin meminta PIN lagi.",
                        "Pairing token was not stored encrypted (Keystore failed); the next pairing may ask for a PIN again."
                    ),
                    isError = true
                )
            }
        } else {
            _state.update {
                it.copy(
                    stage = BlePairingStage.HICHAIN,
                    statusNote = t(
                        "Memakai kunci pairing tersimpan (HiChain op=2)...",
                        "Using the saved pairing key (HiChain op=2)..."
                    )
                )
            }
            log(
                t(
                    "Kunci pairing tersimpan ditemukan — melewati langkah PIN.",
                    "Saved pairing key found — skipping the PIN step."
                )
            )
        }

        // Kunci tersimpan ditolak/timeout ditangani pemulihan sesi:
        // retry kanal baru, lalu kunci basi dibuang + pairing segar
        // otomatis. Dialog rebind hanya jalan terakhir.
        val derivedSession = runHiChainHandshake(operation = 2, key = authToken, deviceId = deviceId)
        sessionKey = derivedSession
        if (!secureStore.putString(SecureStore.authTokenKey(address), authToken!!.toHexCompact())) {
            log(
                    t(
                        "Token pairing tidak tersimpan terenkripsi (Keystore gagal); pairing berikutnya mungkin meminta PIN lagi.",
                        "Pairing token was not stored encrypted (Keystore failed); the next pairing may ask for a PIN again."
                    ),
                    isError = true
                )
            _state.update { it.copy(credentialStorageEncrypted = secureStore.isEncryptionAvailable()) }
        }
        log(
            t(
                "HiChain selesai — kanal sekarang terenkripsi (${if (link.usesGcm) "AES-GCM" else "AES-CBC"})!",
                "HiChain complete — the channel is now encrypted (${if (link.usesGcm) "AES-GCM" else "AES-CBC"})!"
            )
        )
    }

    private suspend fun runHiChainHandshake(operation: Int, key: ByteArray, deviceId: ByteArray): ByteArray {
        val builder = HiChainMessageBuilder(operation, System.currentTimeMillis(), deviceId)
        val seed = HuaweiCrypto.randomBytes(32)
        val randSelf = HuaweiCrypto.randomBytes(16)

        /**
         * Kirim satu step dan tunggu balasan step yang diharapkan.
         * Paket 0x01/0x28 lain (perantara konfirmasi, duplikat/basi dari
         * percobaan sebelumnya, atau penanda selesai yang datang terlalu
         * awal) dicatat teredaksi lalu diabaikan — waiter tetap hidup
         * sampai deadline tahap. Error eksplisit jam (groupErrorMsg /
         * errorCode / result code) langsung diteruskan, tidak ditunggu.
         */
        suspend fun awaitStep(
            expectedStep: Int?,
            request: HuaweiTLV,
            timeoutMs: Long
        ): HiChainMessageBuilder.HiChainResponse {
            var lastIntermediate: String? = null
            val label = if (expectedStep == null) {
                t(
                    "HiChain op=$operation step akhir (menunggu penanda selesai)",
                    "HiChain op=$operation final step (waiting for the completion marker)"
                )
            } else {
                "HiChain op=$operation step $expectedStep"
            }
            val packet = requestPacket(
                0x01, HiChainMessageBuilder.COMMAND_ID, request,
                encrypted = false, sliced = true, timeoutMs = timeoutMs,
                stageLabel = label,
                accept = { pkt ->
                    val tlv = pkt.tlv
                    if (tlv == null) {
                        lastIntermediate = t(
                            "tlv=absen body=${pkt.body.size}B",
                            "tlv=absent body=${pkt.body.size}B"
                        )
                        log(
                            t(
                                "$label: paket perantara diabaikan ($lastIntermediate), tetap menunggu...",
                                "$label: intermediate packet ignored ($lastIntermediate), still waiting..."
                            )
                        )
                        false
                    } else {
                        // Parse di sini hanya untuk memilah; error eksplisit
                        // jam harus sampai ke pemanggil, jadi terima paketnya
                        // dan biarkan parseResponse di bawah melempar lagi.
                        val parsed = try {
                            HiChainMessageBuilder.parseResponse(tlv, uiLanguageCode)
                        } catch (_: Exception) {
                            null
                        }
                        when {
                            parsed == null -> true
                            expectedStep != null &&
                                parsed is HiChainMessageBuilder.HiChainResponse.Step &&
                                parsed.number == expectedStep -> true
                            expectedStep == null &&
                                parsed is HiChainMessageBuilder.HiChainResponse.Finished -> true
                            else -> {
                                lastIntermediate = parsed.diagnostic.describe(uiLanguageCode)
                                log(
                                    t(
                                        "$label: paket perantara/basi diabaikan ($lastIntermediate), " +
                                            "tetap menunggu step yang diharapkan...",
                                        "$label: intermediate/stale packet ignored ($lastIntermediate), " +
                                            "still waiting for the expected step..."
                                    ),
                                    isError = true
                                )
                                false
                            }
                        }
                    }
                },
                lastIntermediate = { lastIntermediate }
            )
            val tlv = packet.tlv ?: error(
                t(
                    "$label: balasan tanpa TLV (${packet.body.size}B).",
                    "$label: reply without TLV (${packet.body.size}B)."
                )
            )
            val parsed = HiChainMessageBuilder.parseResponse(tlv, uiLanguageCode)
            log("$label OK: ${parsed.diagnostic.describe(uiLanguageCode)}")
            return parsed
        }

        fun hexField(
            step: HiChainMessageBuilder.HiChainResponse.Step,
            field: String,
            stepNumber: Int
        ): ByteArray = step.payload.optString(field).hexToBytesOrNull()
            ?: throw IllegalStateException(
                PairingDiagnostics.unexpectedStep(
                    stepNumber, operation,
                    t(
                        "field $field absen/bukan hex; ${step.diagnostic.describe(uiLanguageCode)}",
                        "field $field missing/not hex; ${step.diagnostic.describe(uiLanguageCode)}"
                    ),
                    uiLanguageCode
                )
            )

        val r1 = awaitStep(
            expectedStep = 1,
            request = builder.stepOne(randSelf, seed),
            // op=1 dapat menunggu konfirmasi manusia di jam/band.
            timeoutMs = if (operation == 1) 60_000L else ReconnectRecoveryPolicy.OP2_STEP_TIMEOUT_MS
        )
        require(r1 is HiChainMessageBuilder.HiChainResponse.Step && r1.number == 1) {
            PairingDiagnostics.unexpectedStep(1, operation, r1.diagnostic.describe(uiLanguageCode), uiLanguageCode)
        }
        val randPeer = hexField(r1, "isoSalt", 1)
        val authIdPeer = hexField(r1, "peerAuthId", 1)
        val peerToken = hexField(r1, "token", 1)
        log(
            "HiChain op=$operation step 1: isoSalt=${randPeer.size}B " +
                "peerAuthId=${authIdPeer.size}B token=${peerToken.size}B"
        )

        val psk = HuaweiCrypto.hmacSha256(key, seed)
        val expectedPeerToken = HuaweiCrypto.hmacSha256(psk, randPeer + randSelf + deviceId + authIdPeer)
        if (!HuaweiCrypto.constantTimeEquals(expectedPeerToken, peerToken)) {
            if (operation == 1) error(
                t(
                    "Bukti PIN dari jam/band tidak cocok (token step 1 berbeda). " +
                        "Dugaan: PIN pairing berubah/kedaluwarsa atau pairing lama di jam/band masih mengikat aplikasi lain. ",
                    "PIN proof from the watch/band does not match (step 1 token differs). " +
                        "Possibly the pairing PIN changed/expired, or an old pairing on the watch/band is still bound to another app. "
                ) + PairingDiagnostics.checklist(uiLanguageCode)
            )
            throw HiChainRejectedKeyException(
                groupErrorCode = "token-mismatch",
                message = t(
                    "Kunci tersimpan tidak valid. Ketuk 'Reset Kunci Pairing Jam Ini' lalu Pair ulang.",
                    "Saved key is invalid. Tap 'Reset This Watch's Pairing Key', then pair again."
                )
            )
        }

        val selfToken = HuaweiCrypto.hmacSha256(psk, randSelf + randPeer + authIdPeer + deviceId)
        val r2 = awaitStep(2, builder.stepTwo(selfToken), timeoutMs = if (operation == 2) ReconnectRecoveryPolicy.OP2_STEP_TIMEOUT_MS else 15_000L)
        require(r2 is HiChainMessageBuilder.HiChainResponse.Step && r2.number == 2) {
            PairingDiagnostics.unexpectedStep(2, operation, r2.diagnostic.describe(uiLanguageCode), uiLanguageCode)
        }
        val mac = hexField(r2, "returnCodeMac", 2)
        val expectedMac = HuaweiCrypto.hmacSha256(psk, ByteArray(4))
        if (!HuaweiCrypto.constantTimeEquals(mac, expectedMac)) error(
            t(
                "returnCodeMac HiChain tidak cocok (mac=${mac.size}B; ${r2.diagnostic.describe(uiLanguageCode)}). ",
                "HiChain returnCodeMac does not match (mac=${mac.size}B; ${r2.diagnostic.describe(uiLanguageCode)}). "
            ) + PairingDiagnostics.checklist(uiLanguageCode)
        )

        val salt = randSelf + randPeer
        val isoKey = HuaweiCrypto.hkdfSha256(psk, salt, "hichain_iso_session_key".toByteArray(StandardCharsets.UTF_8), 32)

        var newAuthToken: ByteArray? = null
        if (operation == 1) {
            val nonce = HuaweiCrypto.randomBytes(12)
            val challenge = HuaweiCrypto.randomBytes(16)
            val encData = HuaweiCrypto.aesGcmEncrypt(challenge, isoKey, nonce, "hichain_iso_exchange".toByteArray(StandardCharsets.UTF_8))
            val r3 = awaitStep(3, builder.stepThree(nonce, encData), timeoutMs = 15_000L)
            require(r3 is HiChainMessageBuilder.HiChainResponse.Step && r3.number == 3) {
                PairingDiagnostics.unexpectedStep(3, operation, r3.diagnostic.describe(uiLanguageCode), uiLanguageCode)
            }
            val encAuthToken = hexField(r3, "encAuthToken", 3)
            val peerNonce = hexField(r3, "nonce", 3)
            newAuthToken = HuaweiCrypto.aesGcmDecrypt(encAuthToken, isoKey, peerNonce, challenge)
        }

        val nonce4 = HuaweiCrypto.randomBytes(12)
        val encResult = HuaweiCrypto.aesGcmEncrypt(ByteArray(4), isoKey, nonce4, "hichain_iso_result".toByteArray(StandardCharsets.UTF_8))
        val r4 = awaitStep(null, builder.stepFour(nonce4, encResult), timeoutMs = if (operation == 2) ReconnectRecoveryPolicy.OP2_FINAL_TIMEOUT_MS else 15_000L)
        require(r4 is HiChainMessageBuilder.HiChainResponse.Finished) {
            PairingDiagnostics.unexpectedStep(4, operation, r4.diagnostic.describe(uiLanguageCode), uiLanguageCode)
        }

        return newAuthToken ?: HuaweiCrypto.hkdfSha256(isoKey, salt, "hichain_return_key".toByteArray(StandardCharsets.UTF_8), 32)
    }

    private suspend fun pairHiChainLite(address: String, link: LinkInfo, deviceId: ByteArray) {
        if (link.serverNonce.size != 16) error(
            t("HiChain Lite: serverNonce tidak ditemukan", "HiChain Lite: serverNonce not found")
        )
        var pin = secureStore.getString(SecureStore.litePinKey(address), null)?.hexToBytesOrNull()
        if (pin == null) {
            _state.update {
                it.copy(
                    stage = BlePairingStage.PIN_PROCESSING,
                    statusNote = t(
                        "HiChain Lite (GT 2): konfirmasi di jam...",
                        "HiChain Lite (GT 2): confirm on the watch..."
                    )
                )
            }
            val pinResp = requestPacket(0x01, HiChainLiteHelper.PIN_COMMAND, HuaweiTLV().with(0x01), encrypted = false, timeoutMs = 60_000L, stageLabel = t("PIN HiChain Lite (konfirmasi di jam)", "HiChain Lite PIN (confirm on the watch)"))
            pin = PinCodeHelper.decryptPin(
                pinResp.tlv ?: error(t("PIN Lite kosong", "Lite PIN is empty")),
                link,
                uiLanguageCode
            )
        }
        val auth = HiChainLiteHelper.buildAuth(
            pin, link.serverNonce, HuaweiCrypto.randomBytes(16), link.authAlgo, uiLanguageCode
        )
        val authResp = requestPacket(0x01, HiChainLiteHelper.AUTH_COMMAND, auth.request, encrypted = false, timeoutMs = 60_000L, stageLabel = t("autentikasi HiChain Lite", "HiChain Lite authentication"))
        val actual = authResp.tlv?.value(0x01) ?: error(
            t("Lite auth response kosong", "Lite auth response is empty")
        )
        if (!HuaweiCrypto.constantTimeEquals(actual, auth.expectedResponse)) {
            error(t("Autentikasi HiChain Lite tidak cocok", "HiChain Lite auth mismatch"))
        }
        val (serial, mac) = HiChainLiteHelper.identity(deviceId)
        val params = requestPacket(0x01, HiChainLiteHelper.BOND_PARAMS_COMMAND, HiChainLiteHelper.bondParameters(serial, mac), encrypted = false, timeoutMs = 20_000L, stageLabel = t("parameter bond HiChain Lite", "HiChain Lite bond parameters"))
        val initialCounter = params.tlv?.int(0x09)?.toLong() ?: error(
            t("Lite bond counter kosong", "Lite bond counter is empty")
        )
        val (iv, nextCounter) = HiChainLiteHelper.nextIv(initialCounter)
        val secret = secureStore.getString(SecureStore.liteSecretKey(address), null)?.hexToBytesOrNull() ?: HuaweiCrypto.randomBytes(16)
        val pinStored = secureStore.putString(SecureStore.litePinKey(address), pin.toHexCompact())
        val secretStored = secureStore.putString(SecureStore.liteSecretKey(address), secret.toHexCompact())
        if (!pinStored || !secretStored) {
            log(
                t(
                    "Kunci pairing Lite tidak tersimpan terenkripsi (Keystore gagal); pairing berikutnya mungkin meminta konfirmasi lagi.",
                    "Lite pairing key was not stored encrypted (Keystore failed); the next pairing may ask for confirmation again."
                ),
                isError = true
            )
            _state.update { it.copy(credentialStorageEncrypted = secureStore.isEncryptionAvailable()) }
        }
        sessionKey = secret
        liteCounter = nextCounter
        requestPacket(0x01, HiChainLiteHelper.BOND_COMMAND, HiChainLiteHelper.bond(serial, secret, auth.wrappingKey, iv), encrypted = false, timeoutMs = 60_000L, stageLabel = t("bond HiChain Lite", "HiChain Lite bond"))
        log(t("HiChain Lite bonding selesai (Watch GT 2)!", "HiChain Lite bonding complete (Watch GT 2)!"))
    }

    private suspend fun sendPostPairingSetup() {
        val watchName = _state.value.connectedName ?: "Huawei Watch"
        // 1) TimeRequest (0x01/0x05)
        try {
            val tz = TimeZone.getDefault()
            val offsetSec = tz.getOffset(System.currentTimeMillis()) / 1000
            val hoursByte = if (offsetSec < 0) (-offsetSec / 3600 + 128) else (offsetSec / 3600)
            val minsByte = (kotlin.math.abs(offsetSec) / 60) % 60
            val timeTlv = HuaweiTLV()
                .withUInt32(0x01, (System.currentTimeMillis() / 1000L).toInt())
                .with(0x02, byteArrayOf(hoursByte.toByte(), minsByte.toByte()))
            requestPacket(
                PairingSetupBuilder.SERVICE_DEVICE_CONFIG,
                PairingSetupBuilder.CMD_TIME,
                timeTlv,
                sliced = true,
                timeoutMs = 5_000L
            )
            log(t("Setup 1/5: Waktu jam disinkronkan.", "Setup 1/5: Watch time synchronized."))
        } catch (e: Exception) {
            log(t("Setup waktu dilewati: ${e.message}", "Time setup skipped: ${e.message}"))
        }

        // 2) SupportedCommands (0x01/0x03)
        val supported = try {
            val resp = requestPacket(
                PairingSetupBuilder.SERVICE_DEVICE_CONFIG,
                PairingSetupBuilder.CMD_SUPPORTED_COMMANDS,
                PairingSetupBuilder.supportedCommandsRequest(),
                sliced = true,
                timeoutMs = 6_000L
            )
            resp.tlv?.let(PairingSetupBuilder::parseSupportedCommands).orEmpty()
        } catch (e: Exception) {
            log(t("SupportedCommands dilewati: ${e.message}", "SupportedCommands skipped: ${e.message}"))
            emptyMap()
        }

        fun hasCmd(svc: Int, cmd: Int): Boolean = supported[svc]?.contains(cmd) == true

        // 3) ExpandCapability (0x01/0x37)
        val expandCaps = if (hasCmd(PairingSetupBuilder.SERVICE_DEVICE_CONFIG, PairingSetupBuilder.CMD_EXPAND_CAPABILITY)) {
            try {
                val resp = requestPacket(
                    PairingSetupBuilder.SERVICE_DEVICE_CONFIG,
                    PairingSetupBuilder.CMD_EXPAND_CAPABILITY,
                    HuaweiTLV().with(0x01),
                    sliced = true,
                    timeoutMs = 5_000L
                )
                resp.tlv?.value(0x01) ?: ByteArray(0)
            } catch (_: Exception) {
                ByteArray(0)
            }
        } else {
            ByteArray(0)
        }

        val diffAccount = PairingSetupBuilder.hasCapability(expandCaps, PairingSetupBuilder.CAP_DIFF_ACCOUNT_PAIRING)
        val multiDevice = PairingSetupBuilder.hasCapability(expandCaps, PairingSetupBuilder.CAP_MULTI_DEVICE)

        // 4) SendExtendedAccountToDevice (0x1A/0x05) — only send when a valid Account ID is configured;
        // sending empty 0x00 on watches already bound to Huawei Health can trigger a reset prompt.
        if (hasCmd(PairingSetupBuilder.SERVICE_ACCOUNT, PairingSetupBuilder.CMD_EXTENDED_ACCOUNT)) {
            val normalizedAccountId = PairingSetupBuilder.normalizeAccountId(_state.value.huaweiAccountId)
            if (normalizedAccountId == null) {
                log(
                    t(
                        "Setup: Account ID kosong — melewati 0x1A/0x05 agar tidak memicu reset di jam.",
                        "Setup: Account ID is empty — skipping 0x1A/0x05 to avoid triggering a reset prompt on the watch."
                    )
                )
            } else {
                try {
                    val accTlv = PairingSetupBuilder.extendedAccountTlv(normalizedAccountId, diffAccount)
                    requestPacket(
                        PairingSetupBuilder.SERVICE_ACCOUNT,
                        PairingSetupBuilder.CMD_EXTENDED_ACCOUNT,
                        accTlv,
                        sliced = true,
                        timeoutMs = 6_000L
                    )
                    log(
                        t(
                            "Setup: Account ID dikirim (${normalizedAccountId.length} digit), diffAccount=$diffAccount",
                            "Setup: Account ID sent (${normalizedAccountId.length} digits), diffAccount=$diffAccount"
                        )
                    )
                } catch (e: Exception) {
                    log(t("Setup Account ID dilewati: ${e.message}", "Account ID setup skipped: ${e.message}"))
                }
            }
        }

        // 5) AcceptAgreements (0x01/0x30)
        if (hasCmd(PairingSetupBuilder.SERVICE_DEVICE_CONFIG, PairingSetupBuilder.CMD_ACCEPT_AGREEMENT)) {
            try {
                requestPacket(
                    PairingSetupBuilder.SERVICE_DEVICE_CONFIG,
                    PairingSetupBuilder.CMD_ACCEPT_AGREEMENT,
                    PairingSetupBuilder.acceptAgreementsTlv(System.currentTimeMillis()),
                    sliced = true,
                    timeoutMs = 6_000L
                )
                log(t("Setup: AcceptAgreements dikirim.", "Setup: AcceptAgreements sent."))
            } catch (e: Exception) {
                log(t("Setup Agreements dilewati: ${e.message}", "Agreements setup skipped: ${e.message}"))
            }
        }

        // 6) SetUpDeviceStatus (0x01/0x3E) — optional; some GT models apply it silently without replying
        if (multiDevice) {
            try {
                requestPacket(
                    PairingSetupBuilder.SERVICE_DEVICE_CONFIG,
                    PairingSetupBuilder.CMD_SETUP_DEVICE_STATUS,
                    PairingSetupBuilder.setUpDeviceStatusTlv(watchName),
                    sliced = true,
                    timeoutMs = 3_000L
                )
                log(t("Setup: SetUpDeviceStatus selesai.", "Setup: SetUpDeviceStatus complete."))
            } catch (_: Exception) {
                log(
                    t(
                        "Setup: SetUpDeviceStatus dikirim (tanpa balasan).",
                        "Setup: SetUpDeviceStatus sent (no reply)."
                    )
                )
            }
        }
    }

    // ---- Watch info & installed watchfaces (Service 0x27) ----

    fun refreshWatchInfo() {
        if (!isPaired) return
        scope.launch {
            try {
                val batResp = requestPacket(0x01, 0x08, HuaweiTLV().with(0x01), timeoutMs = 6_000L)
                val level = batResp.tlv?.int(0x01)
                _state.update { it.copy(batteryLevel = level) }
                if (level != null) log(t("Baterai jam: $level%", "Watch battery: $level%"))
            } catch (_: Exception) {
            }

            try {
                val tags = listOf(0x07, 0x0A, 0x11).fold(HuaweiTLV()) { acc, t -> acc.with(t) }
                val infoResp = requestPacket(0x01, 0x07, tags, timeoutMs = 6_000L)
                infoResp.tlv?.let { tlv ->
                    val fw = tlv.string(0x07)?.takeIf { it.isNotBlank() }
                    val model = tlv.string(0x0A)?.takeIf { it.isNotBlank() }
                        ?: tlv.string(0x11)?.takeIf { it.isNotBlank() }
                    val replaceHint = WatchFaceAdvice.prefersReplace(model ?: _state.value.connectedName, fw)
                    _state.update {
                        it.copy(
                            deviceModelName = model ?: it.deviceModelName,
                            firmwareVersion = fw ?: it.firmwareVersion,
                            prefersReplaceMode = replaceHint
                        )
                    }
                    if (model != null || fw != null) {
                        log(
                            t(
                                "Info perangkat: ${model ?: "?"} • FW ${fw ?: "?"}" +
                                    if (replaceHint) " (disarankan mode Timpa)" else "",
                                "Device info: ${model ?: "?"} • FW ${fw ?: "?"}" +
                                    if (replaceHint) " (Overwrite mode recommended)" else ""
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }

            try {
                val pResp = requestPacket(WatchFaceProtocol.SERVICE_ID, WatchFaceProtocol.CMD_PARAMS, WatchFaceProtocol.paramsRequest(), timeoutMs = 6_000L)
                val params = pResp.tlv?.let(WatchFaceProtocol::parseParams)
                if (params != null) {
                    _state.update { it.copy(watchParams = params) }
                    log(t("Parameter layar jam: ${params.resolution}", "Watch screen parameters: ${params.resolution}"))
                }
            } catch (e: Exception) {
                log(
                    t(
                        "Gagal membaca parameter watchface: ${e.message}",
                        "Failed to read watchface parameters: ${e.message}"
                    )
                )
            }

            fetchInstalledWatchFaces()
        }
    }

    private suspend fun fetchInstalledWatchFaces(): List<WatchFaceProtocol.InstalledWatchFace> {
        return try {
            val lResp = requestPacket(WatchFaceProtocol.SERVICE_ID, WatchFaceProtocol.CMD_LIST, WatchFaceProtocol.listRequest(), timeoutMs = 8_000L)
            val list = lResp.tlv?.let(WatchFaceProtocol::parseList).orEmpty()
            val names = try {
                if (list.isNotEmpty()) {
                    val nResp = requestPacket(WatchFaceProtocol.SERVICE_ID, WatchFaceProtocol.CMD_NAMES, WatchFaceProtocol.nameRequest(list), timeoutMs = 5_000L)
                    nResp.tlv?.let(WatchFaceProtocol::parseNames).orEmpty()
                } else emptyMap()
            } catch (_: Exception) {
                emptyMap()
            }
            val enriched = list.map { f -> f.copy(displayTitle = names[f.name]) }
            _state.update { it.copy(installedFaces = enriched) }
            log(
                t(
                    "Daftar watchface di jam: ${enriched.size} item.",
                    "Watchface list on watch: ${enriched.size} items."
                )
            )
            enriched
        } catch (e: Exception) {
            log(
                t(
                    "Gagal membaca daftar watchface di jam: ${e.message}",
                    "Failed to read the watchface list on the watch: ${e.message}"
                )
            )
            emptyList()
        }
    }

    fun activateWatchFaceOnWatch(face: WatchFaceProtocol.InstalledWatchFace) {
        if (!isPaired) return
        scope.launch {
            try {
                val resp = requestPacket(
                    WatchFaceProtocol.SERVICE_ID,
                    WatchFaceProtocol.CMD_OPERATION,
                    WatchFaceProtocol.operation(face.fileName, WatchFaceProtocol.OP_ACTIVATE),
                    timeoutMs = 8_000L
                )
                if (WatchFaceProtocol.operationSucceeded(resp.resultCode)) {
                    log(
                        t(
                            "Watchface '${face.displayTitle ?: face.name}' diaktifkan.",
                            "Watchface '${face.displayTitle ?: face.name}' activated."
                        )
                    )
                    fetchInstalledWatchFaces()
                } else {
                    log(
                        t(
                            "Gagal mengaktifkan watchface (kode ${resp.resultCode})",
                            "Failed to activate watchface (code ${resp.resultCode})"
                        ),
                        isError = true
                    )
                }
            } catch (e: Exception) {
                log(t("Error aktivasi: ${e.message}", "Activation error: ${e.message}"), isError = true)
            }
        }
    }

    fun deleteWatchFaceOnWatch(face: WatchFaceProtocol.InstalledWatchFace) {
        if (!isPaired) return
        scope.launch {
            try {
                val resp = requestPacket(
                    WatchFaceProtocol.SERVICE_ID,
                    WatchFaceProtocol.CMD_OPERATION,
                    WatchFaceProtocol.operation(face.fileName, WatchFaceProtocol.OP_DELETE),
                    timeoutMs = 8_000L
                )
                if (WatchFaceProtocol.operationSucceeded(resp.resultCode)) {
                    log(
                        t(
                            "Watchface '${face.displayTitle ?: face.name}' dihapus dari jam.",
                            "Watchface '${face.displayTitle ?: face.name}' deleted from the watch."
                        )
                    )
                    fetchInstalledWatchFaces()
                } else {
                    log(
                        t(
                            "Gagal menghapus watchface (kode ${resp.resultCode})",
                            "Failed to delete watchface (code ${resp.resultCode})"
                        ),
                        isError = true
                    )
                }
            } catch (e: Exception) {
                log(t("Error hapus: ${e.message}", "Delete error: ${e.message}"), isError = true)
            }
        }
    }

    // ---- Direct .hwt Watchface Upload (Service 0x28 + 0x27) ----

    fun installHwtDirectly(hwtFile: File, replaceTarget: WatchFaceProtocol.InstalledWatchFace? = null) {
        if (!isPaired) {
            _state.update {
                it.copy(
                    statusNote = t(
                        "Hubungkan dan Pair jam Watch GT terlebih dahulu.",
                        "Connect and pair the Watch GT first."
                    )
                )
            }
            return
        }
        if (_state.value.isUploading) return

        scope.launch {
            // ID record riwayat Timpa untuk operasi ini (null untuk pasang baru).
            var replaceRecordId: String? = null
            _state.update {
                it.copy(
                    isUploading = true,
                    uploadProgress = 0f,
                    uploadStage = UploadStage.PREPARING,
                    uploadStageLabel = t(
                        "Menyiapkan: mengekstrak payload dari .hwt dan memeriksa kecocokan layar...",
                        "Preparing: extracting the payload from the .hwt and checking screen compatibility..."
                    ),
                    lastUploadError = null
                )
            }
            try {
                val extracted = WatchFacePayloadExtractor.extract(hwtFile, _state.value.uploadMode, uiLanguageCode)
                    .getOrElse { throw it }

                log(
                    t(
                        "Payload siap: ${extracted.bytes.size} byte (${if (extracted.usedInnerBin) "watchface.bin" else "com.huawei.watchface"}, screen=${extracted.screenCode})",
                        "Payload ready: ${extracted.bytes.size} bytes (${if (extracted.usedInnerBin) "watchface.bin" else "com.huawei.watchface"}, screen=${extracted.screenCode})"
                    )
                )

                val deviceParams = _state.value.watchParams
                if (deviceParams != null) {
                    val faceModel = com.awd.huaface.data.model.WatchModel.fromScreenCodeOrNull(extracted.screenCode)
                    val screenRes = WatchFaceProtocol.SCREEN_RESOLUTIONS[extracted.screenCode.uppercase()]
                    val resPair = screenRes?.split('*')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == 2 }
                    val faceW = faceModel?.widthPx ?: resPair?.get(0)
                    val faceH = faceModel?.heightPx ?: resPair?.get(1)
                    if (faceW != null && faceH != null) {
                        val compat = com.awd.huaface.data.model.WatchCompatibility.checkAgainstDevice(
                            screenCode = extracted.screenCode,
                            fallbackModel = faceModel ?: com.awd.huaface.data.model.WatchModel.GT_5_PRO,
                            targetModel = faceModel ?: com.awd.huaface.data.model.WatchModel.GT_5_PRO,
                            deviceWidthPx = deviceParams.width,
                            deviceHeightPx = deviceParams.height
                        )
                        if (!compat.isCompatible) {
                            error(compat.reason)
                        }
                    } else if (extracted.screenCode.isNotBlank()) {
                        log(
                            t(
                                "Catatan: kode layar '${extracted.screenCode}' tidak dikenal di tabel lokal; jam akan memvalidasi sendiri.",
                                "Note: screen code '${extracted.screenCode}' is not in the local table; the watch will validate it itself."
                            )
                        )
                    }
                }

                val beforeList = fetchInstalledWatchFaces()
                val uploadName: String
                if (replaceTarget != null) {
                    val bumped = WatchFaceProtocol.nextVersion(replaceTarget.version)
                        ?: error(
                            t(
                                "Versi watchface target '${replaceTarget.version}' tidak dapat dinaikkan.",
                                "Target watchface version '${replaceTarget.version}' cannot be bumped."
                            )
                        )
                    uploadName = "${replaceTarget.name}_$bumped"
                    // Backup metadata SEBELUM meminta mode Timpa ke jam: catat
                    // waktu, face lama (nama+ID), face baru, dan path sumber.
                    // Bila UI sudah mencatat (lengkap dengan path file lokal
                    // face lama untuk Pulihkan), record itu dipakai ulang.
                    // Kegagalan mencatat tidak mengubah protokol, tetapi
                    // dicatat di log agar tidak diklaim ada backup.
                    replaceRecordId = try {
                        replaceHistoryStore.ensureRecordBeforeReplace(
                            oldFace = replaceTarget,
                            newFaceName = hwtFile.nameWithoutExtension,
                            newSourcePath = hwtFile.absolutePath,
                            newFaceId = uploadName
                        ).id
                    } catch (e: Exception) {
                        log(
                            t(
                                "Riwayat Timpa gagal dicatat sebelum Replace: ${e.message}",
                                "Overwrite history could not be recorded before Replace: ${e.message}"
                            ),
                            isError = true
                        )
                        null
                    }
                    _state.update {
                        it.copy(
                            uploadStage = UploadStage.PREPARING,
                            uploadStageLabel = t(
                                "Menyiapkan: meminta mode Timpa untuk '${replaceTarget.displayTitle ?: replaceTarget.name}' ke jam...",
                                "Preparing: requesting Overwrite mode for '${replaceTarget.displayTitle ?: replaceTarget.name}' from the watch..."
                            )
                        )
                    }
                    val rep = requestPacket(
                        WatchFaceProtocol.SERVICE_ID,
                        WatchFaceProtocol.CMD_OPERATION,
                        WatchFaceProtocol.replaceRequest(replaceTarget.name, bumped),
                        timeoutMs = 10_000L
                    )
                    if (!WatchFaceProtocol.operationSucceeded(rep.resultCode)) {
                        error(
                            t(
                                "Jam menolak mode Replace (kode ${rep.resultCode}).",
                                "The watch rejected Replace mode (code ${rep.resultCode})."
                            )
                        )
                    }
                    val need = rep.tlv?.int(0x04)
                    if (need != null && need == 0) {
                        error(
                            t(
                                "Jam sudah mengenali versi tersebut (need=0). Coba target watchface store lain.",
                                "The watch already recognizes that version (need=0). Try another store watchface target."
                            )
                        )
                    }
                    log(
                        t(
                            "Mode Replace diterima jam (need=${need ?: 1}) → target $uploadName",
                            "Replace mode accepted by the watch (need=${need ?: 1}) → target $uploadName"
                        )
                    )
                } else {
                    uploadName = WatchFaceProtocol.generateUploadName(
                        avoiding = beforeList.map { it.name }.toSet(),
                        version = extracted.version
                    )
                }

                val confirmWaiter = CompletableDeferred<WatchFaceProtocol.ConfirmReport>()
                confirmDeferred = confirmWaiter

                val uploadDone = CompletableDeferred<Unit>()
                val uploadState = ActiveUploadState(
                    data = extracted.bytes,
                    sha256 = HuaweiCrypto.sha256(extracted.bytes),
                    result = uploadDone
                )
                uploadState.stage = t(
                    "menunggu persetujuan FileInfo (0x28/0x02)",
                    "waiting for FileInfo approval (0x28/0x02)"
                )
                activeUpload = uploadState

                _state.update {
                    it.copy(
                        uploadStage = UploadStage.PREPARING,
                        uploadStageLabel = t(
                            "Menyiapkan: mengirim info file ke jam dan menunggu jam meminta data...",
                            "Preparing: sending file info to the watch and waiting for it to request data..."
                        )
                    )
                }
                log("Upload 0x28/0x02 → $uploadName (${extracted.bytes.size}B)")
                sendPacket(
                    FileUploadProtocol.SERVICE_ID,
                    FileUploadProtocol.CMD_INFO,
                    FileUploadProtocol.fileInfo(uploadName, extracted.bytes.size, FileUploadProtocol.FILE_TYPE_WATCHFACE)
                )

                val stallLimitMs = 60_000L
                val maxTotalMs = 300_000L
                val startedAt = System.currentTimeMillis()
                while (!uploadDone.isCompleted) {
                    val now = System.currentTimeMillis()
                    if (now - startedAt > maxTotalMs) {
                        error(
                            t(
                                "Transfer melebihi batas waktu 5 menit pada ${uploadState.lastSentEnd}/${uploadState.data.size} B.",
                                "Transfer exceeded the 5-minute limit at ${uploadState.lastSentEnd}/${uploadState.data.size} B."
                            )
                        )
                    }
                    if (now - uploadState.lastActivityMs > stallLimitMs) {
                        error(
                            t(
                                "Jam berhenti merespons selama 60 dtk saat ${uploadState.stage} (${uploadState.lastSentEnd}/${uploadState.data.size} B, ${uploadState.chunkRequests} req chunk).",
                                "The watch stopped responding for 60s while ${uploadState.stage} (${uploadState.lastSentEnd}/${uploadState.data.size} B, ${uploadState.chunkRequests} chunk requests)."
                            )
                        )
                    }
                    withTimeoutOrNull(500L) { uploadDone.await() }
                }
                uploadDone.await()
                _state.update {
                    it.copy(
                        uploadProgress = 1f,
                        uploadStage = UploadStage.APPLYING,
                        uploadStageLabel = t(
                            "Menerapkan: transfer 100% terkirim, menunggu konfirmasi jam...",
                            "Applying: transfer 100% sent, waiting for watch confirmation..."
                        )
                    )
                }

                val confirmed = try {
                    withTimeout(30_000L) { confirmWaiter.await() }
                } catch (_: Exception) {
                    null
                }
                // Status saja: apakah jam menerima perintah aktivasi. Paket
                // yang dikirim sama seperti sebelumnya; hasilnya hanya dipakai
                // untuk label akhir yang jujur.
                var activationConfirmed = false
                if (confirmed != null && confirmed.reportType == 2) {
                    try {
                        val activateResp = requestPacket(
                            WatchFaceProtocol.SERVICE_ID,
                            WatchFaceProtocol.CMD_OPERATION,
                            WatchFaceProtocol.operation(confirmed.fileName, WatchFaceProtocol.OP_ACTIVATE),
                            timeoutMs = 6_000L
                        )
                        activationConfirmed =
                            WatchFaceProtocol.operationSucceeded(activateResp.resultCode)
                    } catch (_: Exception) {
                    }
                }

                _state.update {
                    it.copy(
                        uploadStage = UploadStage.VERIFYING,
                        uploadStageLabel = t(
                            "Memverifikasi: membaca ulang daftar watchface di jam...",
                            "Verifying: re-reading the watchface list on the watch..."
                        )
                    )
                }
                val afterList = fetchInstalledWatchFaces()
                val uploadId = uploadName.substringBefore('_')
                val listedCandidate = afterList.firstOrNull {
                    it.name == uploadId || it.name == confirmed?.name
                }
                // Verifikasi jujur khusus Timpa: slot lama memakai ID yang
                // sama, jadi nama slot saja BUKAN bukti face baru terpasang.
                // Versi di daftar jam harus sudah berubah dari versi lama
                // (idealnya persis versi hasil bump yang diupload).
                val listed = listedCandidate?.takeIf { candidate ->
                    replaceTarget == null || candidate.version != replaceTarget.version
                }
                // Konfirmasi transfer untuk face lama (versi sama) juga bukan
                // bukti face baru diterima pada mode Timpa.
                val confirmedForNew = confirmed?.takeIf { report ->
                    replaceTarget == null || report.version != replaceTarget.version
                }
                // Pesan akhir jujur: "berhasil" HANYA bila baca-ulang daftar
                // jam menunjukkan face baru ada/aktif. Byte terkirim atau
                // konfirmasi transfer saja tidak pernah disebut berhasil.
                val finalStage: UploadStage
                val finalMsg: String
                when {
                    listed != null -> {
                        finalStage = UploadStage.DONE_LISTED
                        finalMsg = if (listed.isCurrent) {
                            t(
                                "Berhasil terkonfirmasi jam: watchface baru terdaftar dan aktif di jam " +
                                    "(${listed.displayTitle ?: listed.fileName}). Cek visual di layar jam untuk memastikan tampilannya benar.",
                                "Confirmed by the watch: the new watchface is listed and active on the watch " +
                                    "(${listed.displayTitle ?: listed.fileName}). Check the watch screen visually to make sure it looks right."
                            )
                        } else {
                            t(
                                "Berhasil terkonfirmasi jam: watchface baru terdaftar di daftar jam " +
                                    "(${listed.displayTitle ?: listed.fileName}), tetapi belum terlihat aktif. " +
                                    "Aktifkan dari daftar di jam/aplikasi, lalu cek visual di layar jam.",
                                "Confirmed by the watch: the new watchface is in the watch list " +
                                    "(${listed.displayTitle ?: listed.fileName}), but does not appear active yet. " +
                                    "Activate it from the list on the watch/app, then check the watch screen visually."
                            )
                        }
                    }
                    confirmedForNew != null -> {
                        finalStage = UploadStage.DONE_CONFIRMED_ONLY
                        val confirmKind = if (activationConfirmed) {
                            t(
                                "Jam mengonfirmasi transfer dan menerima perintah aktivasi",
                                "The watch confirmed the transfer and accepted the activation command"
                            )
                        } else {
                            t(
                                "Jam mengonfirmasi transfer",
                                "The watch confirmed the transfer"
                            )
                        }
                        finalMsg = t(
                            "$confirmKind, tetapi baca-ulang daftar jam belum menunjukkan watchface baru. " +
                                "Ini belum bisa disebut berhasil — cek daftar watchface di jam dan Account ID, " +
                                "lalu coba lagi atau gunakan mode Timpa pada watchface gratis dari Huawei Health. " +
                                "Bila face lama tertimpa dan file lokalnya tersedia, gunakan tombol Pulihkan.",
                            "$confirmKind, but re-reading the watch list does not show the new watchface yet. " +
                                "This cannot be called a success yet — check the watchface list on the watch and the Account ID, " +
                                "then try again or use Overwrite mode on a free watchface from Huawei Health. " +
                                "If the old face was overwritten and its local file is available, use the Restore button."
                        )
                    }
                    else -> {
                        finalStage = UploadStage.DONE_UNVERIFIED
                        finalMsg = t(
                            "Terkirim, tapi jam belum mengonfirmasi — kemungkinan ditolak firmware. " +
                                "Watchface baru juga belum terlihat pada baca-ulang daftar jam, jadi ini belum berhasil. " +
                                "Langkah berikutnya: cek layar dan daftar watchface di jam, periksa Account ID (15–20 digit), " +
                                "lalu coba lagi atau gunakan mode Timpa. Bila face lama tertimpa dan file lokalnya tersedia, gunakan tombol Pulihkan.",
                            "Sent, but the watch has not confirmed — it may have been rejected by the firmware. " +
                                "The new watchface also does not appear when re-reading the watch list, so this is not a success yet. " +
                                "Next steps: check the watch screen and watchface list, verify the Account ID (15–20 digits), " +
                                "then try again or use Overwrite mode. If the old face was overwritten and its local file is available, use the Restore button."
                        )
                    }
                }
                // Catat hasil konfirmasi ke riwayat Timpa SEBELUM status UI
                // berubah, agar Beranda/Pengaturan membaca hasil terbaru.
                if (replaceTarget != null) {
                    try {
                        replaceHistoryStore.markOutcomeForInstall(
                            recordId = replaceRecordId,
                            oldFaceId = replaceTarget.name,
                            newSourcePath = hwtFile.absolutePath,
                            outcome = when (finalStage) {
                                UploadStage.DONE_LISTED -> ReplaceOutcome.CONFIRMED_LISTED
                                UploadStage.DONE_CONFIRMED_ONLY -> ReplaceOutcome.CONFIRMED_ONLY
                                else -> ReplaceOutcome.UNVERIFIED
                            },
                            note = finalMsg
                        )
                    } catch (e: Exception) {
                        log(
                            t(
                                "Hasil Timpa gagal dicatat ke riwayat: ${e.message}",
                                "Overwrite result could not be recorded in history: ${e.message}"
                            ),
                            isError = true
                        )
                    }
                }
                log(finalMsg, isError = finalStage != UploadStage.DONE_LISTED)
                _state.update {
                    it.copy(
                        isUploading = false,
                        uploadProgress = 1f,
                        uploadStage = finalStage,
                        uploadStageLabel = finalMsg,
                        statusNote = finalMsg
                    )
                }
            } catch (e: Exception) {
                activeUpload = null
                confirmDeferred = null
                val cause = e.message ?: t("sebab tidak diketahui", "unknown cause")
                val stageName = when (_state.value.uploadStage) {
                    UploadStage.PREPARING -> t("tahap Menyiapkan", "the Preparing stage")
                    UploadStage.SENDING -> t(
                        "tahap Mengirim (${(_state.value.uploadProgress * 100).toInt()}%)",
                        "the Sending stage (${(_state.value.uploadProgress * 100).toInt()}%)"
                    )
                    UploadStage.APPLYING -> t(
                        "tahap Menerapkan (menunggu konfirmasi jam)",
                        "the Applying stage (waiting for watch confirmation)"
                    )
                    UploadStage.VERIFYING -> t(
                        "tahap Memverifikasi daftar di jam",
                        "the Verifying stage (watch list)"
                    )
                    else -> t("proses pemasangan", "the installation process")
                }
                val msg = t("Gagal pada $stageName: $cause", "Failed during $stageName: $cause")
                // Kegagalan Timpa juga dicatat (termasuk bila gagal sebelum
                // record BLE dibuat tetapi UI sudah mencatat), agar riwayat
                // tidak menggantung sebagai "menunggu" dan tombol Pulihkan
                // bisa ditawarkan bila file lokal face lama tersedia.
                if (replaceTarget != null) {
                    try {
                        replaceHistoryStore.markOutcomeForInstall(
                            recordId = replaceRecordId,
                            oldFaceId = replaceTarget.name,
                            newSourcePath = hwtFile.absolutePath,
                            outcome = ReplaceOutcome.FAILED,
                            note = msg
                        )
                    } catch (_: Exception) {
                    }
                }
                log(t("Upload gagal: $msg", "Upload failed: $msg"), isError = true)
                _state.update {
                    it.copy(
                        isUploading = false,
                        uploadStage = UploadStage.FAILED,
                        uploadStageLabel = "",
                        lastUploadError = msg,
                        statusNote = msg
                    )
                }
            }
        }
    }

    private fun handleUploadCommand(command: Int, tlv: HuaweiTLV) {
        val current = activeUpload ?: return
        current.lastActivityMs = System.currentTimeMillis()
        when (command) {
            FileUploadProtocol.CMD_INFO -> {
                val code = tlv.int(0x7F)
                if (code != null && code != FileUploadProtocol.SUCCESS) {
                    val desc = FileUploadProtocol.describeError(code, uiLanguageCode)
                    log(t("0x28/0x02 ditolak: $desc", "0x28/0x02 rejected: $desc"), isError = true)
                    activeUpload = null
                    current.result.completeExceptionally(IllegalStateException(desc))
                } else {
                    current.stage = t(
                        "menunggu permintaan SHA-256 (0x28/0x03)",
                        "waiting for the SHA-256 request (0x28/0x03)"
                    )
                }
            }

            FileUploadProtocol.CMD_HASH -> {
                current.fileId = tlv.value(0x01)?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                current.stage = t(
                    "menunggu parameter transfer (0x28/0x04)",
                    "waiting for transfer parameters (0x28/0x04)"
                )
                log(
                    t(
                        "0x28/0x03: Jam meminta SHA-256 (fileId=${current.fileId})",
                        "0x28/0x03: Watch requested SHA-256 (fileId=${current.fileId})"
                    )
                )
                sendPacket(
                    FileUploadProtocol.SERVICE_ID,
                    FileUploadProtocol.CMD_HASH,
                    FileUploadProtocol.hashReply(current.fileId, current.sha256)
                )
            }

            FileUploadProtocol.CMD_CONSULT -> {
                current.unitSize = tlv.int(0x05) ?: 240
                current.maxApplyData = tlv.int(0x06) ?: 0
                current.intervalMs = tlv.int(0x07) ?: 0
                val receivedSoFar = tlv.int(0x08) ?: 0
                val noEncrypt = tlv.int(0x09) == 1
                current.encrypt = !noEncrypt
                current.stage = t(
                    "menunggu permintaan chunk (0x28/0x05)",
                    "waiting for chunk requests (0x28/0x05)"
                )
                log(
                    t(
                        "0x28/0x04: unitSize=${current.unitSize}B, maxApply=${current.maxApplyData}B, interval=${current.intervalMs}ms, recv=${receivedSoFar}B, enkripsi=${current.encrypt}",
                        "0x28/0x04: unitSize=${current.unitSize}B, maxApply=${current.maxApplyData}B, interval=${current.intervalMs}ms, recv=${receivedSoFar}B, encryption=${current.encrypt}"
                    )
                )
                sendPacket(
                    FileUploadProtocol.SERVICE_ID,
                    FileUploadProtocol.CMD_CONSULT,
                    FileUploadProtocol.consultAck(current.fileId, noEncrypt)
                )
            }

            FileUploadProtocol.CMD_CHUNK_PARAMS -> {
                val offset = tlv.int(0x02) ?: 0
                val size = tlv.int(0x03) ?: 0
                if (offset < 0 || offset >= current.data.size || size <= 0 || current.unitSize <= 0) {
                    log(
                        t(
                            "Permintaan chunk tidak valid (offset=$offset, size=$size, total=${current.data.size})",
                            "Invalid chunk request (offset=$offset, size=$size, total=${current.data.size})"
                        ),
                        isError = true
                    )
                    return
                }
                val payloads = FileUploadProtocol.buildChunkPayloads(
                    data = current.data,
                    offset = offset,
                    length = size,
                    unitSize = current.unitSize,
                    fileId = current.fileId
                )
                try {
                    val slice = effectiveSliceSize()
                    val allFrames = ArrayList<ByteArray>(payloads.size * 2)
                    for (p in payloads) {
                        val body = if (current.encrypt) encryptRaw(p) else p
                        allFrames.addAll(
                            HuaweiPacket.serializeSliced(
                                FileUploadProtocol.SERVICE_ID,
                                FileUploadProtocol.CMD_CHUNK,
                                body,
                                slice
                            )
                        )
                    }
                    // Send the entire 0x28/0x05 batch in strict FIFO order without interleaving.
                    enqueueWriteBatch(allFrames)

                    val sent = minOf(offset + size, current.data.size)
                    current.chunkRequests++
                    current.lastOffset = offset
                    current.lastSentEnd = sent
                    current.stage = t(
                        "mengirim chunk offset=$offset (${sent}/${current.data.size} B)",
                        "sending chunk offset=$offset (${sent}/${current.data.size} B)"
                    )
                    val pct = sent.toFloat() / current.data.size.toFloat()
                    val step = (pct * 100).toInt() / 25
                    if (current.chunkRequests == 1 || step != current.loggedStep || sent >= current.data.size) {
                        current.loggedStep = step
                        log("0x28/0x05 #${current.chunkRequests}: off=$offset req=$size → ${payloads.size} pkt/${allFrames.size} frame (slice=$slice, ${(pct * 100).toInt()}%)")
                    }
                    _state.update {
                        it.copy(
                            uploadProgress = pct,
                            uploadStage = UploadStage.SENDING,
                            uploadStageLabel = t(
                                "Mengirim watchface ke jam... ${(pct * 100).toInt()}% (${sent / 1024}/${current.data.size / 1024} KB)",
                                "Sending watchface to the watch... ${(pct * 100).toInt()}% (${sent / 1024}/${current.data.size / 1024} KB)"
                            )
                        )
                    }
                } catch (e: Exception) {
                    activeUpload = null
                    current.result.completeExceptionally(e)
                }
            }

            FileUploadProtocol.CMD_RESULT -> {
                val status = tlv.int(0x02)
                val ok = status == null || status == 1
                log(
                    t(
                        "0x28/0x07: Transfer selesai (validity=${status ?: "ok"})",
                        "0x28/0x07: Transfer finished (validity=${status ?: "ok"})"
                    ),
                    isError = !ok
                )
                sendPacket(
                    FileUploadProtocol.SERVICE_ID,
                    FileUploadProtocol.CMD_RESULT,
                    FileUploadProtocol.completeAck(current.fileId)
                )
                activeUpload = null
                if (ok) {
                    current.result.complete(Unit)
                } else {
                    current.result.completeExceptionally(
                        IllegalStateException(
                            t(
                                "Jam menolak validitas file setelah transfer (validity=$status). Pastikan file .hwt cocok & bertanda tangan.",
                                "The watch rejected the file validity after transfer (validity=$status). Make sure the .hwt file is compatible & signed."
                            )
                        )
                    )
                }
            }

            FileUploadProtocol.CMD_DEVICE_ERROR -> {
                val code = tlv.int(0x7F) ?: -1
                val desc = FileUploadProtocol.describeError(code, uiLanguageCode)
                log(t("0x28/0x08 error dari jam: $desc", "0x28/0x08 error from watch: $desc"), isError = true)
                activeUpload = null
                current.result.completeExceptionally(IllegalStateException(desc))
            }
        }
    }
}
