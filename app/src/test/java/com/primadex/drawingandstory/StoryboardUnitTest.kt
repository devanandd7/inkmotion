package com.primadex.drawingandstory

import com.primadex.drawingandstory.story.Scene
import com.primadex.drawingandstory.story.Story
import com.primadex.drawingandstory.story.StoryItem
import com.primadex.drawingandstory.story.StrokeFont
import com.primadex.drawingandstory.story.estimatedStoryDurationUs
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryboardUnitTest {

    @Test
    fun strokeFontCoversUppercaseAndDigits() {
        for (ch in 'A'..'Z') {
            assertTrue("Missing glyph for $ch", StrokeFont.glyphs.containsKey(ch))
        }
        for (ch in '0'..'9') {
            assertTrue("Missing glyph for $ch", StrokeFont.glyphs.containsKey(ch))
        }
    }

    @Test
    fun estimatedStoryDurationAccountsForNarrationAndHold() {
        val story = Story(
            title = "Test",
            scenes = List(4) { i ->
                Scene(
                    name = "Scene $i",
                    holdSec = 1.5f,
                    narration = "This is a clear educational sentence explaining step number $i in detail for the learner.",
                    items = listOf(StoryItem(type = "text", text = "STEP $i"))
                )
            }
        )
        val totalSec = estimatedStoryDurationUs(story) / 1_000_000.0
        assertTrue("Expected totalSec >= 25.0, got $totalSec", totalSec >= 25.0)
    }
}
