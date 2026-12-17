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
    val endingQuestion: String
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
        "MATH" -> """SUBJECT STYLE — MATHEMATICS (real maths teacher whiteboard):
- Scene flow: 1) Problem & Given values -> 2) Formula written cleanly as a "formula" item in LaTeX (e.g. x = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}) -> 3) Step-by-step solution with numbered captions (1., 2., 3. ...) -> 4) Final answer highlighted in a highlight/callout text item -> 5) Quick verification or practice tip.
- Use "formula" items for equations, "number" counters only for given/verified values, and keep each scene to one clear step. No clutter."""
        "PHYSICS" -> """SUBJECT STYLE — PHYSICS (real physics whiteboard lesson):
- Scene flow: 1) Concept + real-life example -> 2) Main formula in LaTeX as a "formula" item (e.g. F = m \cdot a, v = u + at, E = mc^2) -> 3) Define each variable with SI units in numbered captions -> 4) Worked numerical example (number counter items) -> 5) Diagram/icon + final takeaway.
- Always write units (m/s, N, J, V, A, \Omega, kg). Explain the meaning of the formula in simple words."""
        "CHEMISTRY" -> """SUBJECT STYLE — CHEMISTRY (real chemistry board):
- Scene flow: 1) Concept -> 2) Balanced chemical equation in LaTeX as a "formula" item with \rightarrow and subscripts (e.g. 6CO_2 + 6H_2O \xrightarrow{\text{Light}} C_6H_{12}O_6 + 6O_2) -> 3) "molecule" items where relevant (H2O, CO2, O2, glucose, CH4, benzene, ethanol) -> 4) Reactants -> Conditions -> Products as 3 numbered captions -> 5) Key conditions note (temperature, catalyst, light) + takeaway.
- Never write an unbalanced equation; mention the reaction type (combination, displacement, redox, etc.)."""
        "BIOLOGY" -> """SUBJECT STYLE — BIOLOGY (real biology diagram lesson):
- Scene flow: 1) Concept introduction -> 2) Labeled diagram using "bioicon" items (chloroplast, leaf, mitochondria, dna, neuron, simple_cell1, dicotseedling) -> 3) Process flow: Inputs -> Process -> Outputs in 3 numbered captions -> 4) Chemical equation in LaTeX if applicable -> 5) Key terms callout + exam-style takeaway.
- Keep diagrams large and labels short (2-4 words)."""
        "HISTORY" -> """SUBJECT STYLE — HISTORY (real history explainer):
- Scene flow: 1) Hook with date range & context -> 2) "timeline" item with 4-5 verified years (format YYYY:SHORT EVENT|YYYY:SHORT EVENT|...) -> 3) "portrait" item for the key person (full name) or "map" item for the region (US, INDIA, WORLD, etc.) -> 4) Cause -> Event -> Impact three-step flow -> 5) Lasting legacy / quote takeaway.
- Use ONLY verified dates, names and places from the Grounded Wikipedia Facts. Never guess years."""
        "GEOGRAPHY" -> """SUBJECT STYLE — GEOGRAPHY:
- Use "map" items (WORLD, INDIA, US, or specific country/region names), cause-effect 3-column flow, short labels, and number counters only for verified statistics. Never invent numbers."""
        else -> """SUBJECT STYLE — GENERAL TEACHING ARC:
- Hook -> Definition/Concept -> 3-step explanation -> Real-life example -> Summary takeaway. Highlight only 1-2 key phrases per scene; keep 60-70% canvas airy."""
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
        val (accentHex, textHex) = themeColors(theme)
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

        // 1. Hook Scene built in app code from Outline
        val hookItems = listOf(
            StoryItem(
                type = "text",
                id = "hook_title",
                text = outline.title.uppercase().take(36),
                placement = "top",
                size = "md",
                style = "bold",
                color = accentHex,
                anim = "top_down_wipe"
            ),
            StoryItem(
                type = if (grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) "portrait" else "icon",
                id = "hook_vis",
                icon = if (grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) grounded.topic else "fluent-emoji-flat:light-bulb",
                label = outline.title.take(24),
                placement = "mid-wide",
                color = accentHex,
                anim = "pop_scale"
            )
        )
        allScenes.add(
            Scene(
                id = "hook_s1",
                chapterIndex = -1,
                template = "hook",
                name = "Hook",
                layout = "hero",
                holdSec = 0.9f,
                narration = outline.hook,
                items = hookItems,
                camera = CameraDirective("zoom_in", "hook_vis"),
                facts = grounded.facts.take(2).map { it.id }
            )
        )

        // 2. Roadmap TOC built in app code from Outline chapters (3 titles)
        val roadmapNar = if (language == TtsLanguage.HINDI) {
            "इस वीडियो में हम तीन मुख्य हिस्से समझेंगे: ${outline.chapters.joinToString(", ")}।"
        } else {
            "Here is our roadmap across three key parts: ${outline.chapters.joinToString(", ")}."
        }
        allScenes.add(
            buildTocTransitionScene(
                id = "toc_roadmap",
                toc = outline.chapters,
                completedCount = 0,
                activeIndex = 0,
                narration = roadmapNar,
                accentHex = accentHex,
                textHex = textHex
            )
        )

        // 3. Chapter scenes (with app-assigned IDs, placements, camera, fluent-emoji-flat icons, cue beats) + TOC Transitions
        val roleTemplates = listOf("split_compare", "2x2_quadrant", "itemized_math", "split_compare")
        outline.chapters.forEachIndexed { chIdx, chapterTitle ->
            val rawScenes = chaptersScenes.getOrElse(chIdx) { fallbackLocalChapter(chapterTitle, language) }
            rawScenes.forEachIndexed { scIdx, sc ->
                val sceneId = "ch${chIdx + 1}_s${scIdx + 1}"
                val items = mutableListOf<StoryItem>()
                val beats = mutableListOf<MotionBeat>()

                items.add(
                    StoryItem(
                        type = "text",
                        id = "${sceneId}_hdr",
                        text = chapterTitle.uppercase().take(36),
                        placement = "top",
                        size = "md",
                        style = "bold",
                        color = accentHex,
                        anim = "top_down_wipe"
                    )
                )

                val itemPlacements = when (sc.layout) {
                    "split" -> listOf("left", "right", "bottom")
                    "timeline" -> listOf("left", "center", "right")
                    "list" -> listOf("left", "right", "bottom")
                    else -> listOf("center", "bottom", "right")
                }
                val itemAnim = when (sc.layout) {
                    "split" -> "hand_draw"
                    "list" -> "top_down_wipe"
                    "timeline" -> "slide_in"
                    else -> "pop_scale"
                }

                // Visual icon from fluent-emoji-flat (skip if model returned empty icon)
                val mainVisId = "${sceneId}_icon"
                if (sc.icon.isNotBlank()) {
                    items.add(
                        StoryItem(
                            type = "icon",
                            id = mainVisId,
                            icon = "fluent-emoji-flat:${sc.icon}",
                            label = sc.items.firstOrNull()?.label?.take(24) ?: chapterTitle.take(22),
                            placement = if (sc.layout == "center") "center" else "left",
                            color = accentHex,
                            anim = "pop_scale"
                        )
                    )
                }

                sc.items.forEachIndexed { itemIdx, it ->
                    val elId = "${sceneId}_it${itemIdx + 1}"
                    val place = if (sc.icon.isNotBlank() && sc.layout == "center" && itemIdx == 0) {
                        "bottom"
                    } else if (sc.icon.isNotBlank() && sc.layout == "split" && itemIdx == 0) {
                        "right"
                    } else {
                        itemPlacements.getOrElse(itemIdx) { "bottom" }
                    }
                    items.add(
                        StoryItem(
                            type = "text",
                            id = elId,
                            text = it.label.take(36),
                            placement = place,
                            size = "sm",
                            style = if (itemIdx == 0) "highlight" else "normal",
                            color = if (itemIdx == 0) accentHex else textHex,
                            anim = itemAnim
                        )
                    )
                    if (it.cue.isNotBlank()) {
                        beats.add(
                            MotionBeat(
                                triggerWord = it.cue,
                                action = "highlight",
                                target = elId,
                                anim = "circle_loop"
                            )
                        )
                    }
                }

                val cam = when (sc.layout) {
                    "center" -> CameraDirective("zoom_in", if (sc.icon.isNotBlank()) mainVisId else "${sceneId}_it1")
                    "split", "timeline" -> CameraDirective("pan_to", "canvas")
                    else -> CameraDirective("hold", "canvas")
                }

                val mappedLayout = when (sc.layout) {
                    "center" -> "hero"
                    "list" -> "hero_bullets"
                    "split" -> "cause_effect"
                    "timeline" -> "timeline_flow"
                    else -> "2-panel"
                }

                // Add connecting hand-drawn arrow for split cause->effect scenes & bullet slots for list scenes
                if (sc.layout == "split" && items.any { it.placement == "left" } && items.any { it.placement == "right" }) {
                    items.add(
                        StoryItem(
                            type = "arrow",
                            id = "${sceneId}_arrow",
                            placement = "center-mid",
                            color = accentHex,
                            anim = "hand_draw"
                        )
                    )
                } else if (sc.layout == "list") {
                    val leftVis = items.firstOrNull { it.placement == "left" }
                    if (leftVis != null) {
                        val idx = items.indexOf(leftVis)
                        items[idx] = leftVis.copy(placement = "hero-left")
                    }
                    val bulletSlots = listOf("bullet-1", "bullet-2", "bullet-3")
                    var bSlot = 0
                    items.forEachIndexed { idx, it ->
                        if (it.id?.startsWith("${sceneId}_it") == true && bSlot < bulletSlots.size) {
                            items[idx] = it.copy(placement = bulletSlots[bSlot++])
                        }
                    }
                }

                allScenes.add(
                    Scene(
                        id = sceneId,
                        chapterIndex = chIdx,
                        template = roleTemplates.getOrElse(scIdx) { "split_compare" },
                        name = chapterTitle,
                        layout = mappedLayout,
                        holdSec = 0.9f,
                        narration = sc.voiceover,
                        items = items,
                        camera = cam,
                        beats = beats,
                        facts = grounded.facts.take(2).map { it.id }
                    )
                )
            }

            if (chIdx < outline.chapters.lastIndex) {
                val nextTitle = outline.chapters[chIdx + 1]
                val transNar = if (language == TtsLanguage.HINDI) {
                    "$chapterTitle पूरा हुआ। अब आगे बढ़ते हैं $nextTitle की ओर।"
                } else {
                    "With $chapterTitle clear, let's move into $nextTitle next."
                }
                allScenes.add(
                    buildTocTransitionScene(
                        id = "toc_after_ch${chIdx + 1}",
                        toc = outline.chapters,
                        completedCount = chIdx + 1,
                        activeIndex = chIdx + 1,
                        narration = transNar,
                        accentHex = accentHex,
                        textHex = textHex,
                        language = language
                    )
                )
            }
        }

        // 4. Visual Recap + Ending built in app code from Outline
        allScenes.add(
            Scene(
                id = "visual_recap",
                chapterIndex = -1,
                template = "visual_recap",
                name = "Visual Recap",
                layout = "wide-visual",
                holdSec = 1.3f,
                narration = outline.ending,
                items = listOf(
                    StoryItem(
                        type = "text",
                        id = "recap_hdr",
                        text = "RECAP",
                        placement = "top",
                        size = "md",
                        style = "bold",
                        color = accentHex,
                        anim = "top_down_wipe"
                    ),
                    StoryItem(
                        type = "toc",
                        id = "recap_board",
                        placement = "mid-wide",
                        text = outline.chapters.mapIndexed { idx, t -> "${idx + 1}. $t" }.joinToString("|"),
                        icon = "done:${outline.chapters.size};active:-1",
                        color = "#16A34A",
                        anim = "top_down_wipe"
                    ),
                    StoryItem(
                        type = "text",
                        id = "recap_end",
                        text = outline.ending.take(48).uppercase(),
                        placement = "bottom",
                        size = "sm",
                        style = "highlight",
                        color = textHex,
                        anim = "pop_scale"
                    )
                ),
                camera = CameraDirective("zoom_out", "canvas"),
                facts = grounded.facts.take(2).map { it.id }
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
        return validated.story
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
            "ONE LANGUAGE RULE (HINDI): Write 'title', 'hookNarration', 'toc' items, chapter 'title', chapter 'takeaway', and 'endingQuestion' strictly in natural Hindi (Devanagari). Keep ONLY JSON keys, 'format', 'template', 'visualType', 'hookIcon', and 'theme' in English."
        } else {
            "ONE LANGUAGE RULE (ENGLISH): Write 'title', 'hookNarration', 'toc', chapter titles, and 'endingQuestion' in crisp English."
        }

        val factsText = if (grounded.facts.isNotEmpty()) {
            grounded.facts.joinToString("\n") { "${it.id}: ${it.claim}" }
        } else {
            "None (conceptual/motivational or general topic)."
        }
        val mediaText = buildMediaLibraryText(grounded.media)

        val system = """
            You are a Whiteboard Video Storytelling Blueprint Architect.
            Return STRICT JSON only (no markdown fences).
            $langNote
            ${subjectStyleGuide(topicOrScript)}

            Schema:
            {
              "title": "Short Engaging Title",
              "format": "$format",
              "theme": "dot_grid",
              "hookNarration": "2 punchy hook sentences (~35 words) teasing the full journey.",
              "hookIcon": "openmoji or icon keyword",
              "hookStatValue": null,
              "hookStatPrefix": "",
              "hookStatSuffix": "",
              "toc": ["Chapter 1", "..."],
              "chapters": [
                {
                  "title": "Chapter 1",
                  "template": "split_compare" | "2x2_quadrant" | "timeline_pan" | "formula_derivation" | "itemized_math",
                  "visualType": "icon" | "portrait" | "photo" | "map" | "bioicon" | "molecule" | "formula" | "timeline",
                  "takeaway": "One crisp takeaway sentence"
                }
              ],
              "endingQuestion": "One closing challenge, practice question, or lasting impact thought (~30 words)."
            }
            Rules:
            - Generate EXACTLY $chapterCount distinct, progressive chapter(s) in "chapters" so the full ${target.seconds / 60}-minute (~${target.targetWords} spoken words) video covers the topic in deep, structured detail.
            - Always keep "theme" as "dot_grid" (clean constant white whiteboard).
            - Use "visualType": "photo" with a value copied from the Grounded Wikimedia Photo Library (or a clear Wikipedia article title like "White House") whenever a real photo fits the chapter better than an icon.
        """.trimIndent()

        val user = """
            Topic/Script:
            ${topicOrScript.take(3000)}

            Grounded Wikipedia Facts:
            $factsText

            Grounded Wikimedia Photo Library (for visualType "photo" copy the exact File: title after =>):
            ${mediaText.ifBlank { "None" }}

            Target Duration: ${target.seconds}s (${target.seconds / 60} min, ~$chapterCount chapters, ~${target.targetWords} total spoken words).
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
                            template = c.str("template", "split_compare"),
                            visualType = c.str("visualType", "icon"),
                            takeaway = c.str("takeaway", "")
                        )
                    )
                }
            }
            if (parsedChapters.isEmpty()) {
                parsedChapters.add(
                    StoryChapterPlan(0, title.take(28), "split_compare", "icon", hookNarration)
                )
            }

            // Ensure long/custom targets (e.g. 15m or 30m) always have the full planned chapter count
            val desiredCount = target.chaptersCount
            val chapters = if (parsedChapters.size >= desiredCount) {
                parsedChapters.take(desiredCount).mapIndexed { i, ch -> ch.copy(index = i) }
            } else {
                val templates = listOf("split_compare", "2x2_quadrant", "timeline_pan", "itemized_math", "formula_derivation")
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
                endingQuestion = obj.str("endingQuestion", "")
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
        val wordsPerChapter = (target.targetWords / blueprint.chapters.size.coerceAtLeast(1)).coerceIn(90, 520)
        val wordsPerScene = (wordsPerChapter / scenesPerChapter).coerceIn(32, 95)
        val langRule = if (language == TtsLanguage.HINDI) {
            "ONE LANGUAGE RULE (HINDI): Write 'title', 'narration', step 'caption', and 'bottomText' in natural Hindi (Devanagari, 2-5 word labels). Keep ONLY 'visual.value' / 'icon' search keywords in simple English."
        } else {
            "ONE LANGUAGE RULE (ENGLISH): Write rich, engaging spoken English in 'narration' (~$wordsPerScene words per scene = 3-5 full spoken sentences each). Keep on-screen labels 2-5 words."
        }

        val factsList = grounded.facts.joinToString("\n") { "${it.id}: ${it.claim}" }
        val mediaList = buildMediaLibraryText(grounded.media)

        val system = """
            You are directing Chapter ${chapter.index + 1}/${blueprint.chapters.size}: "${chapter.title}" for a ${target.seconds / 60}-minute whiteboard explainer video.
            Return STRICT JSON only (no markdown fences).
            $langRule
            ${subjectStyleGuide(topicOrScript)}

            Schema:
            {
              "scenes": [
                {
                  "id": "ch${chapter.index + 1}_s1",
                  "name": "Scene Title",
                  "template": "hero_bullets" | "cause_effect" | "map_route" | "timeline_flow",
                  "layout": "hero_bullets" | "cause_effect" | "map_route" | "timeline_flow",
                  "title": "SHORT SCENE HEADING",
                  "narration": "3 to 5 clear spoken sentences (~$wordsPerScene words) explaining the concept, concrete example, and why it matters.",
                  "camera": {"action": "zoom_in" | "pan_to" | "zoom_out" | "hold", "target": "canvas" | "el1"},
                  "visual": {"id": "el1", "type": "${chapter.visualType}" | "icon" | "portrait" | "photo" | "map" | "bioicon" | "molecule" | "formula" | "timeline", "value": "search keyword / name / Wikipedia article title / File: title / LaTeX / SMILES", "anim": "hand_draw" | "pop_scale" | "top_down_wipe"},
                  "steps": [
                    {"id": "st1", "type": "icon" | "photo" | "bioicon" | "number", "icon": "keyword or Wikipedia/File query", "caption": "2-4 WORD CAPTION", "anim": "pop_scale" | "slide_in" | "hand_draw" | "number_counter", "numberValue": 0, "prefix": "", "suffix": ""}
                  ],
                  "beats": [
                    {"triggerWord": "word_for_el1", "target": "el1", "anim": "circle_loop"},
                    {"triggerWord": "word_for_st1", "target": "st1", "anim": "circle_loop"}
                  ],
                  "highlightTarget": "el1",
                  "highlightWord": "unique_word_from_narration",
                  "bottomText": "SHORT TAKEAWAY"
                }
              ]
            }
            CRITICAL DURATION, ROTATION & SYNC RULES:
            - You MUST output EXACTLY $scenesPerChapter scenes in "scenes".
            - Rotate templates across consecutive scenes ("hero_bullets" -> "cause_effect" -> "map_route" -> "timeline_flow"): NEVER repeat the same layout twice in a row.
            - Total spoken words across this chapter's $scenesPerChapter scenes MUST be around $wordsPerChapter words (~$wordsPerScene words per scene). Do NOT write brief 1-sentence summaries!
            - Keep 60-70% of canvas airy: max 2 icons per scene, labels max 2-5 words. Provide 2-3 clear "steps" captions for sequential focus.
            - Use "number" + "number_counter" ONLY for verified dates/numbers explicitly grounded in Facts or Topic (never guess birth years or statistics!).
            - REAL PHOTOS: When the Photo Library below has a matching image (person, building, document, event, place), prefer type "photo" with "icon"/"value" = the exact File: title shown after => (or a clear Wikipedia article title like "White House", "Gettysburg Address"). Use "icon" only when no real photo fits.
            - Set sequential "triggerWord" entries from real words in "narration" every 3-4 seconds so highlights move from Left -> Right -> Bottom without freezing.
        """.trimIndent()

        val user = buildString {
            append("Video Title: ").append(blueprint.title).append('\n')
            append("Chapter ").append(chapter.index + 1).append('/').append(blueprint.chapters.size).append(": ").append(chapter.title).append('\n')
            append("Takeaway to cover: ").append(chapter.takeaway).append('\n')
            append("User Topic/Notes: ").append(topicOrScript.take(1500)).append('\n')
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
            append("Return valid JSON only with all $scenesPerChapter full-length scenes.")
        }

        return system to user
    }

    /**
     * Compiles Stage 2 Outline + Stage 3 Chapter Expansions into a validated InkMotion [Story]
     * complete with Hook, TOC Roadmap + Chapter Checkmark Transitions, Virtual 2D Camera directives,
     * Motion Beats, Grounded Facts, and Asset Credits.
     */
    fun compileMultiStageStory(
        blueprint: StoryOutlineBlueprint,
        chapterJsons: List<String>,
        grounded: GroundedBrief,
        language: TtsLanguage,
        duration: DurationPreset
    ): Story {
        val (accentHex, textHex) = themeColors(blueprint.theme)

        val allScenes = mutableListOf<Scene>()
        val credits = buildCredits(grounded)

        // 1. Hook Scene (0-15s)
        val hookItems = mutableListOf<StoryItem>()
        hookItems.add(
            StoryItem(
                type = "text",
                id = "hook_title",
                text = blueprint.title.uppercase().take(36),
                placement = "top",
                size = "md",
                style = "bold",
                color = accentHex,
                anim = "top_down_wipe"
            )
        )
        if (blueprint.hookStatValue != null) {
            hookItems.add(
                StoryItem(
                    type = "number",
                    id = "hook_stat",
                    placement = "left",
                    text = safeWordPrefix(blueprint.title, 26),
                    numberValue = blueprint.hookStatValue,
                    prefix = blueprint.hookStatPrefix,
                    suffix = blueprint.hookStatSuffix,
                    color = accentHex,
                    anim = "number_counter"
                )
            )
            hookItems.add(
                StoryItem(
                    type = "icon",
                    id = "hook_icon",
                    icon = blueprint.hookIcon,
                    label = "",
                    placement = "right",
                    color = textHex,
                    anim = "pop_scale"
                )
            )
        } else {
            hookItems.add(
                StoryItem(
                    type = if (grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) "portrait" else "icon",
                    id = "hook_icon",
                    icon = if (grounded.isFactual && !grounded.imageUrl.isNullOrBlank()) grounded.topic else blueprint.hookIcon,
                    label = blueprint.title.take(24),
                    placement = "mid-wide",
                    color = accentHex,
                    anim = "pop_scale"
                )
            )
        }
        allScenes.add(
            Scene(
                id = "hook_s1",
                chapterIndex = -1,
                template = "hook",
                name = "Hook",
                layout = "hero",
                holdSec = 0.9f,
                narration = blueprint.hookNarration,
                items = hookItems,
                camera = CameraDirective(action = "zoom_in", target = "hook_icon"),
                beats = listOf(
                    MotionBeat(
                        triggerWord = blueprint.hookNarration.split(Regex("\\s+")).firstOrNull().orEmpty(),
                        action = "show",
                        target = "hook_icon",
                        anim = "pop_scale"
                    )
                ),
                facts = grounded.facts.take(1).map { it.id }
            )
        )

        // 2. Initial TOC Roadmap Scene (Standard/Long formats)
        if (blueprint.toc.isNotEmpty()) {
            val roadmapNarration = if (language == TtsLanguage.HINDI) {
                "आज हम ${blueprint.toc.size} मुख्य हिस्सों को समझेंगे: ${blueprint.toc.joinToString(", ")}।"
            } else {
                "Here is our roadmap across ${blueprint.toc.size} chapters, starting with ${blueprint.toc.first()}."
            }
            allScenes.add(
                buildTocTransitionScene(
                    id = "toc_intro",
                    toc = blueprint.toc,
                    completedCount = 0,
                    activeIndex = 0,
                    narration = roadmapNarration,
                    accentHex = accentHex,
                    textHex = textHex,
                    language = language
                )
            )
        }

        // 3. Chapter-by-Chapter Expanded Scenes + Roadmap Transitions
        blueprint.chapters.forEachIndexed { chIdx, chapter ->
            val raw = chapterJsons.getOrNull(chIdx).orEmpty()
            val parsedScenes = parseChapterExpandedJson(raw, chapter, accentHex, textHex, language, duration, grounded)
            allScenes.addAll(parsedScenes)

            // Transition back to TOC Roadmap between chapters (tick finished, circle next!)
            if (blueprint.toc.isNotEmpty() && chIdx < blueprint.chapters.lastIndex) {
                val nextName = blueprint.toc.getOrElse(chIdx + 1) { "Next Part" }
                val transNarration = if (language == TtsLanguage.HINDI) {
                    "${chapter.title} पूरा हुआ। अब आगे बढ़ते हैं $nextName की ओर।"
                } else {
                    "With ${chapter.title} clear, let's zoom into $nextName next."
                }
                allScenes.add(
                    buildTocTransitionScene(
                        id = "toc_after_ch${chIdx + 1}",
                        toc = blueprint.toc,
                        completedCount = chIdx + 1,
                        activeIndex = chIdx + 1,
                        narration = transNarration,
                        accentHex = accentHex,
                        textHex = textHex,
                        language = language
                    )
                )
            }
        }

        // 4. Visual Summary Recap + Genre Ending (Standard/Long)
        if (blueprint.toc.isNotEmpty() || blueprint.endingQuestion.isNotBlank()) {
            val recapText = blueprint.chapters.joinToString(" | ") { it.takeaway.take(34) }
            val recapNarration = if (blueprint.endingQuestion.isNotBlank()) {
                blueprint.endingQuestion
            } else if (language == TtsLanguage.HINDI) {
                "संक्षेप में, ${blueprint.title} के ये मुख्य बिंदु हमेशा याद रखें।"
            } else {
                "To recap ${blueprint.title}, remember these key takeaways."
            }
            val recapItems = mutableListOf(
                StoryItem(
                    type = "text",
                    id = "recap_hdr",
                    text = if (language == TtsLanguage.HINDI) "मुख्य सारांश" else "VISUAL RECAP",
                    placement = "top",
                    size = "md",
                    style = "bold",
                    color = accentHex,
                    anim = "top_down_wipe"
                ),
                StoryItem(
                    type = "toc",
                    id = "recap_board",
                    placement = "mid-wide",
                    text = blueprint.chapters.mapIndexed { idx, c ->
                        val tk = c.takeaway.trim().take(42)
                        if (tk.isNotBlank()) "${idx + 1}. ${c.title} — $tk" else "${idx + 1}. ${c.title}"
                    }.joinToString("|"),
                    icon = "done:${blueprint.chapters.size};active:-1",
                    color = "#16A34A",
                    anim = "top_down_wipe"
                ),
                StoryItem(
                    type = "text",
                    id = "recap_end",
                    text = (blueprint.endingQuestion.ifBlank { recapText }).trim(),
                    placement = "bottom",
                    size = "md",
                    style = "highlight",
                    color = textHex,
                    anim = "pop_scale"
                )
            )
            allScenes.add(
                Scene(
                    id = "visual_recap",
                    chapterIndex = -1,
                    template = "visual_recap",
                    name = "Visual Recap",
                    layout = "wide-visual",
                    holdSec = 1.4f,
                    narration = recapNarration,
                    items = recapItems,
                    camera = CameraDirective(action = "zoom_out", target = "canvas")
                )
            )
        }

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
        return validated.story
    }

    private fun buildTocTransitionScene(
        id: String,
        toc: List<String>,
        completedCount: Int,
        activeIndex: Int,
        narration: String,
        accentHex: String,
        textHex: String,
        language: TtsLanguage = TtsLanguage.ENGLISH
    ): Scene {
        val startIdx = if (toc.size > 5 && activeIndex >= 0) {
            (activeIndex - 1).coerceIn(0, toc.size - 5)
        } else 0
        val endIdx = minOf(toc.size, startIdx + 5)
        val windowedToc = toc.subList(startIdx, endIdx)
        val localDone = (completedCount - startIdx).coerceIn(0, windowedToc.size)
        val localActive = if (activeIndex < 0) -1 else (activeIndex - startIdx).coerceIn(0, windowedToc.lastIndex.coerceAtLeast(0))
        val items = listOf(
            StoryItem(
                type = "text",
                id = "${id}_title",
                text = if (language == TtsLanguage.HINDI) "मुख्य अध्याय" else "ROADMAP",
                placement = "top",
                size = "md",
                style = "bold",
                color = accentHex,
                anim = "top_down_wipe"
            ),
            StoryItem(
                type = "toc",
                id = "${id}_list",
                placement = "mid-wide",
                text = windowedToc.mapIndexed { idx, t -> "${startIdx + idx + 1}. $t" }.joinToString("|"),
                icon = "done:$localDone;active:$localActive",
                color = accentHex,
                anim = "circle_loop"
            )
        )
        return Scene(
            id = id,
            chapterIndex = -1,
            template = "toc_roadmap",
            name = if (completedCount == 0) "Roadmap" else "Next: ${toc.getOrElse(activeIndex) { "Chapter" }}",
            layout = "wide-visual",
            holdSec = 0.8f,
            narration = narration,
            items = items,
            camera = CameraDirective(
                action = if (completedCount == 0) "hold" else "zoom_out",
                target = "${id}_list"
            )
        )
    }

    private val ROTATING_LAYOUTS = listOf("hero_bullets", "cause_effect", "map_route", "timeline_flow")

    internal fun safeWordPrefix(text: String, maxChars: Int): String {
        val t = text.trim()
        if (t.length <= maxChars) return t
        val cut = t.substring(0, maxChars)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace > 4) cut.substring(0, lastSpace) else cut
    }

    private fun resolveRotatingLayout(
        rawTemplate: String,
        rawLayout: String,
        chapterIndex: Int,
        sceneIndex: Int,
        visualType: String,
        grounded: GroundedBrief
    ): String {
        if (visualType == "map") return "map_route"
        if (visualType in setOf("timeline", "formula", "molecule")) return "timeline_flow"
        val candidate = rawLayout.lowercase().ifBlank { rawTemplate.lowercase() }
        val explicit = when {
            candidate.contains("hero_bullets") || candidate == "list" -> "hero_bullets"
            candidate.contains("cause_effect") || candidate.contains("split") -> "cause_effect"
            candidate.contains("map") -> "map_route"
            candidate.contains("timeline") -> "timeline_flow"
            else -> null
        }
        val picked = explicit ?: ROTATING_LAYOUTS[(chapterIndex + sceneIndex) % ROTATING_LAYOUTS.size]
        return if (picked == "map_route" && !grounded.isFactual && visualType != "map") {
            "cause_effect"
        } else picked
    }

    private fun extractSequentialTriggerWords(narration: String, needed: Int): List<String> {
        if (needed <= 0 || narration.isBlank()) return emptyList()
        val words = narration.trim()
            .split(Regex("[\\s,.;:!?।]+"))
            .map { it.trim('"', '\'', '(', ')', '-', '—') }
            .filter { it.length >= 2 }
        if (words.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until needed) {
            val idx = ((i + 0.3f) / needed.toFloat() * words.size).toInt().coerceIn(0, words.lastIndex)
            out.add(words[idx])
        }
        return out
    }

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
        grounded: GroundedBrief
    ): Scene {
        val title = sObj.str("title", defaultTitle).take(38)
        val narration = sObj.str("narration", "").trim().ifBlank { defaultTakeaway }
        val rawLayout = sObj.str("layout", "")
        val rawTemplate = sObj.str("template", "")
        val vObj = sObj.getAsJsonObject("visual")
        val vId = vObj?.str("id", "${sceneId}_vis")?.ifBlank { "${sceneId}_vis" } ?: "${sceneId}_vis"
        var vType = vObj?.str("type", defaultVisualType)?.lowercase() ?: defaultVisualType
        var vVal = vObj?.str("value", defaultVisualValue).orEmpty()
        val vAnim = vObj?.str("anim", "hand_draw") ?: "hand_draw"

        val layoutMode = resolveRotatingLayout(rawTemplate, rawLayout, chapterIndex, sceneIndex, vType, grounded)
        val template = layoutMode

        // Reuse verified Hero Portrait on factual biography/history topics in hero_bullets or generic person requests
        val hasHeroPortrait = grounded.isFactual && !grounded.imageUrl.isNullOrBlank()
        val genericPortrait = vType == "portrait" ||
            (layoutMode == "hero_bullets" && hasHeroPortrait &&
                (vVal.isBlank() || vVal.lowercase() in setOf("person", "leader", "man", "portrait", "hero")))
        if (hasHeroPortrait && genericPortrait) {
            vType = "portrait"
            vVal = grounded.topic
        } else if (layoutMode == "map_route" && vType == "icon" && grounded.isFactual) {
            vType = "map"
            if (vVal.isBlank()) vVal = grounded.topic
        }

        val camObj = sObj.getAsJsonObject("camera")
        val cam = CameraDirective(
            action = camObj?.str("action", if (layoutMode == "map_route") "zoom_in" else "pan_to") ?: "pan_to",
            target = camObj?.str("target", vId) ?: vId
        )

        val items = mutableListOf<StoryItem>()
        items.add(
            StoryItem(
                type = "text",
                id = "${sceneId}_hdr",
                text = title,
                placement = "top",
                size = "md",
                style = "bold",
                color = accentHex,
                anim = "top_down_wipe"
            )
        )

        val stepsArr = sObj.getAsJsonArray("steps")
        val stepCount = stepsArr?.size() ?: 0
        val bottom = sObj.str("bottomText", "").trim()

        val mainPlacement = when {
            layoutMode == "hero_bullets" -> "hero-left"
            stepCount >= 1 || bottom.isNotEmpty() -> "left"
            else -> "mid-wide"
        }

        val customLabel = vObj?.str("label", "").orEmpty().take(24)
        items.add(
            buildVisualItem(
                id = vId,
                type = vType,
                value = vVal,
                placement = mainPlacement,
                colorHex = accentHex,
                anim = vAnim,
                labelOverride = customLabel
            )
        )

        val focusableIds = mutableListOf(vId)

        if (layoutMode == "cause_effect" && stepCount >= 1) {
            items.add(
                StoryItem(
                    type = "arrow",
                    id = "${sceneId}_arr",
                    placement = "center-mid",
                    color = accentHex,
                    anim = "hand_draw"
                )
            )
        }

        val stepPlacements = when (layoutMode) {
            "hero_bullets" -> listOf("bullet-1", "bullet-2", "bullet-3")
            "map_route" -> listOf("top-right", "bottom-right", "bottom")
            "cause_effect" -> listOf("right", "bottom", "bottom-right")
            else -> listOf("right", "bottom", "top-right")
        }

        if (stepsArr != null) {
            val maxSteps = if (layoutMode == "hero_bullets") 3 else 2
            for (k in 0 until minOf(stepsArr.size(), maxSteps)) {
                val st = stepsArr[k].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val stId = st.str("id", "${sceneId}_st_$k").ifBlank { "${sceneId}_st_$k" }
                val stType = st.str("type", "icon").lowercase()
                val stCap = st.str("caption", "").take(34)
                val stAnim = st.str("anim", "pop_scale")
                val place = stepPlacements.getOrElse(k) { "bottom" }
                val numVal = st.dbl("numberValue")
                if (stType == "number" && numVal != null) {
                    items.add(
                        StoryItem(
                            type = "number",
                            id = stId,
                            placement = place,
                            text = stCap,
                            numberValue = numVal,
                            prefix = st.str("prefix", ""),
                            suffix = st.str("suffix", ""),
                            color = accentHex,
                            anim = "number_counter"
                        )
                    )
                    focusableIds.add(stId)
                } else {
                    items.add(
                        StoryItem(
                            type = if (layoutMode == "hero_bullets") "text" else if (stType in listOf("bioicon", "portrait", "photo", "map", "molecule", "formula")) stType else "icon",
                            id = stId,
                            icon = if (layoutMode == "hero_bullets") null else st.str("icon", "check"),
                            text = if (layoutMode == "hero_bullets") stCap else null,
                            label = stCap,
                            placement = place,
                            size = "sm",
                            style = if (layoutMode == "hero_bullets") "highlight" else "normal",
                            color = textHex,
                            anim = stAnim
                        )
                    )
                    focusableIds.add(stId)
                }
            }
        }

        val usedPlacements = items.map { it.placement }.toSet()
        if (bottom.isNotEmpty() && "bottom" !in usedPlacements && "bullet-3" !in usedPlacements) {
            val btmId = "${sceneId}_btm"
            items.add(
                StoryItem(
                    type = "text",
                    id = btmId,
                    text = bottom.take(44),
                    placement = "bottom",
                    size = "sm",
                    style = "highlight",
                    color = textHex,
                    anim = "slide_in"
                )
            )
            focusableIds.add(btmId)
        }

        // Sequential Multi-Beat Highlights (3-4 beats per scene so highlight shifts Left -> Right -> Bottom)
        val itemIdSet = items.mapNotNull { it.id }.toSet()
        val parsedBeats = mutableListOf<MotionBeat>()
        val beatsArr = sObj.getAsJsonArray("beats")
        if (beatsArr != null) {
            for (bEl in beatsArr) {
                val bObj = bEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val tw = bObj.str("triggerWord", "").trim()
                val tgt = bObj.str("target", "").trim()
                if (tw.isNotBlank() && tgt in itemIdSet && narration.contains(tw, ignoreCase = true)) {
                    parsedBeats.add(
                        MotionBeat(
                            triggerWord = tw,
                            action = bObj.str("action", "highlight").ifBlank { "highlight" },
                            target = tgt,
                            anim = bObj.str("anim", "circle_loop").ifBlank { "circle_loop" }
                        )
                    )
                }
            }
        }

        val highlightTarget = sObj.str("highlightTarget", vId).ifBlank { vId }
        val highlightWord = sObj.str("highlightWord", "").trim()
        if (parsedBeats.isEmpty() && highlightWord.isNotBlank() && highlightTarget in itemIdSet &&
            narration.contains(highlightWord, ignoreCase = true)
        ) {
            parsedBeats.add(MotionBeat(highlightWord, "highlight", highlightTarget, "circle_loop"))
        }

        // Fill remaining focusable elements with sequential beats across the narration
        val coveredTargets = parsedBeats.map { it.target }.toMutableSet()
        val missingTargets = focusableIds.filter { it !in coveredTargets }
        val triggerWords = extractSequentialTriggerWords(narration, focusableIds.size.coerceAtLeast(3))
        missingTargets.forEachIndexed { idx, tgt ->
            val tw = triggerWords.getOrElse((parsedBeats.size + idx) % triggerWords.size.coerceAtLeast(1)) { "" }
            if (tw.isNotBlank()) {
                parsedBeats.add(
                    MotionBeat(
                        triggerWord = tw,
                        action = "highlight",
                        target = tgt,
                        anim = "circle_loop"
                    )
                )
            }
        }

        return Scene(
            id = sceneId,
            chapterIndex = chapterIndex,
            template = template,
            name = sceneName,
            layout = layoutMode,
            holdSec = 1.0f,
            narration = narration,
            items = items,
            camera = cam,
            beats = parsedBeats,
            facts = grounded.facts.take(2).map { it.id }
        )
    }

    fun parseChapterSceneObjectsOrNull(
        raw: String,
        chapter: StoryChapterPlan,
        accentHex: String = "#2563EB",
        textHex: String = "#1E293B",
        grounded: GroundedBrief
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
                    grounded = grounded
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
        grounded: GroundedBrief
    ): List<Scene> {
        parseChapterSceneObjectsOrNull(raw, chapter, accentHex, textHex, grounded)?.let { return it }

        // Fallback structured chapter scene if model JSON needed repair
        val fallbackNar = if (chapter.takeaway.isNotBlank()) chapter.takeaway else {
            if (language == TtsLanguage.HINDI) "${chapter.title} का मुख्य सिद्धांत यहाँ दिखाया गया है।"
            else "Let's look closely at ${chapter.title}."
        }
        return listOf(
            Scene(
                id = "ch${chapter.index + 1}_s1",
                chapterIndex = chapter.index,
                template = chapter.template,
                name = chapter.title,
                layout = "2-panel",
                holdSec = 1.2f,
                narration = fallbackNar,
                items = listOf(
                    StoryItem("text", id = "fb_hdr_${chapter.index}", text = chapter.title.uppercase(), placement = "top", size = "md", style = "bold", color = accentHex, anim = "top_down_wipe"),
                    buildVisualItem("fb_vis_${chapter.index}", chapter.visualType, chapter.title, "mid-wide", accentHex, "pop_scale"),
                    StoryItem("text", id = "fb_btm_${chapter.index}", text = chapter.takeaway.take(40).uppercase(), placement = "bottom", size = "sm", style = "highlight", color = textHex, anim = "slide_in")
                ),
                camera = CameraDirective("zoom_in", "fb_vis_${chapter.index}")
            )
        )
    }

    private fun buildVisualItem(
        id: String,
        type: String,
        value: String,
        placement: String,
        colorHex: String,
        anim: String,
        labelOverride: String = ""
    ): StoryItem = when (type) {
        "portrait" -> StoryItem(type = "portrait", id = id, icon = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
        "photo" -> StoryItem(type = "photo", id = id, icon = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
        "map" -> StoryItem(type = "map", id = id, icon = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
        "bioicon" -> StoryItem(type = "bioicon", id = id, icon = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
        "molecule" -> StoryItem(type = "molecule", id = id, text = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
        "formula" -> StoryItem(type = "formula", id = id, text = value, placement = placement, color = colorHex, anim = anim)
        "timeline" -> StoryItem(type = "timeline", id = id, text = value, placement = placement, color = colorHex, anim = anim)
        else -> StoryItem(type = "icon", id = id, icon = value, label = labelOverride, placement = placement, color = colorHex, anim = anim)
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
                            anim = "slide_in"
                        )
                    }
                }

                // 4. Overlap repair between foreground items
                val isForeground = cur.type !in setOf("grid-dividers", "arrow") && cur.placement != "mid-wide"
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

            // 5. Anti-freeze beat check: ensure beat spacing never leaves > 4.0s blank pause (skip TOC & Visual Recap boards)
            val words = sc.narration.trim().split(Regex("[\\s,.;:!?।]+")).filter { it.length >= 2 }
            val estSec = (words.size / 2.25f).coerceAtLeast(4.5f)
            val focusTargets = newItems
                .filter { it.id != null && it.type !in setOf("grid-dividers", "arrow", "toc") && it.placement != "top" }
                .mapNotNull { it.id }
            val existingBeats = sc.beats.orEmpty().filter { it.target in focusTargets }.toMutableList()
            val minBeats = kotlin.math.ceil(estSec / 4.0f).toInt().coerceIn(1, 5)
            if (sc.template !in setOf("toc_roadmap", "visual_recap") && focusTargets.isNotEmpty() && existingBeats.size < minBeats && words.isNotEmpty()) {
                val needed = minBeats - existingBeats.size
                for (k in 0 until needed) {
                    val tgt = focusTargets[(existingBeats.size + k) % focusTargets.size]
                    val wIdx = (((existingBeats.size + k + 0.5f) / minBeats.toFloat()) * words.size).toInt().coerceIn(0, words.lastIndex)
                    existingBeats.add(
                        MotionBeat(
                            triggerWord = words[wIdx],
                            action = "highlight",
                            target = tgt,
                            anim = "circle_loop"
                        )
                    )
                    repairs++
                }
                warnings.add("Scene ${sc.id}: added $needed anti-freeze highlight beat(s) for ${estSec.toInt()}s narration")
            }

            sc.copy(items = newItems, beats = existingBeats)
        }

        return ValidatedStoryResult(
            story = story.copy(scenes = fixedScenes),
            warnings = warnings,
            repairedCount = repairs
        )
    }
}
