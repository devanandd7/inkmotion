package com.primadex.drawingandstory

import com.primadex.drawingandstory.export.TtsLanguage
import com.primadex.drawingandstory.story.DurationPreset
import com.primadex.drawingandstory.story.FactGrounder
import com.primadex.drawingandstory.story.GroundedBrief
import com.primadex.drawingandstory.story.StoryFact
import com.primadex.drawingandstory.story.StorytellingPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorytellingPipelineTest {

    @Test
    fun motivationalVsFactualClassificationWorks() {
        assertTrue(FactGrounder.isPurelyMotivational("Morning discipline and focus habits"))
        assertFalse(FactGrounder.isPurelyMotivational("Battle of Panipat"))
        assertFalse(FactGrounder.isPurelyMotivational("Abraham Lincoln"))
    }

    @Test
    fun multiStagePipelineBuildsTocTransitionsCameraAndBeats() {
        val outlineJson = """
            {
              "title": "Effort and Direction",
              "format": "standard",
              "theme": "slate_board",
              "hookNarration": "Working 10 hours blindly still fails without direction.",
              "hookIcon": "compass",
              "hookStatValue": 95000,
              "hookStatPrefix": "Rs ",
              "toc": ["Effort", "Direction", "Feedback"],
              "chapters": [
                {"title": "Effort", "template": "split_compare", "visualType": "icon", "takeaway": "Hours alone do not guarantee mastery."},
                {"title": "Direction", "template": "2x2_quadrant", "visualType": "icon", "takeaway": "Aim effort at high-leverage targets."}
              ],
              "endingQuestion": "Pick one skill and test yourself for 7 days."
            }
        """.trimIndent()

        val ch1Json = """
            {
              "scenes": [
                {
                  "id": "ch1_s1",
                  "name": "Effort Myth",
                  "template": "split_compare",
                  "layout": "2-panel",
                  "title": "BLIND EFFORT",
                  "narration": "Two students study daily. One rereads notes while the other tests herself.",
                  "camera": {"action": "zoom_in", "target": "el_cmp"},
                  "visual": {"id": "el_cmp", "type": "icon", "value": "notebook", "anim": "pop_scale"},
                  "steps": [
                    {"id": "st1", "type": "number", "caption": "DAILY HOURS", "anim": "number_counter", "numberValue": 10, "suffix": " hrs"}
                  ],
                  "highlightTarget": "el_cmp",
                  "highlightWord": "tests",
                  "bottomText": "ACTIVE RECALL WINS"
                }
              ]
            }
        """.trimIndent()

        val ch2Json = """
            {
              "scenes": [
                {
                  "id": "ch2_s1",
                  "name": "Clear Target",
                  "template": "2x2_quadrant",
                  "layout": "2-panel",
                  "title": "CHOOSE DIRECTION",
                  "narration": "Direction turns small daily effort into compounding progress.",
                  "camera": {"action": "pan_to", "target": "el_dir"},
                  "visual": {"id": "el_dir", "type": "icon", "value": "target", "anim": "top_down_wipe"},
                  "steps": [{"id": "st1", "type": "icon", "icon": "target", "caption": "AIM HIGH"}],
                  "highlightTarget": "el_dir",
                  "highlightWord": "compounding",
                  "bottomText": "DIRECTION OVER SPEED"
                }
              ]
            }
        """.trimIndent()

        val grounded = GroundedBrief(
            topic = "Effort and Direction",
            isFactual = false,
            facts = listOf(StoryFact("f1", "Testing boosts retention", "https://en.wikipedia.org/wiki/Testing_effect"))
        )

        val blueprint = StorytellingPipeline.parseOutline(outlineJson, "Effort and Direction", DurationPreset.S120, TtsLanguage.ENGLISH)
        assertNotNull(blueprint)

        val story = StorytellingPipeline.compileMultiStageStory(
            blueprint = blueprint!!,
            chapterJsons = listOf(ch1Json, ch2Json),
            grounded = grounded,
            language = TtsLanguage.ENGLISH,
            duration = DurationPreset.S120
        )

        assertEquals("dot_grid", story.theme)
        // Final story JSON matches v2 top-level keys (no toc/facts clutter; credits kept for attribution)
        assertEquals(null, story.toc)
        assertEquals(null, story.facts)
        assertEquals(listOf("Effort", "Direction", "Feedback"), blueprint.toc)
        val hook = story.scenes.first()
        assertEquals("Hook", hook.name)
        assertEquals("2-panel", hook.layout)
        val hookTitle = hook.items.first { it.placement == "top" }
        assertEquals("lg", hookTitle.size)
        assertEquals("highlight", hookTitle.style)
        assertEquals("#DC2626", hookTitle.color)
        assertTrue(hook.items.any { it.type == "number" && it.placement == "left" && it.numberValue == 95000.0 })
        val hookArrow = hook.items.first { it.type == "arrow" }
        assertEquals("center-mid", hookArrow.placement)
        assertEquals("#64748B", hookArrow.color)
        assertTrue(hook.items.any { it.placement == "right" && it.style == "callout" && it.size == "md" && it.color == "#1E293B" })
        assertTrue(hook.items.any { it.placement == "bottom" && it.style == "callout" && it.size == "sm" && it.color == "#DC2626" })

        // V2 has no roadmap interruption scenes, no highlight beats, no ids/anim/camera anywhere
        assertFalse(story.scenes.any { it.name == "Roadmap" })
        assertTrue(story.scenes.all { it.beats.isNullOrEmpty() })
        assertTrue(story.scenes.all { it.id == null && it.template == null && it.camera == null })
        assertTrue(story.scenes.flatMap { it.items }.all { it.id == null && it.anim == null })

        // Chapter 1 scene -> planned 3-col-flow with slate bottom callout and fixed column colours
        val ch1Scene = story.scenes.first { it.name == "Effort Myth" }
        assertEquals("3-col-flow", ch1Scene.layout)
        assertEquals(StorytellingPipeline.v2LayoutPlan(0, 4), listOf("3-col-flow", "2-panel", "3-col-flow", "wide-visual"))
        assertEquals("#2563EB", ch1Scene.items.first { it.placement == "c3-1-cap" }.color)
        assertEquals("#1E293B", ch1Scene.items.first { it.placement == "bottom" }.color)

        // Chapter 2 scene (global index 4) -> planned 2-panel
        val ch2Scene = story.scenes.first { it.name == "Clear Target" }
        assertEquals("2-panel", ch2Scene.layout)
        val ch2Left = ch2Scene.items.first { it.placement == "left" }
        assertEquals("icon", ch2Left.type)
        assertEquals(null, ch2Left.color)
        assertEquals("AIM HIGH", ch2Scene.items.first { it.placement == "right" }.text)
        assertEquals("#1E293B", ch2Scene.items.first { it.placement == "right" }.color)
        // bottom callout = headline colour (default rotating accent for global index 4 -> amber)
        assertEquals("#D97706", ch2Scene.items.first { it.placement == "bottom" }.color)
        assertEquals("#D97706", ch2Scene.items.first { it.placement == "top" }.color)

        // Timeline Recap: QUICK RECAP highlight title + blue timeline + matching bottom callout
        val recap = story.scenes[story.scenes.size - 2]
        assertEquals("Timeline Recap", recap.name)
        assertEquals("wide-visual", recap.layout)
        assertEquals("#7C3AED", recap.items.first { it.placement == "top" }.color)
        assertEquals("highlight", recap.items.first { it.placement == "top" }.style)
        val tl = recap.items.first { it.type == "timeline" }
        assertEquals("mid-wide", tl.placement)
        assertEquals("#2563EB", tl.color)
        assertEquals("#7C3AED", recap.items.first { it.placement == "bottom" }.color)
        assertEquals("callout", recap.items.first { it.placement == "bottom" }.style)

        // Your Turn: thinking-face icon (label "think", no colour) + arrow + #1E293B md callout + blue bottom
        val turn = story.scenes.last()
        assertEquals("Your Turn", turn.name)
        assertEquals("2-panel", turn.layout)
        assertEquals("YOUR TURN", turn.items.first { it.placement == "top" }.text)
        val think = turn.items.first { it.placement == "left" }
        assertEquals("openmoji:thinking-face", think.icon)
        assertEquals("think", think.label)
        assertEquals(null, think.color)
        val turnRight = turn.items.first { it.placement == "right" }
        assertEquals("md", turnRight.size)
        assertEquals("callout", turnRight.style)
        assertEquals("#1E293B", turnRight.color)
        assertEquals("#2563EB", turn.items.first { it.placement == "bottom" }.color)
        assertEquals("#64748B", turn.items.first { it.type == "arrow" }.color)
        assertTrue(story.credits.orEmpty().isNotEmpty())
    }

    @Test
    fun legacyGsonDeserializationWithoutCameraOrThemeHasSafeDefaults() {
        val legacyJson = """{"title":"Legacy","scenes":[{"name":"S1","narration":"Hello","items":[{"type":"text","text":"HI"}]}]}"""
        val story = com.google.gson.Gson().fromJson(legacyJson, com.primadex.drawingandstory.story.Story::class.java)
        assertEquals("Legacy", story.title)
        assertEquals(null, story.theme) // Gson omits missing field -> null safely handled by WhiteboardSceneBuilder
        assertEquals(1, story.scenes.size)
    }

    @Test
    fun gemmaLocalSkillValidatesRetriesAndCompilesAppDrivenWhiteboardStory() {
        // 1. Invalid outline (only 2 chapters) triggers actionable error message for retry
        val badOutline = """{"title":"Habit Loop","hook":"Why do tiny habits stick?","chapters":["Cue","Routine"],"ending":"Try one tiny cue."}"""
        val (nullOutline, outlineErr) = StorytellingPipeline.parseAndValidateLocalOutline(badOutline)
        assertEquals(null, nullOutline)
        assertNotNull(outlineErr)
        assertTrue(outlineErr!!.contains("3"))

        // 2. Valid outline with thinking block stripped cleanly
        val goodOutlineRaw = """
            <thought>Planning 3 chapters</thought>
            {"title":"Habit Loop","hook":"Why do tiny habits beat willpower?","chapters":["The Cue","The Routine","The Reward"],"ending":"Which two-minute habit will you start tonight?"}
        """.trimIndent()
        val (outline, noErr) = StorytellingPipeline.parseAndValidateLocalOutline(goodOutlineRaw)
        assertEquals(null, noErr)
        assertNotNull(outline)
        assertEquals(3, outline!!.chapters.size)

        // 3. Invalid chapter (only 1 scene) triggers retry error
        val badChapter = """{"scenes":[{"layout":"center","voiceover":"Short.","items":[{"label":"Test","cue":"Short"}],"icon":"book"}]}"""
        val (nullCh, chErr) = StorytellingPipeline.parseAndValidateLocalChapter(badChapter)
        assertEquals(null, nullCh)
        assertNotNull(chErr)
        assertTrue(chErr!!.contains("4 scenes"))

        // 4. Valid 4-scene chapter matching Prompt 2 spec
        val validChapter = """
            {
              "scenes": [
                {"layout":"center","voiceover":"Every habit starts with a trigger. Your brain scans for cues automatically.","items":[{"label":"Trigger Scans Brain","cue":"trigger"}],"icon":"brain"},
                {"layout":"split","voiceover":"One person fights temptation. Another removes visible junk food.","items":[{"label":"Fights Temptation","cue":"temptation"},{"label":"Removes Clutter","cue":"removes"}],"icon":"lightbulb"},
                {"layout":"timeline","voiceover":"Place water near your bed. Drink right after waking up.","items":[{"label":"Water By Bed","cue":"water"},{"label":"Drink After Waking","cue":"Drink"}],"icon":"clock"},
                {"layout":"list","voiceover":"Design clear daily cues. Good routines follow effortlessly.","items":[{"label":"Design Clear Cues","cue":"Design"}],"icon":"check"}
              ]
            }
        """.trimIndent()
        val (scenes, chNoErr) = StorytellingPipeline.parseAndValidateLocalChapter(validChapter)
        assertEquals(null, chNoErr)
        assertEquals(4, scenes!!.size)

        val grounded = GroundedBrief(topic = "Habit Loop", isFactual = false, facts = emptyList())
        val story = StorytellingPipeline.compileLocalGemmaStory(
            outline = outline,
            chaptersScenes = listOf(scenes, scenes, scenes),
            grounded = grounded,
            language = TtsLanguage.ENGLISH
        )

        // V2: Hook (1) + 3*4 Chapter scenes (12) + Timeline Recap (1) + Your Turn (1) = 15 scenes
        assertEquals(15, story.scenes.size)
        assertEquals("Hook", story.scenes.first().name)
        assertEquals("2-panel", story.scenes.first().layout)
        assertEquals("The Cue", story.scenes[1].name)
        assertEquals("Timeline Recap", story.scenes[story.scenes.size - 2].name)
        assertEquals("wide-visual", story.scenes[story.scenes.size - 2].layout)
        assertEquals("Your Turn", story.scenes.last().name)
        assertTrue(story.scenes.all { sc ->
            sc.items.firstOrNull { it.placement == "top" }?.let { it.size == "lg" && it.style == "highlight" } == true
        })
        // Exact v2 style: no beats, no ids, no anim, no camera
        assertTrue(story.scenes.all { it.beats.isNullOrEmpty() && it.id == null && it.camera == null && it.template == null })
        assertTrue(story.scenes.flatMap { it.items }.all { it.id == null && it.anim == null })
        val think = story.scenes.last().items.first { it.placement == "left" }
        assertEquals("openmoji:thinking-face", think.icon)
        assertEquals("think", think.label)
        assertEquals(null, think.color)
        assertTrue(story.credits.orEmpty().any { it.license == "MIT" && it.asset.contains("Fluent Emoji") })
        assertTrue(story.scenes.any { sc -> sc.items.any { it.icon?.startsWith("fluent-emoji-flat:") == true } })
    }

    @Test
    fun durationLimitsLockLocalLlmTo1MinAndAllowDeepSeekUpTo30MinCustom() {
        val localAllowed = com.primadex.drawingandstory.story.allowedDurationsForModel("gemma4-e2b-local")
        assertEquals(listOf(DurationPreset.S60), localAllowed)
        assertEquals(
            DurationPreset.S60,
            com.primadex.drawingandstory.story.coerceDurationForModel("gemma4-e2b-local", DurationPreset.S1800)
        )

        val deepSeekAllowed = com.primadex.drawingandstory.story.allowedDurationsForModel("deepseek-flash")
        assertTrue(DurationPreset.S180 in deepSeekAllowed)
        assertTrue(DurationPreset.S1800 in deepSeekAllowed)
        assertTrue(DurationPreset.CUSTOM in deepSeekAllowed)

        val spec30m = com.primadex.drawingandstory.story.targetSpecFor("deepseek-flash", DurationPreset.CUSTOM, 30)
        assertEquals(1800, spec30m.seconds)
        assertEquals(12, spec30m.chaptersCount)
        assertEquals(5, spec30m.scenesPerChapter)
        assertEquals(4350, spec30m.targetWords)

        // Short outline from AI still scales up cleanly to all 12 chapters for 30m target
        val shortOutlineJson = """
            {
              "title": "World History",
              "format": "long",
              "theme": "dot_grid",
              "hookNarration": "Civilizations rose around rivers.",
              "chapters": [
                {"title": "Ancient Rivers", "template": "timeline_pan", "visualType": "map", "takeaway": "Water built cities."}
              ],
              "endingQuestion": "Which era shaped your region most?"
            }
        """.trimIndent()
        val expanded = StorytellingPipeline.parseOutline(shortOutlineJson, "World History", spec30m, TtsLanguage.ENGLISH)
        assertNotNull(expanded)
        assertEquals(12, expanded!!.chapters.size)

        // Truncated chapter JSON rescues completed scene objects cleanly
        val truncatedChJson = """
            {"scenes":[{"title":"PART ONE","template":"split_compare","layout":"2-panel","narration":"Rivers brought fertile soil to early settlers across Mesopotamia and the Nile.","visual":{"id":"v1","type":"map","value":"mesopotamia"},"highlightWord":"fertile"},{"title":"PART TWO","narration":"Cut off mid-sentence
        """.trimIndent()
        val rescued = StorytellingPipeline.parseChapterSceneObjectsOrNull(
            raw = truncatedChJson,
            chapter = expanded.chapters.first(),
            grounded = GroundedBrief("World History", true)
        )
        assertNotNull(rescued)
        assertEquals(1, rescued!!.size)
    }

    @Test
    fun ttsSegmentTimingResolvesExactBeatFractionsAndFallback() {
        val timings = listOf(
            com.primadex.drawingandstory.export.TtsSegmentTiming("Born in Porbandar in 1869,", 0L, 3_000_000L),
            com.primadex.drawingandstory.export.TtsSegmentTiming("studied law in London,", 3_000_000L, 6_000_000L),
            com.primadex.drawingandstory.export.TtsSegmentTiming("and led nonviolent Satyagraha.", 6_000_000L, 10_000_000L)
        )
        val fracLaw = com.primadex.drawingandstory.export.resolveBeatTimingFraction(
            triggerWord = "law",
            beatIdx = 1,
            beatCount = 3,
            narration = "Born in Porbandar in 1869, studied law in London, and led nonviolent Satyagraha.",
            segmentTimings = timings,
            spokenDurationUs = 10_000_000L
        )
        // "law" is the 2nd word (index 1 of 4) inside segment [3s..6s] -> 3.75s / 10s = 0.375f
        assertTrue("Expected law trigger in [0.30, 0.48], got $fracLaw", fracLaw in 0.30f..0.48f)

        val fracEnd = com.primadex.drawingandstory.export.resolveBeatTimingFraction(
            triggerWord = "Satyagraha",
            beatIdx = 2,
            beatCount = 3,
            narration = "Born in Porbandar in 1869, studied law in London, and led nonviolent Satyagraha.",
            segmentTimings = timings,
            spokenDurationUs = 10_000_000L
        )
        assertTrue("Expected Satyagraha trigger >= 0.80f, got $fracEnd", fracEnd >= 0.80f)
    }

    @Test
    fun yearFormattingRemovesCommasForHistoricalYears() {
        assertEquals("1869", com.primadex.drawingandstory.export.formatCounterDisplay(1869L, 1869L))
        assertEquals("1947", com.primadex.drawingandstory.export.formatCounterDisplay(1947L, 1947L))
        assertEquals("Rs 95,000", com.primadex.drawingandstory.export.formatCounterDisplay(95000L, 95000L, prefix = "Rs "))
    }

    @Test
    fun iconifyAllowlistRejectsLawnmowerAndUnmatchedFuzzyQueries() {
        val lawSlugs = com.primadex.drawingandstory.story.IconifyRepository.resolveAllowlistedSlugCandidates("law")
        assertTrue(lawSlugs.contains("balance-scale"))
        assertFalse(lawSlugs.any { it.contains("lawn", ignoreCase = true) || it.contains("mower", ignoreCase = true) })

        val unknownSlugs = com.primadex.drawingandstory.story.IconifyRepository.resolveAllowlistedSlugCandidates("unmatchedqueryxyz")
        assertTrue("Unmatched query must return empty so renderer uses styled text card", unknownSlugs.isEmpty())
    }

    @Test
    fun stageCRotatingLayoutsArrowsMultiBeatAndHeroReuseWork() {
        val grounded = GroundedBrief(
            topic = "Mahatma Gandhi",
            isFactual = true,
            summary = "Mohandas Karamchand Gandhi was born in 1869 in Porbandar and led nonviolent Satyagraha.",
            imageUrl = "asset://portraits/mahatma_gandhi.jpg",
            facts = listOf(
                StoryFact("f1", "Gandhi was born in 1869 in Porbandar.", "https://en.wikipedia.org/wiki/Mahatma_Gandhi"),
                StoryFact("f2", "Dandi Salt March took place in 1930.", "https://en.wikipedia.org/wiki/Salt_March")
            )
        )
        val chapterJson = """
            {
              "scenes": [
                {
                  "title": "EARLY LIFE",
                  "narration": "Born in Porbandar in 1869, young Gandhi learned truth and nonviolence before studying law in London and facing injustice in South Africa.",
                  "visual": {"id": "v1", "type": "portrait", "value": "leader"},
                  "steps": [
                    {"id": "s1", "type": "number", "caption": "BORN PORBANDAR", "numberValue": 1869},
                    {"id": "s2", "type": "icon", "icon": "law", "caption": "LAW LONDON"},
                    {"id": "s3", "type": "icon", "icon": "nonviolence", "caption": "TRUTH AHIMSA"}
                  ]
                },
                {
                  "title": "CHAMPARAN 1917",
                  "narration": "Farmers suffered under forced indigo farming, so Gandhi launched Champaran Satyagraha and forced peaceful reform.",
                  "visual": {"id": "v2", "type": "portrait", "value": "leader"},
                  "steps": [
                    {"id": "s1", "type": "icon", "icon": "unity", "caption": "PEACEFUL PROTEST"},
                    {"id": "s2", "type": "number", "caption": "CHAMPARAN YEAR", "numberValue": 1917}
                  ]
                },
                {
                  "title": "DANDI SALT MARCH",
                  "narration": "In 1930 Gandhi walked from Sabarmati to Dandi across western India to break the unfair British salt tax.",
                  "visual": {"id": "v3", "type": "map", "value": "Dandi"},
                  "steps": [
                    {"id": "s1", "type": "number", "caption": "SALT MARCH", "numberValue": 1930},
                    {"id": "s2", "type": "icon", "icon": "salt", "caption": "FREE SALT LAW"}
                  ]
                },
                {
                  "title": "ROAD TO 1947",
                  "narration": "Through decades of Khadi, noncooperation, and Quit India, peaceful resistance united millions toward independence.",
                  "visual": {"id": "v4", "type": "timeline", "value": "1869|Birth;1917|Champaran;1930|Dandi;1947|Freedom"}
                }
              ]
            }
        """.trimIndent()

        val chapter = com.primadex.drawingandstory.story.StoryChapterPlan(
            index = 0,
            title = "Freedom Journey",
            template = "hero_bullets",
            visualType = "portrait",
            takeaway = "Nonviolence united the nation."
        )
        val scenes = StorytellingPipeline.parseChapterSceneObjectsOrNull(chapterJson, chapter, grounded = grounded)!!
        assertEquals(4, scenes.size)

        // No highlight beats, ids, anim or camera anywhere (exact v2 style)
        assertTrue(scenes.all { it.beats.isNullOrEmpty() && it.id == null && it.camera == null && it.template == null })
        assertTrue(scenes.flatMap { it.items }.all { it.id == null && it.anim == null })

        // V2 rotation plan: scene 0 -> 3-col-flow with 3 columns, 2 arrows, fixed column colours + slate callout bottom
        assertEquals("3-col-flow", scenes[0].layout)
        val s0Title = scenes[0].items.first { it.placement == "top" }
        assertEquals("EARLY LIFE", s0Title.text)
        assertEquals("lg", s0Title.size)
        assertEquals("highlight", s0Title.style)
        assertEquals("#2563EB", s0Title.color)
        assertTrue(scenes[0].items.any { it.placement == "c3-1-icon" && it.type == "number" && it.color == "#2563EB" })
        assertTrue(scenes[0].items.any { it.placement == "c3-1-cap" && it.style == "bold" && it.size == "sm" && it.color == "#2563EB" })
        assertTrue(scenes[0].items.any { it.placement == "c3-2-icon" && it.icon == "law" && it.color == null })
        assertTrue(scenes[0].items.any { it.placement == "c3-2-cap" && it.color == "#059669" })
        assertTrue(scenes[0].items.any { it.placement == "c3-3-cap" && it.color == "#7C3AED" })
        assertTrue(scenes[0].items.any { it.type == "arrow" && it.placement == "c3-arrow-1" && it.color == "#64748B" })
        assertTrue(scenes[0].items.any { it.type == "arrow" && it.placement == "c3-arrow-2" && it.color == "#64748B" })
        assertTrue(scenes[0].items.any { it.placement == "bottom" && it.style == "callout" && it.size == "sm" && it.color == "#1E293B" })

        // Scene 1 -> 2-panel reusing verified hero portrait on the left + arrow + right callout (#1E293B md) + bottom callout (title colour)
        assertEquals("2-panel", scenes[1].layout)
        val s1Left = scenes[1].items.first { it.placement == "left" }
        assertEquals("portrait", s1Left.type)
        assertEquals("Mahatma Gandhi", s1Left.icon)
        assertEquals("Mahatma Gandhi", s1Left.label)
        assertEquals(null, s1Left.color)
        assertTrue(scenes[1].items.any { it.type == "arrow" && it.placement == "center-mid" && it.color == "#64748B" })
        assertTrue(scenes[1].items.any { it.placement == "right" && it.text == "PEACEFUL PROTEST" && it.style == "callout" && it.size == "md" && it.color == "#1E293B" })
        assertTrue(scenes[1].items.any { it.placement == "bottom" && it.text == "CHAMPARAN YEAR" && it.style == "callout" && it.color == "#DC2626" })
        assertEquals("#DC2626", scenes[1].items.first { it.placement == "top" }.color)

        // Scene 2 -> map visual forces wide-visual with large mid-wide map coloured #2563EB
        assertEquals("wide-visual", scenes[2].layout)
        val s2Map = scenes[2].items.first { it.type == "map" }
        assertEquals("mid-wide", s2Map.placement)
        assertEquals("#2563EB", s2Map.color)
        assertTrue(scenes[2].items.any { it.placement == "bottom" && it.style == "callout" && it.color == "#059669" })

        // Scene 3 -> timeline visual forces wide-visual with large mid-wide timeline coloured #2563EB
        assertEquals("wide-visual", scenes[3].layout)
        val s3Tl = scenes[3].items.first { it.type == "timeline" }
        assertEquals("mid-wide", s3Tl.placement)
        assertEquals("#2563EB", s3Tl.color)
        assertTrue(scenes[3].items.any { it.placement == "bottom" && it.style == "callout" && it.color == "#7C3AED" })
    }

    @Test
    fun preRenderValidatorFixesOverlapsUnsourcedNumbersAndFreezeGaps() {
        val grounded = GroundedBrief(
            topic = "Mahatma Gandhi",
            isFactual = true,
            facts = listOf(StoryFact("f1", "Gandhi was born in 1869.", "https://en.wikipedia.org/wiki/Mahatma_Gandhi"))
        )
        val brokenStory = com.primadex.drawingandstory.story.Story(
            title = "Gandhi",
            scenes = listOf(
                com.primadex.drawingandstory.story.Scene(
                    id = "s_broken",
                    name = "Test",
                    narration = "Mohandas Gandhi was born in 1869 in Porbandar Gujarat and later studied law abroad in London before returning home to lead the Indian independence struggle peacefully.",
                    items = listOf(
                        com.primadex.drawingandstory.story.StoryItem(type = "icon", id = "el1", icon = "dove", placement = "right"),
                        com.primadex.drawingandstory.story.StoryItem(type = "number", id = "bad_yr", text = "Birth", numberValue = 1865.0, placement = "right"),
                        com.primadex.drawingandstory.story.StoryItem(type = "text", id = "oos", text = "Side", placement = "nonexistent-slot")
                    ),
                    beats = emptyList()
                )
            )
        )

        val result = com.primadex.drawingandstory.story.PreRenderValidator.validateAndRepair(brokenStory, grounded, "Mahatma Gandhi")
        assertTrue("Expected validator repairs > 0", result.repairedCount >= 4)
        val fixedScene = result.story.scenes.first()
        // Ungrounded 1865 number counter must be converted away from type="number"
        assertFalse(fixedScene.items.any { it.id == "bad_yr" && it.type == "number" })
        // Duplicate/out-of-frame placements reflowed so no non-mid-wide collision remains on 'right'
        assertEquals(1, fixedScene.items.count { it.placement == "right" })
        assertFalse(fixedScene.items.any { it.placement == "nonexistent-slot" })
        // V2 style: validator must NOT inject highlight beats (no yellow marker swipe over anything)
        assertTrue("Expected zero beats, got ${fixedScene.beats.orEmpty().size}", fixedScene.beats.orEmpty().isEmpty())
    }

    @Test
    fun v2LincolnStyleOutlineAndFourLayoutRotationCompileCorrectly() {
        val outlineJson = """
            {
              "title": "Abraham Lincoln: Saving the Union",
              "format": "standard",
              "theme": "dot_grid",
              "hookTitle": "A Nation Breaking Apart",
              "hookNarration": "A country is tearing itself apart. The man chosen to save it had barely one year of school. How did he do it?",
              "hookIcon": "openmoji:thinking-face",
              "hookPanelText": "One Year of School",
              "hookBottomText": "How Did He Save It?",
              "hookColor": "#DC2626",
              "toc": ["Roots", "War", "Freedom"],
              "chapters": [
                {"title": "Roots", "template": "3-col-flow", "visualType": "photo", "takeaway": "curiosity built his future"},
                {"title": "War", "template": "wide-visual", "visualType": "photo", "takeaway": "he led the war"},
                {"title": "Freedom", "template": "2x2-grid", "visualType": "icon", "takeaway": "slavery ended"}
              ],
              "recapNarration": "Elected in eighteen sixty. War in eighteen sixty-one. Freedom in eighteen sixty-three.",
              "recapTimeline": "1860:ELECTED|1861:WAR|1863:EMANCIPATION|1865:ABOLITION",
              "recapTakeaway": "His Work Outlived Him",
              "recapColor": "#7C3AED",
              "endingQuestion": "When people around you are divided, what is one thing you could do to bring them together?",
              "turnPrompt": "What could you do to unite people?",
              "turnTakeaway": "Share Your Answer",
              "turnColor": "#2563EB"
            }
        """.trimIndent()
        val blueprint = StorytellingPipeline.parseOutline(outlineJson, "Abraham Lincoln", DurationPreset.S180, TtsLanguage.ENGLISH)
        assertNotNull(blueprint)
        blueprint!!
        assertEquals("A NATION BREAKING APART", blueprint.hookTitle)
        assertEquals("ONE YEAR OF SCHOOL", blueprint.hookPanelText)
        assertEquals("HOW DID HE SAVE IT?", blueprint.hookBottomText)
        assertEquals("#DC2626", blueprint.hookColor)
        assertEquals("CURIOSITY BUILT HIS FUTURE", blueprint.chapters[0].takeaway)
        assertEquals("3-col-flow", blueprint.chapters[0].template)
        assertEquals("1860:ELECTED|1861:WAR|1863:EMANCIPATION|1865:ABOLITION", blueprint.recapTimeline)
        assertEquals("WHAT COULD YOU DO TO UNITE PEOPLE?", blueprint.turnPrompt)
        // Frequency-matched to the Lincoln v2 demo and never repeats a layout twice in a row
        assertEquals(listOf("3-col-flow", "2-panel", "3-col-flow", "wide-visual"), StorytellingPipeline.v2LayoutPlan(0, 4))
        val plan24 = (0 until 6).flatMap { ch -> StorytellingPipeline.v2LayoutPlan(ch, 4) }
        assertTrue(plan24.zipWithNext().none { (a, b) -> a == b })

        val chapter = blueprint.chapters[0]
        val chapterJson = """
            {
              "scenes": [
                {
                  "name": "Log Cabin Roots", "layout": "3-col-flow",
                  "title": "Humble Beginnings", "titleColor": "#2563EB",
                  "narration": "Abraham Lincoln was born in eighteen oh nine, in a log cabin in Kentucky. He borrowed books, taught himself, and became a lawyer.",
                  "steps": [
                    {"type": "icon", "icon": "openmoji:hut", "label": "log cabin", "caption": "Born 1809", "color": "#D97706"},
                    {"type": "icon", "icon": "openmoji:open-book", "label": "books", "caption": "Self-Taught", "color": "#D97706"},
                    {"type": "photo", "icon": "United States Capitol", "label": "capitol", "caption": "Lawyer", "color": "#D97706"}
                  ],
                  "bottomText": "Curiosity Built His Future", "bottomColor": "#DC2626"
                },
                {
                  "name": "Divided Nation", "layout": "2-panel",
                  "title": "A Nation Divided", "titleColor": "#DC2626",
                  "narration": "By eighteen sixty, America was bitterly divided over slavery. The biggest fight was this: should slavery spread west?",
                  "visual": {"type": "portrait", "value": "Abraham Lincoln", "label": "Abraham Lincoln"},
                  "steps": [{"type": "icon", "icon": "x", "caption": "Should Slavery Spread West?"}],
                  "bottomText": "A Nation Torn In Two",
                  "beats": [{"triggerWord": "slavery", "target": "el1"}]
                },
                {
                  "name": "War Begins", "layout": "3-col-flow",
                  "title": "The First Shots", "titleColor": "#DC2626",
                  "narration": "Lincoln took office in March eighteen sixty-one. In April, Confederate guns fired on Fort Sumter.",
                  "steps": [
                    {"type": "photo", "icon": "United States Capitol", "label": "inauguration", "caption": "March: In Office"},
                    {"type": "photo", "icon": "Fort Sumter", "label": "Fort Sumter", "caption": "April: Attack"},
                    {"type": "icon", "icon": "openmoji:crossed-swords", "label": "war", "caption": "Civil War"}
                  ],
                  "bottomText": "11 States In The Confederacy"
                },
                {
                  "name": "Gettysburg Battle", "layout": "wide-visual",
                  "title": "Gettysburg", "titleColor": "#DC2626",
                  "narration": "In July eighteen sixty-three, three days of fighting at Gettysburg left about fifty thousand casualties.",
                  "visual": {"type": "photo", "value": "Battle of Gettysburg", "label": "Battle of Gettysburg"},
                  "bottomText": "About 50,000 Casualties"
                }
              ]
            }
        """.trimIndent()
        val grounded = GroundedBrief("Abraham Lincoln", true)
        val scenes = StorytellingPipeline.parseChapterSceneObjectsOrNull(
            chapterJson,
            chapter,
            grounded = grounded,
            scenesPerChapter = 4
        )!!
        assertEquals(4, scenes.size)
        assertEquals(listOf("3-col-flow", "2-panel", "3-col-flow", "wide-visual"), scenes.map { it.layout })
        // Exact v2 style: zero beats/ids/anim/camera anywhere (so nothing is highlighted)
        assertTrue(scenes.all { it.beats.isNullOrEmpty() && it.id == null && it.camera == null && it.template == null })
        assertTrue(scenes.flatMap { it.items }.all { it.id == null && it.anim == null })

        // Scene 0 — 3-col-flow: AI step/bottom colours ignored → fixed column colours + slate bottom callout
        val s0 = scenes[0]
        val s0Title = s0.items.first { it.placement == "top" }
        assertEquals("HUMBLE BEGINNINGS", s0Title.text)
        assertEquals("lg", s0Title.size)
        assertEquals("highlight", s0Title.style)
        assertEquals("#2563EB", s0Title.color)
        val c1 = s0.items.first { it.placement == "c3-1-icon" }
        assertEquals("icon", c1.type)
        assertEquals("openmoji:hut", c1.icon)
        assertEquals("log cabin", c1.label)
        assertEquals(null, c1.color)
        assertEquals("#2563EB", s0.items.first { it.placement == "c3-1-cap" }.color)
        assertEquals("#059669", s0.items.first { it.placement == "c3-2-cap" }.color)
        assertEquals(null, s0.items.first { it.placement == "c3-2-icon" }.color)
        val photoStep = s0.items.first { it.placement == "c3-3-icon" }
        assertEquals("photo", photoStep.type)
        assertEquals("United States Capitol", photoStep.icon)
        assertEquals("capitol", photoStep.label)
        assertEquals(null, photoStep.color)
        val c3Cap = s0.items.first { it.placement == "c3-3-cap" }
        assertEquals("LAWYER", c3Cap.text)
        assertEquals("#7C3AED", c3Cap.color)
        assertEquals("bold", c3Cap.style)
        assertEquals("sm", c3Cap.size)
        assertEquals("#64748B", s0.items.first { it.placement == "c3-arrow-1" }.color)
        assertEquals("#64748B", s0.items.first { it.placement == "c3-arrow-2" }.color)
        val s0Bottom = s0.items.first { it.placement == "bottom" }
        assertEquals("CURIOSITY BUILT HIS FUTURE", s0Bottom.text)
        assertEquals("callout", s0Bottom.style)
        assertEquals("sm", s0Bottom.size)
        assertEquals("#1E293B", s0Bottom.color)
        assertEquals(0.4f, s0.holdSec, 0.001f)

        // Scene 1 — 2-panel: portrait left (no colour) -> arrow -> right callout (#1E293B md) -> bottom callout (title colour)
        val s1 = scenes[1]
        val s1Left = s1.items.first { it.placement == "left" }
        assertEquals("portrait", s1Left.type)
        assertEquals("Abraham Lincoln", s1Left.icon)
        assertEquals("Abraham Lincoln", s1Left.label)
        assertEquals(null, s1Left.color)
        val s1Arrow = s1.items.first { it.type == "arrow" }
        assertEquals("center-mid", s1Arrow.placement)
        assertEquals("#64748B", s1Arrow.color)
        val s1Right = s1.items.first { it.placement == "right" }
        assertEquals("SHOULD SLAVERY SPREAD WEST?", s1Right.text)
        assertEquals("callout", s1Right.style)
        assertEquals("md", s1Right.size)
        assertEquals("#1E293B", s1Right.color)
        val s1Bottom = s1.items.first { it.placement == "bottom" }
        assertEquals("A NATION TORN IN TWO", s1Bottom.text)
        assertEquals("sm", s1Bottom.size)
        assertEquals("callout", s1Bottom.style)
        assertEquals("#DC2626", s1Bottom.color)

        // Scene 2 — 3-col-flow with real photos + icon, labels preserved, slate bottom
        val s2 = scenes[2]
        val ph1 = s2.items.first { it.placement == "c3-1-icon" }
        assertEquals("photo", ph1.type)
        assertEquals("inauguration", ph1.label)
        assertEquals(null, ph1.color)
        val ph2 = s2.items.first { it.placement == "c3-2-icon" }
        assertEquals("photo", ph2.type)
        assertEquals("Fort Sumter", ph2.icon)
        assertEquals("Fort Sumter", ph2.label)
        assertEquals("war", s2.items.first { it.placement == "c3-3-icon" }.label)
        assertEquals("#1E293B", s2.items.first { it.placement == "bottom" }.color)

        // Scene 3 — wide-visual: big mid-wide photo with NO colour + bottom callout in title colour
        val s3 = scenes[3]
        val widePhoto = s3.items.first { it.placement == "mid-wide" }
        assertEquals("photo", widePhoto.type)
        assertEquals("Battle of Gettysburg", widePhoto.icon)
        assertEquals(null, widePhoto.color)
        assertEquals("#DC2626", s3.items.first { it.placement == "bottom" }.color)

        // 2x2-grid appears at global index 6 (chapter 1, scene 2) with fixed quadrant colours and no bottom
        val chapter2 = chapter.copy(index = 1)
        val gridJson = """
            {"scenes":[
              {"name": "Placeholder A", "layout": "2-panel", "title": "A", "narration": "Short narration one.", "visual": {"type": "icon", "value": "book"}, "steps": [{"caption": "ONE"}]},
              {"name": "Placeholder B", "layout": "3-col-flow", "title": "B", "narration": "Short narration two.", "steps": [{"type": "icon", "icon": "book", "caption": "X"}]},
              {"name": "War Leadership", "layout": "2x2-grid", "title": "How He Led The War", "titleColor": "#D97706",
               "narration": "Lincoln followed battles through the telegraph. He ordered a naval blockade and relied on railroads.",
               "steps": [
                 {"type": "icon", "icon": "openmoji:high-voltage", "label": "telegraph", "caption": "Telegraph Updates", "color": "#16A34A"},
                 {"type": "icon", "icon": "openmoji:ship", "label": "blockade", "caption": "Naval Blockade"},
                 {"type": "icon", "icon": "openmoji:locomotive", "label": "railroads", "caption": "Rail Supply Lines"},
                 {"type": "icon", "icon": "openmoji:military-medal", "label": "Grant", "caption": "Grant In Command"}
               ],
               "bottomText": "Should Be Ignored"}
            ]}
        """.trimIndent()
        val ch2Scenes = StorytellingPipeline.parseChapterSceneObjectsOrNull(gridJson, chapter2, grounded = grounded, scenesPerChapter = 4)!!
        assertEquals(listOf("2-panel", "3-col-flow", "2x2-grid"), ch2Scenes.map { it.layout })
        val grid = ch2Scenes[2]
        val dividers = grid.items.first { it.type == "grid-dividers" }
        assertEquals(null, dividers.color)
        assertEquals(null, dividers.anim)
        assertTrue(grid.items.none { it.placement == "bottom" })
        val q1 = grid.items.first { it.placement == "q1-text" }
        assertEquals("TELEGRAPH UPDATES", q1.text)
        assertEquals("bold", q1.style)
        assertEquals("sm", q1.size)
        assertEquals("left", q1.align)
        assertEquals("#2563EB", q1.color)
        assertEquals("#059669", grid.items.first { it.placement == "q2-text" }.color)
        assertEquals("#1E293B", grid.items.first { it.placement == "q3-text" }.color)
        assertEquals("#DC2626", grid.items.first { it.placement == "q4-text" }.color)
        assertEquals(4, grid.items.count { it.placement.startsWith("q") && it.placement.endsWith("-icon") })
        assertTrue(grid.items.filter { it.placement.endsWith("-icon") }.all { it.color == null })
        assertEquals("Grant", grid.items.first { it.placement == "q4-icon" }.label)
        assertEquals("#D97706", grid.items.first { it.placement == "top" }.color)

        // Timeline big visual forces wide-visual and uses the demo's #2563EB timeline colour
        val forcedJson = """
            {"scenes":[{
              "title": "Road To Freedom", "titleColor": "#7C3AED",
              "narration": "Born in eighteen sixty-nine, Gandhi led the Dandi march in nineteen thirty and India became free in nineteen forty-seven.",
              "visual": {"type": "timeline", "value": "1869:BIRTH|1930:DANDI|1947:FREEDOM"}
            }]}
        """.trimIndent()
        val forced = StorytellingPipeline.parseChapterSceneObjectsOrNull(forcedJson, chapter, grounded = grounded, scenesPerChapter = 4)!!
        assertEquals("wide-visual", forced[0].layout)
        val forcedTl = forced[0].items.first { it.type == "timeline" }
        assertEquals("mid-wide", forcedTl.placement)
        assertEquals("#2563EB", forcedTl.color)
        val forcedBottom = forced[0].items.first { it.placement == "bottom" }
        assertEquals("callout", forcedBottom.style)
        assertEquals("#7C3AED", forcedBottom.color)
        assertEquals("CURIOSITY BUILT HIS FUTURE", forcedBottom.text)
    }

    @Test
    fun compiledStorySerializesExactlyInLincolnV2Shape() {
        val outlineJson = """
            {
              "title": "Abraham Lincoln: Saving the Union",
              "format": "standard", "theme": "dot_grid",
              "hookTitle": "A Nation Breaking Apart",
              "hookNarration": "A country is tearing itself apart. The man chosen to save it had barely one year of school. How did he do it?",
              "hookIcon": "lightbulb", "hookPanelText": "One Year of School", "hookBottomText": "How Did He Save It?",
              "hookColor": "#DC2626",
              "toc": ["Roots", "War", "Freedom"],
              "chapters": [
                {"title": "Roots", "template": "3-col-flow", "visualType": "icon", "takeaway": "curiosity built his future"},
                {"title": "War", "template": "wide-visual", "visualType": "photo", "takeaway": "he led the war"},
                {"title": "Freedom", "template": "2x2-grid", "visualType": "icon", "takeaway": "slavery ended"}
              ],
              "recapNarration": "Elected in eighteen sixty. War in eighteen sixty-one. Freedom in eighteen sixty-three.",
              "recapTimeline": "1860:ELECTED|1861:WAR|1863:EMANCIPATION|1865:ABOLITION",
              "recapTakeaway": "His Work Outlived Him", "recapColor": "#7C3AED",
              "endingQuestion": "When people around you are divided, what is one thing you could do to bring them together?",
              "turnPrompt": "What could you do to unite people?", "turnTakeaway": "Share Your Answer", "turnColor": "#2563EB",
              "hookStatValue": 0
            }
        """.trimIndent()
        val chapterJson = """
            {"scenes":[
              {"name":"Log Cabin Roots","layout":"3-col-flow","title":"Humble Beginnings","titleColor":"#2563EB",
               "narration":"Abraham Lincoln was born in eighteen oh nine, in a log cabin in Kentucky. He borrowed books and became a lawyer.",
               "steps":[
                 {"type":"icon","icon":"openmoji:hut","label":"log cabin","caption":"Born 1809"},
                 {"type":"icon","icon":"openmoji:open-book","label":"books","caption":"Self-Taught"},
                 {"type":"icon","icon":"openmoji:balance-scale","label":"law","caption":"Lawyer"}
               ],
               "bottomText":"Curiosity Built His Future"},
              {"name":"Divided Nation","layout":"2-panel","title":"A Nation Divided","titleColor":"#DC2626",
               "narration":"By eighteen sixty, America was bitterly divided over slavery. Should slavery spread west?",
               "visual":{"type":"portrait","value":"Abraham Lincoln","label":"Abraham Lincoln"},
               "steps":[{"type":"icon","icon":"x","caption":"Should Slavery Spread West?"}],
               "bottomText":"A Nation Torn In Two"},
              {"name":"Gettysburg","layout":"wide-visual","title":"Gettysburg","titleColor":"#DC2626",
               "narration":"In July eighteen sixty-three, three days of fighting left about fifty thousand casualties.",
               "visual":{"type":"photo","value":"Battle of Gettysburg","label":"Battle of Gettysburg"},
               "bottomText":"About 50,000 Casualties"}
            ]}
        """.trimIndent()
        val blueprint = StorytellingPipeline.parseOutline(outlineJson, "Abraham Lincoln", DurationPreset.S180, TtsLanguage.ENGLISH)!!
        val grounded = GroundedBrief("Abraham Lincoln", true)
        val story = StorytellingPipeline.compileMultiStageStory(
            blueprint = blueprint,
            chapterJsons = listOf(chapterJson, "", ""),
            grounded = grounded,
            language = TtsLanguage.ENGLISH,
            duration = DurationPreset.S180,
            scenesPerChapter = 4
        )
        val jsonStr = com.google.gson.Gson().toJson(story)
        val root = com.google.gson.JsonParser.parseString(jsonStr).asJsonObject
        // Top-level keys match v2 (+ credits for image attribution)
        assertEquals(setOf("title", "languageCode", "format", "theme", "scenes", "credits"), root.keySet())
        assertFalse(jsonStr.contains("beats"))
        assertFalse(jsonStr.contains("highlightWord"))
        assertFalse(jsonStr.contains("circle_loop"))

        val allowedSceneKeys = setOf("name", "layout", "holdSec", "narration", "items")
        val allowedItemKeys = setOf("type", "text", "placement", "size", "color", "style", "icon", "label", "align")
        val allowedColors = setOf("#64748B", "#2563EB", "#1E293B", "#7C3AED", "#DC2626", "#059669", "#D97706")
        val scenesArr = root.getAsJsonArray("scenes")
        // Hook (1) + ch1 (3 scenes from JSON) + ch2/ch3 fallback (1 each) + Timeline Recap + Your Turn = 8
        assertEquals(1 + 3 + 1 + 1 + 2, scenesArr.size())
        for (scEl in scenesArr) {
            val sc = scEl.asJsonObject
            assertEquals("Unexpected scene keys: ${sc.keySet()}", allowedSceneKeys, sc.keySet())
            for (itEl in sc.getAsJsonArray("items")) {
                val it = itEl.asJsonObject
                assertTrue("Unexpected item keys: ${it.keySet()}", allowedItemKeys.containsAll(it.keySet()))
                val type = it.get("type").asString
                if (type == "text") {
                    assertTrue(it.has("style"))
                    if (it.has("align")) assertEquals("left", it.get("align").asString)
                } else {
                    assertFalse(it.has("style"))
                    assertFalse(it.has("align"))
                    assertFalse(it.has("size"))
                }
                if (it.has("color")) {
                    assertTrue("Unexpected colour ${it.get("color").asString}", it.get("color").asString in allowedColors)
                }
                if (type == "icon" || type == "photo" || type == "portrait") {
                    assertFalse("Visuals must have no colour: $it", it.has("color"))
                }
            }
        }
        // Recap and Your Turn structure identical to v2 demo
        val recap = scenesArr[scenesArr.size() - 2].asJsonObject
        assertEquals("Timeline Recap", recap.get("name").asString)
        assertEquals("wide-visual", recap.get("layout").asString)
        val turn = scenesArr[scenesArr.size() - 1].asJsonObject
        assertEquals("Your Turn", turn.get("name").asString)
        assertEquals("2-panel", turn.get("layout").asString)
        assertEquals("think", turn.getAsJsonArray("items")[1].asJsonObject.get("label").asString)
    }
}
