package com.awd.huaface.data.catalog

import com.awd.huaface.data.model.CatalogEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * One watchface from the public DialSwap catalog (dialswap.shop).
 *
 * [author] is kept exactly as the API returns it: an empty string when the
 * API sends `null`. The UI decides how to display an unknown author
 * (e.g. "—" / "Tidak diketahui"); this layer never invents a name.
 * [priceVnd] is the DialSwap price in Vietnamese dong, `null` when free.
 * HuaFace shows free faces only: paid faces are filtered out at parse time
 * (see [DialSwapClient.parseFacesPage]), so [paid] is false for every face
 * that reaches the UI.
 */
data class DialSwapFace(
    val id: String,
    val name: String,
    val author: String,
    val description: String,
    val categories: List<String>,
    val tags: List<String>,
    val language: String,
    val screen: String,
    val shape: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val sha256: String?,
    val coverUrl: String?,
    val iconUrl: String?,
    val aodUrl: String?,
    val hasAod: Boolean,
    val paid: Boolean,
    val priceVnd: Long?,
    val downloadCount: Long,
    val likeCount: Long,
    val worksOn: List<String>,
    val xmlFace: Boolean
)

data class DialSwapPage(
    val items: List<DialSwapFace>,
    val page: Int,
    val pageSize: Int,
    val total: Int
)

data class DialSwapCategory(
    val slug: String,
    val name: String,
    val count: Int
)

/**
 * Maps a DialSwap face onto the app's catalog model so the existing
 * verified download path ([CatalogRepository.downloadHwtFile], mandatory
 * SHA-256) can be reused.
 *
 * As a last safeguard, a paid face deliberately gets an empty
 * [CatalogEntry.downloadUrl]: HuaFace never lists or downloads a paid
 * DialSwap face.
 */
fun DialSwapFace.toCatalogEntry(): CatalogEntry = CatalogEntry(
    id = id,
    title = name,
    author = author,
    version = "",
    screen = screen,
    models = worksOn,
    category = categories.firstOrNull { it.isNotBlank() } ?: "DialSwap",
    sizeBytes = sizeBytes,
    previewUrl = coverUrl,
    downloadUrl = if (paid) {
        ""
    } else {
        "${DialSwapClient.API_BASE}/api/public/faces/${DialSwapClient.encodePathSegment(id)}/download"
    },
    description = description,
    tags = tags,
    sha256 = sha256,
    hasAod = hasAod
)

/**
 * Client for the public DialSwap API (https://api.dialswap.shop).
 *
 * Honesty / safety rules:
 * - Public endpoints only. No token, account, device id, or unlock header
 *   is ever sent; requests identify themselves as `HuaFace/1.2.4 (Android)`.
 * - HTTPS only, including every redirect hop, and redirects must stay on
 *   a dialswap.shop host.
 * - Responses are capped at 1 MB.
 * - Free faces only: requests send `paid=false` explicitly and any paid
 *   item that still slips through (`paid == true` or `price > 0`) is
 *   dropped while parsing, so paid faces are never shown or downloaded.
 * - Successful responses are cached on disk under
 *   `<cacheDir>/dialswap_cache/` keyed by a hash of the request parameters
 *   plus a `savedAt` timestamp. Fresh cache (< 30 min for faces, < 24 h
 *   for categories) is served without network; when the network fails, a
 *   stale cached response is returned instead of an error when available.
 */
object DialSwapClient {

    const val API_BASE = "https://api.dialswap.shop"
    private const val WEB_BASE = "https://dialswap.shop"
    private val USER_AGENT = "HuaFace/${com.awd.huaface.BuildConfig.VERSION_NAME} (Android)"
    private const val PAGE_SIZE = 24
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 18_000
    private const val MAX_RESPONSE_BYTES = 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private const val FACES_CACHE_TTL_MS = 30L * 60L * 1000L
    private const val CATEGORIES_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    private const val MAX_CACHE_FILES = 80
    private val VALID_SORTS = setOf("popular", "best", "new", "name")
    // Server-side validation patterns for the optional filters; values
    // that do not match are omitted rather than sent (HTTP 422 otherwise).
    private val RES_PATTERN = Regex("""\d{2,4}x\d{2,4}""")
    private val CATEGORY_PATTERN = Regex("""[a-z0-9][a-z0-9-]{1,31}""")

    // ---- Pure parsers (unit-testable on JVM) ----

    /**
     * Parses one `GET /api/public/faces` response. Relative preview URLs
     * become absolute `https://api.dialswap.shop/...` URLs. A bare JSON
     * array is also accepted (treated as a single page) so favorite
     * snapshots can reuse this parser.
     *
     * Free faces only: items with `paid == true` or a positive price are
     * dropped. The server [DialSwapPage.total] is kept exactly as sent so
     * paging can continue to the next page even when an item was dropped.
     */
    fun parseFacesPage(json: String, lang: String = "id"): Result<DialSwapPage> {
        return try {
            val trimmed = json.trim()
            val itemsArray: JSONArray
            val total: Int
            val page: Int
            val pageSize: Int
            if (trimmed.startsWith("[")) {
                itemsArray = JSONArray(trimmed)
                total = itemsArray.length()
                page = 1
                pageSize = itemsArray.length()
            } else {
                val root = JSONObject(trimmed)
                itemsArray = root.optJSONArray("items") ?: JSONArray()
                total = root.optInt("total", itemsArray.length()).coerceAtLeast(0)
                page = root.optInt("page", 1).coerceAtLeast(1)
                pageSize = root.optInt("pageSize", PAGE_SIZE).coerceAtLeast(0)
            }
            val items = buildList {
                for (i in 0 until itemsArray.length()) {
                    val obj = itemsArray.optJSONObject(i) ?: continue
                    // Free only, as a client-side safeguard on top of the
                    // explicit paid=false request parameter.
                    parseFace(obj)
                        ?.takeIf { face -> !face.paid && (face.priceVnd ?: 0L) <= 0L }
                        ?.let(::add)
                }
            }
            Result.success(DialSwapPage(items = items, page = page, pageSize = pageSize, total = total))
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException(if (lang == "en") "Invalid DialSwap response format: ${e.message ?: "broken JSON"}" else "Format respons DialSwap tidak valid: ${e.message ?: "JSON rusak"}")
            )
        }
    }

    /** Parses `GET /api/public/categories`: `[{"slug","name","count"}, ...]`. */
    fun parseCategories(json: String, lang: String = "id"): Result<List<DialSwapCategory>> {
        return try {
            val trimmed = json.trim()
            val arr = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("items") ?: root.optJSONArray("categories") ?: JSONArray()
            }
            val categories = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val slug = nullableString(obj, "slug") ?: continue
                    add(
                        DialSwapCategory(
                            slug = slug,
                            name = nullableString(obj, "name") ?: slug,
                            count = obj.optInt("count", 0).coerceAtLeast(0)
                        )
                    )
                }
            }
            Result.success(categories)
        } catch (e: Exception) {
            Result.failure(
                IllegalArgumentException(if (lang == "en") "Invalid DialSwap category format: ${e.message ?: "broken JSON"}" else "Format kategori DialSwap tidak valid: ${e.message ?: "JSON rusak"}")
            )
        }
    }

    /**
     * Serializes favorite faces as a snapshot in the same `items` shape the
     * API returns, so [parseFaces] can reuse [parseFacesPage]. Paid faces
     * are never written into the snapshot.
     */
    fun serializeFaces(faces: List<DialSwapFace>): String {
        val items = JSONArray()
        faces
            .filter { face -> !face.paid && (face.priceVnd ?: 0L) <= 0L }
            .forEach { items.put(faceToJson(it)) }
        return JSONObject().put("items", items).toString()
    }

    /**
     * Reads a snapshot written by [serializeFaces]; corrupt/blank input
     * yields an empty list. Paid faces in an older snapshot are dropped,
     * exactly like in a catalog page.
     */
    fun parseFaces(json: String): List<DialSwapFace> {
        if (json.isBlank()) return emptyList()
        return parseFacesPage(json).getOrNull()?.items ?: emptyList()
    }

    /** Public web page for a face on DialSwap. */
    fun facePageUrl(face: DialSwapFace, langCode: String): String {
        val lang = if (langCode.equals("en", ignoreCase = true)) "en" else "id"
        return "$WEB_BASE/$lang/faces/${encodePathSegment(face.id)}/"
    }

    // ---- Network (cached) ----

    /**
     * Fetches one page of free faces (`paid=false` is always sent; paid
     * items are also dropped while parsing). [res] is a resolution filter
     * such as `"466x466"` (null/blank = all resolutions), [category] a
     * category slug (null/blank = all), [sort] one of popular|best|new|name.
     */
    suspend fun fetchFaces(
        cacheDir: File,
        query: String,
        res: String?,
        category: String?,
        sort: String,
        page: Int,
        lang: String,
        forceRefresh: Boolean = false
    ): Result<DialSwapPage> {
        val safeSort = sort.trim().lowercase().takeIf { it in VALID_SORTS } ?: "popular"
        val safePage = page.coerceAtLeast(1)
        val safeLang = if (lang.equals("en", ignoreCase = true)) "en" else "id"
        val safeQuery = query.trim()
        val safeRes = res?.trim().orEmpty()
        val safeCategory = category?.trim().orEmpty()
        // Optional filters are only sent when they carry a valid value.
        // The server validates them strictly: an empty `category=` fails
        // its slug pattern and an empty `res=` fails its resolution
        // pattern, both with HTTP 422 (observed 2026-12-28). Omitting the
        // parameter means "all", which is what an empty filter intends.
        val validRes = safeRes.takeIf { RES_PATTERN.matches(it) }.orEmpty()
        val validCategory = safeCategory.lowercase()
            .takeIf { CATEGORY_PATTERN.matches(it) }.orEmpty()
        fun facesUrl(includeOptional: Boolean): String = buildString {
            append(API_BASE).append("/api/public/faces")
            append("?grouped=true")
            append("&sort=").append(encodeQuery(safeSort))
            append("&page=").append(safePage)
            append("&pageSize=").append(PAGE_SIZE)
            append("&lang=").append(encodeQuery(safeLang))
            if (validRes.isNotEmpty()) append("&res=").append(encodeQuery(validRes))
            if (includeOptional && safeQuery.isNotEmpty()) {
                append("&q=").append(encodeQuery(safeQuery))
            }
            if (includeOptional && validCategory.isNotEmpty()) {
                append("&category=").append(encodeQuery(validCategory))
            }
            // Free faces only, explicitly (the server already separates
            // paid faces; the parser drops any that slip through anyway).
            append("&paid=false")
        }
        val url = facesUrl(includeOptional = true)
        // Resilience: if the server ever rejects an optional parameter
        // again (HTTP 422), retry once without q/category instead of
        // showing a dead catalog. paid=false and res stay in place.
        val fallbackUrl = facesUrl(includeOptional = false).takeIf { it != url }
        val cacheKey = "faces|paid=false|q=$safeQuery|res=$safeRes|category=$safeCategory" +
            "|sort=$safeSort|page=$safePage|lang=$safeLang"
        return fetchJsonCached(
            cacheDir = cacheDir,
            cacheKey = cacheKey,
            url = url,
            ttlMs = FACES_CACHE_TTL_MS,
            forceRefresh = forceRefresh,
            whatId = "daftar watchface",
            whatEn = "the watchface list",
            lang = safeLang,
            fallbackUrl = fallbackUrl,
            parse = { body -> parseFacesPage(body, safeLang) }
        )
    }

    /** Fetches the category list, cached for 24 hours. */
    suspend fun fetchCategories(
        cacheDir: File,
        lang: String = "id"
    ): Result<List<DialSwapCategory>> {
        return fetchJsonCached(
            cacheDir = cacheDir,
            cacheKey = "categories",
            url = "$API_BASE/api/public/categories",
            ttlMs = CATEGORIES_CACHE_TTL_MS,
            forceRefresh = false,
            whatId = "kategori",
            whatEn = "categories",
            lang = if (lang.equals("en", ignoreCase = true)) "en" else "id",
            parse = { body -> parseCategories(body, lang) }
        )
    }

    // ---- Parsing helpers ----

    private fun parseFace(o: JSONObject): DialSwapFace? {
        val id = nullableString(o, "id") ?: return null
        val previews = o.optJSONObject("previewUrls")
        val coverUrl = absolutizePreview(
            previews?.let { nullableString(it, "cover") } ?: nullableString(o, "coverUrl")
        )
        val iconUrl = absolutizePreview(
            previews?.let { nullableString(it, "icon") } ?: nullableString(o, "iconUrl")
        )
        val aodUrl = absolutizePreview(
            previews?.let { nullableString(it, "aod") } ?: nullableString(o, "aodUrl")
        )
        val priceVnd = if (o.has("price") && !o.isNull("price")) {
            o.optLong("price", -1L).takeIf { it >= 0L }
        } else {
            null
        }
        return DialSwapFace(
            id = id,
            name = nullableString(o, "name").orEmpty(),
            // Author null stays empty on purpose; the UI shows "—".
            author = nullableString(o, "author").orEmpty(),
            description = nullableString(o, "description").orEmpty(),
            categories = stringList(o, "categories"),
            tags = stringList(o, "tags"),
            language = nullableString(o, "language").orEmpty(),
            screen = nullableString(o, "screen").orEmpty(),
            shape = nullableString(o, "shape").orEmpty(),
            width = o.optInt("width", 0).coerceAtLeast(0),
            height = o.optInt("height", 0).coerceAtLeast(0),
            sizeBytes = o.optLong("size", o.optLong("sizeBytes", 0L)).coerceAtLeast(0L),
            sha256 = nullableString(o, "sha256")?.lowercase(),
            coverUrl = coverUrl,
            iconUrl = iconUrl,
            aodUrl = aodUrl,
            hasAod = o.optBoolean("hasAod", false) || aodUrl != null,
            // The API sends price=null for free faces, so a positive price
            // also means paid even if the flag were missing.
            paid = o.optBoolean("paid", false) || (priceVnd ?: 0L) > 0L,
            priceVnd = priceVnd,
            downloadCount = o.optLong("downloadCount", 0L).coerceAtLeast(0L),
            likeCount = o.optLong("likeCount", 0L).coerceAtLeast(0L),
            worksOn = worksOnList(o),
            xmlFace = o.optBoolean("xmlFace", o.optBoolean("xml_face", false))
        )
    }

    private fun faceToJson(face: DialSwapFace): JSONObject = JSONObject().apply {
        put("id", face.id)
        put("name", face.name)
        put("author", face.author)
        put("description", face.description)
        put("categories", JSONArray(face.categories))
        put("tags", JSONArray(face.tags))
        put("language", face.language)
        put("screen", face.screen)
        put("shape", face.shape)
        put("width", face.width)
        put("height", face.height)
        put("size", face.sizeBytes)
        put("sha256", face.sha256 ?: JSONObject.NULL)
        put("hasAod", face.hasAod)
        put("xmlFace", face.xmlFace)
        put("price", face.priceVnd ?: JSONObject.NULL)
        put("paid", face.paid)
        put("downloadCount", face.downloadCount)
        put("likeCount", face.likeCount)
        put(
            "previewUrls",
            JSONObject().apply {
                put("cover", face.coverUrl ?: JSONObject.NULL)
                put("icon", face.iconUrl ?: JSONObject.NULL)
                put("aod", face.aodUrl ?: JSONObject.NULL)
            }
        )
        val worksOn = JSONArray()
        face.worksOn.forEach { worksOn.put(JSONObject().put("watch", it)) }
        put("worksOn", worksOn)
    }

    /** Trimmed string value, or null when missing / JSON null / blank. */
    private fun nullableString(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        return o.optString(key).trim()
            .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
    }

    /** String list from a JSON array; object elements contribute slug/name. */
    private fun stringList(o: JSONObject, key: String): List<String> {
        val arr = o.optJSONArray(key) ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) continue
                val obj = arr.optJSONObject(i)
                val value = if (obj != null) {
                    nullableString(obj, "slug") ?: nullableString(obj, "name")
                } else {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }
                }
                if (!value.isNullOrEmpty() && value !in this) add(value)
            }
        }
    }

    /** `worksOn: [{watch, people}]` (or plain strings in snapshots) -> watch names. */
    private fun worksOnList(o: JSONObject): List<String> {
        val arr = o.optJSONArray("worksOn") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                if (arr.isNull(i)) continue
                val obj = arr.optJSONObject(i)
                val value = if (obj != null) {
                    nullableString(obj, "watch")
                        ?: nullableString(obj, "name")
                        ?: nullableString(obj, "model")
                } else {
                    arr.optString(i).trim().takeIf { it.isNotEmpty() }
                }
                if (!value.isNullOrEmpty() && value !in this) add(value)
            }
        }
    }

    /**
     * Makes a preview URL absolute and HTTPS. Relative paths resolve
     * against [API_BASE]; plain-http URLs are only upgraded for
     * dialswap.shop hosts, anything else non-HTTPS is dropped.
     */
    private fun absolutizePreview(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        return when {
            url.isEmpty() -> null
            url.startsWith("https://", ignoreCase = true) -> url
            url.startsWith("//") -> "https:$url"
            url.startsWith("/") -> API_BASE + url
            url.startsWith("http://", ignoreCase = true) -> {
                val host = try {
                    URI(url).host.orEmpty()
                } catch (_: Exception) {
                    ""
                }
                if (host.equals("dialswap.shop", ignoreCase = true) ||
                    host.endsWith(".dialswap.shop", ignoreCase = true)
                ) {
                    "https://" + url.substring("http://".length)
                } else {
                    null
                }
            }
            url.contains("://") -> null
            else -> "$API_BASE/$url"
        }
    }

    // ---- HTTP + disk cache ----

    private data class CachedBody(val savedAtMillis: Long, val body: String)

    private suspend fun <T> fetchJsonCached(
        cacheDir: File,
        cacheKey: String,
        url: String,
        ttlMs: Long,
        forceRefresh: Boolean,
        whatId: String,
        whatEn: String,
        lang: String,
        fallbackUrl: String? = null,
        parse: (String) -> Result<T>
    ): Result<T> = withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "dialswap_cache")
        val cacheFile = File(dir, "${sha256Hex(cacheKey)}.json")
        val cached = readCache(cacheFile)
        val cachedParsed = cached?.let { parse(it.body).getOrNull() }
        if (!forceRefresh && cached != null && cachedParsed != null) {
            val ageMs = System.currentTimeMillis() - cached.savedAtMillis
            if (ageMs in 0 until ttlMs) {
                return@withContext Result.success(cachedParsed)
            }
        }
        try {
            val body = try {
                httpGetHttps(url, lang)
            } catch (e: DialSwapHttpException) {
                if (e.code == 422 && fallbackUrl != null) {
                    httpGetHttps(fallbackUrl, lang)
                } else {
                    throw e
                }
            }
            val parsed = parse(body)
            parsed.onSuccess { writeCache(dir, cacheFile, body) }
            when {
                parsed.isSuccess -> parsed
                cachedParsed != null -> Result.success(cachedParsed)
                else -> parsed
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cachedParsed != null) {
                Result.success(cachedParsed)
            } else {
                Result.failure(
                    IllegalStateException(
                        if (lang == "en") {
                            "Could not load $whatEn from DialSwap: " +
                                (e.message ?: "check your internet connection")
                        } else {
                            "Gagal memuat $whatId dari DialSwap: " +
                                (e.message ?: "periksa koneksi internet")
                        }
                    )
                )
            }
        }
    }

    private fun readCache(file: File): CachedBody? {
        return try {
            if (!file.isFile) return null
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val body = root.optString("body")
            if (body.isEmpty()) return null
            CachedBody(savedAtMillis = root.optLong("savedAt", 0L), body = body)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeCache(dir: File, file: File, body: String) {
        try {
            dir.mkdirs()
            val wrapper = JSONObject()
                .put("savedAt", System.currentTimeMillis())
                .put("body", body)
                .toString()
            val tmp = File(dir, "${file.name}.${Thread.currentThread().id}.${System.nanoTime()}.tmp")
            tmp.writeText(wrapper, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(wrapper, Charsets.UTF_8)
                tmp.delete()
            }
            // Keep the cache bounded: drop the oldest entries.
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            if (files.size > MAX_CACHE_FILES) {
                files.take(files.size - MAX_CACHE_FILES).forEach { it.delete() }
            }
        } catch (_: Exception) {
            // Cache is best-effort; a failed write must not fail the request.
        }
    }

    /**
     * GET with manual redirect handling: every hop must stay HTTPS on a
     * dialswap.shop host. Sends only Accept + the honest User-Agent —
     * no token, device id, or unlock header.
     */
    private fun httpGetHttps(url: String, lang: String): String {
        var current = url
        repeat(MAX_REDIRECTS + 1) { hop ->
            requireDialSwapHttps(current, lang)
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            try {
                val code = conn.responseCode
                when {
                    code in 300..399 -> {
                        val location = conn.getHeaderField("Location")?.trim()
                        if (location.isNullOrEmpty()) {
                            throw IllegalStateException(
                                if (lang == "en") "DialSwap redirected (HTTP $code) without a destination."
                                else "Server DialSwap mengalihkan (HTTP $code) tanpa alamat tujuan."
                            )
                        }
                        if (hop == MAX_REDIRECTS) {
                            throw IllegalStateException(
                                if (lang == "en") "Too many redirects from DialSwap (more than $MAX_REDIRECTS)."
                                else "Terlalu banyak pengalihan dari DialSwap (lebih dari $MAX_REDIRECTS kali)."
                            )
                        }
                        current = URI(current).resolve(location).toString()
                    }
                    code in 200..299 -> {
                        val bytes = conn.inputStream.use { input ->
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(8192)
                            var total = 0
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_RESPONSE_BYTES) {
                                    throw IllegalStateException(
                                    if (lang == "en") "DialSwap response exceeded the 1 MB safety limit."
                                    else "Respons DialSwap melebihi batas aman 1 MB."
                                )
                                }
                                out.write(buf, 0, read)
                            }
                            out.toByteArray()
                        }
                        return String(bytes, Charsets.UTF_8)
                    }
                    else -> throw DialSwapHttpException(
                        code,
                        if (lang == "en") "DialSwap server returned HTTP $code."
                        else "Server DialSwap mengembalikan HTTP $code."
                    )
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException(
            if (lang == "en") "Too many redirects from DialSwap (more than $MAX_REDIRECTS)."
            else "Terlalu banyak pengalihan dari DialSwap (lebih dari $MAX_REDIRECTS kali)."
        )
    }

    /** HTTP failure carrying the status code, for the 422 fallback retry. */
    private class DialSwapHttpException(val code: Int, message: String) :
        IllegalStateException(message)

    private fun requireDialSwapHttps(url: String, lang: String) {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            throw IllegalStateException(
                if (lang == "en") "Invalid DialSwap address." else "Alamat DialSwap tidak valid."
            )
        }
        val host = uri.host.orEmpty()
        if (!uri.scheme.equals("https", ignoreCase = true) ||
            !(host.equals("dialswap.shop", ignoreCase = true) ||
                host.endsWith(".dialswap.shop", ignoreCase = true))
        ) {
            throw IllegalStateException(
                if (lang == "en") "DialSwap address rejected: must be https:// on dialswap.shop."
                else "Alamat DialSwap ditolak: harus https:// di dialswap.shop."
            )
        }
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encodeQuery(value: String): String = URLEncoder.encode(value, "UTF-8")

    /** Percent-encodes one URL path segment (ids are expected to be simple). */
    internal fun encodePathSegment(value: String): String {
        val out = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt().toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' ||
                c == '-' || c == '.' || c == '_' || c == '~'
            ) {
                out.append(c)
            } else {
                out.append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
        }
        return out.toString()
    }
}
