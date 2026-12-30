package com.mkasberg.nightstand.background

import android.content.Context
import android.util.Log
import com.mkasberg.nightstand.weather.await
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** Curated safe-for-work wallpaper categories for wide visual variety. */
object UnsplashCategories {
    val VARIETY_QUERIES = listOf(
        "architecture minimalist",
        "ocean waves aerial",
        "mountains sunset",
        "abstract art colorful",
        "space galaxy nebula",
        "city skyline night",
        "misty forest",
        "desert dunes",
        "japanese garden",
        "coastal cliffs",
        "aurora borealis",
        "modern interior aesthetic",
    )

    val PRESETS: List<Pair<String, String>> = listOf(
        "variety" to "Variety",
        "architecture minimalist" to "Architecture",
        "abstract art colorful" to "Abstract",
        "space galaxy nebula" to "Space",
        "ocean waves aerial" to "Ocean",
        "mountains sunset" to "Mountains",
        "city skyline night" to "City",
        "misty forest" to "Forest",
    )
}

@Serializable
data class CachedWallpaper(
    val id: String,
    val url: String,
    val query: String,
    val author: String = "",
)

@Serializable
private data class UnsplashDiskCache(
    val items: List<CachedWallpaper> = emptyList(),
    val pageByQuery: Map<String, Int> = emptyMap(),
)

/**
 * Unsplash wallpaper client following https://unsplash.com/documentation:
 * - Uses `GET /search/photos` with `orientation=landscape`, `content_filter=high`, `per_page=30`.
 * - Tracks `X-Ratelimit-Limit` / `X-Ratelimit-Remaining` (demo tier is 50 JSON requests/hour).
 * - Image downloads from `images.unsplash.com` do NOT count against the API quota.
 * - Persists up to [MAX_CACHED_WALLPAPERS] wallpapers (URLs + JPEG files on disk).
 * - Never blocks user swipes: rotates smoothly through cached wallpapers whenever offline or rate-limited.
 */
object UnsplashClient {
    private const val TAG = "UnsplashClient"
    const val TARGET_WIDTH = 960
    const val TARGET_HEIGHT = 480
    const val MAX_CACHED_WALLPAPERS = 100
    private const val MIN_REMAINING_BEFORE_PAUSE = 2
    private const val RATE_LIMIT_COOLDOWN_MS = 15L * 60L * 1000L

    @Volatile private var accessKey: String = ""

    fun setAccessKey(key: String) {
        val trimmed = key.trim()
        if (trimmed != accessKey) {
            accessKey = trimmed
            _lastError.value = if (trimmed.isEmpty()) "Enter your Unsplash access key" else null
        }
    }

    private val json by lazy { Json { ignoreUnknownKeys = true } }
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
    private val mutex = Mutex()

    private var metaFile: File? = null
    private var imagesDir: File? = null
    private var initialized = false

    private val pool = ArrayList<CachedWallpaper>()
    private val pageByQuery = HashMap<String, Int>()
    @Volatile private var rateLimitCooldownUntilMs = 0L

    private val _cachedCount = MutableStateFlow(0)
    val cachedCount: StateFlow<Int> = _cachedCount.asStateFlow()

    private val _rateLimitRemaining = MutableStateFlow<Int?>(null)
    val rateLimitRemaining: StateFlow<Int?> = _rateLimitRemaining.asStateFlow()

    private val _rateLimitTotal = MutableStateFlow<Int?>(null)
    val rateLimitTotal: StateFlow<Int?> = _rateLimitTotal.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Serializable
    private data class SearchResponse(val results: List<Photo> = emptyList())

    @Serializable
    private data class Photo(
        val id: String,
        val urls: Urls,
        val user: PhotoUser? = null,
    )

    @Serializable
    private data class PhotoUser(val name: String = "")

    @Serializable
    private data class Urls(val raw: String)

    /** Call once from Application.onCreate() so the 100-wallpaper pool persists across restarts. */
    fun init(context: Context) {
        if (initialized) return
        val dir = File(context.filesDir, "unsplash")
        val imgDir = File(dir, "images")
        dir.mkdirs()
        imgDir.mkdirs()
        metaFile = File(dir, "cache.json")
        imagesDir = imgDir
        initialized = true
        loadFromDisk()
    }

    private fun loadFromDisk() {
        val file = metaFile ?: return
        if (!file.exists()) return
        runCatching {
            val loaded = json.decodeFromString(UnsplashDiskCache.serializer(), file.readText())
            pool.clear()
            pool.addAll(loaded.items.take(MAX_CACHED_WALLPAPERS))
            pageByQuery.clear()
            pageByQuery.putAll(loaded.pageByQuery)
            _cachedCount.value = pool.size
        }.onFailure {
            Log.w(TAG, "Failed to load disk cache: ${it.message}")
        }
    }

    private fun saveToDisk() {
        val file = metaFile ?: return
        runCatching {
            val snapshot = UnsplashDiskCache(
                items = pool.take(MAX_CACHED_WALLPAPERS),
                pageByQuery = pageByQuery.toMap(),
            )
            file.writeText(json.encodeToString(snapshot))
            _cachedCount.value = pool.size
        }.onFailure {
            Log.w(TAG, "Failed to save disk cache: ${it.message}")
        }
    }

    private fun localImageFile(id: String): File? =
        imagesDir?.let { File(it, "$id.jpg") }

    /**
     * Picks a wallpaper for [query], [slot], and swipe [shift].
     * Returns a local cached [File] if already downloaded, or the 960x480 CDN URL.
     * Never fails with a blank screen if any cached wallpaper exists.
     */
    suspend fun pick(key: String, query: String, slot: Long?, shift: Int): Any? = mutex.withLock {
        setAccessKey(key)
        val effectiveQuery = resolveQuery(query, slot, shift)
        val matching = if (query == "variety" || query.isBlank()) {
            pool
        } else {
            pool.filter { it.query == query }
        }

        val now = System.currentTimeMillis()
        val canFetchMore = accessKey.isNotEmpty() &&
            now >= rateLimitCooldownUntilMs &&
            (_rateLimitRemaining.value?.let { it > MIN_REMAINING_BEFORE_PAUSE } ?: true)

        // Fetch a batch of 30 when this category has fewer than 15 cached photos (or pool is empty).
        if (matching.size < 15 && canFetchMore) {
            fetchBatchLocked(if (query == "variety" || query.isBlank()) effectiveQuery else query)
        }

        // Re-select from matching first, falling back to ANY cached wallpaper so we never show black.
        val candidates = if (query == "variety" || query.isBlank()) {
            pool
        } else {
            pool.filter { it.query == query }.ifEmpty { pool }
        }
        if (candidates.isEmpty()) return@withLock null

        val baseIndex = if (slot != null) Math.floorMod(slot, candidates.size.toLong()).toInt() else 0
        val index = Math.floorMod(baseIndex + shift, candidates.size)
        val chosen = candidates[index]

        val local = localImageFile(chosen.id)
        if (local != null && local.exists() && local.length() > 0L) {
            return@withLock local
        }

        // Best-effort download to disk (images.unsplash.com does NOT count toward the 50/hr API limit).
        val saved = downloadImageToDisk(chosen)
        return@withLock saved ?: chosen.url
    }

    /** Manually fetches another batch of up to 30 wallpapers for [query] if quota allows. */
    suspend fun fetchMore(key: String, query: String): Boolean = mutex.withLock {
        setAccessKey(key)
        if (accessKey.isEmpty()) {
            _lastError.value = "Enter your Unsplash access key first"
            return@withLock false
        }
        val now = System.currentTimeMillis()
        if (now < rateLimitCooldownUntilMs) {
            _lastError.value = "Rate limit reached — rotating cached wallpapers"
            return@withLock false
        }
        val targetQuery = if (query == "variety" || query.isBlank()) {
            UnsplashCategories.VARIETY_QUERIES.random()
        } else {
            query
        }
        fetchBatchLocked(targetQuery)
    }

    private fun resolveQuery(query: String, slot: Long?, shift: Int): String {
        if (query != "variety" && query.isNotBlank()) return query
        val queries = UnsplashCategories.VARIETY_QUERIES
        val bucket = (slot ?: 0L) + Math.floorDiv(shift, 10)
        return queries[Math.floorMod(bucket, queries.size.toLong()).toInt()]
    }

    private suspend fun fetchBatchLocked(query: String): Boolean {
        val nextPage = (pageByQuery[query] ?: 0) + 1
        return runCatching {
            val url = "https://api.unsplash.com/search/photos".toHttpUrl().newBuilder()
                .addQueryParameter("query", query)
                .addQueryParameter("orientation", "landscape")
                .addQueryParameter("content_filter", "high")
                .addQueryParameter("per_page", "30")
                .addQueryParameter("page", nextPage.toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Client-ID $accessKey")
                .header("Accept-Version", "v1")
                .build()

            http.newCall(req).await().use { resp ->
                resp.header("X-Ratelimit-Limit")?.toIntOrNull()?.let { _rateLimitTotal.value = it }
                resp.header("X-Ratelimit-Remaining")?.toIntOrNull()?.let { remaining ->
                    _rateLimitRemaining.value = remaining
                    if (remaining <= MIN_REMAINING_BEFORE_PAUSE) {
                        rateLimitCooldownUntilMs = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
                    }
                }

                if (resp.code == 403 || resp.code == 429) {
                    Log.w(TAG, "Unsplash rate limited (HTTP ${resp.code}); pausing fetches and rotating cache")
                    rateLimitCooldownUntilMs = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
                    _lastError.value = "API limit reached — rotating ${pool.size} cached wallpapers"
                    return@use false
                }
                if (!resp.isSuccessful) {
                    Log.e(TAG, "Unsplash HTTP ${resp.code}: ${resp.message}")
                    _lastError.value = "Unsplash error (${resp.code}) — using cache"
                    return@use false
                }

                val parsed = json.decodeFromString(SearchResponse.serializer(), resp.body.string())
                if (parsed.results.isEmpty()) {
                    // Reset page so future fetches loop back to page 1.
                    pageByQuery[query] = 0
                    saveToDisk()
                    return@use false
                }

                pageByQuery[query] = if (nextPage >= 10) 0 else nextPage
                val existingIds = pool.mapTo(HashSet()) { it.id }
                var added = 0
                for (photo in parsed.results) {
                    if (photo.id in existingIds) continue
                    val sizedUrl = photo.urls.raw.toHttpUrl().newBuilder()
                        .addQueryParameter("w", TARGET_WIDTH.toString())
                        .addQueryParameter("h", TARGET_HEIGHT.toString())
                        .addQueryParameter("fit", "crop")
                        .addQueryParameter("q", "85")
                        .addQueryParameter("auto", "format")
                        .build()
                        .toString()
                    pool.add(
                        0,
                        CachedWallpaper(
                            id = photo.id,
                            url = sizedUrl,
                            query = query,
                            author = photo.user?.name.orEmpty(),
                        ),
                    )
                    existingIds.add(photo.id)
                    added++
                }

                // Enforce max 100 cached wallpapers (remove oldest entries and their image files).
                while (pool.size > MAX_CACHED_WALLPAPERS) {
                    val evicted = pool.removeAt(pool.lastIndex)
                    runCatching { localImageFile(evicted.id)?.delete() }
                }

                _lastError.value = null
                saveToDisk()
                Log.i(TAG, "Fetched $added new '$query' wallpapers (pool=${pool.size}, remaining=${_rateLimitRemaining.value})")
                added > 0
            }
        }.getOrElse { e ->
            Log.e(TAG, "Unsplash fetch failed: ${e.message}")
            _lastError.value = "Offline — rotating ${pool.size} cached wallpapers"
            false
        }
    }

    private suspend fun downloadImageToDisk(item: CachedWallpaper): File? {
        val target = localImageFile(item.id) ?: return null
        return runCatching {
            val req = Request.Builder().url(item.url).build()
            http.newCall(req).await().use { resp ->
                if (!resp.isSuccessful) return@use null
                val tmp = File(target.parentFile, "${item.id}.tmp")
                resp.body.byteStream().use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (tmp.length() > 0L) {
                    tmp.renameTo(target)
                    target
                } else {
                    tmp.delete()
                    null
                }
            }
        }.getOrNull()
    }
}
