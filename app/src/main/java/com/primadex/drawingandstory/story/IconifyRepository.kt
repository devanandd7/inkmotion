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
        // Medical & Biology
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
        "dna" to listOf("dna"),
        "cell" to listOf("microbe", "petri-dish"),
        "health" to listOf("anatomical-heart", "stethoscope", "pill"),
        "doctor" to listOf("stethoscope", "health-worker"),
        "medicine" to listOf("pill", "stethoscope"),

        // History, Law, Civics & Freedom Movements
        "law" to listOf("balance-scale"),
        "legal" to listOf("balance-scale"),
        "lawyer" to listOf("balance-scale", "briefcase"),
        "court" to listOf("balance-scale", "classical-building"),
        "justice" to listOf("balance-scale"),
        "rights" to listOf("balance-scale", "handshake"),
        "equality" to listOf("balance-scale", "handshake"),
        "freedom" to listOf("dove", "bird", "triangular-flag", "broken-chain"),
        "independence" to listOf("flag-india", "dove", "sparkles"),
        "peace" to listOf("dove", "peace-symbol"),
        "nonviolence" to listOf("dove", "handshake", "peace-symbol"),
        "ahimsa" to listOf("dove", "handshake"),
        "satyagraha" to listOf("handshake", "megaphone"),
        "protest" to listOf("megaphone", "triangular-flag"),
        "movement" to listOf("megaphone", "footprints"),
        "march" to listOf("footprints", "triangular-flag"),
        "dandi" to listOf("salt", "footprints"),
        "salt" to listOf("salt", "salt-mill"),
        "tax" to listOf("coin", "money-bag"),
        "boycott" to listOf("cross-mark", "megaphone"),
        "khadi" to listOf("wheel-of-dharma", "yarn"),
        "charkha" to listOf("wheel-of-dharma", "gear"),
        "spinning" to listOf("wheel-of-dharma", "gear"),
        "wheel" to listOf("wheel-of-dharma", "wheel"),
        "unity" to listOf("handshake"),
        "cooperation" to listOf("handshake"),
        "treaty" to listOf("scroll", "handshake"),
        "constitution" to listOf("scroll", "balance-scale"),
        "history" to listOf("scroll", "open-book", "classical-building"),
        "heritage" to listOf("classical-building", "scroll"),
        "empire" to listOf("crown", "classical-building"),
        "king" to listOf("crown"),
        "government" to listOf("classical-building", "authority-building"),
        "parliament" to listOf("classical-building", "authority-building"),
        "jail" to listOf("locked"),
        "prison" to listOf("locked"),
        "border" to listOf("compass", "world-map"),
        "partition" to listOf("compass", "world-map"),
        "india" to listOf("flag-india"),
        "bharat" to listOf("flag-india"),
        "gandhi" to listOf("peace-symbol", "dove"),
        "war" to listOf("shield", "crossed-swords"),
        "battle" to listOf("shield"),
        "defense" to listOf("shield"),
        "protect" to listOf("shield", "locked"),
        "leader" to listOf("speaking-head", "bust-in-silhouette"),
        "speech" to listOf("speaking-head", "microphone"),
        "newspaper" to listOf("newspaper"),
        "press" to listOf("newspaper"),

        // Education, Thinking & Productivity
        "think" to listOf("thinking-face", "brain", "light-bulb"),
        "idea" to listOf("light-bulb"),
        "bulb" to listOf("light-bulb"),
        "book" to listOf("open-book", "books"),
        "read" to listOf("open-book"),
        "notes" to listOf("memo", "open-book"),
        "write" to listOf("memo", "pen"),
        "learn" to listOf("open-book", "graduation-cap"),
        "school" to listOf("school", "graduation-cap", "backpack"),
        "education" to listOf("graduation-cap", "open-book"),
        "student" to listOf("student", "man-student", "woman-student"),
        "teacher" to listOf("teacher", "woman-teacher", "man-teacher"),
        "goal" to listOf("direct-hit"),
        "target" to listOf("direct-hit"),
        "focus" to listOf("direct-hit", "compass"),
        "habit" to listOf("repeat-button", "check-mark-button"),
        "check" to listOf("check-mark-button", "check-mark"),
        "success" to listOf("trophy", "check-mark-button"),
        "award" to listOf("trophy", "sports-medal"),
        "warning" to listOf("warning"),
        "risk" to listOf("warning"),
        "error" to listOf("cross-mark", "warning"),
        "family" to listOf("family"),

        // Science, Geography, Tech & Economics
        "sun" to listOf("sun", "sun-with-face"),
        "solar" to listOf("sun", "high-voltage", "battery"),
        "electricity" to listOf("high-voltage", "electric-plug", "battery"),
        "energy" to listOf("high-voltage", "battery", "sun"),
        "power" to listOf("high-voltage", "battery"),
        "water" to listOf("droplet", "water-wave", "potable-water"),
        "rain" to listOf("cloud-with-rain", "umbrella-with-rain-drops"),
        "cloud" to listOf("cloud", "sun-behind-cloud"),
        "ocean" to listOf("water-wave"),
        "earth" to listOf("globe-showing-asia-australia", "globe-showing-americas"),
        "world" to listOf("globe-showing-europe-africa", "globe-showing-asia-australia"),
        "planet" to listOf("ringed-planet", "globe-showing-americas"),
        "space" to listOf("rocket", "milky-way", "ringed-planet"),
        "rocket" to listOf("rocket"),
        "airplane" to listOf("airplane", "airplane-departure"),
        "plane" to listOf("airplane"),
        "fly" to listOf("airplane", "bird"),
        "bird" to listOf("bird", "dove"),
        "tree" to listOf("deciduous-tree", "evergreen-tree"),
        "plant" to listOf("seedling", "potted-plant", "herb"),
        "leaf" to listOf("leaf-fluttering-in-wind", "herb"),
        "photosynthesis" to listOf("herb", "sun", "seedling"),
        "flower" to listOf("blossom", "sunflower"),
        "science" to listOf("microscope", "alembic", "test-tube"),
        "lab" to listOf("microscope", "test-tube"),
        "microscope" to listOf("microscope"),
        "atom" to listOf("atom-symbol"),
        "computer" to listOf("laptop", "desktop-computer"),
        "ai" to listOf("robot", "brain", "sparkles"),
        "robot" to listOf("robot"),
        "code" to listOf("laptop", "gear"),
        "money" to listOf("money-bag", "coin", "dollar-banknote"),
        "economy" to listOf("chart-increasing", "money-bag"),
        "chart" to listOf("chart-increasing", "bar-chart"),
        "growth" to listOf("chart-increasing", "seedling"),
        "time" to listOf("alarm-clock", "hourglass-done"),
        "clock" to listOf("alarm-clock", "mantelpiece-clock"),
        "calendar" to listOf("calendar"),
        "fire" to listOf("fire"),
        "lock" to listOf("locked"),
        "key" to listOf("key"),
        "arrow" to listOf("right-arrow"),
        "star" to listOf("star", "glowing-star"),
        "music" to listOf("musical-notes", "headphone"),
        "art" to listOf("artist-palette"),
        "food" to listOf("apple", "fork-and-knife-with-plate"),
        "car" to listOf("automobile"),
        "train" to listOf("locomotive", "high-speed-train"),
        "ship" to listOf("ship"),
        "mountain" to listOf("mountain", "snow-capped-mountain"),
        "wind" to listOf("wind-face", "dashing-away"),
        "moon" to listOf("crescent-moon", "full-moon"),
        "compass" to listOf("compass"),

        // History / US Civil War / Civics extras (verified offline OpenMoji icons)
        "cabin" to listOf("hut"),
        "hut" to listOf("hut"),
        "election" to listOf("ballot-box-with-ballot"),
        "vote" to listOf("ballot-box-with-ballot"),
        "ballot" to listOf("ballot-box-with-ballot"),
        "medal" to listOf("military-medal", "sports-medal"),
        "army" to listOf("military-helmet", "shield"),
        "soldier" to listOf("military-helmet"),
        "helmet" to listOf("military-helmet"),
        "general" to listOf("military-medal"),
        "chain" to listOf("broken-chain"),
        "heartbreak" to listOf("broken-heart"),
        "candle" to listOf("candle"),
        "memory" to listOf("candle"),
        "theatre" to listOf("performing-arts"),
        "theater" to listOf("performing-arts"),
        "drama" to listOf("performing-arts")
    )

    private val SAFE_ALLOWLIST: Set<String> by lazy {
        SYNONYMS.values.flatten().toSet()
    }

    fun licenseForPrefix(prefix: String): Triple<String, String, String> = when (prefix.lowercase()) {
        "fluent-emoji-flat" -> Triple("Fluent Emoji Flat", "Microsoft Corporation (MIT)", "https://github.com/microsoft/fluentui-emoji")
        "flat-color-icons" -> Triple("Flat Color Icons", "Icons8 (MIT)", "https://github.com/icons8/flat-color-icons")
        "openmoji" -> Triple("OpenMoji", "OpenMoji Contributors (CC BY-SA 4.0)", "https://github.com/hfg-gmuend/openmoji")
        else -> Triple("Iconify Vector", "Iconify Contributors (MIT / Apache 2.0)", "https://iconify.design")
    }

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
     * Pure Kotlin allowlist candidate resolver shared with unit tests.
     * Never returns fuzzy substring matches (e.g. "law" never maps to "lawnmower").
     */
    internal fun resolveAllowlistedSlugCandidates(
        query: String?,
        fallbackLabel: String? = null
    ): List<String> {
        val out = LinkedHashSet<String>()
        val raw = query?.trim().orEmpty()
        if (raw.contains(':')) {
            val parts = raw.split(':', limit = 2)
            val name = parts[1].trim().lowercase()
            if (name in SAFE_ALLOWLIST) out.add(name)
        }
        val tokens = listOfNotNull(query, fallbackLabel)
            .joinToString(" ")
            .lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim('-') }
            .filter { it.length >= 2 && it !in STOP_WORDS }

        for (token in tokens) {
            SYNONYMS[token]?.forEach { out.add(it) }
        }
        val slug = tokens.joinToString("-")
        if (slug in SAFE_ALLOWLIST) out.add(slug)
        return out.toList()
    }

    /**
     * Resolves an icon ONLY from our curated, vetted allowlist (plus explicit verified `prefix:name` allowlist entries).
     * Never guesses random fuzzy substrings (which caused wrong icons like "law" -> "lawnmower");
     * returns null when no curated match exists so the renderer cleanly draws a styled text card instead.
     */
    fun resolveIcon(context: Context, query: String?, fallbackLabel: String? = null): IconifySvgData? {
        val raw = query?.trim().orEmpty()
        if (raw.contains(':')) {
            val parts = raw.split(':', limit = 2)
            val prefix = parts[0].trim().lowercase()
            val name = parts[1].trim().lowercase()
            if (name in SAFE_ALLOWLIST) {
                loadFromOfflineBucket(context, prefix, name)?.let { return it }
            }
        }

        ensureCatalog(context)

        val candidates = resolveAllowlistedSlugCandidates(query, fallbackLabel)
        for (cand in candidates) {
            for (pack in listOf("fluent-emoji-flat", "openmoji", "flat-color-icons")) {
                loadFromOfflineBucket(context, pack, cand)?.let { return it }
            }
        }

        // Do NOT guess fuzzy/random icons: return null so renderer renders a clean styled text card
        return null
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
                val bodyStr = resp.body.string()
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
                val root = JSONObject(resp.body.string())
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
