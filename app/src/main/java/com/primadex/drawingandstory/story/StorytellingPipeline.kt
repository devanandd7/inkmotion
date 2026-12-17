package com.primadex.drawingandstory.story

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.primadex.drawingandstory.export.TtsLanguage

data class StoryChapterPlan(
    val index: Int,
    val title: String,
    val template: String,
    val visualType: String,
    val takeaway: String
)

data class StoryOutlineBlueprint(
    val title: String,
    val format: String, // short, standard, long
    val theme: String,  // dot_grid, coral_board, slate_board
    val hookNarration: String,
    val hookStatValue: Double? = null,
    val hookStatPrefix: String? = null,
    val hookStatSuffix: String? = null,
    val hookIcon: String = "lightbulb",
    val toc: List<String>,
    val chapters: List<StoryChapterPlan>,
    val endingQuestion: String,
    // InkMotion V2 storyboard style (modelled on abraham_lincoln_story_2.json)
    val hookTitle: String = "",
    val hookPanelText: String = "",
    val hookBottomText: String = "",
    val hookColor: String = "#DC2626",
    val recapNarration: String = "",
    val recapTimeline: String = "",
    val recapTakeaway: String = "",
    val recapColor: String = "#7C3AED",
    val turnPrompt: String = "",
    val turnTakeaway: String = "",
    val turnColor: String = "#2563EB"
)

/**
 * Multi-Stage & Local-Short Storytelling Engine:
 * - DeepSeek (`whiteboard-video-storytelling`): 1) Fact Grounding -> 2) Master Outline + TOC -> 3) Parallel Chapter Expansion + TOC Transitions + Recap
 * - Local Gemma 4 E2B (`whiteboard-video-storytelling-local`): 1) Quick Fact Grounding -> 2) Single-pass Short Storyboard (70-140 words, 4-5 scenes, zero TOC overhead)
 */
object StorytellingPipeline {

    const val CONSTANT_WHITE_THEME = "dot_grid"

    private fun themeColors(theme: String): Pair<String, String> {
        return "#2563EB" to "#1E293B"
    }

    // =========================================================================
    // InkMotion V2 STORYBOARD STYLE (deep-analysed from abraham_lincoln_story_2.json)
    // Exact rules taken from the 14-scene Lincoln v2 demo:
    // - Scene keys: name, layout, holdSec, narration, items — NO ids, anim, beats, camera, highlights
    // - Item keys: type, text/icon, label, placement, size, style, color, align — NO ids, anim
    // - Layouts rotate (never twice in a row): 3-col-flow / 2-panel / wide-visual / 2x2-grid
    // - Top headline: lg + highlight marker, 2-5 word ALL CAPS, accent colour from the 5-colour palette
    // - Captions: sm + bold. 3-col-flow fixed column colours (#2563EB, #059669, #7C3AED);
    //   2x2-grid fixed quadrant colours (#2563EB, #059669, #1E293B, #DC2626) with align="left"
    // - 2-panel: visual left -> arrow #64748B -> right callout md/sm #1E293B -> bottom callout = title colour
    // - 3-col-flow: bottom callout always #1E293B; 2x2-grid: no bottom
    // - wide-visual: mid-wide map/timeline (#2563EB) or photo -> bottom callout = title colour
    // - Icons/photos/portraits never carry a colour; arrows always #64748B
    // - No motion beats → no yellow highlight marker is ever drawn over images or text
    // - Crisp ~22-32 word narration per scene, numbers spelled out for TTS
    // - Ending: Timeline Recap (wide-visual timeline) + Your Turn (2-panel reflection question)
    // =========================================================================
    // Frequency-matched to the v2 demo (3-col-flow x3, 2-panel x3, wide-visual x1, 2x2-grid x1 per 8 scenes)
    private val V2_LAYOUT_CYCLE = listOf(
        "3-col-flow", "2-panel", "3-col-flow", "wide-visual",
        "2-panel", "3-col-flow", "2x2-grid", "2-panel"
    )
    private val V2_ACCENTS = listOf("#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706")
    private val V2_COL_CAPTION_COLORS = listOf("#2563EB", "#059669", "#7C3AED")
    private val V2_GRID_CAPTION_COLORS = listOf("#2563EB", "#059669", "#1E293B", "#DC2626")
    private const val V2_ARROW_COLOR = "#64748B"
    private const val V2_TEXT_COLOR = "#1E293B"
    private const val V2_CALLOUT_DARK = "#1E293B"
    private const val V2_ACCENT_BLUE = "#2563EB"

    private fun v2CycleColor(list: List<String>, idx: Int): String {
        val n = list.size
        return list[((idx % n) + n) % n]
    }

    internal fun v2Accent(idx: Int): String = v2CycleColor(V2_ACCENTS, idx)

    /** Titles may only use the 5 accent colours used by the v2 demo. */
    private fun v2SafeTitleColor(raw: String?, fallback: String): String {
        val t = raw?.trim()?.uppercase().orEmpty()
        return if (t in V2_ACCENTS) t else fallback
    }

    /** 3-col-flow caption colours are fixed by column in the v2 demo: blue -> green -> purple. */
    private fun v2ColCaptionColor(colIndex: Int): String = v2CycleColor(V2_COL_CAPTION_COLORS, colIndex)

    /** 2x2-grid caption colours are fixed by quadrant in the v2 demo: blue, green, slate, red. */
    private fun v2GridCaptionColor(quadIndex: Int): String = v2CycleColor(V2_GRID_CAPTION_COLORS, quadIndex)

    /** Deterministic layout plan for a content scene (global content index = chapter * scenesPerChapter + scene). */
    internal fun v2PlannedLayout(globalSceneIndex: Int): String =
        v2CycleColor(V2_LAYOUT_CYCLE, globalSceneIndex)

    internal fun v2LayoutPlan(chapterIndex: Int, scenesPerChapter: Int): List<String> =
        (0 until scenesPerChapter).map { s -> v2PlannedLayout(chapterIndex * scenesPerChapter + s) }

    /** Maps AI-returned layout/template names onto the 4 InkMotion V2 layouts. */
    private fun sanitizeV2Layout(raw: String, fallback: String = "3-col-flow"): String {
        val t = raw.lowercase().trim()
        return when {
            t == "3-col-flow" || t == "2-panel" || t == "2x2-grid" || t == "wide-visual" -> t
            t.contains("3-col") || t.contains("3col") || t.contains("flow") || t.contains("list") ||
                t.contains("itemiz") || t.contains("column") -> "3-col-flow"
            t.contains("2x2") || t.contains("grid") || t.contains("quadrant") || t.contains("card") -> "2x2-grid"
            t.contains("wide") || t.contains("timeline") || t.contains("formula") || t.contains("map") ||
                t.contains("hero") || t.contains("center") -> "wide-visual"
            t.contains("2-panel") || t.contains("2panel") || t.contains("split") || t.contains("compare") ||
                t.contains("cause") || t.contains("panel") -> "2-panel"
            else -> fallback
        }
    }

    private fun sanitizeVisualType(raw: String, fallback: String = "icon"): String {
        val t = raw.lowercase().trim()
        return if (t in setOf("icon", "portrait", "photo", "map", "bioicon", "molecule", "formula", "timeline", "number")) t else fallback
    }

    private fun v2LayoutPlanText(chapterIndex: Int, scenesPerChapter: Int): String {
        val plan = v2LayoutPlan(chapterIndex, scenesPerChapter)
        val how = mapOf(
            "3-col-flow" to "EXACTLY 3 steps (each a visual + 2-4 WORD CAPTION) + bottomText",
            "2x2-grid" to "EXACTLY 4 steps (icon + 2-4 WORD CAPTION each) + no bottomText",
            "2-panel" to "visual (left) + ONE step whose caption is the right-side callout (max 44 chars) + bottomText",
            "wide-visual" to "ONE large central visual (map/timeline/photo/formula/molecule/bioicon) + bottomText, no steps"
        )
        return plan.mapIndexed { i, layout ->
            "  Scene ${i + 1}: \"$layout\" -> ${how.getValue(layout)}"
        }.joinToString("\n")
    }

    private fun buildMediaLibraryText(media: List<WikiMediaItem>): String {
        if (media.isEmpty()) return ""
        return media.joinToString("\n") { "${it.id}: ${it.caption.take(80)} => ${it.fileTitle}" }
    }

    private fun buildCredits(grounded: GroundedBrief): List<AssetCredit> {
        val credits = mutableListOf(
            AssetCredit("Fluent Emoji Flat", "Microsoft Corporation", "MIT", "https://github.com/microsoft/fluentui-emoji"),
            AssetCredit("OpenMoji Vectors", "OpenMoji Contributors", "CC BY-SA 4.0", "https://github.com/hfg-gmuend/openmoji"),
            AssetCredit("India Boundary Map", "Survey of India aligned / DataMeet", "MIT / ODbL", "https://github.com/datameet/maps"),
            AssetCredit("World & Bioicons Maps", "Stephan Wagner / Bioicons", "MIT / CC0", "https://bioicons.com")
        )
        if (!grounded.imageUrl.isNullOrBlank() && !grounded.sourceUrl.isNullOrBlank()) {
            credits.add(
                AssetCredit(
                    asset = grounded.topic,
                    author = grounded.imageAuthor ?: "Wikimedia Commons",
                    license = grounded.imageLicense ?: "CC BY-SA / Public Domain",
                    url = grounded.sourceUrl
                )
            )
        } else if (!grounded.sourceUrl.isNullOrBlank()) {
            credits.add(
                AssetCredit(
                    asset = "Wikipedia — ${grounded.topic}",
                    author = "Wikipedia contributors",
                    license = "CC BY-SA 4.0",
                    url = grounded.sourceUrl
                )
            )
        }
        return credits
    }

    /** Detects the subject so the whiteboard structure matches real classroom teaching. */
    fun detectSubject(topic: String): String {
        val t = topic.lowercase()
        fun has(vararg k: String) = k.any { t.contains(it) }
        return when {
            has("math", "algebra", "geometry", "calculus", "trigonometry", "quadratic", "theorem", "probability", "matrix", "integral", "derivative", "fraction", "percentage", "ratio", "equation") -> "MATH"
            has("physics", "force", "motion", "newton", "gravity", "velocity", "acceleration", "energy", "electric", "magnet", "optics", "wavelength", "thermodynamic", "momentum", "circuit", "voltage", "current", "lens", "sound") -> "PHYSICS"
            has("chemistry", "chemical", "reaction", "molecule", "atom", "acid", "base", "periodic", "bond", "organic", "electrolysis", "compound", "element", "valency", "mole") -> "CHEMISTRY"
            has("biology", "cell", "dna", "gene", "photosynthesis", "respiration", "plant", "human body", "organ", "neuron", "mitosis", "ecosystem", "enzyme", "protein", "digestion", "blood", "heart", "chlorophyll") -> "BIOLOGY"
            has("history", "ancient", "empire", "civil war", "revolution", "independence", "dynasty", "king", "emperor", "president", "civilization", "medieval", "mughal", "lincoln", "gandhi") -> "HISTORY"
            has("geography", "river", "mountain", "climate", "country", "continent", "monsoon", "state", "capital", "map") -> "GEOGRAPHY"
            else -> "GENERAL"
        }
    }

    /** Subject-specific whiteboard teaching structure injected into outline + chapter prompts. */
    fun subjectStyleGuide(topic: String): String = when (detectSubject(topic)) {
        "MATH" -> """SUBJECT STYLE — MATHEMATICS (real maths teacher whiteboard, InkMotion V2 layouts):
- Scene flow: 1) Problem & Given values in a 3-col-flow or 2-panel scene -> 2) Main formula in a "wide-visual" scene as a "formula" item in LaTeX (e.g. x = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}) -> 3) Step-by-step solution in a "3-col-flow" scene with 3 numbered short captions -> 4) Final answer as a 2-panel scene (formula/visual left + answer callout right) -> 5) Quick verification or practice tip.
- Use "formula" items for equations, "number" counters only for given/verified values, and keep each scene to one clear step. No clutter."""
        "PHYSICS" -> """SUBJECT STYLE — PHYSICS (real physics whiteboard lesson, InkMotion V2 layouts):
- Scene flow: 1) Concept + real-life example (3-col-flow) -> 2) Main formula in a "wide-visual" scene as a "formula" item (e.g. F = m \cdot a, v = u + at, E = mc^2) -> 3) Define 4 variables with SI units as a "2x2-grid" of cards -> 4) Worked numerical example (number counters in 3-col-flow) -> 5) Diagram/icon 2-panel + final takeaway.
- Always write units (m/s, N, J, V, A, \Omega, kg). Explain the meaning of the formula in simple words."""
        "CHEMISTRY" -> """SUBJECT STYLE — CHEMISTRY (real chemistry board, InkMotion V2 layouts):
- Scene flow: 1) Concept (3-col-flow or 2-panel) -> 2) Balanced chemical equation in a "wide-visual" scene as a "formula" item with \rightarrow and subscripts (e.g. 6CO_2 + 6H_2O \xrightarrow{\text{Light}} C_6H_{12}O_6 + 6O_2) -> 3) "molecule" items in 3-col-flow / 2x2-grid where relevant (H2O, CO2, O2, glucose, CH4, benzene, ethanol) -> 4) Reactants -> Conditions -> Products as a 3-col-flow scene -> 5) Key conditions note (temperature, catalyst, light) + takeaway.
- Never write an unbalanced equation; mention the reaction type (combination, displacement, redox, etc.)."""
        "BIOLOGY" -> """SUBJECT STYLE — BIOLOGY (real biology diagram lesson, InkMotion V2 layouts):
- Scene flow: 1) Concept introduction (2-panel) -> 2) Labeled diagram using "bioicon" items (chloroplast, leaf, mitochondria, dna, neuron, simple_cell1, dicotseedling) in a "wide-visual" or "2x2-grid" scene -> 3) Process flow Inputs -> Process -> Outputs as a "3-col-flow" scene -> 4) Chemical equation in LaTeX in a "wide-visual" scene if applicable -> 5) Key terms callout + exam-style takeaway.
- Keep diagrams large and labels short (2-4 words)."""
        "HISTORY" -> """SUBJECT STYLE — HISTORY (real history explainer, InkMotion V2 layouts):
- Scene flow: 1) Hook with date range & context -> 2) "portrait" of the key person (full name) in a 2-panel scene -> 3) Cause -> Event -> Impact in a "3-col-flow" scene -> 4) "timeline" with 4-5 verified years in a "wide-visual" scene (format YYYY:SHORT EVENT|YYYY:SHORT EVENT|...) -> 5) "map" of the region (US, INDIA, WORLD, etc.) in a "wide-visual" or 2-panel scene -> 6) Lasting legacy / quote takeaway + Timeline Recap ending.
- Use ONLY verified dates, names and places from the Grounded Wikipedia Facts. Never guess years."""
        "GEOGRAPHY" -> """SUBJECT STYLE — GEOGRAPHY (InkMotion V2 layouts):
- Use "map" items (WORLD, INDIA, US, or specific country/region names) in "wide-visual" or "2-panel" scenes, "3-col-flow" for three connected facts, "2x2-grid" for four regions/features, short labels, and number counters only for verified statistics. Never invent numbers."""
        else -> """SUBJECT STYLE — GENERAL TEACHING ARC (InkMotion V2 layouts):
- Hook -> Definition/Concept -> 3-step explanation (3-col-flow) -> 4 key facts (2x2-grid) -> Real-life example (2-panel) -> Summary takeaway (wide-visual) -> Timeline Recap -> Your Turn. Highlight only 1-2 key phrases per scene; keep 60-70% canvas airy."""
    }

    private fun stripThinkingBlocks(raw: String): String =
        raw
            .replace(Regex("<thought>[\\s\\S]*?</thought>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<\\|thought\\|>[\\s\\S]*?<\\|/thought\\|>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("<unused94>[\\s\\S]*?<unused95>"), "")
            .trim()

    data class LocalGemmaOutline(
        val title: String,
        val hook: String,
        val chapters: List<String>,
        val ending: String
    )

    data class LocalGemmaItem(
        val label: String,
        val cue: String
    )

    data class LocalGemmaScene(
        val layout: String,
        val voiceover: String,
        val items: List<LocalGemmaItem>,
        val icon: String
    )

    /**
     * Prompt 1 (Outline) from `Whiteboard Skill for Gemma 4 E2B (LiteRT-LM)`.
     * Sends one prompt block per call (caller runs inside a fresh conversation at temp 0.3-0.5).
     */
    fun buildLocalGemmaOutlinePrompts(
        topicOrScript: String,
        language: TtsLanguage,
        grounded: GroundedBrief,
        validationError: String? = null
    ): Pair<String, String> {
        val system = """
            You plan whiteboard explainer videos.
            Use only the FACTS given. Never invent numbers, names or dates.
            Write in the user's language (${if (language == TtsLanguage.HINDI) "Hindi" else "English"}).
            Return only JSON, no markdown:
            {"title":"","hook":"","chapters":["","",""],"ending":""}
            Rules:
            - hook: one surprising question or contrast, under 20 words
            - chapters: exactly 3 titles, 2-5 words each
            - ending: one question or task for the viewer
        """.trimIndent()

        val factsStr = if (grounded.facts.isNotEmpty()) {
            grounded.facts.take(6).joinToString("; ") { it.claim }
        } else {
            "General knowledge only; do not invent statistics."
        }

        val user = buildString {
            append("TOPIC: ").append(topicOrScript.take(800)).append('\n')
            append("FACTS: ").append(factsStr)
            if (!validationError.isNullOrBlank()) {
                append("\n\nFIX PREVIOUS JSON ERROR: ").append(validationError)
            }
        }
        return system to user
    }

    /**
     * Validates Gemma 4 E2B Outline JSON. Returns Pair(outline, null) when valid, or Pair(null, errorMessage)
     * so caller can retry once with the validation error.
     */
    fun parseAndValidateLocalOutline(raw: String): Pair<LocalGemmaOutline?, String?> {
        val cleaned = stripThinkingBlocks(raw)
        val extracted = extractBalancedJsonObject(cleaned)
            ?: return null to "No JSON object found in outline response."
        val root = runCatching { JsonParser.parseString(extracted).asJsonObject }.getOrNull()
            ?: return null to "Invalid JSON syntax."

        val title = root.str("title", "").trim()
        if (title.isBlank()) return null to "Missing non-empty 'title'."

        val hook = root.str("hook", "").trim()
        if (hook.isBlank()) return null to "Missing non-empty 'hook'."
        val hookWords = hook.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        if (hookWords > 24) return null to "'hook' is too long ($hookWords words; keep under 20 words)."

        val chArr = root.getAsJsonArray("chapters")
            ?: return null to "Missing 'chapters' array."
        val chapters = chArr.mapNotNull { el ->
            el.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() }
        }
        if (chapters.size != 3) {
            return null to "'chapters' must contain exactly 3 non-empty titles (got ${chapters.size})."
        }

        val ending = root.str("ending", "").trim()
        if (ending.isBlank()) return null to "Missing non-empty 'ending'."

        return LocalGemmaOutline(title = title, hook = hook, chapters = chapters, ending = ending) to null
    }

    /**
     * Fallback repair if Gemma 4 E2B outline still fails after 1 retry.
     */
    fun fallbackLocalOutline(topic: String, language: TtsLanguage): LocalGemmaOutline {
        val shortTopic = topic.trim().split(Regex("\\s+")).take(4).joinToString(" ").ifBlank { "Core Topic" }
        return if (language == TtsLanguage.HINDI) {
            LocalGemmaOutline(
                title = shortTopic,
                hook = "$shortTopic असल में कैसे काम करता है, आइए 3 आसान हिस्सों में समझते हैं।",
                chapters = listOf("मुख्य विचार", "कैसे काम करता है", "असली उदाहरण"),
                ending = "आज आप $shortTopic का कौन-सा हिस्सा सबसे पहले आज़माएँगे?"
            )
        } else {
            LocalGemmaOutline(
                title = shortTopic,
                hook = "Why does $shortTopic matter more than most people think?",
                chapters = listOf("Core Idea", "How It Works", "Real Example"),
                ending = "Which part of $shortTopic will you try first today?"
            )
        }
    }

    /**
     * Prompt 2 (One Chapter) from `Whiteboard Skill for Gemma 4 E2B (LiteRT-LM)`.
     * Sends only the chapter's slice of facts inside a fresh conversation.
     */
    fun buildLocalGemmaChapterPrompts(
        title: String,
        chapterIndex: Int,
        chapterTitle: String,
        language: TtsLanguage,
        chapterFacts: List<StoryFact>,
        validationError: String? = null
    ): Pair<String, String> {
        val system = """
            You write scenes for one chapter of a whiteboard video.
            Use only the FACTS given. Never invent numbers, names or dates.
            Write in the user's language (${if (language == TtsLanguage.HINDI) "Hindi" else "English"}).
            Return only JSON, no markdown.
            Make exactly 4 scenes in this order: idea, diagram, example, takeaway.
            Each voiceover: 2 short sentences, under 30 words.
            Each scene: 1-3 items. label: 2-5 words. cue: one word copied from that voiceover.
            layout: one of center, split, list, timeline.
            icon: one simple English noun.

            Example:
            {"scenes":[{"layout":"split","voiceover":"One student rereads notes. The other tests herself.","items":[{"label":"Rereads notes","cue":"rereads"},{"label":"Tests herself","cue":"tests"}],"icon":"book"}]}
        """.trimIndent()

        val factsStr = if (chapterFacts.isNotEmpty()) {
            chapterFacts.joinToString("; ") { it.claim }
        } else {
            "Conceptual explanation only; do not invent statistics."
        }

        val user = buildString {
            append("TITLE: ").append(title).append('\n')
            append("CHAPTER: ").append(chapterIndex + 1).append("/3 - ").append(chapterTitle).append('\n')
            append("FACTS: ").append(factsStr)
            if (!validationError.isNullOrBlank()) {
                append("\n\nFIX PREVIOUS JSON ERROR: ").append(validationError)
            }
        }
        return system to user
    }

    /**
     * Validates a 4-scene chapter JSON returned by Gemma 4 E2B.
     * Checks scene count (4), voiceover length, 1-3 items with labels, and valid layout.
     */
    fun parseAndValidateLocalChapter(raw: String): Pair<List<LocalGemmaScene>?, String?> {
        val cleaned = stripThinkingBlocks(raw)
        val extracted = extractBalancedJsonObject(cleaned)
            ?: return null to "No JSON object found in chapter response."
        val root = runCatching { JsonParser.parseString(extracted).asJsonObject }.getOrNull()
            ?: return null to "Invalid JSON syntax."
        val arr = root.getAsJsonArray("scenes")
            ?: return null to "Missing 'scenes' array."
        if (arr.size() != 4) {
            return null to "'scenes' must have exactly 4 scenes (idea, diagram, example, takeaway), got ${arr.size()}."
        }

        val allowedLayouts = setOf("center", "split", "list", "timeline")
        val parsed = mutableListOf<LocalGemmaScene>()
        for ((idx, el) in arr.withIndex()) {
            val sObj = el.takeIf { it.isJsonObject }?.asJsonObject
                ?: return null to "Scene ${idx + 1} is not a JSON object."
            val voiceover = sObj.str("voiceover", "").trim()
            if (voiceover.isBlank()) return null to "Scene ${idx + 1} has empty 'voiceover'."
            val voWords = voiceover.split(Regex("\\s+")).filter { it.isNotBlank() }.size
            if (voWords > 42) return null to "Scene ${idx + 1} voiceover is too long ($voWords words; keep under 30)."

            val layoutRaw = sObj.str("layout", "center").trim().lowercase()
            val layout = if (layoutRaw in allowedLayouts) layoutRaw else "center"
            val icon = sObj.str("icon", "")
                .trim()
                .lowercase()
                .replace(Regex("[^a-z0-9-]"), "")

            val itemsArr = sObj.getAsJsonArray("items")
                ?: return null to "Scene ${idx + 1} is missing 'items' array."
            val items = mutableListOf<LocalGemmaItem>()
            for (j in 0 until minOf(itemsArr.size(), 3)) {
                val itObj = itemsArr[j].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val lbl = itObj.str("label", "").trim()
                if (lbl.isBlank()) continue
                val cue = itObj.str("cue", "").trim()
                items.add(LocalGemmaItem(label = lbl, cue = cue))
            }
            if (items.isEmpty()) return null to "Scene ${idx + 1} must have 1-3 items with non-empty 'label'."

            parsed.add(LocalGemmaScene(layout = layout, voiceover = voiceover, items = items, icon = icon))
        }
        return parsed to null
    }

    fun fallbackLocalChapter(chapterTitle: String, language: TtsLanguage): List<LocalGemmaScene> {
        val clean = chapterTitle.ifBlank { "Concept" }
        return if (language == TtsLanguage.HINDI) {
            listOf(
                LocalGemmaScene("center", "$clean की शुरुआत इस मुख्य विचार से होती है। यह हर हिस्से को जोड़ता है।", listOf(LocalGemmaItem(clean, "विचार")), "lightbulb"),
                LocalGemmaScene("split", "बाएँ तरफ़ इसका मूल आधार है। दाएँ तरफ़ इसका मुख्य परिणाम दिखता है।", listOf(LocalGemmaItem("मूल आधार", "आधार"), LocalGemmaItem("मुख्य परिणाम", "परिणाम")), "compass"),
                LocalGemmaScene("list", "पहले चरण को समझें। फिर इसे रोज़मर्रा के उदाहरण में लागू करें।", listOf(LocalGemmaItem("पहला चरण", "चरण"), LocalGemmaItem("असली उदाहरण", "उदाहरण")), "book"),
                LocalGemmaScene("center", "$clean का मुख्य निष्कर्ष बिल्कुल साफ़ है। इसे याद रखना बेहद आसान है।", listOf(LocalGemmaItem("मुख्य निष्कर्ष", "निष्कर्ष")), "check")
            )
        } else {
            listOf(
                LocalGemmaScene("center", "$clean starts with one core principle. Everything else builds directly on it.", listOf(LocalGemmaItem(clean, "principle")), "lightbulb"),
                LocalGemmaScene("split", "Compare the basic cause with its outcome. Seeing both side by side makes it clear.", listOf(LocalGemmaItem("Core Cause", "cause"), LocalGemmaItem("Key Outcome", "outcome")), "compass"),
                LocalGemmaScene("list", "First understand the simple rule. Then apply it to a clear everyday example.", listOf(LocalGemmaItem("Simple Rule", "rule"), LocalGemmaItem("Daily Example", "example")), "book"),
                LocalGemmaScene("center", "That is the main takeaway for $clean. Keep this pattern in mind.", listOf(LocalGemmaItem("Key Takeaway", "takeaway")), "check")
            )
        }
    }

    /**
     * App-code compiler for the Gemma 4 E2B Whiteboard Skill:
     * Builds Hook scene -> Roadmap TOC -> 3 Chapters (with chapter transitions) -> Recap + Ending.
     * Assigns deterministic Scene IDs, element placements, camera directives, animations, `fluent-emoji-flat` icons (with MIT credit), and TTS cue beats.
     */
    fun compileLocalGemmaStory(
        outline: LocalGemmaOutline,
        chaptersScenes: List<List<LocalGemmaScene>>,
        grounded: GroundedBrief,
        language: TtsLanguage
    ): Story {
        val theme = CONSTANT_WHITE_THEME
        val isHindi = language == TtsLanguage.HINDI
        val allScenes = mutableListOf<Scene>()

        val credits = mutableListOf(
            AssetCredit("Fluent Emoji Flat", "Microsoft Corporation", "MIT", "https://github.com/microsoft/fluentui-emoji")
        )
        if (!grounded.imageUrl.isNullOrBlank() && !grounded.sourceUrl.isNullOrBlank()) {
            credits.add(
                AssetCredit(
                    asset = grounded.topic,
                    author = grounded.imageAuthor ?: "Wikimedia Commons",
                    license = grounded.imageLicense ?: "CC BY-SA / Public Domain",
                    url = grounded.sourceUrl
                )
            )
        }

        // 1. V2 Hook Scene (2-panel) — identical structure to abraham_lincoln_story_2.json "Hook"
        val hookColor = "#DC2626"
        val hookUsePortrait = grounded.isFactual && !grounded.imageUrl.isNullOrBlank()
        val hookRight = safeWordPrefix(
            (outline.chapters.firstOrNull() ?: outline.title).uppercase(),
            48
        ).ifBlank { outline.title.uppercase().take(40) }
        val hookBottom = if (isHindi) "यह कैसे काम करता है?" else "HOW DOES IT WORK?"
        val hookLeft: StoryItem = if (hookUsePortrait) {
            StoryItem(type = "portrait", icon = grounded.topic, label = grounded.topic.take(24), placement = "left", anim = null)
        } else {
            StoryItem(type = "icon", icon = "fluent-emoji-flat:light-bulb", label = "", placement = "left", anim = null)
        }
        val hookItems = listOf(
            StoryItem(type = "text", text = outline.title.uppercase().take(38), placement = "top", size = "lg", color = hookColor, style = "highlight", anim = null),
            hookLeft,
            StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null),
            StoryItem(type = "text", text = hookRight, placement = "right", size = "md", color = V2_CALLOUT_DARK, style = "callout", anim = null),
            StoryItem(type = "text", text = hookBottom, placement = "bottom", size = "sm", color = hookColor, style = "callout", anim = null)
        )
        allScenes.add(
            Scene(
                name = "Hook",
                layout = "2-panel",
                holdSec = 0.4f,
                narration = outline.hook,
                items = hookItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        // 2. Chapter scenes in exact V2 style (no ids, no anim, no beats, fixed v2 colour rules)
        outline.chapters.forEachIndexed { chIdx, chapterTitle ->
            val rawScenes = chaptersScenes.getOrElse(chIdx) { fallbackLocalChapter(chapterTitle, language) }
            rawScenes.forEachIndexed { scIdx, sc ->
                val globalIdx = chIdx * 4 + scIdx
                val titleColor = v2SafeTitleColor(null, v2Accent(globalIdx + 1))
                val titleText = safeWordPrefix(
                    (sc.items.firstOrNull()?.label?.takeIf { it.isNotBlank() } ?: chapterTitle).uppercase(),
                    38
                )
                val captions = sc.items.map { safeWordPrefix(it.label.trim().uppercase(), 26) }.filter { it.isNotBlank() }
                val iconVal = if (sc.icon.isNotBlank()) "fluent-emoji-flat:${sc.icon}" else "fluent-emoji-flat:light-bulb"
                val iconLabel = sc.items.firstOrNull()?.label?.lowercase()?.take(24).orEmpty()
                val items = mutableListOf<StoryItem>()

                items.add(
                    StoryItem(
                        type = "text",
                        text = titleText.ifBlank { safeWordPrefix(chapterTitle.uppercase(), 38) },
                        placement = "top",
                        size = "lg",
                        color = titleColor,
                        style = "highlight",
                        anim = null
                    )
                )

                fun addBottom(text: String, color: String) {
                    val btmText = safeWordPrefix(text.uppercase(), 48)
                    if (btmText.isBlank()) return
                    items.add(
                        StoryItem(
                            type = "text",
                            text = btmText,
                            placement = "bottom",
                            size = "sm",
                            color = color,
                            style = "callout",
                            anim = null
                        )
                    )
                }

                val mappedLayout = when (sc.layout) {
                    "split" -> {
                        // V2 2-panel: visual left -> arrow -> right callout (#1E293B md) -> bottom callout (title colour)
                        items.add(StoryItem(type = "icon", icon = iconVal, label = iconLabel, placement = "left", anim = null))
                        items.add(StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null))
                        items.add(
                            StoryItem(
                                type = "text",
                                text = safeWordPrefix(captions.getOrElse(0) { chapterTitle.uppercase() }, 48),
                                placement = "right",
                                size = "md",
                                color = V2_CALLOUT_DARK,
                                style = "callout",
                                anim = null
                            )
                        )
                        addBottom(captions.getOrNull(1) ?: chapterTitle, titleColor)
                        "2-panel"
                    }
                    "list" -> {
                        // V2 3-col-flow: numbered badges + fixed column caption colours + #1E293B bottom callout
                        val cols = captions.size.coerceIn(1, 3)
                        for (k in 0 until cols) {
                            val col = v2ColCaptionColor(k)
                            items.add(
                                StoryItem(
                                    type = "number",
                                    placement = "c3-${k + 1}-icon",
                                    numberValue = (k + 1).toDouble(),
                                    color = col,
                                    anim = null
                                )
                            )
                            items.add(
                                StoryItem(
                                    type = "text",
                                    text = safeWordPrefix(captions[k], 26),
                                    placement = "c3-${k + 1}-cap",
                                    size = "sm",
                                    color = col,
                                    style = "bold",
                                    anim = null
                                )
                            )
                            if (k < cols - 1) {
                                items.add(StoryItem(type = "arrow", placement = "c3-arrow-${k + 1}", color = V2_ARROW_COLOR, anim = null))
                            }
                        }
                        addBottom(chapterTitle, V2_CALLOUT_DARK)
                        "3-col-flow"
                    }
                    else -> {
                        // V2 wide-visual: big central icon + bottom callout in title colour
                        items.add(StoryItem(type = "icon", icon = iconVal, label = iconLabel, placement = "mid-wide", anim = null))
                        addBottom(captions.getOrElse(0) { chapterTitle }, titleColor)
                        "wide-visual"
                    }
                }

                allScenes.add(
                    Scene(
                        name = chapterTitle,
                        layout = mappedLayout,
                        holdSec = 0.4f,
                        narration = sc.voiceover,
                        items = items.map { v2CleanItem(it) },
                        id = null,
                        chapterIndex = null,
                        template = null,
                        camera = null,
                        beats = null,
                        facts = null
                    )
                )
            }
        }

        // 3. V2 Timeline Recap (wide-visual): title + timeline mid-wide (#2563EB) + bottom callout (title colour)
        val recapColor = v2Accent(outline.chapters.size + 3)
        val recapTimeline = outline.chapters.mapIndexed { idx, c ->
            "${idx + 1}:${safeWordPrefix(c.uppercase(), 18)}"
        }.joinToString("|")
        val recapNarration = if (isHindi) {
            "संक्षेप में, ${outline.title} के ये मुख्य हिस्से याद रखें: ${outline.chapters.joinToString(", ")}।"
        } else {
            "Quick recap. ${outline.chapters.joinToString(". ")}."
        }
        val recapItems = listOf(
            StoryItem(type = "text", text = if (isHindi) "मुख्य सारांश" else "QUICK RECAP", placement = "top", size = "lg", color = recapColor, style = "highlight", anim = null),
            StoryItem(type = "timeline", text = recapTimeline, color = V2_ACCENT_BLUE, placement = "mid-wide", anim = null),
            StoryItem(type = "text", text = safeWordPrefix(outline.title.uppercase(), 48), placement = "bottom", size = "sm", color = recapColor, style = "callout", anim = null)
        )
        allScenes.add(
            Scene(
                name = "Timeline Recap",
                layout = "wide-visual",
                holdSec = 0.4f,
                narration = recapNarration,
                items = recapItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        // 4. V2 Your Turn (2-panel): thinking-face icon left -> arrow -> right callout (#1E293B md) -> bottom callout
        val turnColor = V2_ACCENT_BLUE
        val turnPrompt = safeWordPrefix(outline.ending.uppercase(), 48).ifBlank {
            if (isHindi) "आप क्या सीखेंगे?" else "WHAT WILL YOU TRY?"
        }
        val turnItems = listOf(
            StoryItem(type = "text", text = if (isHindi) "आपकी बारी" else "YOUR TURN", placement = "top", size = "lg", color = turnColor, style = "highlight", anim = null),
            StoryItem(type = "icon", icon = "openmoji:thinking-face", label = "think", placement = "left", anim = null),
            StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null),
            StoryItem(type = "text", text = turnPrompt, placement = "right", size = "md", color = V2_CALLOUT_DARK, style = "callout", anim = null),
            StoryItem(type = "text", text = if (isHindi) "जवाब कमेंट में दें" else "SHARE YOUR ANSWER", placement = "bottom", size = "sm", color = turnColor, style = "callout", anim = null)
        )
        allScenes.add(
            Scene(
                name = "Your Turn",
                layout = "2-panel",
                holdSec = 1.5f,
                narration = outline.ending,
                items = turnItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        val validated = PreRenderValidator.validateAndRepair(
            story = Story(
                title = outline.title,
                scenes = allScenes,
                languageCode = language.code,
                format = "standard",
                theme = theme,
                toc = outline.chapters,
                facts = grounded.facts,
                credits = credits
            ),
            grounded = grounded,
            promptText = outline.title
        )
        return validated.story.copy(toc = null, facts = null)
    }

    fun formatForDuration(duration: DurationPreset): String = when (duration) {
        DurationPreset.S30, DurationPreset.S60 -> "short"
        DurationPreset.S600, DurationPreset.S900, DurationPreset.S1800 -> "long"
        else -> "standard"
    }

    fun countWords(text: String): Int =
        text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

    fun buildOutlinePrompts(
        topicOrScript: String,
        language: TtsLanguage,
        duration: DurationPreset,
        grounded: GroundedBrief
    ): Pair<String, String> = buildOutlinePrompts(
        topicOrScript = topicOrScript,
        language = language,
        target = targetSpecFor("deepseek-flash", duration, 5),
        grounded = grounded
    )

    fun buildOutlinePrompts(
        topicOrScript: String,
        language: TtsLanguage,
        target: DurationTargetSpec,
        grounded: GroundedBrief
    ): Pair<String, String> {
        val format = target.format
        val chapterCount = target.chaptersCount
        val langNote = if (language == TtsLanguage.HINDI) {
            "ONE LANGUAGE RULE (HINDI): Write 'title', 'hookTitle', 'hookNarration', 'hookPanelText', 'hookBottomText', 'toc' items, chapter 'title', chapter 'takeaway', 'recapNarration', 'recapTakeaway', 'turnPrompt', 'turnTakeaway', and 'endingQuestion' strictly in natural Hindi (Devanagari). Keep ONLY JSON keys, 'format', 'template', 'visualType', 'hookIcon', 'recapTimeline' year numbers, and 'theme' in English."
        } else {
            "ONE LANGUAGE RULE (ENGLISH): Write every text field in crisp, simple, spoken-style English. On-screen headlines, captions and takeaways are ALL CAPS."
        }

        val factsText = if (grounded.facts.isNotEmpty()) {
            grounded.facts.joinToString("\n") { "${it.id}: ${it.claim}" }
        } else {
            "None (conceptual/motivational or general topic)."
        }
        val mediaText = buildMediaLibraryText(grounded.media)

        val system = """
            You are a Whiteboard Video Storytelling Blueprint Architect for InkMotion V2 explainer videos.
            Return STRICT JSON only (no markdown fences).
            $langNote
            ${subjectStyleGuide(topicOrScript)}

            INKMOTION V2 STYLE (every video follows this):
            - Short, crisp, curiosity-driven narration. Numbers are spelled out the way TTS should speak them (e.g. "eighteen sixty-three", "fifty thousand").
            - On-screen text is minimal and headline-like: a 2-5 word ALL CAPS scene headline, 2-4 word ALL CAPS captions, and a 2-6 word ALL CAPS bottom takeaway.
            - Scenes alternate between 4 airy visual layouts: 3-col-flow, 2-panel, 2x2-grid, wide-visual. Never the same layout twice in a row.
            - Real Wikimedia photos/portraits are used instead of icons whenever a matching photo exists.

            Schema:
            {
              "title": "Short Engaging Video Title (3-7 words)",
              "format": "$format",
              "theme": "dot_grid",
              "hookTitle": "2-5 WORD ALL CAPS HEADLINE FOR THE OPENING SCENE",
              "hookNarration": "2-3 crisp hook sentences (~25 words) that create curiosity and end with a question.",
              "hookIcon": "openmoji or icon keyword (or the subject name when it is a person/portrait)",
              "hookPanelText": "2-5 WORD ALL CAPS KEY FACT FOR THE OPENING PANEL",
              "hookBottomText": "2-6 WORD ALL CAPS QUESTION (e.g. HOW DID HE DO IT?)",
              "hookColor": "#DC2626",
              "hookStatValue": null,
              "hookStatPrefix": "",
              "hookStatSuffix": "",
              "toc": ["Chapter 1", "..."],
              "chapters": [
                {
                  "title": "Short Chapter Name (2-4 words)",
                  "template": "3-col-flow" | "2-panel" | "2x2-grid" | "wide-visual",
                  "visualType": "photo" | "portrait" | "icon" | "map" | "timeline" | "bioicon" | "molecule" | "formula",
                  "takeaway": "2-6 WORD ALL CAPS BOTTOM TAKEAWAY FOR THIS CHAPTER"
                }
              ],
              "recapNarration": "2-3 crisp sentences (~25 words) that speak the key milestones aloud as a quick timeline recap.",
              "recapTimeline": "YEAR:SHORT EVENT|YEAR:SHORT EVENT|YEAR:SHORT EVENT|YEAR:SHORT EVENT (3-5 verified milestones)",
              "recapTakeaway": "2-6 WORD ALL CAPS LEGACY LINE",
              "recapColor": "#7C3AED",
              "endingQuestion": "2-3 crisp sentences (~25 words) with a personal reflection question addressed to the viewer (e.g. When people around you are divided, what is one thing you could do to bring them together?).",
              "turnPrompt": "3-7 WORD ALL CAPS SHORT VERSION OF THE REFLECTION QUESTION (max 44 chars)",
              "turnTakeaway": "2-5 WORD ALL CAPS CALL TO ACTION (e.g. SHARE YOUR ANSWER)",
              "turnColor": "#2563EB"
            }
            Rules:
            - Generate EXACTLY $chapterCount distinct, progressive chapter(s) in "chapters" so the full ${target.seconds / 60}-minute (~${target.targetWords} spoken words) video covers the topic in deep, structured detail.
            - Always keep "theme" as "dot_grid" (clean constant white whiteboard).
            - "recapTimeline" must use ONLY verified years/events from the Grounded Wikipedia Facts (or well-known verified dates in the Topic); format each entry YEAR:SHORT EVENT and join with |. If the topic has no dates, use 3-5 short milestone phrases joined with |.
            - Use "visualType": "photo" with a value copied from the Grounded Wikimedia Photo Library (or a clear Wikipedia article title like "White House") whenever a real photo fits the chapter better than an icon.
            - Choose "hookColor", "recapColor" and "turnColor" from ["#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706"].
        """.trimIndent()

        val user = """
            Topic/Script:
            ${topicOrScript.take(3000)}

            Grounded Wikipedia Facts:
            $factsText

            Grounded Wikimedia Photo Library (for visualType "photo" copy the exact File: title after =>):
            ${mediaText.ifBlank { "None" }}

            Target Duration: ${target.seconds}s (${target.seconds / 60} min, ~$chapterCount chapters, ~${target.targetWords} total spoken words).
            Build the full InkMotion V2 blueprint: short punchy Hook -> progressive chapters -> Timeline Recap -> Your Turn reflection.
            Return valid JSON only.
        """.trimIndent()

        return system to user
    }

    private fun JsonObject.str(key: String, default: String = ""): String =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString ?: default

    private fun JsonObject.dbl(key: String): Double? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asDouble?.takeIf { !it.isNaN() }

    fun parseOutline(
        rawJson: String,
        fallbackTopic: String,
        duration: DurationPreset,
        language: TtsLanguage
    ): StoryOutlineBlueprint? = parseOutline(
        rawJson = rawJson,
        fallbackTopic = fallbackTopic,
        target = targetSpecFor("deepseek-flash", duration, 5),
        language = language
    )

    fun parseOutline(
        rawJson: String,
        fallbackTopic: String,
        target: DurationTargetSpec,
        language: TtsLanguage
    ): StoryOutlineBlueprint? {
        val cleaned = extractBalancedJsonObject(stripThinkingBlocks(rawJson)) ?: return null
        return runCatching {
            val obj = JsonParser.parseString(cleaned).asJsonObject
            val format = obj.str("format", target.format)
                .takeIf { it in listOf("short", "standard", "long") } ?: target.format
            val theme = CONSTANT_WHITE_THEME
            val title = obj.str("title", "").ifBlank { fallbackTopic.take(40) }
            val hookNarration = obj.str("hookNarration", "").ifBlank {
                if (language == TtsLanguage.HINDI) "$title को एक बिल्कुल नए नजरिए से समझते हैं।"
                else "Let us uncover the real story behind $title."
            }
            val hookStatVal = obj.dbl("hookStatValue")?.takeIf { it != 0.0 }

            val chArr = obj.getAsJsonArray("chapters")
            val parsedChapters = mutableListOf<StoryChapterPlan>()
            if (chArr != null) {
                for (el in chArr) {
                    val c = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    parsedChapters.add(
                        StoryChapterPlan(
                            index = parsedChapters.size,
                            title = c.str("title", "Part ${parsedChapters.size + 1}").take(32),
                            template = sanitizeV2Layout(c.str("template", "3-col-flow")),
                            visualType = sanitizeVisualType(c.str("visualType", "icon")),
                            takeaway = c.str("takeaway", "").trim().uppercase()
                        )
                    )
                }
            }
            if (parsedChapters.isEmpty()) {
                parsedChapters.add(
                    StoryChapterPlan(0, title.take(28), "3-col-flow", "icon", hookNarration)
                )
            }

            // Ensure long/custom targets (e.g. 15m or 30m) always have the full planned chapter count
            val desiredCount = target.chaptersCount
            val chapters = if (parsedChapters.size >= desiredCount) {
                parsedChapters.take(desiredCount).mapIndexed { i, ch -> ch.copy(index = i) }
            } else {
                val templates = listOf("3-col-flow", "2-panel", "2x2-grid", "wide-visual")
                val expanded = parsedChapters.toMutableList()
                val baseSize = parsedChapters.size
                var partNum = expanded.size + 1
                while (expanded.size < desiredCount) {
                    val src = parsedChapters[(partNum - 1) % baseSize]
                    expanded.add(
                        StoryChapterPlan(
                            index = expanded.size,
                            title = "${src.title.take(22)} (Part ${(partNum - 1) / baseSize + 1})",
                            template = templates[expanded.size % templates.size],
                            visualType = src.visualType,
                            takeaway = src.takeaway.ifBlank { "Deep dive into ${src.title}." }
                        )
                    )
                    partNum++
                }
                expanded
            }

            val tocArr = obj.getAsJsonArray("toc")
            val toc = if (format == "short") {
                emptyList()
            } else {
                val list = mutableListOf<String>()
                if (tocArr != null) {
                    for (el in tocArr) {
                        val s = el.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                        if (s.isNotBlank()) list.add(s.take(28))
                    }
                }
                if (list.size < chapters.size) chapters.map { it.title } else list.take(chapters.size)
            }

            val isHindi = language == TtsLanguage.HINDI
            val endingQuestion = obj.str("endingQuestion", "").trim()
            val hookTitle = obj.str("hookTitle", "").trim().trim('"').uppercase().take(38)
                .ifBlank { title.trim().trim('"').uppercase().take(38) }
            val hookPanelText = safeWordPrefix(
                obj.str("hookPanelText", "").trim().trim('"').uppercase().take(48)
                    .ifBlank { chapters.firstOrNull()?.takeaway?.take(48).orEmpty() }
                    .ifBlank { title.uppercase().take(40) },
                48
            )
            val hookBottomText = safeWordPrefix(
                obj.str("hookBottomText", "").trim().trim('"').uppercase().take(48)
                    .ifBlank { if (isHindi) "आगे क्या हुआ?" else "WHAT HAPPENED NEXT?" },
                48
            )
            val recapTimelineRaw = obj.str("recapTimeline", "").trim().trim('"')
            val recapTimeline = recapTimelineRaw.ifBlank {
                chapters.mapIndexed { idx, c ->
                    "${idx + 1}:${c.title.uppercase().replace(':', ' ').replace('|', ' ').take(18)}"
                }.joinToString("|")
            }
            val recapTakeaway = safeWordPrefix(
                obj.str("recapTakeaway", "").trim().trim('"').uppercase().take(48)
                    .ifBlank { chapters.lastOrNull()?.takeaway?.take(48).orEmpty() }
                    .ifBlank { title.uppercase().take(40) },
                48
            )
            val turnPrompt = safeWordPrefix(
                obj.str("turnPrompt", "").trim().trim('"').uppercase().take(48)
                    .ifBlank { endingQuestion.uppercase() }
                    .ifBlank { if (isHindi) "आप क्या करेंगे?" else "WHAT WILL YOU TRY?" },
                48
            )
            val turnTakeaway = safeWordPrefix(
                obj.str("turnTakeaway", "").trim().trim('"').uppercase().take(32)
                    .ifBlank { if (isHindi) "जवाब कमेंट में दें" else "SHARE YOUR ANSWER" },
                32
            )

            StoryOutlineBlueprint(
                title = title,
                format = format,
                theme = theme,
                hookNarration = hookNarration,
                hookStatValue = hookStatVal,
                hookStatPrefix = obj.str("hookStatPrefix", ""),
                hookStatSuffix = obj.str("hookStatSuffix", ""),
                hookIcon = obj.str("hookIcon", "lightbulb"),
                toc = toc,
                chapters = chapters,
                endingQuestion = endingQuestion,
                hookTitle = hookTitle,
                hookPanelText = hookPanelText,
                hookBottomText = hookBottomText,
                hookColor = v2SafeTitleColor(obj.str("hookColor", ""), "#DC2626"),
                recapNarration = obj.str("recapNarration", "").trim(),
                recapTimeline = recapTimeline,
                recapTakeaway = recapTakeaway,
                recapColor = v2SafeTitleColor(obj.str("recapColor", ""), "#7C3AED"),
                turnPrompt = turnPrompt,
                turnTakeaway = turnTakeaway,
                turnColor = v2SafeTitleColor(obj.str("turnColor", ""), "#2563EB")
            )
        }.getOrNull()
    }

    fun buildChapterExpansionPrompts(
        blueprint: StoryOutlineBlueprint,
        chapter: StoryChapterPlan,
        topicOrScript: String,
        language: TtsLanguage,
        duration: DurationPreset,
        grounded: GroundedBrief
    ): Pair<String, String> = buildChapterExpansionPrompts(
        blueprint = blueprint,
        chapter = chapter,
        topicOrScript = topicOrScript,
        language = language,
        target = targetSpecFor("deepseek-flash", duration, 5),
        grounded = grounded
    )

    fun buildChapterExpansionPrompts(
        blueprint: StoryOutlineBlueprint,
        chapter: StoryChapterPlan,
        topicOrScript: String,
        language: TtsLanguage,
        target: DurationTargetSpec,
        grounded: GroundedBrief,
        continuationHint: String? = null
    ): Pair<String, String> {
        val scenesPerChapter = target.scenesPerChapter
        // V2 pacing: keep ~90 words for Hook + Timeline Recap + Your Turn, then split the rest across content scenes
        val contentWords = (target.targetWords - 90).coerceAtLeast(60)
        val wordsPerChapter = (contentWords / blueprint.chapters.size.coerceAtLeast(1)).coerceAtLeast(60)
        val wordsPerScene = (wordsPerChapter / scenesPerChapter).coerceAtLeast(18)
        val layoutPlanText = v2LayoutPlanText(chapter.index, scenesPerChapter)
        val langRule = if (language == TtsLanguage.HINDI) {
            "ONE LANGUAGE RULE (HINDI): Write 'title', 'narration', step 'caption', 'label', and 'bottomText' in natural Hindi (Devanagari, 2-5 word labels). Keep ONLY 'visual.value' / 'icon' search keywords in simple English."
        } else {
            "ONE LANGUAGE RULE (ENGLISH): Write every text field in crisp, spoken English. 'narration' is 2-4 short punchy sentences (~$wordsPerScene words per scene). On-screen 'title', step 'caption' and 'bottomText' are ALL CAPS."
        }

        val factsList = grounded.facts.joinToString("\n") { "${it.id}: ${it.claim}" }
        val mediaList = buildMediaLibraryText(grounded.media)

        val system = """
            You are directing Chapter ${chapter.index + 1}/${blueprint.chapters.size}: "${chapter.title}" for a ${target.seconds / 60}-minute whiteboard explainer video in the InkMotion V2 storyboard style.
            Return STRICT JSON only (no markdown fences).
            $langRule
            ${subjectStyleGuide(topicOrScript)}

            INKMOTION V2 VISUAL STYLE (follow for every scene):
            - Each scene has ONE short headline in "title": 2-5 words, ALL CAPS, like a newspaper headline (e.g. "HUMBLE BEGINNINGS", "A NATION DIVIDED", "THE FIRST SHOTS"). Never a long sentence.
            - Each scene has ONE short "bottomText" takeaway: 2-6 words, ALL CAPS (e.g. "CURIOSITY BUILT HIS FUTURE", "IT DID NOT END ALL SLAVERY"). The 2x2-grid layout has NO bottomText.
            - Captions are 2-4 word ALL CAPS labels (e.g. "BORN 1809", "SELF-TAUGHT", "NAVAL BLOCKADE").
            - Narration is crisp spoken-word storytelling: 2-4 short sentences, about $wordsPerScene words (short, concrete, punchy; NEVER a long paragraph). Spell out numbers the way TTS should say them (e.g. "eighteen sixty-three", "fifty thousand").
            - Keep ~65% of the whiteboard airy: at most 4 visual elements per scene.

            Schema (output ONLY these fields — no other keys):
            {
              "scenes": [
                {
                  "name": "Scene Short Name",
                  "layout": "3-col-flow" | "2-panel" | "2x2-grid" | "wide-visual",
                  "title": "2-5 WORD ALL CAPS HEADLINE",
                  "titleColor": "#2563EB",
                  "narration": "2-4 crisp spoken sentences (~$wordsPerScene words).",
                  "visual": {"type": "icon" | "photo" | "portrait" | "map" | "timeline" | "bioicon" | "molecule" | "formula", "value": "search keyword / Wikipedia article title / File: title / LaTeX / SMILES", "label": "short lowercase descriptor e.g. log cabin"},
                  "steps": [
                    {"type": "icon" | "photo" | "portrait" | "bioicon" | "molecule" | "number", "icon": "keyword or Wikipedia/File query", "label": "short lowercase descriptor", "caption": "2-4 WORD CAPTION", "numberValue": 0, "prefix": "", "suffix": ""}
                  ],
                  "bottomText": "2-6 WORD ALL CAPS TAKEAWAY"
                }
              ]
            }

            LAYOUT PLAYBOOK (the app draws arrows, grid lines and all colours automatically):
            - "3-col-flow": put EXACTLY 3 items in "steps" -> 3 columns left-to-right (icon/photo/portrait/bioicon + bold caption), plus "bottomText". Omit "visual".
            - "2x2-grid": put EXACTLY 4 items in "steps" -> four icon + bold caption cards in a 2x2 grid. Omit "visual" and "bottomText".
            - "2-panel": main "visual" (portrait/photo/icon) on the LEFT, arrow, and ONE step in "steps" whose "caption" is the RIGHT-side callout (3-8 words ALL CAPS, max 44 chars), plus "bottomText".
            - "wide-visual": ONE large central visual in "visual" (map, timeline, photo, formula, molecule, bioicon or icon) + "bottomText". No "steps".

            COLOUR RULE:
            - Set ONLY "titleColor" on each scene, choosing from ["#2563EB", "#DC2626", "#059669", "#7C3AED", "#D97706"]. Vary colours between scenes and never repeat the same titleColor on two consecutive scenes. Red = conflict/war/danger, green = growth/solution, purple = reflection/legacy, blue = facts/events, amber = energy/leadership.
            - Do NOT output colour fields for captions, bottomText, visuals, icons or arrows — the app assigns them automatically to match the InkMotion V2 style.

            CRITICAL RULES:
            - You MUST output EXACTLY $scenesPerChapter scenes and use the exact layout sequence from LAYOUT PLAN below (it is already assigned scene by scene).
            - Total spoken words across this chapter's $scenesPerChapter scenes MUST be around $wordsPerChapter words (~$wordsPerScene per scene). Keep sentences short and clear; do not pad with filler.
            - Use "number" + numberValue ONLY for dates/numbers explicitly grounded in Facts or Topic (never guess birth years or statistics).
            - REAL PHOTOS: When the Wikimedia Photo Library below has a matching image (person, building, document, event, place), prefer type "photo" with "icon"/"value" = the exact File: title shown after => (or a clear Wikipedia article title like "White House", "Gettysburg Address"). Use "portrait" for the key person of a biography/history video. Use "icon" only when no real photo fits.
            - Icons: prefer a safe OpenMoji name like "openmoji:hut", "openmoji:open-book", "openmoji:crossed-swords", "openmoji:ship" when you are sure of it; otherwise a simple English noun keyword (e.g. "sun", "law", "book").
            - Do NOT output "id", "anim", "camera", "beats", "highlightTarget", "highlightWord" or extra colour fields — the app handles layout positions, colours and animation. There are NO highlight markers or beats in this style.
        """.trimIndent()

        val user = buildString {
            append("Video Title: ").append(blueprint.title).append('\n')
            append("Chapter ").append(chapter.index + 1).append('/').append(blueprint.chapters.size).append(": ").append(chapter.title).append('\n')
            append("Chapter takeaway line: ").append(chapter.takeaway).append('\n')
            append("Visual preference for this chapter: ").append(chapter.visualType).append('\n')
            append("User Topic/Notes: ").append(topicOrScript.take(1500)).append('\n')
            append("LAYOUT PLAN (use EXACTLY these layouts for scenes 1..$scenesPerChapter of this chapter):\n")
            append(layoutPlanText).append('\n')
            if (factsList.isNotBlank()) {
                append("Facts:\n").append(factsList).append('\n')
            }
            if (mediaList.isNotBlank()) {
                append("Wikimedia Photo Library (use type \"photo\", value = exact File: title after =>):\n")
                    .append(mediaList).append('\n')
            }
            if (!continuationHint.isNullOrBlank()) {
                append("\nFIX / EXPAND REQUIREMENT: ").append(continuationHint).append('\n')
            }
            append("Return valid JSON only with all $scenesPerChapter scenes following the LAYOUT PLAN.")
        }

        return system to user
    }

    /**
     * Compiles Stage 2 Outline + Stage 3 Chapter Expansions into an InkMotion V2 [Story] that matches the
     * abraham_lincoln_story_2.json structure exactly:
     * Hook (2-panel) -> layout-rotating content scenes -> Timeline Recap (wide-visual) -> Your Turn (2-panel).
     * No ids, anim, camera or motion-beat highlights are emitted — the app assigns fixed v2 colours and layout slots.
     */
    fun compileMultiStageStory(
        blueprint: StoryOutlineBlueprint,
        chapterJsons: List<String>,
        grounded: GroundedBrief,
        language: TtsLanguage,
        duration: DurationPreset,
        scenesPerChapter: Int = 4
    ): Story {
        val (accentHex, textHex) = themeColors(blueprint.theme)
        val isHindi = language == TtsLanguage.HINDI
        val allScenes = mutableListOf<Scene>()
        val credits = buildCredits(grounded)

        // 1. V2 Hook Scene (2-panel): headline + visual left -> arrow -> callout right -> bottom question
        val hookColor = v2SafeTitleColor(blueprint.hookColor, "#DC2626")
        val hookItems = mutableListOf<StoryItem>()
        hookItems.add(
            StoryItem(
                type = "text",
                text = safeWordPrefix(blueprint.hookTitle.ifBlank { blueprint.title }.uppercase().trim(), 38),
                placement = "top",
                size = "lg",
                color = hookColor,
                style = "highlight",
                anim = null
            )
        )
        if (blueprint.hookStatValue != null) {
            hookItems.add(
                StoryItem(
                    type = "number",
                    placement = "left",
                    numberValue = blueprint.hookStatValue,
                    prefix = blueprint.hookStatPrefix,
                    suffix = blueprint.hookStatSuffix,
                    color = hookColor,
                    anim = null
                )
            )
        } else if (grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) {
            hookItems.add(
                StoryItem(
                    type = "portrait",
                    icon = grounded.topic,
                    label = grounded.topic.take(24),
                    placement = "left",
                    anim = null
                )
            )
        } else {
            hookItems.add(
                StoryItem(
                    type = "icon",
                    icon = blueprint.hookIcon,
                    label = null,
                    placement = "left",
                    anim = null
                )
            )
        }
        hookItems.add(StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null))
        hookItems.add(
            StoryItem(
                type = "text",
                text = safeWordPrefix(
                    blueprint.hookPanelText.ifBlank { blueprint.chapters.firstOrNull()?.takeaway.orEmpty() }
                        .ifBlank { blueprint.title }.uppercase(),
                    48
                ),
                placement = "right",
                size = "md",
                color = V2_CALLOUT_DARK,
                style = "callout",
                anim = null
            )
        )
        hookItems.add(
            StoryItem(
                type = "text",
                text = safeWordPrefix(
                    blueprint.hookBottomText.ifBlank {
                        if (isHindi) "आगे क्या हुआ?" else "WHAT HAPPENED NEXT?"
                    }.uppercase(),
                    48
                ),
                placement = "bottom",
                size = "sm",
                color = hookColor,
                style = "callout",
                anim = null
            )
        )
        allScenes.add(
            Scene(
                name = "Hook",
                layout = "2-panel",
                holdSec = 0.4f,
                narration = blueprint.hookNarration,
                items = hookItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        // 2. Content scenes: exact V2 layout rotation plan (no roadmap interruptions, no beats)
        blueprint.chapters.forEachIndexed { chIdx, chapter ->
            val raw = chapterJsons.getOrNull(chIdx).orEmpty()
            allScenes.addAll(
                parseChapterExpandedJson(
                    raw = raw,
                    chapter = chapter,
                    accentHex = accentHex,
                    textHex = textHex,
                    language = language,
                    duration = duration,
                    grounded = grounded,
                    scenesPerChapter = scenesPerChapter
                )
            )
        }

        // 3. V2 Timeline Recap (wide-visual): QUICK RECAP + timeline mid-wide (#2563EB) + bottom callout
        val recapColor = v2SafeTitleColor(blueprint.recapColor, "#7C3AED")
        val recapTimelineSpec = blueprint.recapTimeline.trim().ifBlank {
            blueprint.chapters.mapIndexed { idx, c ->
                "${idx + 1}:${c.title.uppercase().replace(':', ' ').replace('|', ' ').take(18)}"
            }.joinToString("|")
        }
        val recapNarration = blueprint.recapNarration.ifBlank {
            if (isHindi) {
                "संक्षेप में, ${blueprint.title} के ये मुख्य पड़ाव याद रखें।"
            } else {
                "Quick recap. Remember these key milestones of ${blueprint.title}."
            }
        }
        val recapTakeaway = safeWordPrefix(
            blueprint.recapTakeaway.ifBlank { blueprint.chapters.lastOrNull()?.takeaway.orEmpty() }
                .ifBlank { blueprint.title }.uppercase(),
            48
        )
        val recapItems = listOf(
            StoryItem(
                type = "text",
                text = if (isHindi) "मुख्य सारांश" else "QUICK RECAP",
                placement = "top",
                size = "lg",
                color = recapColor,
                style = "highlight",
                anim = null
            ),
            StoryItem(
                type = "timeline",
                text = recapTimelineSpec,
                color = V2_ACCENT_BLUE,
                placement = "mid-wide",
                anim = null
            ),
            StoryItem(
                type = "text",
                text = recapTakeaway,
                placement = "bottom",
                size = "sm",
                color = recapColor,
                style = "callout",
                anim = null
            )
        )
        allScenes.add(
            Scene(
                name = "Timeline Recap",
                layout = "wide-visual",
                holdSec = 0.4f,
                narration = recapNarration,
                items = recapItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        // 4. V2 Your Turn (2-panel): thinking-face icon left -> arrow -> question right -> bottom CTA
        val turnColor = v2SafeTitleColor(blueprint.turnColor, "#2563EB")
        val turnPrompt = safeWordPrefix(
            blueprint.turnPrompt.ifBlank { blueprint.endingQuestion }
                .ifBlank { if (isHindi) "आप क्या करेंगे?" else "WHAT WILL YOU TRY?" }.uppercase(),
            48
        )
        val turnTakeaway = safeWordPrefix(
            blueprint.turnTakeaway.ifBlank { if (isHindi) "जवाब कमेंट में दें" else "SHARE YOUR ANSWER" }.uppercase(),
            32
        )
        val turnNarration = blueprint.endingQuestion.ifBlank {
            if (isHindi) "अब आपकी बारी। सोचिए और जवाब दीजिए।" else "Now it is your turn. Think about it and share your answer."
        }
        val turnItems = listOf(
            StoryItem(
                type = "text",
                text = if (isHindi) "आपकी बारी" else "YOUR TURN",
                placement = "top",
                size = "lg",
                color = turnColor,
                style = "highlight",
                anim = null
            ),
            StoryItem(
                type = "icon",
                icon = "openmoji:thinking-face",
                label = "think",
                placement = "left",
                anim = null
            ),
            StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null),
            StoryItem(
                type = "text",
                text = turnPrompt,
                placement = "right",
                size = "md",
                color = V2_CALLOUT_DARK,
                style = "callout",
                anim = null
            ),
            StoryItem(
                type = "text",
                text = turnTakeaway,
                placement = "bottom",
                size = "sm",
                color = turnColor,
                style = "callout",
                anim = null
            )
        )
        allScenes.add(
            Scene(
                name = "Your Turn",
                layout = "2-panel",
                holdSec = 1.5f,
                narration = turnNarration,
                items = turnItems.map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )

        val validated = PreRenderValidator.validateAndRepair(
            story = Story(
                title = blueprint.title,
                scenes = allScenes,
                languageCode = language.code,
                format = blueprint.format,
                theme = blueprint.theme,
                toc = blueprint.toc,
                facts = grounded.facts,
                credits = credits
            ),
            grounded = grounded,
            promptText = blueprint.title
        )
        return validated.story.copy(toc = null, facts = null)
    }

    internal fun safeWordPrefix(text: String, maxChars: Int): String {
        val t = text.trim()
        if (t.length <= maxChars) return t
        val cut = t.substring(0, maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace > 4) cut.substring(0, lastSpace) else cut
    }

    /**
     * Builds one content scene that matches abraham_lincoln_story_2.json exactly:
     * fixed V2 layout plan, fixed caption/arrow/bottom colour rules, NO ids, NO anim, NO beats, NO camera.
     */
    private fun parseExpandedSceneObject(
        sObj: JsonObject,
        sceneId: String,
        chapterIndex: Int,
        sceneIndex: Int,
        sceneName: String,
        defaultTitle: String,
        defaultTemplate: String,
        defaultVisualType: String,
        defaultVisualValue: String,
        defaultTakeaway: String,
        accentHex: String,
        textHex: String,
        grounded: GroundedBrief,
        scenesPerChapter: Int = 4
    ): Scene {
        val globalIdx = chapterIndex.coerceAtLeast(0) * scenesPerChapter.coerceAtLeast(1) + sceneIndex
        val titleColor = v2SafeTitleColor(sObj.str("titleColor", ""), v2Accent(globalIdx))
        val rawTitle = sObj.str("title", "").trim().trim('"').uppercase()
        val title = safeWordPrefix(rawTitle.ifBlank { defaultTitle.trim().uppercase() }, 38)
        val narration = sObj.str("narration", "").trim().ifBlank { defaultTakeaway }
        val vObj = sObj.getAsJsonObject("visual")
        val vType = sanitizeVisualType(vObj?.str("type", defaultVisualType) ?: defaultVisualType)
        val vVal = vObj?.str("value", defaultVisualValue).orEmpty().trim()
        val vLabel = vObj?.str("label", "").orEmpty().trim().take(28)
        val stepsArr = sObj.getAsJsonArray("steps") ?: sObj.getAsJsonArray("cards")
        val bottomRaw = sObj.str("bottomText", "").trim().trim('"').uppercase()

        // Layout: deterministic V2 rotation plan; large canvases (map/timeline/formula/molecule) force wide-visual
        val plannedLayout = v2PlannedLayout(globalIdx)
        val bigVisualTypes = setOf("map", "timeline", "formula", "molecule")
        val layoutMode = if (vType in bigVisualTypes) "wide-visual" else plannedLayout

        val hasHeroPortrait = grounded.isFactual && !grounded.imageUrl.isNullOrBlank()
        val genericValues = setOf("person", "leader", "man", "portrait", "hero", "")

        val items = mutableListOf<StoryItem>()

        // V2 top headline: lg + highlight marker, 2-5 word ALL CAPS, accent colour
        items.add(
            StoryItem(
                type = "text",
                text = title,
                placement = "top",
                size = "lg",
                color = titleColor,
                style = "highlight",
                anim = null
            )
        )

        fun addBottom(text: String, color: String) {
            val btmText = safeWordPrefix(text.uppercase(), 48).ifBlank {
                safeWordPrefix(defaultTakeaway.uppercase(), 48)
            }
            if (btmText.isBlank() || items.any { it.placement == "bottom" }) return
            items.add(
                StoryItem(
                    type = "text",
                    text = btmText,
                    placement = "bottom",
                    size = "sm",
                    color = color,
                    style = "callout",
                    anim = null
                )
            )
        }

        fun stepVisualType(step: JsonObject): String =
            sanitizeVisualType(step.str("type", "icon").lowercase())

        fun stepValue(step: JsonObject): String =
            step.str("icon", "").ifBlank { step.str("value", "") }
                .ifBlank { step.str("caption", step.str("text", "")) }.trim()

        fun stepLabel(step: JsonObject): String =
            step.str("label", "").trim().take(28)

        fun addStepVisual(step: JsonObject, placement: String, colIndex: Int) {
            val stType = stepVisualType(step)
            val caption = step.str("caption", step.str("text", "")).trim().uppercase()
            val numVal = step.dbl("numberValue")
            if (stType == "number" && numVal != null) {
                items.add(
                    StoryItem(
                        type = "number",
                        placement = placement,
                        numberValue = numVal,
                        prefix = step.str("prefix", ""),
                        suffix = step.str("suffix", ""),
                        color = v2ColCaptionColor(colIndex),
                        anim = null
                    )
                )
            } else {
                val safeType = if (stType in bigVisualTypes || stType == "number") "icon" else stType
                items.add(
                    buildV2VisualItem(
                        type = safeType,
                        value = stepValue(step).ifBlank { caption },
                        placement = placement,
                        labelOverride = stepLabel(step)
                    )
                )
            }
        }

        fun addStepCaption(step: JsonObject, placement: String, color: String, align: String? = null, maxLen: Int = 26) {
            val rawCap = step.str("caption", step.str("text", "")).trim()
                .ifBlank { step.str("label", "").trim() }
            val caption = safeWordPrefix(rawCap.uppercase(), maxLen)
            if (caption.isBlank()) return
            items.add(
                StoryItem(
                    type = "text",
                    text = caption,
                    placement = placement,
                    size = "sm",
                    color = color,
                    style = "bold",
                    align = align ?: "center",
                    anim = null
                )
            )
        }

        when (layoutMode) {
            "3-col-flow" -> {
                val colSteps = mutableListOf<JsonObject>()
                if (stepsArr != null) {
                    for (k in 0 until minOf(3, stepsArr.size())) {
                        stepsArr[k].takeIf { it.isJsonObject }?.asJsonObject?.let { colSteps.add(it) }
                    }
                }
                if (colSteps.isEmpty()) {
                    val synthetic = JsonObject()
                    synthetic.addProperty("type", if (vObj != null) vType else "icon")
                    synthetic.addProperty("icon", vVal.ifBlank { defaultVisualValue })
                    synthetic.addProperty("label", vLabel)
                    synthetic.addProperty("caption", safeWordPrefix(defaultTitle.uppercase(), 24))
                    colSteps.add(synthetic)
                }
                colSteps.forEachIndexed { k, step ->
                    val colNum = k + 1
                    // Fixed by column in the v2 demo: #2563EB -> #059669 -> #7C3AED
                    val col = v2ColCaptionColor(k)
                    addStepVisual(step, "c3-$colNum-icon", k)
                    addStepCaption(step, "c3-$colNum-cap", col)
                    if (k < colSteps.lastIndex) {
                        items.add(StoryItem(type = "arrow", placement = "c3-arrow-$colNum", color = V2_ARROW_COLOR, anim = null))
                    }
                }
                // Every 3-col-flow bottom callout in the v2 demo is slate (#1E293B)
                addBottom(bottomRaw, V2_CALLOUT_DARK)
            }

            "2x2-grid" -> {
                items.add(StoryItem(type = "grid-dividers", anim = null))
                val cardSteps = mutableListOf<JsonObject>()
                if (stepsArr != null) {
                    for (k in 0 until minOf(4, stepsArr.size())) {
                        stepsArr[k].takeIf { it.isJsonObject }?.asJsonObject?.let { cardSteps.add(it) }
                    }
                }
                if (cardSteps.isEmpty()) {
                    val synthetic = JsonObject()
                    synthetic.addProperty("type", if (vObj != null) vType else "icon")
                    synthetic.addProperty("icon", vVal.ifBlank { defaultVisualValue })
                    synthetic.addProperty("label", vLabel)
                    synthetic.addProperty("caption", safeWordPrefix(defaultTitle.uppercase(), 24))
                    cardSteps.add(synthetic)
                }
                cardSteps.forEachIndexed { k, step ->
                    val q = k + 1
                    // Fixed by quadrant in the v2 demo: #2563EB, #059669, #1E293B, #DC2626
                    val col = v2GridCaptionColor(k)
                    addStepVisual(step, "q$q-icon", k)
                    addStepCaption(step, "q$q-text", col, align = "left", maxLen = 28)
                }
            }

            "2-panel" -> {
                val step0 = stepsArr?.takeIf { it.size() > 0 }?.get(0)?.takeIf { it.isJsonObject }?.asJsonObject
                var leftType = vType
                var leftVal = vVal
                var leftLabel = vLabel
                if (vObj == null && step0 != null) {
                    leftType = stepVisualType(step0)
                    leftVal = stepValue(step0)
                    leftLabel = stepLabel(step0)
                }
                if (leftType in bigVisualTypes) leftType = "icon"
                if (hasHeroPortrait && (leftType == "portrait" || (leftType == "icon" && leftVal.lowercase() in genericValues))) {
                    leftType = "portrait"
                    leftVal = grounded.topic
                    if (leftLabel.isBlank()) leftLabel = grounded.topic.take(28)
                }
                if (leftType == "portrait" && leftVal.lowercase() in genericValues) {
                    leftVal = grounded.topic
                    if (leftLabel.isBlank()) leftLabel = grounded.topic.take(28)
                }
                if (leftVal.isBlank()) leftVal = defaultVisualValue.ifBlank { grounded.topic }
                items.add(
                    buildV2VisualItem(
                        type = leftType,
                        value = leftVal,
                        placement = "left",
                        labelOverride = leftLabel
                    )
                )
                items.add(StoryItem(type = "arrow", placement = "center-mid", color = V2_ARROW_COLOR, anim = null))
                val rightText = safeWordPrefix(
                    sObj.str("panelText", "").ifBlank { sObj.str("rightText", "") }
                        .ifBlank { step0?.str("caption", "").orEmpty() }
                        .ifBlank { step0?.str("text", "").orEmpty() }
                        .ifBlank { defaultTakeaway }
                        .ifBlank { defaultTitle }
                        .trim().trim('"').uppercase(),
                    48
                )
                items.add(
                    StoryItem(
                        type = "text",
                        text = rightText,
                        placement = "right",
                        size = "md",
                        color = V2_CALLOUT_DARK,
                        style = "callout",
                        anim = null
                    )
                )
                val bottomFromStep = if (stepsArr != null && stepsArr.size() > 1) {
                    stepsArr[1].takeIf { it.isJsonObject }?.asJsonObject?.str("caption", "")?.trim().orEmpty()
                } else ""
                // In the v2 demo the 2-panel bottom callout always uses the headline colour
                addBottom(bottomRaw.ifBlank { bottomFromStep }, titleColor)
            }

            else -> { // "wide-visual"
                val step0 = stepsArr?.takeIf { it.size() > 0 }?.get(0)?.takeIf { it.isJsonObject }?.asJsonObject
                var bigType = vType
                var bigVal = vVal
                var bigLabel = vLabel
                if (vObj == null && step0 != null) {
                    bigType = stepVisualType(step0)
                    bigVal = stepValue(step0)
                    bigLabel = stepLabel(step0)
                }
                if (bigType == "map" && bigVal.isBlank() && grounded.isFactual) bigVal = grounded.topic
                if (bigType == "portrait" && bigVal.lowercase() in genericValues) {
                    bigVal = grounded.topic
                    if (bigLabel.isBlank()) bigLabel = grounded.topic.take(28)
                }
                if (bigVal.isBlank()) bigVal = defaultVisualValue.ifBlank { grounded.topic }
                if (bigType == "number") bigType = "icon"
                items.add(
                    buildV2VisualItem(
                        type = bigType,
                        value = bigVal,
                        placement = "mid-wide",
                        labelOverride = bigLabel
                    )
                )
                // In the v2 demo the wide-visual bottom callout always uses the headline colour
                addBottom(bottomRaw, titleColor)
            }
        }

        val holdSec = sObj.dbl("holdSec")?.toFloat()?.takeIf { it.isFinite() }?.coerceIn(0.4f, 1.5f) ?: 0.4f
        val sceneTitle = sObj.str("name", sceneName).trim().ifBlank { sceneName }

        return Scene(
            name = sceneTitle,
            layout = layoutMode,
            holdSec = holdSec,
            narration = narration,
            items = items.map { v2CleanItem(it) },
            id = null,
            chapterIndex = null,
            template = null,
            camera = null,
            beats = null,
            facts = null
        )
    }

    /** V2 visual item: icons/photos/portraits carry no colour; map & timeline are always #2563EB. No id/anim. */
    private fun buildV2VisualItem(
        type: String,
        value: String,
        placement: String,
        labelOverride: String = ""
    ): StoryItem {
        val lbl = labelOverride.trim().takeIf { it.isNotEmpty() }
        return when (type) {
            "portrait" -> StoryItem(type = "portrait", icon = value, label = lbl, placement = placement, anim = null)
            "photo" -> StoryItem(type = "photo", icon = value, label = lbl, placement = placement, anim = null)
            "map" -> StoryItem(type = "map", icon = value, label = lbl, placement = placement, color = V2_ACCENT_BLUE, anim = null)
            "bioicon" -> StoryItem(type = "bioicon", icon = value, label = lbl, placement = placement, anim = null)
            "molecule" -> StoryItem(type = "molecule", text = value, label = lbl, placement = placement, anim = null)
            "formula" -> StoryItem(type = "formula", text = value, placement = placement, anim = null)
            "timeline" -> StoryItem(type = "timeline", text = value, placement = placement, color = V2_ACCENT_BLUE, anim = null)
            else -> StoryItem(type = "icon", icon = value, label = lbl, placement = placement, anim = null)
        }
    }

    /**
     * Strips fields the v2 demo JSON never emits: non-text items carry no style/align;
     * centred text omits align; ids/anim are always null.
     */
    private fun v2CleanItem(item: StoryItem): StoryItem =
        if (item.type == "text") {
            item.copy(id = null, anim = null, align = if (item.align == "left") "left" else null)
        } else {
            item.copy(id = null, anim = null, style = null, align = null)
        }

    fun parseChapterSceneObjectsOrNull(
        raw: String,
        chapter: StoryChapterPlan,
        accentHex: String = "#2563EB",
        textHex: String = "#1E293B",
        grounded: GroundedBrief,
        scenesPerChapter: Int = 4
    ): List<Scene>? {
        val stripped = stripThinkingBlocks(raw)
        val candidateJson = extractBalancedJsonObject(stripped) ?: salvageTruncatedScenesJson(stripped) ?: return null
        val parsedObj = runCatching { JsonParser.parseString(candidateJson).asJsonObject }.getOrNull() ?: return null
        val arr = parsedObj.getAsJsonArray("scenes") ?: return null
        if (arr.size() == 0) return null
        val out = mutableListOf<Scene>()
        for ((i, el) in arr.withIndex()) {
            val sObj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            out.add(
                parseExpandedSceneObject(
                    sObj = sObj,
                    sceneId = "ch${chapter.index + 1}_s${i + 1}",
                    chapterIndex = chapter.index,
                    sceneIndex = i,
                    sceneName = chapter.title,
                    defaultTitle = chapter.title.uppercase(),
                    defaultTemplate = chapter.template,
                    defaultVisualType = chapter.visualType,
                    defaultVisualValue = chapter.title,
                    defaultTakeaway = chapter.takeaway,
                    accentHex = accentHex,
                    textHex = textHex,
                    grounded = grounded,
                    scenesPerChapter = scenesPerChapter
                )
            )
        }
        return out.takeIf { it.isNotEmpty() }
    }

    private fun parseChapterExpandedJson(
        raw: String,
        chapter: StoryChapterPlan,
        accentHex: String,
        textHex: String,
        language: TtsLanguage,
        duration: DurationPreset,
        grounded: GroundedBrief,
        scenesPerChapter: Int = 4
    ): List<Scene> {
        parseChapterSceneObjectsOrNull(raw, chapter, accentHex, textHex, grounded, scenesPerChapter)?.let { return it }

        // Fallback structured V2 chapter scene if model JSON needed repair
        val isHindi = language == TtsLanguage.HINDI
        val fallbackNar = if (chapter.takeaway.isNotBlank()) chapter.takeaway else {
            if (isHindi) "${chapter.title} का मुख्य सिद्धांत यहाँ दिखाया गया है।"
            else "Let's look closely at ${chapter.title}."
        }
        val globalIdx = chapter.index.coerceAtLeast(0) * scenesPerChapter.coerceAtLeast(1)
        val titleColor = v2Accent(globalIdx)
        val fbType = chapter.visualType
        val fbValue = if (fbType == "portrait" && grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) grounded.topic else chapter.title
        val fbLabel = if (fbType == "portrait") fbValue.lowercase().take(28) else chapter.title.lowercase().take(28)
        return listOf(
            Scene(
                name = chapter.title,
                layout = "wide-visual",
                holdSec = 0.4f,
                narration = fallbackNar,
                items = listOf(
                    StoryItem(type = "text", text = safeWordPrefix(chapter.title.uppercase(), 38), placement = "top", size = "lg", color = titleColor, style = "highlight", anim = null),
                    buildV2VisualItem(fbType, fbValue, "mid-wide", fbLabel),
                    StoryItem(type = "text", text = safeWordPrefix(chapter.takeaway.uppercase(), 48).ifBlank { safeWordPrefix(chapter.title.uppercase(), 40) }, placement = "bottom", size = "sm", color = titleColor, style = "callout", anim = null)
                ).map { v2CleanItem(it) },
                id = null,
                chapterIndex = null,
                template = null,
                camera = null,
                beats = null,
                facts = null
            )
        )
    }

    private fun extractBalancedJsonObject(raw: String): String? {
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until cleaned.length) {
            val ch = cleaned[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) return cleaned.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun salvageTruncatedScenesJson(raw: String): String? {
        val cleaned = raw
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace("```", "")
        val scenesKey = cleaned.indexOf("\"scenes\"")
        if (scenesKey < 0) return null
        val arrStart = cleaned.indexOf('[', scenesKey)
        if (arrStart < 0) return null

        val completeObjects = mutableListOf<String>()
        var depth = 0
        var objStart = -1
        var inStr = false
        var esc = false
        for (i in (arrStart + 1) until cleaned.length) {
            val ch = cleaned[i]
            if (esc) { esc = false; continue }
            if (ch == '\\' && inStr) { esc = true; continue }
            if (ch == '"') { inStr = !inStr; continue }
            if (inStr) continue
            if (ch == '{') {
                if (depth == 0) objStart = i
                depth++
            } else if (ch == '}') {
                depth--
                if (depth == 0 && objStart >= 0) {
                    completeObjects.add(cleaned.substring(objStart, i + 1))
                    objStart = -1
                }
            }
        }
        if (completeObjects.isEmpty()) return null
        return "{\"scenes\":[${completeObjects.joinToString(",")}]}"
    }
}

/**
 * Automatic Pre-Render Quality Validator checking every compiled [Story] before audio/video rendering:
 * 1) Element placement bounds & bounding-box overlap detection + auto-reflow
 * 2) Freeze-gap detection (> 4.0s without a visual transition/highlight) + auto multi-beat insertion
 * 3) Unsourced numeric counter detection on factual topics + text clipping guards
 */
data class ValidatedStoryResult(
    val story: Story,
    val warnings: List<String>,
    val repairedCount: Int
)

object PreRenderValidator {

    private data class NormBox(val l: Float, val t: Float, val r: Float, val b: Float) {
        val area: Float get() = ((r - l).coerceAtLeast(0f)) * ((b - t).coerceAtLeast(0f))
        fun overlapRatio(other: NormBox): Float {
            val ix = (minOf(r, other.r) - maxOf(l, other.l)).coerceAtLeast(0f)
            val iy = (minOf(b, other.b) - maxOf(t, other.t)).coerceAtLeast(0f)
            val inter = ix * iy
            val minArea = minOf(area, other.area).coerceAtLeast(0.0001f)
            return inter / minArea
        }
        fun inFrame(): Boolean = l >= 0f && t >= 0f && r <= 1f && b <= 1f
    }

    private val PLACEMENT_RECTS = mapOf(
        "top" to NormBox(0.04f, 0.04f, 0.96f, 0.17f),
        "bottom" to NormBox(0.10f, 0.72f, 0.90f, 0.95f),
        "left" to NormBox(0.07f, 0.21f, 0.45f, 0.70f),
        "right" to NormBox(0.55f, 0.21f, 0.93f, 0.70f),
        "center-mid" to NormBox(0.44f, 0.36f, 0.56f, 0.54f),
        // InkMotion V2 3-col-flow columns
        "c3-1-icon" to NormBox(0.05f, 0.21f, 0.30f, 0.60f),
        "c3-1-cap" to NormBox(0.045f, 0.61f, 0.31f, 0.82f),
        "c3-arrow-1" to NormBox(0.30f, 0.33f, 0.38f, 0.49f),
        "c3-2-icon" to NormBox(0.38f, 0.21f, 0.63f, 0.60f),
        "c3-2-cap" to NormBox(0.37f, 0.61f, 0.64f, 0.82f),
        "c3-arrow-2" to NormBox(0.63f, 0.33f, 0.70f, 0.49f),
        "c3-3-icon" to NormBox(0.70f, 0.21f, 0.95f, 0.60f),
        "c3-3-cap" to NormBox(0.69f, 0.61f, 0.96f, 0.82f),
        // InkMotion V2 2x2-grid quadrants
        "q1-icon" to NormBox(0.05f, 0.21f, 0.21f, 0.51f),
        "q1-text" to NormBox(0.21f, 0.21f, 0.48f, 0.51f),
        "q2-icon" to NormBox(0.52f, 0.21f, 0.68f, 0.51f),
        "q2-text" to NormBox(0.68f, 0.21f, 0.95f, 0.51f),
        "q3-icon" to NormBox(0.05f, 0.55f, 0.21f, 0.85f),
        "q3-text" to NormBox(0.21f, 0.55f, 0.48f, 0.85f),
        "q4-icon" to NormBox(0.52f, 0.55f, 0.68f, 0.85f),
        "q4-text" to NormBox(0.68f, 0.55f, 0.95f, 0.85f),
        "hero-left" to NormBox(0.06f, 0.20f, 0.44f, 0.84f),
        "bullet-1" to NormBox(0.48f, 0.21f, 0.94f, 0.39f),
        "bullet-2" to NormBox(0.48f, 0.42f, 0.94f, 0.60f),
        "bullet-3" to NormBox(0.48f, 0.63f, 0.94f, 0.84f),
        "top-left" to NormBox(0.06f, 0.19f, 0.48f, 0.50f),
        "top-right" to NormBox(0.52f, 0.19f, 0.94f, 0.50f),
        "bottom-left" to NormBox(0.06f, 0.52f, 0.48f, 0.85f),
        "bottom-right" to NormBox(0.52f, 0.52f, 0.94f, 0.85f),
        "mid-wide" to NormBox(0.08f, 0.24f, 0.92f, 0.77f),
        "center" to NormBox(0.20f, 0.22f, 0.80f, 0.78f),
        "full" to NormBox(0.04f, 0.04f, 0.96f, 0.96f)
    )

    private val SAFE_REFLOW_SLOTS = listOf("left", "right", "bottom", "top-right", "bottom-right", "bullet-1", "bullet-2", "bullet-3")

    fun validateAndRepair(
        story: Story,
        grounded: GroundedBrief,
        promptText: String = story.title
    ): ValidatedStoryResult {
        val warnings = mutableListOf<String>()
        var repairs = 0

        // Build allowed integer set for factual stories
        val allowedNumbers = mutableSetOf<String>()
        val sourceCorpus = buildString {
            append(promptText).append(' ')
            append(grounded.topic).append(' ')
            grounded.facts.forEach { append(it.claim).append(' ') }
            story.facts.orEmpty().forEach { append(it.claim).append(' ') }
        }
        Regex("\\b\\d{1,6}\\b").findAll(sourceCorpus).forEach { allowedNumbers.add(it.value) }

        val fixedScenes = story.scenes.map { sc ->
            val v2FixedGrid = sc.items.any {
                it.placement.startsWith("c3-") ||
                    it.placement.startsWith("q1-") || it.placement.startsWith("q2-") ||
                    it.placement.startsWith("q3-") || it.placement.startsWith("q4-")
            }
            val occupied = mutableListOf<NormBox>()
            val newItems = sc.items.mapIndexed { idx, item ->
                var cur = item

                // 1. Guard out-of-frame / unknown placement
                val box = PLACEMENT_RECTS[cur.placement]
                if (box == null || !box.inFrame()) {
                    warnings.add("Scene ${sc.id}: unknown/out-of-frame placement '${cur.placement}' reflowed")
                    cur = cur.copy(placement = "center")
                    repairs++
                }

                // 2. Clamp overly long text/labels that would clip at edges
                val clippedText = cur.text?.let {
                    val maxLen = when {
                        cur.id == "recap_end" -> 120
                        cur.placement == "top" -> 42
                        cur.placement == "bottom" -> 76
                        cur.placement == "mid-wide" -> 220
                        else -> 48
                    }
                    if (it.length > maxLen && cur.type != "toc" && cur.type != "timeline" && cur.type != "formula") {
                        warnings.add("Scene ${sc.id}: clamped text on '${cur.id}' to $maxLen chars")
                        repairs++
                        StorytellingPipeline.safeWordPrefix(it, maxLen)
                    } else it
                }
                if (clippedText != cur.text) cur = cur.copy(text = clippedText)

                // 3. Unsourced numeric counter guard on factual topics
                if (cur.type == "number" && cur.numberValue != null && grounded.isFactual && allowedNumbers.isNotEmpty()) {
                    val numToken = cur.numberValue.toLong().toString()
                    if (numToken !in allowedNumbers) {
                        warnings.add("Scene ${sc.id}: removed ungrounded number counter '$numToken'")
                        repairs++
                        val fallbackCaption = cur.text?.takeIf { it.isNotBlank() } ?: sc.name
                        cur = cur.copy(
                            type = "text",
                            text = fallbackCaption.take(36),
                            numberValue = null,
                            anim = null
                        )
                    }
                }

                // 4. Overlap repair between foreground items
                // V2 grid/column layouts have fixed designed geometry (captions sit close to the bottom callout) -> skip generic reflow
                val isForeground = !v2FixedGrid && cur.type !in setOf("grid-dividers", "arrow") && cur.placement != "mid-wide"
                val curBox = PLACEMENT_RECTS[cur.placement] ?: PLACEMENT_RECTS.getValue("center")
                if (isForeground) {
                    val collides = occupied.any { prev -> curBox.overlapRatio(prev) > 0.18f }
                    if (collides) {
                        val alt = SAFE_REFLOW_SLOTS.firstOrNull { slot ->
                            val candidateBox = PLACEMENT_RECTS.getValue(slot)
                            occupied.none { prev -> candidateBox.overlapRatio(prev) > 0.18f }
                        }
                        if (alt != null && alt != cur.placement) {
                            warnings.add("Scene ${sc.id}: reflowed overlapping item '${cur.id}' from '${cur.placement}' -> '$alt'")
                            cur = cur.copy(placement = alt)
                            occupied.add(PLACEMENT_RECTS.getValue(alt))
                            repairs++
                        } else {
                            occupied.add(curBox)
                        }
                    } else {
                        occupied.add(curBox)
                    }
                }
                cur
            }

            // 5. NO motion-beat / highlight-marker injection: InkMotion V2 style has zero beats,
            // so the yellow highlight swipe is never drawn over photos, portraits, icons or text.
            sc.copy(items = newItems)
        }

        return ValidatedStoryResult(
            story = story.copy(scenes = fixedScenes),
            warnings = warnings,
            repairedCount = repairs
        )
    }
}
