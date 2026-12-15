package com.primadex.drawingandstory.story

import android.content.Context
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class IconifySvgData(
    val id: String,
    val prefix: String,
    val width: Float,
    val height: Float,
    val body: String
)

/**
 * Offline-first Iconify Multicolor SVG Repository backed by 8,167+ bundled
 * OpenMoji, Fluent Emoji Flat, and Flat Color Icons in assets/iconify/,
 * with optional live api.iconify.design fallback + disk cache.
 */
object IconifyRepository {

    private val memoryCache = ConcurrentHashMap<String, IconifySvgData>()
    private var catalogEntries: List<Pair<String, String>>? = null
    private val catalogLock = Any()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "into", "your", "how",
        "what", "why", "when", "where", "icon", "image", "illustration", "drawing",
        "show", "about", "of", "in", "on", "to", "a", "an", "is", "are"
    )

    private val SYNONYMS = mapOf(
        "heart" to listOf("anatomical-heart", "beating-heart", "red-heart"),
        "cardiac" to listOf("anatomical-heart", "beating-heart"),
        "blood" to listOf("drop-of-blood", "syringe"),
        "lung" to listOf("lungs"),
        "lungs" to listOf("lungs"),
        "breath" to listOf("lungs", "wind-face"),
        "oxygen" to listOf("lungs", "bubbles", "wind-face"),
        "brain" to listOf("brain"),
        "mind" to listOf("brain", "light-bulb"),
        "neuron" to listOf("brain", "high-voltage"),
        "think" to listOf("thinking-face", "brain", "light-bulb"),
        "idea" to listOf("light-bulb"),
        "bulb" to listOf("light-bulb"),
        "sun" to listOf("sun", "sun-with-face"),
        "solar" to listOf("sun", "high-voltage", "battery"),
        "electricity" to listOf("high-voltage", "electric-plug", "battery"),
        "energy" to listOf("high-voltage", "battery", "sun"),
        "power" to listOf("high-voltage", "battery"),
        "water" to listOf("droplet", "water-wave", "potable-water"),
        "rain" to listOf("cloud-with-rain", "umbrella-with-rain-drops"),
        "cloud" to listOf("cloud", "sun-behind-cloud"),
        "ocean" to listOf("water-wave"),
        "earth" to listOf("globe-showing-asia-australia", "globe-showing-americas", "globe"),
        "world" to listOf("globe-showing-europe-africa", "globe-showing-americas"),
        "planet" to listOf("ringed-planet", "globe-showing-americas"),
        "space" to listOf("rocket", "milky-way", "ringed-planet"),
        "rocket" to listOf("rocket"),
        "airplane" to listOf("airplane", "airplane-departure"),
        "plane" to listOf("airplane"),
        "fly" to listOf("airplane", "bird"),
        "bird" to listOf("bird"),
        "tree" to listOf("deciduous-tree", "evergreen-tree"),
        "plant" to listOf("seedling", "potted-plant", "herb"),
        "leaf" to listOf("leaf-fluttering-in-wind", "herb"),
        "photosynthesis" to listOf("herb", "sun", "seedling"),
        "flower" to listOf("blossom", "sunflower"),
        "dna" to listOf("dna"),
        "cell" to listOf("microbe", "petri-dish"),
        "science" to listOf("microscope", "alembic", "test-tube"),
        "lab" to listOf("microscope", "test-tube"),
        "microscope" to listOf("microscope"),
        "atom" to listOf("atom-symbol"),
        "computer" to listOf("laptop", "desktop-computer"),
        "ai" to listOf("robot", "brain", "sparkles"),
        "robot" to listOf("robot"),
        "code" to listOf("laptop", "gear"),
        "book" to listOf("open-book", "books"),
        "learn" to listOf("open-book", "graduation-cap"),
        "school" to listOf("school", "graduation-cap", "backpack"),
        "student" to listOf("student", "man-student", "woman-student"),
        "teacher" to listOf("teacher", "woman-teacher", "man-teacher"),
        "money" to listOf("money-bag", "coin", "dollar-banknote"),
        "chart" to listOf("chart-increasing", "bar-chart"),
        "growth" to listOf("chart-increasing", "seedling"),
        "time" to listOf("alarm-clock", "hourglass-done"),
        "clock" to listOf("alarm-clock", "mantelpiece-clock"),
        "fire" to listOf("fire"),
        "shield" to listOf("shield"),
        "protect" to listOf("shield", "locked"),
        "lock" to listOf("locked"),
        "arrow" to listOf("right-arrow"),
        "check" to listOf("check-mark-button", "check-mark"),
        "star" to listOf("star", "glowing-star"),
        "music" to listOf("musical-notes", "headphone"),
        "art" to listOf("artist-palette"),
        "food" to listOf("apple", "fork-and-knife-with-plate"),
        "health" to listOf("anatomical-heart", "stethoscope", "pill"),
        "doctor" to listOf("stethoscope", "health-worker"),
        "car" to listOf("automobile"),
        "train" to listOf("locomotive", "high-speed-train"),
        "mountain" to listOf("mountain", "snow-capped-mountain"),
        "wind" to listOf("wind-face", "dashing-away"),
        "moon" to listOf("crescent-moon", "full-moon")
    )

    private fun ensureCatalog(context: Context): List<Pair<String, String>> {
        catalogEntries?.let { return it }
        synchronized(catalogLock) {
            catalogEntries?.let { return it }
            val list = ArrayList<Pair<String, String>>(8500)
            try {
                context.assets.open("iconify/catalog.txt").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val idx = line.indexOf(':')
                        if (idx > 0 && idx < line.length - 1) {
                            list.add(line.substring(0, idx) to line.substring(idx + 1))
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("IconifyRepo", "Could not read offline catalog", e)
            }
            catalogEntries = list
            return list
        }
    }

    private fun hashBucket(name: String): Int {
        val unsignedHash = name.hashCode().toLong() and 0xFFFFFFFFL
        return (unsignedHash % 32L).toInt()
    }

    private fun loadFromOfflineBucket(context: Context, prefix: String, name: String): IconifySvgData? {
        val id = "$prefix:$name"
        memoryCache[id]?.let { return it }
        return try {
            val bucket = hashBucket(name)
            val path = "iconify/chunks/${prefix}_$bucket.json"
            val jsonStr = context.assets.open(path).bufferedReader().use { it.readText() }
            val root = JSONObject(jsonStr)
            val obj = root.optJSONObject(name) ?: return null
            val data = IconifySvgData(
                id = id,
                prefix = prefix,
                width = obj.optDouble("w", 24.0).toFloat(),
                height = obj.optDouble("h", 24.0).toFloat(),
                body = obj.optString("b", "")
            )
            if (data.body.isNotBlank()) {
                memoryCache[id] = data
                data
            } else null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Resolves an icon query (either "prefix:name" or free-text keywords like "anatomical heart")
     * from the offline Iconify multicolor bundles first, then falls back to online Iconify API.
     */
    fun resolveIcon(context: Context, query: String?, fallbackLabel: String? = null): IconifySvgData? {
        val raw = query?.trim().orEmpty()
        if (raw.contains(':')) {
            val parts = raw.split(':', limit = 2)
            val prefix = parts[0].trim().lowercase()
            val name = parts[1].trim().lowercase()
            loadFromOfflineBucket(context, prefix, name)?.let { return it }
            fetchOnlineById(context, prefix, name)?.let { return it }
        }

        val combined = listOfNotNull(query, fallbackLabel)
            .joinToString(" ")
            .lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), " ")
        val tokens = combined.split(Regex("\\s+"))
            .map { it.trim('-') }
            .filter { it.length >= 2 && it !in STOP_WORDS }

        val catalog = ensureCatalog(context)

        // 1. Check curated synonym list first for high-accuracy whiteboard illustrations
        for (token in tokens) {
            val candidates = SYNONYMS[token] ?: continue
            for (cand in candidates) {
                for (pack in listOf("openmoji", "fluent-emoji-flat", "flat-color-icons")) {
                    loadFromOfflineBucket(context, pack, cand)?.let { return it }
                }
            }
        }

        // 2. Exact name match in offline catalog
        val slug = tokens.joinToString("-")
        if (slug.isNotEmpty()) {
            for (pack in listOf("openmoji", "fluent-emoji-flat", "flat-color-icons")) {
                loadFromOfflineBucket(context, pack, slug)?.let { return it }
            }
        }

        // 3. Score all 8,167 offline icons by keyword overlap
        if (tokens.isNotEmpty() && catalog.isNotEmpty()) {
            var bestScore = 0
            var bestPair: Pair<String, String>? = null
            for ((pack, name) in catalog) {
                // Skip regional flags unless user asked for country/flag
                if (name.startsWith("flag-") && "flag" !in tokens) continue
                val nameParts = name.split('-')
                var score = 0
                for (t in tokens) {
                    if (t in nameParts) score += 10
                    else if (name.contains(t)) score += 4
                }
                if (score > 0) {
                    // Prefer openmoji (crisp outline + color) and shorter direct matches
                    if (pack == "openmoji") score += 3
                    else if (pack == "fluent-emoji-flat") score += 2
                    score -= (nameParts.size - 1).coerceAtMost(4)
                    if (score > bestScore) {
                        bestScore = score
                        bestPair = pack to name
                    }
                }
            }
            if (bestPair != null && bestScore >= 6) {
                loadFromOfflineBucket(context, bestPair.first, bestPair.second)?.let { return it }
            }
        }

        // 4. Online Iconify API fallback (with local file cache)
        if (tokens.isNotEmpty()) {
            val onlineQuery = tokens.take(3).joinToString(" ")
            searchOnline(context, onlineQuery)?.let { return it }
        }

        // 5. Final reliable fallback from offline pack
        return loadFromOfflineBucket(context, "openmoji", "light-bulb")
            ?: loadFromOfflineBucket(context, "flat-color-icons", "idea")
    }

    private fun fetchOnlineById(context: Context, prefix: String, name: String): IconifySvgData? {
        val id = "$prefix:$name"
        memoryCache[id]?.let { return it }

        val cacheFile = File(context.cacheDir, "iconify_cache/${prefix}_${name.replace('/', '_')}.json")
        if (cacheFile.exists()) {
            try {
                val obj = JSONObject(cacheFile.readText())
                val data = IconifySvgData(
                    id = id,
                    prefix = prefix,
                    width = obj.optDouble("w", 24.0).toFloat(),
                    height = obj.optDouble("h", 24.0).toFloat(),
                    body = obj.optString("b", "")
                )
                if (data.body.isNotBlank()) {
                    memoryCache[id] = data
                    return data
                }
            } catch (_: Exception) {}
        }

        return try {
            val url = "https://api.iconify.design/${URLEncoder.encode(prefix, "UTF-8")}.json?icons=${URLEncoder.encode(name, "UTF-8")}"
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val bodyStr = resp.body()?.string() ?: return null
                val root = JSONObject(bodyStr)
                val iconObj = root.optJSONObject("icons")?.optJSONObject(name) ?: return null
                val w = iconObj.optDouble("width", root.optDouble("width", 24.0)).toFloat()
                val h = iconObj.optDouble("height", root.optDouble("height", 24.0)).toFloat()
                val svgBody = iconObj.optString("body", "")
                if (svgBody.isBlank()) return null

                cacheFile.parentFile?.mkdirs()
                cacheFile.writeText(JSONObject().put("w", w).put("h", h).put("b", svgBody).toString())

                val data = IconifySvgData(id, prefix, w, h, svgBody)
                memoryCache[id] = data
                data
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun searchOnline(context: Context, query: String): IconifySvgData? {
        return try {
            val q = URLEncoder.encode(query, "UTF-8")
            val url = "https://api.iconify.design/search?query=$q&prefixes=openmoji,fluent-emoji-flat,noto,flat-color-icons&limit=4"
            val req = Request.Builder().url(url).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body()?.string() ?: return null)
                val arr = root.optJSONArray("icons") ?: return null
                for (i in 0 until arr.length()) {
                    val iconId = arr.optString(i)
                    if (iconId.contains(':')) {
                        val (p, n) = iconId.split(':', limit = 2)
                        fetchOnlineById(context, p, n)?.let { return it }
                    }
                }
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
