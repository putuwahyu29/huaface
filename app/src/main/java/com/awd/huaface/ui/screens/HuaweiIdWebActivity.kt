package com.awd.huaface.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.awd.huaface.ui.i18n.AppLanguage
import com.awd.huaface.ui.i18n.tr
import java.util.Locale
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Login Huawei resmi untuk memperoleh Huawei Account ID secara otomatis.
 *
 * Keamanan (mitigasi penuh, implementasi orisinal):
 * - Hanya membuka https://cloud.huawei.com/ dan navigasi dibatasi ke host
 *   `huawei.com` / `*.huawei.com` lewat shouldOverrideUrlLoading; skema
 *   lain (intent:, market:, http:, dst.) dan host non-Huawei diblokir.
 * - Error SSL selalu dibatalkan (handler.cancel()), tidak pernah proceed.
 * - TANPA JavaScript bridge: tidak ada addJavascriptInterface, jadi halaman
 *   web tidak bisa memanggil kode aplikasi. JavaScript/DOM storage hanya
 *   diaktifkan seperlunya agar halaman login Huawei berfungsi.
 * - Password pengguna hanya dimasukkan di halaman Huawei sendiri; aplikasi
 *   tidak membaca, menyimpan, atau mengirim password/ID ke server mana pun.
 * - Setelah login, ID numerik dibaca dari cookie domain Huawei
 *   (kandidat utama `userId`), divalidasi digit (diutamakan 17 digit),
 *   lalu dikembalikan ke pemanggil via extra [EXTRA_ACCOUNT_ID].
 * - Sesi dibersihkan total sebelum finish (cookie, cache, history,
 *   WebStorage, form data) — juga saat batal/back dan di awal sebelum load
 *   agar tidak ada sesi lama yang terbaca. ID utuh tidak pernah di-log.
 *
 * Didaftarkan koordinator di AndroidManifest sebagai
 * `.ui.screens.HuaweiIdWebActivity` (exported=false, proses `:huawei_id`).
 *
 * Tampilan modal bottom-sheet (kartu ±92% tinggi layar meluncur dari bawah
 * di atas lapisan dim, tema transparan di manifest); isolasi proses dan
 * seluruh aturan keamanan di atas tidak berubah. Ketuk area gelap di luar
 * kartu, tombol tutup (X), atau back = batal.
 */
class HuaweiIdWebActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private var finishingWithResult = false
    private var appLanguage = AppLanguage.ID
    private var autoExtractAttemptedForUrl: String? = null

    /**
     * Bahasa aktif dari prefs aplikasi (proses :huawei_id tidak punya
     * CompositionLocal). Semua teks UI memakai tr(appLanguage, id, en)
     * sehingga tampil satu bahasa, bukan dwibahasa bertumpuk.
     */
    private fun resolveAppLanguage(): AppLanguage {
        val mode = getSharedPreferences("huaface_ui_prefs", Context.MODE_PRIVATE)
            .getString("language_mode", null)?.lowercase(Locale.ROOT)
        return when (mode) {
            "id" -> AppLanguage.ID
            "en" -> AppLanguage.EN
            "system" -> deviceAppLanguage()
            else -> when (
                getSharedPreferences("gt_facelab_prefs", Context.MODE_PRIVATE)
                    .getString("app_language", null)?.lowercase(Locale.ROOT)
            ) {
                "id" -> AppLanguage.ID
                "en" -> AppLanguage.EN
                else -> deviceAppLanguage()
            }
        }
    }

    private fun deviceAppLanguage(): AppLanguage {
        val lang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (lang == "id" || lang == "in") AppLanguage.ID else AppLanguage.EN
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appLanguage = resolveAppLanguage()
        // Edge-to-edge eksplisit; insets di root di bawah menjaga konten
        // tidak masuk area status bar / navigation bar / gesture bar.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Proses terpisah (:huawei_id) wajib memakai direktori data WebView
        // sendiri sebelum WebView pertama dibuat (API 28+).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix(DATA_DIRECTORY_SUFFIX)
            } catch (e: Exception) {
                Log.w(TAG, "setDataDirectorySuffix gagal: ${e.message}")
            }
        }

        statusText = TextView(this).apply {
            text = tr(appLanguage,
                "Jika menu Huawei Mobile Cloud muncul, ketuk \"Find Device\" untuk login. Setelah masuk, Account ID diambil otomatis (sesi dihapus setelah selesai).",
                "If the Huawei Mobile Cloud menu appears, tap \"Find Device\" to sign in. Once signed in, your Account ID is retrieved automatically (session erased afterwards)."
            )
            textSize = 13f
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(dp(20), dp(2), dp(20), dp(10))
        }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = android.view.View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4)
            )
        }

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            settings.apply {
                // Seperlunya untuk login Huawei; tanpa JS bridge sama sekali.
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                cacheMode = WebSettings.LOAD_NO_CACHE
                setSupportMultipleWindows(false)
                javaScriptCanOpenWindowsAutomatically = false
                builtInZoomControls = false
                displayZoomControls = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    safeBrowsingEnabled = true
                }
            }
            webViewClient = HuaweiOnlyWebViewClient()
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        // Cookie pihak ketiga ditolak; login Huawei berjalan antar-subdomain
        // huawei.com sehingga cookie sesi tetap first-party.
        cookieManager.setAcceptThirdPartyCookies(webView, false)

        val getIdButton = Button(this).apply {
            text = tr(appLanguage, "Saya sudah login — Ambil ID", "I've signed in — Get ID")
            textSize = 14f
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { tryExtractAccountId(manual = true) }
        }
        val cancelButton = Button(this).apply {
            text = tr(appLanguage, "Batal", "Cancel")
            textSize = 14f
            minHeight = 0
            minimumHeight = 0
            minWidth = dp(96)
            minimumWidth = dp(96)
            setOnClickListener { finishCanceled() }
        }
        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(12))
            addView(getIdButton, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(
                android.view.View(this@HuaweiIdWebActivity),
                LinearLayout.LayoutParams(dp(8), dp(1))
            )
            addView(cancelButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        }

        // Header ringkas satu bahasa: judul + tombol tutup (X) = batal.
        val titleText = TextView(this).apply {
            text = tr(appLanguage, "Login Huawei ID", "Huawei ID Sign-in")
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(Color.parseColor("#E6EDF3"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val closeButton = Button(this).apply {
            text = "✕"
            textSize = 16f
            setTextColor(Color.parseColor("#E6EDF3"))
            contentDescription = tr(appLanguage, "Tutup", "Close")
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            background = null
            stateListAnimator = null
            setOnClickListener { finishCanceled() }
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(4), dp(8), dp(2))
            addView(titleText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(closeButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        // Gagang kecil khas bottom-sheet di puncak kartu.
        val dragHandle = android.view.View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2).toFloat()
                setColor(Color.parseColor("#3A4452"))
            }
        }
        val handleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(4))
            addView(dragHandle, LinearLayout.LayoutParams(dp(36), dp(4)))
        }

        // Kartu bottom-sheet: sudut atas membulat 24dp, rata bawah layar.
        val cardRadius = dp(24).toFloat()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(
                    cardRadius, cardRadius, cardRadius, cardRadius,
                    0f, 0f, 0f, 0f
                )
                setColor(Color.parseColor("#171C24"))
                setStroke(dp(1), Color.parseColor("#2A323E"))
            }
            // Ketukan di dalam kartu tidak boleh tembus ke lapisan dim.
            isClickable = true
            setOnClickListener { }
            addView(handleRow)
            addView(headerRow)
            addView(statusText)
            addView(progressBar)
            addView(webView) // weight 1: mengisi sisa kartu, menyusut saat keyboard naik
            addView(buttonRow)
        }
        // Tinggi kartu ±92% layar: margin atas 8% tinggi layar, kartu mengisi
        // sisanya sampai bawah. Dengan MATCH_PARENT (bukan tinggi tetap),
        // kartu ikut menyusut saat jendela di-resize / padding IME bertambah,
        // sehingga tombol bawah tetap terlihat di atas keyboard.
        val sheetTopMargin = (resources.displayMetrics.heightPixels * 0.08f).toInt()
        val cardParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.BOTTOM
        ).apply { topMargin = sheetTopMargin }

        // Lapisan dim di belakang kartu: aplikasi terlihat gelap/transparan,
        // ketuk area gelap di luar kartu = batal.
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            isClickable = true
            setOnClickListener { finishCanceled() }
            addView(card, cardParams)
        }
        // Hormati window insets: kartu tidak masuk area status bar/cutout,
        // tombol bawah aman dari navigation/gesture bar, dan saat keyboard
        // (IME) naik padding bawah mengangkat kartu sehingga WebView
        // menyusut dan tombol tetap terlihat. adjustResize di manifest
        // melengkapi ini; inset IME adalah tumpang-tindih dengan jendela,
        // jadi tidak terjadi penghitungan ganda bila jendela sudah di-resize.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            val imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            // Kartu rata tepi bawah layar; hanya keyboard yang mengangkatnya.
            // Inset navigation/gesture bar jadi padding tombol di dalam kartu.
            view.setPadding(bars.left, 0, bars.right, imeBottom)
            buttonRow.setPadding(
                dp(12), dp(8), dp(12),
                dp(12) + if (imeBottom > 0) 0 else bars.bottom
            )
            // Puncak kartu selalu di bawah status bar/cutout, walau 8% layar
            // lebih kecil dari inset atas (mis. layar pendek/landscape).
            val wantedTopMargin = maxOf(sheetTopMargin, bars.top + dp(12))
            if (cardParams.topMargin != wantedTopMargin) {
                cardParams.topMargin = wantedTopMargin
                card.layoutParams = cardParams
            }
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)

        // Kartu meluncur naik dari bawah sekali saat pertama digambar
        // (jendelanya sendiri hanya fade lewat window animation style,
        // jadi lapisan dim tidak ikut bergerak).
        card.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                card.viewTreeObserver.removeOnPreDrawListener(this)
                card.translationY = card.height.toFloat()
                card.animate()
                    .translationY(0f)
                    .setDuration(280)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
                return true
            }
        })

        // Bersihkan sisa sesi lama dulu, baru buka halaman login, supaya ID
        // yang terbaca nanti pasti berasal dari login kali ini.
        purgeSession {
            if (!isFinishing && !isDestroyed) {
                webView.loadUrl(START_URL)
            }
        }
    }

    private inner class HuaweiOnlyWebViewClient : WebViewClient() {

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            return !isAllowedHuaweiUrl(request.url)
        }

        @Suppress("DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            val uri = try {
                Uri.parse(url)
            } catch (_: Exception) {
                null
            }
            return uri == null || !isAllowedHuaweiUrl(uri)
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            progressBar.visibility = android.view.View.VISIBLE
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (finishingWithResult || isFinishing || isDestroyed) return
            progressBar.visibility = android.view.View.GONE
            // Deteksi login selesai: kembali ke cloud.huawei.com di luar
            // halaman login/auth, lalu coba baca cookie ID-nya.
            if (url != null && url != autoExtractAttemptedForUrl && looksLikeLoggedInPage(url)) {
                autoExtractAttemptedForUrl = url
                tryExtractAccountId(manual = false)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            // Tidak pernah melanjutkan koneksi dengan sertifikat bermasalah.
            handler.cancel()
            Log.w(TAG, "SSL error dibatalkan (host=${error.url?.let { Uri.parse(it).host }})")
            statusText.maxLines = 4
            statusText.text = tr(appLanguage,
                "Koneksi aman ke Huawei gagal diverifikasi (error SSL) dan dibatalkan. Periksa jaringan lalu coba lagi.",
                "Secure connection to Huawei could not be verified (SSL error) and was cancelled. Check your network and try again."
            )
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            if (request.isForMainFrame) {
                progressBar.visibility = android.view.View.GONE
                statusText.maxLines = 4
                statusText.text = tr(appLanguage,
                    "Halaman Huawei gagal dimuat. Periksa koneksi internet lalu coba lagi.",
                    "Huawei page failed to load. Check your connection and try again."
                )
            }
        }
    }

    /** Hanya https ke huawei.com atau subdomainnya yang boleh dinavigasi. */
    private fun isAllowedHuaweiUrl(uri: Uri): Boolean {
        if (!uri.scheme.equals("https", ignoreCase = true)) {
            Log.w(TAG, "Navigasi non-https diblokir (skema=${uri.scheme})")
            return false
        }
        if (uri.userInfo != null) {
            Log.w(TAG, "Navigasi dengan userInfo diblokir")
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        val allowed = host == "huawei.com" || host.endsWith(".huawei.com")
        if (!allowed) {
            // Host saja yang di-log, bukan URL utuh (bisa memuat token).
            Log.w(TAG, "Navigasi ke host non-Huawei diblokir: $host")
            statusText.maxLines = 4
            statusText.text = tr(appLanguage,
                "Navigasi ke luar situs Huawei diblokir demi keamanan.",
                "Navigation outside Huawei sites is blocked for your safety."
            )
        }
        return allowed
    }

    private fun looksLikeLoggedInPage(url: String): Boolean {
        val uri = try {
            Uri.parse(url)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        if (host != "cloud.huawei.com") return false
        val path = (uri.path ?: "").lowercase()
        return !path.contains("login") && !path.contains("oauth") && !path.contains("auth")
    }

    /**
     * Baca cookie domain Huawei dan ekstrak ID numerik terbaik.
     * Kandidat nama cookie: userId (utama), userid, user_id, uid,
     * accountId, hwAccountId. Nilai harus murni digit 15–20 digit
     * (misalnya 17 atau 19 digit), baik otomatis maupun manual.
     */
    private fun tryExtractAccountId(manual: Boolean) {
        val candidate = extractAccountIdFromCookies()
        if (candidate == null || candidate.length !in 15..20) {
            if (manual) {
                statusText.maxLines = 4
                statusText.text = tr(appLanguage,
                    "Account ID belum terdeteksi. Ketuk \"Find Device\" jika menu muncul, selesaikan login sampai masuk ke cloud.huawei.com, lalu ketuk Ambil ID lagi.",
                    "Account ID not detected yet. Tap \"Find Device\" if the menu appears, finish signing in to cloud.huawei.com, then tap Get ID again."
                )
            }
            return
        }
        // Jangan log ID utuh; cukup panjangnya untuk diagnostik.
        Log.i(TAG, "Account ID terdeteksi dari cookie Huawei (${candidate.length} digit)")
        finishWithAccountId(candidate)
    }

    private fun extractAccountIdFromCookies(): String? {
        val cookieManager = CookieManager.getInstance()
        val urls = listOf(
            "https://cloud.huawei.com/",
            "https://huawei.com/",
            "https://id5.cloud.huawei.com/",
            "https://www.huawei.com/"
        )
        data class Candidate(val nameScore: Int, val value: String)

        val candidates = mutableListOf<Candidate>()
        for (url in urls) {
            val cookieHeader = try {
                cookieManager.getCookie(url)
            } catch (_: Exception) {
                null
            } ?: continue
            for (part in cookieHeader.split(';')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val name = part.substring(0, eq).trim()
                val rawValue = part.substring(eq + 1).trim().trim('"')
                val value = try {
                    URLDecoder.decode(rawValue, StandardCharsets.UTF_8.name())
                } catch (_: Exception) {
                    rawValue
                }.trim()
                val nameScore = when (name.lowercase()) {
                    "userid" -> 100
                    "user_id" -> 90
                    "uid" -> 80
                    "accountid", "account_id" -> 70
                    "hwaccountid", "huaweiaccountid" -> 60
                    else -> continue
                }
                if (value.length in 15..20 && value.all { it.isDigit() }) {
                    candidates.add(Candidate(nameScore, value))
                }
            }
        }
        return candidates
            .sortedWith(
                compareByDescending<Candidate> { it.nameScore }
                    .thenByDescending { if (it.value.length == 17) 1 else 0 }
            )
            .firstOrNull()?.value
    }

    private fun runOnceWithTimeout(timeoutMs: Long = 1500L, action: () -> Unit): () -> Unit {
        val ran = java.util.concurrent.atomic.AtomicBoolean(false)
        val wrapper = {
            if (ran.compareAndSet(false, true) && !isDestroyed) {
                action()
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ wrapper() }, timeoutMs)
        return wrapper
    }

    private fun finishWithAccountId(accountId: String) {
        if (finishingWithResult) return
        finishingWithResult = true
        val done = runOnceWithTimeout {
            setResult(
                RESULT_OK,
                Intent().putExtra(EXTRA_ACCOUNT_ID, accountId)
                    .putExtra(EXTRA_ACCOUNT_ID_SOURCE, SOURCE_WEBVIEW_COOKIE)
            )
            finish()
        }
        purgeSession(done)
    }

    private fun finishCanceled() {
        if (finishingWithResult) return
        finishingWithResult = true
        val done = runOnceWithTimeout {
            setResult(RESULT_CANCELED)
            finish()
        }
        purgeSession(done)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        finishCanceled()
    }

    override fun onDestroy() {
        // Jaring pengaman terakhir: jangan tinggalkan sesi login Huawei.
        try {
            purgeSession()
            webView.destroy()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    /**
     * Hapus total sesi WebView: cookie, cache, history, form data, dan
     * WebStorage (local/session storage). [onDone] dipanggil setelah cookie
     * selesai dihapus (atau segera bila CookieManager gagal).
     */
    private fun purgeSession(onDone: (() -> Unit)? = null) {
        try {
            if (::webView.isInitialized) {
                webView.stopLoading()
                webView.clearHistory()
                webView.clearCache(true)
                webView.clearFormData()
            }
            WebStorage.getInstance().deleteAllData()
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeSessionCookies(null)
            cookieManager.removeAllCookies {
                cookieManager.flush()
                // Callback cookie belum tentu di main thread.
                runOnUiThread { onDone?.invoke() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Purge sesi WebView gagal sebagian: ${e.message}")
            onDone?.invoke()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val TAG = "HuaweiIdWeb"
        private const val START_URL = "https://cloud.huawei.com/"
        private const val DATA_DIRECTORY_SUFFIX = "huawei_id"

        /** Extra hasil: Huawei Account ID (digit saja). */
        const val EXTRA_ACCOUNT_ID = "huawei_account_id"
        const val EXTRA_ACCOUNT_ID_SOURCE = "huawei_account_id_source"
        const val SOURCE_WEBVIEW_COOKIE = "webview_cookie"

        fun createIntent(context: Context): Intent =
            Intent(context, HuaweiIdWebActivity::class.java)
    }
}
