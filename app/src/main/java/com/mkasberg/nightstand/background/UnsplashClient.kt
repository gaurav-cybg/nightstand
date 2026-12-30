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
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.collections.ArrayDeque

/** Curated safe-for-work wallpaper categories + pure global random mode ("variety"). */
object UnsplashCategories {
    val VARIETY_QUERIES = listOf(
        // Nature & landscapes
        "alpine lake reflection", "autumn foliage", "botanical macro", "canyon aerial", "cherry blossom",
        "coral reef underwater", "coastal cliffs", "desert dunes", "foggy marshland", "geothermal springs",
        "glacier ice", "golden hour meadow", "greenhouse interior", "japanese garden", "lavender field",
        "misty forest", "morning dew grass", "mountain sunrise", "ocean waves aerial", "orchid macro",
        "pastel sky clouds", "pine forest", "rainforest canopy", "redwood forest", "sandstone arch",
        "sea stack coastline", "snowy peaks", "tropical waterfall", "volcano crater", "wetland sunrise",
        "wildflower meadow", "zen rock garden",
        // Sky & space
        "aurora borealis", "blue hour city", "comet tail", "crescent moon", "full moon rise",
        "galaxy spiral", "milky way arch", "nebula colorful", "night sky star trails", "northern lights",
        "solar corona", "starry milky way", "sunset silhouette", "twilight gradient",
        // Architecture & interiors
        "art deco lobby", "bamboo architecture", "baroque ceiling", "brutalist concrete", "cathedral interior",
        "colonnade courtyard", "floating staircase", "gothic arch", "green rooftop", "industrial loft",
        "japanese tatami room", "library stacks", "lighthouse cliff", "medieval castle", "minimalist bedroom",
        "moroccan riad", "nordic cabin", "pier sunset", "rooftop garden", "scandinavian interior",
        "skyscraper glass", "temple pagoda", "venetian canal", "villa terrace", "windmill countryside",
        // Animals & wildlife
        "african elephant", "arctic fox", "bald eagle", "bengal tiger", "giant panda", "giraffe savannah",
        "gray wolf", "humpback whale breaching", "koala eucalyptus", "kingfisher bird", "leopard rest",
        "lion pride", "macaw parrot", "meerkat lookout", "octopus reef", "red panda tree", "sea otter",
        "seahorse coral", "snow leopard", "swan lake", "toucan beak", "turtle reef", "zebra herd",
        // Abstract & art
        "abstract watercolor", "art nouveau poster", "baroque painting", "bauhaus geometry", "charcoal sketch",
        "cubist artwork", "digital fractal", "impressionist landscape", "ink wash painting", "mosaic tile",
        "oil painting texture", "pointillism art", "pop art print", "surrealist collage", "ukiyo-e print",
        "watercolor splash", "zentangle pattern",
        // Food & drink
        "artisan bread loaf", "coffee latte art", "fruit tart", "gelato scoops", "green matcha latte",
        "handmade sushi", "herb garden", "hot chocolate mug", "iced tea glass", "macaron tower",
        "olive oil drizzle", "pasta bowl", "pizza margherita", "salad bowl fresh", "strawberry shortcake",
        "sushi platter", "tea ceremony", "tropical smoothie", "vanilla bean", "wheat field golden",
        // Transport & travel
        "antique steam train", "bicycle path", "cable car mountain", "classic car road", "convertible coast",
        "ferry boat sunset", "hot air balloon", "luxury yacht", "motorcycle open road", "sailboat regatta",
        "vintage scooter", "vintage train station",
        // Sports & activity
        "climbing rock face", "kayaking river", "morning yoga", "mountain biking trail", "surfing wave",
        "swimming lap pool", "trail running forest",
        // Minerals & gems
        "crystal geode", "diamond rough", "emerald rough", "fossil ammonite", "geode slice", "gold nugget",
        "mineral specimen", "opal fire", "quartz cluster", "ruby gemstone", "sapphire crystal",
        // Seasons & weather
        "autumn maple leaves", "blizzard snow", "cherry blossom spring", "frosty window", "lightning storm",
        "monsoon clouds", "rainbow after rain", "spring blossoms", "summer beach", "thunderstorm clouds",
        "winter snowfall",
    )

    val PRESETS: List<Pair<String, String>> = listOf(
        "variety" to "Wild Variety",
        "architecture minimalist" to "Architecture",
        "abstract art colorful" to "Abstract",
        "space galaxy nebula" to "Space",
        "ocean waves aerial" to "Ocean",
        "mountains sunset" to "Mountains",
        "city skyline night" to "City",
        "misty forest" to "Forest",
        "desert dunes" to "Desert",
        "tropical waterfall" to "Waterfall",
        "aurora borealis" to "Aurora",
        "starry milky way" to "Night Sky",
        "japanese garden" to "Japanese Garden",
        "nordic cabin" to "Nordic Cabin",
        "lavender field" to "Lavender Field",
        "coral reef underwater" to "Coral Reef",
        "giant panda" to "Panda",
        "bengal tiger" to "Tiger",
        "african elephant" to "Elephant",
        "koala eucalyptus" to "Koala",
        "artisan bread loaf" to "Food",
        "hot air balloon" to "Hot Air Balloon",
        "luxury yacht" to "Yacht",
        "sailboat regatta" to "Sailboat",
        "climbing rock face" to "Climbing",
        "crystal geode" to "Geode",
        "autumn maple leaves" to "Autumn",
        "winter snowfall" to "Winter",
        "spring blossoms" to "Spring",
        "summer beach" to "Summer",
        "impressionist landscape" to "Impressionism",
        "ukiyo-e print" to "Ukiyo-e",
        "bauhaus geometry" to "Bauhaus",
        "zen rock garden" to "Zen Garden",
        "moroccan riad" to "Moroccan",
        "venetian canal" to "Venice",
        "snow leopard" to "Snow Leopard",
        "red panda tree" to "Red Panda",
        "sea otter" to "Sea Otter",
        "kingfisher bird" to "Kingfisher",
        "peacock tail" to "Peacock",
        "sea stack coastline" to "Sea Stack",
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
 * - For "variety" mode: uses `GET /photos/random?count=30&orientation=landscape&content_filter=high`
 *   mixed with random queries from 130+ diverse SFW topics, then shuffles the pool and avoids
 *   repeating the same category or the exact same wallpaper back-to-back.
 * - For specific styles: uses `GET /search/photos` with `orientation=landscape`, `content_filter=high`,
 *   `per_page=30`, and random pages.
 * - Tracks `X-Ratelimit-Limit` / `X-Ratelimit-Remaining` (demo tier is 50 JSON requests/hour).
 * - Image downloads from `images.unsplash.com` do NOT count against the API quota.
 * - Persists up to [MAX_CACHED_WALLPAPERS] wallpapers (URLs + JPEG files on disk).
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

    /** Last N query types used, so the same category doesn't dominate consecutive picks. */
    private val recentQueries = ArrayDeque<String>(20)
    private const val RECENT_QUERY_CAP = 20
    /** Last wallpaper id picked per query, so the exact same image isn't served back-to-back. */
    private val lastPickedIdPerQuery = HashMap<String, String>()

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
     * Picks a wallpaper for [key], [query], [slot], and swipe [shift].
     * Returns a local cached [File] if already downloaded, or the 960x480 CDN URL.
     */
    suspend fun pick(key: String, query: String, slot: Long?, shift: Int): Any? = mutex.withLock {
        setAccessKey(key)
        val isVariety = query == "variety" || query.isBlank()
        val matching = if (isVariety) pool else pool.filter { it.query == query }

        val now = System.currentTimeMillis()
        val canFetchMore = accessKey.isNotEmpty() &&
            now >= rateLimitCooldownUntilMs &&
            (_rateLimitRemaining.value?.let { it > MIN_REMAINING_BEFORE_PAUSE } ?: true)

        if (matching.size < 15 && canFetchMore) {
            if (isVariety) fetchRandomBatchLocked() else fetchSearchBatchLocked(query)
        }

        var candidates = if (isVariety) pool else pool.filter { it.query == query }.ifEmpty { pool }
        if (isVariety) {
            // Prefer wallpapers whose category hasn't been used recently, so the same type
            // doesn't repeat back-to-back. Fall back to the full pool if that leaves nothing.
            val fresh = candidates.filter { it.query !in recentQueries }
            if (fresh.isNotEmpty()) candidates = fresh
            // Never serve the exact same wallpaper id twice in a row for a given category.
            val deduped = candidates.filter { it.id != lastPickedIdPerQuery[it.query] }
            if (deduped.isNotEmpty()) candidates = deduped
        }
        if (candidates.isEmpty()) return@withLock null

        val baseIndex = if (slot != null) Math.floorMod(slot, candidates.size.toLong()).toInt() else 0
        val index = Math.floorMod(baseIndex + shift, candidates.size)
        val chosen = candidates[index]

        // Remember what we just served so it isn't repeated next time.
        recentQueries.addLast(chosen.query)
        while (recentQueries.size > RECENT_QUERY_CAP) recentQueries.removeFirst()
        lastPickedIdPerQuery[chosen.query] = chosen.id

        val local = localImageFile(chosen.id)
        if (local != null && local.exists() && local.length() > 0L) {
            return@withLock local
        }

        val saved = downloadImageToDisk(chosen)
        return@withLock saved ?: chosen.url
    }

    /** Manually fetches another batch of up to 30 completely random/varied wallpapers if quota allows. */
    suspend fun fetchMore(key: String, query: String): Boolean = mutex.withLock {
        setAccessKey(key)
        if (accessKey.isEmpty()) {
            _lastError.value = "Enter your Unsplash access key first"
            return@withLock false
        }
        if (System.currentTimeMillis() < rateLimitCooldownUntilMs) {
            _lastError.value = "Rate limit reached — rotating cached wallpapers"
            return@withLock false
        }
        if (query == "variety" || query.isBlank()) {
            // Pure global random ~40% of the time, otherwise a random category query for maximum
            // diversity across the full category list.
            if (Math.random() < 0.4) {
                fetchRandomBatchLocked()
            } else {
                fetchSearchBatchLocked(UnsplashCategories.VARIETY_QUERIES.random(), tag = "variety")
            }
        } else {
            fetchSearchBatchLocked(query)
        }
    }

    /** Uses `GET /photos/random?count=30` to grab 30 genuinely random safe-for-work landscape photos. */
    private suspend fun fetchRandomBatchLocked(): Boolean {
        val url = "https://api.unsplash.com/photos/random".toHttpUrl().newBuilder()
            .addQueryParameter("count", "30")
            .addQueryParameter("orientation", "landscape")
            .addQueryParameter("content_filter", "high")
            .build()
        return executePhotoRequestLocked(url, tag = "variety") { body ->
            json.decodeFromString(ListSerializer(Photo.serializer()), body)
        }
    }

    private suspend fun fetchSearchBatchLocked(query: String, tag: String = query): Boolean {
        val nextPage = (pageByQuery[query] ?: (1..5).random())
        val url = "https://api.unsplash.com/search/photos".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("orientation", "landscape")
            .addQueryParameter("content_filter", "high")
            .addQueryParameter("per_page", "30")
            .addQueryParameter("page", nextPage.toString())
            .build()
        return executePhotoRequestLocked(url, tag = tag) { body ->
            val results = json.decodeFromString(SearchResponse.serializer(), body).results
            pageByQuery[query] = if (results.isEmpty() || nextPage >= 10) 1 else nextPage + 1
            results
        }
    }

    private suspend fun executePhotoRequestLocked(
        url: okhttp3.HttpUrl,
        tag: String,
        parsePhotos: (String) -> List<Photo>,
    ): Boolean {
        return runCatching {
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

                val photos = parsePhotos(resp.body.string())
                if (photos.isEmpty()) return@use false

                val existingIds = pool.mapTo(HashSet()) { it.id }
                var added = 0
                for (photo in photos) {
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
                        CachedWallpaper(
                            id = photo.id,
                            url = sizedUrl,
                            query = tag,
                            author = photo.user?.name.orEmpty(),
                        ),
                    )
                    existingIds.add(photo.id)
                    added++
                }

                // Shuffle the entire pool so consecutive wallpapers are wildly different!
                pool.shuffle()

                // Enforce max 100 cached wallpapers (remove excess and their image files).
                while (pool.size > MAX_CACHED_WALLPAPERS) {
                    val evicted = pool.removeAt(pool.lastIndex)
                    runCatching { localImageFile(evicted.id)?.delete() }
                }

                _lastError.value = null
                saveToDisk()
                Log.i(TAG, "Fetched $added new '$tag' wallpapers (pool=${pool.size}, remaining=${_rateLimitRemaining.value})")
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
