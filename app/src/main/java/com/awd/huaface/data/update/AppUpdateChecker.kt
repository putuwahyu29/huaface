package com.awd.huaface.data.update

import com.awd.huaface.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        // Stable release > pre-release with same major.minor.patch
        if (preRelease == null && other.preRelease != null) return 1
        if (preRelease != null && other.preRelease == null) return -1
        if (preRelease == null && other.preRelease == null) return 0
        return comparePreRelease(preRelease!!, other.preRelease!!)
    }

    private fun comparePreRelease(a: String, b: String): Int {
        val pa = a.split('.')
        val pb = b.split('.')
        val len = maxOf(pa.size, pb.size)
        for (i in 0 until len) {
            if (i >= pa.size) return -1
            if (i >= pb.size) return 1
            val sa = pa[i]
            val sb = pb[i]
            val na = sa.toIntOrNull()
            val nb = sb.toIntOrNull()
            val cmp = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> sa.compareTo(sb)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    companion object {
        private val REGEX = Regex("""^v?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?$""")

        fun parse(raw: String): SemVer? {
            val m = REGEX.matchEntire(raw.trim()) ?: return null
            val major = m.groupValues[1].toIntOrNull() ?: return null
            val minor = m.groupValues[2].toIntOrNull() ?: return null
            val patch = m.groupValues[3].toIntOrNull() ?: return null
            val pre = m.groupValues[4].takeIf { it.isNotEmpty() }
            return SemVer(major, minor, patch, pre)
        }
    }
}

data class AppReleaseInfo(
    val tagName: String,
    val version: SemVer,
    val name: String,
    val notes: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long
) {
    /** URL HTTPS terbaik untuk tombol Unduh (asset APK langsung bila ada, selain itu halaman rilis GitHub). */
    val preferredDownloadUrl: String get() = apkDownloadUrl ?: releasePageUrl
}

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val currentVersion: String, val release: AppReleaseInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String, val latestTag: String) : UpdateCheckResult
    data class NoReleaseYet(val currentVersion: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

object AppUpdateChecker {
    const val REPO_OWNER = "putuwahyu29"
    const val REPO_NAME = "huaface"
    const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val HOMEPAGE_URL = "https://huawrist.biz.id"
    const val AUTO_CHECK_INTERVAL_MS = 12L * 60 * 60 * 1000
    const val RELEASES_URL = "$REPO_URL/releases"
    const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val MAX_RESPONSE_BYTES = 512 * 1024

    suspend fun checkForUpdates(
        currentVersion: String = BuildConfig.VERSION_NAME,
        lang: String = "id"
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val currentSemVer = SemVer.parse(currentVersion)
            ?: return@withContext UpdateCheckResult.Error(
                if (lang == "en") "Invalid local version: $currentVersion"
                else "Format versi aplikasi tidak valid: $currentVersion"
            )

        val conn = try {
            (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "HuaFace/${BuildConfig.VERSION_NAME} (Android)")
            }
        } catch (e: Exception) {
            return@withContext UpdateCheckResult.Error(
                if (lang == "en") "Could not connect to GitHub: ${e.message ?: "unknown error"}"
                else "Tidak dapat terhubung ke GitHub: ${e.message ?: "kesalahan tidak diketahui"}"
            )
        }

        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return@withContext UpdateCheckResult.NoReleaseYet(currentVersion)
            }
            if (code !in 200..299) {
                val hint = if (code == 403) {
                    if (lang == "en") " (GitHub rate limit, try again later)"
                    else " (batas permintaan GitHub, coba lagi nanti)"
                } else ""
                return@withContext UpdateCheckResult.Error(
                    if (lang == "en") "GitHub returned HTTP $code$hint"
                    else "GitHub mengembalikan HTTP $code$hint"
                )
            }
            val body = conn.inputStream.use { readBounded(it, MAX_RESPONSE_BYTES) }
            val release = parseReleaseJson(String(body, Charsets.UTF_8))
                ?: return@withContext UpdateCheckResult.Error(
                    if (lang == "en") "Could not read release metadata from GitHub."
                    else "Gagal membaca data rilis dari GitHub."
                )

            if (release.version > currentSemVer) {
                UpdateCheckResult.UpdateAvailable(currentVersion, release)
            } else {
                UpdateCheckResult.UpToDate(currentVersion, release.tagName)
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error(
                if (lang == "en") "Update check failed: ${e.message ?: "check your connection"}"
                else "Cek pembaruan gagal: ${e.message ?: "periksa koneksi internet"}"
            )
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseReleaseJson(json: String): AppReleaseInfo? {
        return try {
            val obj = JSONObject(json)
            if (obj.optBoolean("draft", false)) return null
            val tag = obj.optString("tag_name").trim()
            val semVer = SemVer.parse(tag) ?: return null
            val htmlUrl = obj.optString("html_url").trim().takeIf { isAllowedGitHubHttps(it) } ?: RELEASES_URL
            val name = obj.optString("name").trim().ifEmpty { tag }
            val notes = obj.optString("body").trim()

            var apkUrl: String? = null
            var apkName: String? = null
            var apkSize = 0L
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val fileName = asset.optString("name").trim()
                    val downloadUrl = asset.optString("browser_download_url").trim()
                    if (fileName.endsWith(".apk", ignoreCase = true) && isAllowedGitHubHttps(downloadUrl)) {
                        apkUrl = downloadUrl
                        apkName = fileName
                        apkSize = asset.optLong("size", 0L)
                        break
                    }
                }
            }

            AppReleaseInfo(
                tagName = tag,
                version = semVer,
                name = name,
                notes = notes,
                releasePageUrl = htmlUrl,
                apkDownloadUrl = apkUrl,
                apkFileName = apkName,
                apkSizeBytes = apkSize
            )
        } catch (_: Exception) {
            null
        }
    }

    internal fun isAllowedGitHubHttps(url: String): Boolean {
        return try {
            val u = URL(url)
            u.protocol.equals("https", ignoreCase = true) &&
                (u.host.equals("github.com", ignoreCase = true) ||
                    u.host.endsWith(".github.com", ignoreCase = true) ||
                    u.host.equals("objects.githubusercontent.com", ignoreCase = true))
        } catch (_: Exception) {
            false
        }
    }

    private fun readBounded(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException("Response exceeds ${maxBytes / 1024} KB limit")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
