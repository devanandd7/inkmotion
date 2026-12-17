package com.primadex.drawingandstory.story

import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WikiMediaItem(
    val id: String,
    val fileTitle: String,
    val caption: String,
    val url: String
)

data class GroundedBrief(
    val topic: String,
    val isFactual: Boolean,
    val facts: List<StoryFact> = emptyList(),
    val summary: String = "",
    val sourceUrl: String? = null,
    val imageUrl: String? = null,
    val imageAuthor: String? = null,
    val imageLicense: String? = null,
    val media: List<WikiMediaItem> = emptyList()
)

/**
 * Stage 1 (Rs 0 Budget Fact Grounding):
 * Fetches real dates, summary facts, and public-domain/Wikimedia credit metadata from
 * Wikipedia REST API (`en.wikipedia.org/api/rest_v1/page/summary/`) without any paid search API.
 * Skips gracefully for purely motivational / conceptual prompts.
 */
object FactGrounder {

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val conceptualHints = listOf(
        "motivation", "habit", "productivity", "mindset", "discipline", "focus",
        "success", "study tip", "morning routine", "confidence", "overthinking",
        "story about", "fable", "poem", "effort and direction"
    )

    fun isPurelyMotivational(topic: String): Boolean {
        val lower = topic.lowercase().trim()
        if (lower.length < 4) return true
        return conceptualHints.any { lower.contains(it) } && !lower.contains("history") &&
            !lower.contains("biography") && !lower.contains("war") && !lower.contains("battle")
    }

    fun groundTopic(topic: String, maxFacts: Int = 6, lang: String = "en"): GroundedBrief {
        val clean = topic.trim()
        if (clean.isEmpty() || isPurelyMotivational(clean)) {
            return GroundedBrief(topic = clean, isFactual = false)
        }
        val preferred = lang.trim().lowercase().ifBlank { "en" }
        if (preferred != "en") {
            groundInLanguage(clean, preferred, maxFacts)?.let { return it }
        }
        return groundInLanguage(clean, "en", maxFacts)
            ?: GroundedBrief(topic = clean, isFactual = true)
    }

    private fun groundInLanguage(clean: String, lang: String, maxFacts: Int): GroundedBrief? {
        val pageTitle = resolveWikipediaTitle(clean, lang) ?: return null
        val slug = URLEncoder.encode(pageTitle.replace(' ', '_'), "UTF-8")
        val summaryUrl = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$slug"

        return runCatching {
            val req = Request.Builder()
                .url(summaryUrl)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JsonParser.parseString(resp.body.string()).asJsonObject
                val extract = json.get("extract")?.asString.orEmpty().trim()
                if (extract.isBlank()) return@use null
                val canonicalUrl = json.getAsJsonObject("content_urls")
                    ?.getAsJsonObject("desktop")
                    ?.get("page")?.asString
                    ?: "https://$lang.wikipedia.org/wiki/$slug"
                // Prefer larger thumbnail for crisp whiteboard photo cards
                val thumbUrl = json.getAsJsonObject("thumbnail")?.get("source")?.asString
                    ?.replace(Regex("/(\\d+)px-"), "/640px-")
                    ?: json.getAsJsonObject("originalimage")?.get("source")?.asString

                val sentences = extract.split(Regex("(?<=[.!?।])\\s+"))
                    .map { it.trim() }
                    .filter { it.length > 20 }
                    .take(maxFacts)

                val facts = sentences.mapIndexed { idx, sentence ->
                    StoryFact(
                        id = "f${idx + 1}",
                        claim = sentence.take(220),
                        source = canonicalUrl
                    )
                }

                GroundedBrief(
                    topic = pageTitle,
                    isFactual = true,
                    facts = facts,
                    summary = extract.take(900),
                    sourceUrl = canonicalUrl,
                    imageUrl = thumbUrl,
                    imageAuthor = "Wikipedia / Wikimedia Commons",
                    imageLicense = "CC BY-SA 4.0 / Public Domain",
                    media = fetchMediaList(lang, pageTitle)
                )
            }
        }.getOrNull()
    }

    /**
     * Extracts the topic's real photo gallery from the Wikipedia REST media-list endpoint
     * (e.g., Abraham Lincoln article -> portraits, Civil War photos, Gettysburg photo, etc.)
     * so the whiteboard can use real Wikimedia photos instead of generic icons.
     */
    private fun fetchMediaList(lang: String, pageTitle: String): List<WikiMediaItem> {
        val slug = URLEncoder.encode(pageTitle.replace(' ', '_'), "UTF-8").replace("+", "%20")
        val url = "https://$lang.wikipedia.org/api/rest_v1/page/media-list/$slug"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JsonParser.parseString(resp.body.string()).asJsonObject
                val items = root.getAsJsonArray("items") ?: return@use emptyList()
                val out = mutableListOf<WikiMediaItem>()
                for (el in items) {
                    val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    if (o.get("type")?.asString != "image") continue
                    val fileTitle = o.get("title")?.asString.orEmpty().trim()
                    if (fileTitle.isBlank() || fileTitle.endsWith(".svg", ignoreCase = true)) continue
                    val cap = o.getAsJsonObject("caption")?.get("text")?.asString?.trim().orEmpty()
                    val srcset = o.getAsJsonArray("srcset")
                    var bestUrl = ""
                    var bestRank = -1
                    srcset?.forEach { sEl ->
                        val sObj = sEl.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                        val src = sObj.get("src")?.asString.orEmpty()
                        val scale = sObj.get("scale")?.asString.orEmpty()
                        val rank = when (scale) {
                            "2x" -> 3
                            "1.5x" -> 2
                            else -> 1
                        }
                        if (src.isNotBlank() && rank > bestRank) {
                            bestRank = rank
                            bestUrl = src
                        }
                    }
                    if (bestUrl.startsWith("//")) bestUrl = "https:$bestUrl"
                    if (bestUrl.isBlank()) continue
                    val fallbackCaption = fileTitle.removePrefix("File:")
                        .substringBeforeLast('.')
                        .replace('_', ' ')
                    out.add(
                        WikiMediaItem(
                            id = "m${out.size + 1}",
                            fileTitle = fileTitle,
                            caption = cap.ifBlank { fallbackCaption },
                            url = bestUrl
                        )
                    )
                    if (out.size >= 12) break
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveWikipediaTitle(query: String, lang: String = "en"): String? {
        val cleaned = query
            .replace(Regex("(?i)\\b(explain|story of|history of|biography of|make video on|create video on|whiteboard video on)\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return null

        val directSlug = URLEncoder.encode(cleaned.replace(' ', '_'), "UTF-8")
        val directUrl = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$directSlug"
        val directHit = runCatching {
            val req = Request.Builder()
                .url(directUrl)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JsonParser.parseString(resp.body.string()).asJsonObject
                val type = obj.get("type")?.asString
                if (type == "disambiguation") return@use null
                obj.get("title")?.asString
            }
        }.getOrNull()
        if (!directHit.isNullOrBlank()) return directHit

        return runCatching {
            val q = URLEncoder.encode(cleaned, "UTF-8")
            val searchUrl = "https://$lang.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&srlimit=1&format=json"
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JsonParser.parseString(resp.body.string()).asJsonObject
                root.getAsJsonObject("query")
                    ?.getAsJsonArray("search")
                    ?.firstOrNull()
                    ?.asJsonObject
                    ?.get("title")?.asString
            }
        }.getOrNull()
    }
}
