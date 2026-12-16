package com.primadex.drawingandstory

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.primadex.drawingandstory.export.TtsLanguage
import com.primadex.drawingandstory.export.TtsSegmentTiming
import com.primadex.drawingandstory.export.WhiteboardDraw
import com.primadex.drawingandstory.export.WhiteboardSceneBuilder
import com.primadex.drawingandstory.story.DurationPreset
import com.primadex.drawingandstory.story.GroundedBrief
import com.primadex.drawingandstory.story.IconifyRepository
import com.primadex.drawingandstory.story.StoryFact
import com.primadex.drawingandstory.story.StorytellingPipeline
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class GandhiRenderPassInstrumentedTest {

    @Test
    fun renderMahatmaGandhiHindiWhiteboardPassFrames() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        // Verify strict allowlist icon lookup on real offline catalog
        val lawSvg = IconifyRepository.resolveIcon(context, "law", "वकालत")
        assertNotNull("Expected vetted law icon in catalog", lawSvg)
        assertTrue("Expected balance-scale, got ${lawSvg!!.id}", lawSvg.id.contains("balance-scale"))
        assertFalse(lawSvg.id.contains("lawnmower", ignoreCase = true))

        val grounded = GroundedBrief(
            topic = "Mahatma Gandhi",
            isFactual = true,
            summary = "महात्मा गांधी का जन्म 1869 में पोरबंदर में हुआ। उन्होंने 1917 में चंपारण और 1930 में दांडी मार्च का नेतृत्व किया और 1947 में भारत आज़ाद हुआ।",
            imageUrl = "asset://portraits/mahatma_gandhi.jpg",
            facts = listOf(
                StoryFact("f1", "जन्म 1869 पोरबंदर गुजरात", "https://en.wikipedia.org/wiki/Mahatma_Gandhi"),
                StoryFact("f2", "1917 चंपारण सत्याग्रह", "https://en.wikipedia.org/wiki/Champaran_Satyagraha"),
                StoryFact("f3", "1930 दांडी नमक मार्च", "https://en.wikipedia.org/wiki/Salt_March"),
                StoryFact("f4", "1947 भारत की आज़ादी", "https://en.wikipedia.org/wiki/Indian_independence_movement")
            )
        )

        val outlineJson = """
            {
              "title": "महात्मा गांधी की जीवन यात्रा",
              "format": "standard",
              "theme": "dot_grid",
              "hookNarration": "1869 में जन्मे एक साधारण व्यक्ति ने बिना हथियार दुनिया के सबसे बड़े साम्राज्य को झुकने पर मजबूर कर दिया।",
              "hookIcon": "dove",
              "hookStatValue": 1869,
              "hookStatPrefix": "",
              "hookStatSuffix": "",
              "toc": ["प्रारंभिक जीवन", "सत्याग्रह की शक्ति", "दांडी नमक मार्च", "आज़ादी का सफर"],
              "chapters": [
                {"title": "प्रारंभिक जीवन", "template": "hero_bullets", "visualType": "portrait", "takeaway": "सत्य और अहिंसा की मजबूत नींव।"},
                {"title": "सत्याग्रह और दांडी", "template": "cause_effect", "visualType": "map", "takeaway": "एकजुटता से अन्याय पर जीत संभव है।"}
              ],
              "endingQuestion": "आज के समय में गांधी जी का कौन-सा सिद्धांत सबसे ज्यादा जरूरी है?"
            }
        """.trimIndent()

        val ch1Json = """
            {
              "scenes": [
                {
                  "title": "प्रारंभिक जीवन और शिक्षा",
                  "narration": "महात्मा गांधी का जन्म 1869 में पोरबंदर में हुआ। उन्होंने लंदन में कानून की पढ़ाई की और दक्षिण अफ्रीका में अन्याय के खिलाफ आवाज उठाई।",
                  "visual": {"id": "vis_gandhi", "type": "portrait", "value": "Mahatma Gandhi"},
                  "steps": [
                    {"id": "st_birth", "type": "number", "caption": "पोरबंदर जन्म", "numberValue": 1869},
                    {"id": "st_law", "type": "icon", "icon": "law", "caption": "लंदन वकालत"},
                    {"id": "st_ahimsa", "type": "icon", "icon": "nonviolence", "caption": "सत्य और अहिंसा"}
                  ]
                },
                {
                  "title": "चंपारण सत्याग्रह 1917",
                  "narration": "नील की खेती से परेशान किसानों की मदद के लिए गांधी जी 1917 में चंपारण पहुंचे और शांतिपूर्ण सत्याग्रह से बदलाव लाया।",
                  "visual": {"id": "vis_satya", "type": "icon", "value": "satyagraha"},
                  "steps": [
                    {"id": "st_ch", "type": "number", "caption": "चंपारण आंदोलन", "numberValue": 1917},
                    {"id": "st_win", "type": "icon", "icon": "unity", "caption": "किसानों की जीत"}
                  ]
                }
              ]
            }
        """.trimIndent()

        val ch2Json = """
            {
              "scenes": [
                {
                  "title": "दांडी नमक मार्च 1930",
                  "narration": "1930 में गांधी जी ने साबरमती से दांडी तक ऐतिहासिक यात्रा की और नमक कानून तोड़कर पूरे देश को एकजुट किया।",
                  "visual": {"id": "vis_dandi", "type": "map", "value": "Dandi Salt March 1930"},
                  "steps": [
                    {"id": "st_dandi_yr", "type": "number", "caption": "नमक सत्याग्रह", "numberValue": 1930},
                    {"id": "st_salt", "type": "icon", "icon": "salt", "caption": "साबरमती से दांडी"}
                  ]
                },
                {
                  "title": "आज़ादी की समयरेखा",
                  "narration": "1869 में जन्म से लेकर 1917 चंपारण, 1930 दांडी मार्च और 1947 की आज़ादी तक अहिंसा भारत की ताकत बनी।",
                  "visual": {"id": "vis_tl", "type": "timeline", "value": "1869|जन्म;1917|चंपारण;1930|दांडी;1947|आज़ादी"},
                  "steps": [
                    {"id": "st_1947", "type": "number", "caption": "स्वतंत्र भारत", "numberValue": 1947}
                  ]
                }
              ]
            }
        """.trimIndent()

        val blueprint = StorytellingPipeline.parseOutline(
            rawJson = outlineJson,
            fallbackTopic = "Mahatma Gandhi Hindi",
            duration = DurationPreset.S120,
            language = TtsLanguage.HINDI
        )!!

        val story = StorytellingPipeline.compileMultiStageStory(
            blueprint = blueprint,
            chapterJsons = listOf(ch1Json, ch2Json),
            grounded = grounded,
            language = TtsLanguage.HINDI,
            duration = DurationPreset.S120
        )

        val outDir = File(context.getExternalFilesDir(null), "pass_frames").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }

        val w = 1280
        val h = 720
        val sampleTargets = listOf(
            "hook_s1" to 0.90f,
            "toc_after_ch1" to 0.92f,
            "ch1_s1" to 0.58f,
            "ch1_s1" to 0.95f,
            "ch1_s2" to 0.85f,
            "ch2_s1" to 0.90f,
            "ch2_s2" to 0.92f,
            "visual_recap" to 0.95f
        )

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        sampleTargets.forEachIndexed { idx, (sceneId, progress) ->
            val sc = story.scenes.first { it.id == sceneId }
            val drawing = WhiteboardSceneBuilder.buildScene(context, sc, w, h, story.theme)
            drawing.spokenDurationUs = 12_000_000L
            drawing.segmentTimings = listOf(
                TtsSegmentTiming(sc.narration.take(sc.narration.length / 2), 0L, 6_000_000L),
                TtsSegmentTiming(sc.narration.drop(sc.narration.length / 2), 6_000_000L, 12_000_000L)
            )

            WhiteboardDraw.drawScene(canvas, drawing, progress, w, h, drawHand = (idx == 2))

            // Assert no large black boxes anywhere in rendered frame
            val blackBlocks = countDarkPixelsFraction(bmp)
            assertTrue("Scene $sceneId had too much pure black ($blackBlocks)", blackBlocks < 0.06f)

            val fileName = "${idx}_${sceneId}_${(progress * 100).toInt()}.png"
            val file = File(outDir, fileName)
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "image/png")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/inkmotion_pass_frames")
                }
                context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                    }
                }
            }
        }
        bmp.recycle()
    }

    private fun countDarkPixelsFraction(bmp: Bitmap): Float {
        var dark = 0
        var total = 0
        for (y in 40 until bmp.height step 8) {
            for (x in 40 until bmp.width step 8) {
                total++
                val px = bmp.getPixel(x, y)
                if (Color.red(px) < 12 && Color.green(px) < 12 && Color.blue(px) < 12) {
                    dark++
                }
            }
        }
        return dark.toFloat() / total.coerceAtLeast(1).toFloat()
    }
}
