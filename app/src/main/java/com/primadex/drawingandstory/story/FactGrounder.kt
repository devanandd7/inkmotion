package com.primadex.drawingandstory.story

import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GroundedBrief(
    val topic: String,
    val isFactual: Boolean,
    val facts: List<StoryFact> = emptyList(),
    val summary: String = "",
    val sourceUrl: String? = null,
    val imageUrl: String? = null,
    val imageAuthor: String? = null,
    val imageLicense: String? = null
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

    fun groundTopic(topic: String, maxFacts: Int = 6): GroundedBrief {
        val clean = topic.trim()
        if (clean.isEmpty() || isPurelyMotivational(clean)) {
            return GroundedBrief(topic = clean, isFactual = false)
        }

        val pageTitle = resolveWikipediaTitle(clean) ?: return GroundedBrief(topic = clean, isFactual = true)
        val slug = URLEncoder.encode(pageTitle.replace(' ', '_'), "UTF-8")
        val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/$slug"

        return runCatching {
            val req = Request.Builder()
                .url(summaryUrl)
                .header("User-Agent", "InkMotionApp/1.0 (https://github.com/devanandd7/inkmotion)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use GroundedBrief(topic = clean, isFactual = true)
                val json = JsonParser.parseString(resp.body.string()).asJsonObject
                val extract = json.get("extract")?.asString.orEmpty().trim()
                val canonicalUrl = json.getAsJsonObject("content_urls")
                    ?.getAsJsonObject("desktop")
                    ?.get("page")?.asString
                    ?: "https://en.wikipedia.org/wiki/$slug"
                val thumbUrl = json.getAsJsonObject("thumbnail")?.get("source")?.asString

                val sentences = extract.split(Regex("(?<=[.!?])\\s+"))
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
                    imageAuthor = "Wikimedia Commons / Wikipedia",
                    imageLicense = "CC BY-SA / Public Domain (verify per file)"
                )
            }
        }.getOrElse {
            GroundedBrief(topic = clean, isFactual = true)
        }
    }

    private fun resolveWikipediaTitle(query: String): String? {
        val cleaned = query
            .replace(Regex("(?i)\\b(explain|story of|history of|biography of|make video on|create video on|whiteboard video on)\\b"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleaned.isEmpty()) return null

        val directSlug = URLEncoder.encode(cleaned.replace(' ', '_'), "UTF-8")
        val directUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/$directSlug"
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
            val searchUrl = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$q&srlimit=1&format=json"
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
