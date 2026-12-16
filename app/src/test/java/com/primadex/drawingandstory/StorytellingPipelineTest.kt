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
                  "layout": "wide-visual",
                  "title": "CHOOSE DIRECTION",
                  "narration": "Direction turns small daily effort into compounding progress.",
                  "camera": {"action": "pan_to", "target": "el_dir"},
                  "visual": {"id": "el_dir", "type": "icon", "value": "target", "anim": "top_down_wipe"},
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
        assertEquals(listOf("Effort", "Direction", "Feedback"), story.toc)
        assertTrue(story.scenes.any { it.template == "hook" })
        assertTrue(story.scenes.any { it.template == "toc_roadmap" && it.id == "toc_intro" })
        assertTrue(story.scenes.any { it.template == "toc_roadmap" && it.id == "toc_after_ch1" })
        assertTrue(story.scenes.any { it.template == "visual_recap" })
        assertTrue(story.scenes.any { it.beats.orEmpty().any { b -> b.anim == "circle_loop" } })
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

        // Hook (1) + Roadmap (1) + 3*4 Chapter scenes (12) + 2 TOC transitions (2) + Recap (1) = 17 scenes
        assertEquals(17, story.scenes.size)
        assertEquals("hook_s1", story.scenes.first().id)
        assertEquals("toc_roadmap", story.scenes[1].id)
        assertEquals("visual_recap", story.scenes.last().id)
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
                  "visual": {"id": "v2", "type": "icon", "value": "satyagraha"},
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

        // Scene 0 -> hero_bullets reusing verified portrait + 3 bullets + multi-beat
        assertEquals("hero_bullets", scenes[0].layout)
        assertTrue(scenes[0].items.any { it.type == "portrait" && it.placement == "hero-left" })
        assertTrue(scenes[0].items.any { it.placement == "bullet-1" })
        assertTrue(scenes[0].items.any { it.placement == "bullet-3" })
        assertTrue(scenes[0].beats.orEmpty().size >= 3)

        // Scene 1 -> cause_effect with connecting arrow in center-mid
        assertEquals("cause_effect", scenes[1].layout)
        assertTrue(scenes[1].items.any { it.type == "arrow" && it.placement == "center-mid" })

        // Scene 2 -> map_route with right milestone slots
        assertEquals("map_route", scenes[2].layout)
        assertTrue(scenes[2].items.any { it.type == "map" && it.placement == "left" })
        assertTrue(scenes[2].items.any { it.placement == "top-right" })

        // Scene 3 -> timeline_flow
        assertEquals("timeline_flow", scenes[3].layout)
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
        // Long narration must receive anti-freeze highlight beats so freeze gap <= 4s
        assertTrue("Expected >= 3 anti-freeze beats, got ${fixedScene.beats.orEmpty().size}", fixedScene.beats.orEmpty().size >= 3)
    }
}
