package com.primadex.drawingandstory.story

import com.google.gson.annotations.SerializedName

data class StoryFact(
    @SerializedName("id") val id: String,
    @SerializedName("claim") val claim: String,
    @SerializedName("source") val source: String = ""
)

data class AssetCredit(
    @SerializedName("asset") val asset: String,
    @SerializedName("author") val author: String = "",
    @SerializedName("license") val license: String = "",
    @SerializedName("url") val url: String = ""
)

data class CameraDirective(
    @SerializedName("action") val action: String = "hold", // hold, zoom_in, zoom_out, pan_to
    @SerializedName("target") val target: String = "canvas"
)

data class MotionBeat(
    @SerializedName("trigger_word") val triggerWord: String,
    @SerializedName("action") val action: String = "show", // show, highlight, dim, count, check, hide
    @SerializedName("target") val target: String,
    @SerializedName("anim") val anim: String = "hand_draw" // hand_draw, circle_loop, fade, pop_scale, slide_in, top_down_wipe, number_counter
)

data class Story(
    @SerializedName("title") val title: String,
    @SerializedName("scenes") val scenes: List<Scene>,
    val languageCode: String = "en",
    @SerializedName("format") val format: String? = "standard", // short, standard, long
    @SerializedName("theme") val theme: String? = "dot_grid", // dot_grid, coral_board, slate_board
    @SerializedName("toc") val toc: List<String>? = emptyList(),
    @SerializedName("facts") val facts: List<StoryFact>? = emptyList(),
    @SerializedName("credits") val credits: List<AssetCredit>? = emptyList()
)

data class Scene(
    @SerializedName("name") val name: String,
    @SerializedName("layout") val layout: String = "3-col-flow",
    @SerializedName("holdSec") val holdSec: Float = 1.6f,
    @SerializedName("narration") val narration: String,
    @SerializedName("items") val items: List<StoryItem> = emptyList(),
    @SerializedName("id") val id: String? = "",
    @SerializedName("chapter_index") val chapterIndex: Int? = -1,
    @SerializedName("template") val template: String? = "",
    @SerializedName("camera") val camera: CameraDirective? = CameraDirective(),
    @SerializedName("beats") val beats: List<MotionBeat>? = emptyList(),
    @SerializedName("facts") val facts: List<String>? = emptyList()
)

data class StoryItem(
    @SerializedName("type") val type: String, // "text", "icon", "arrow", "grid-dividers", "portrait", "bioicon", "map", "molecule", "formula", "timeline", "number", "toc"
    @SerializedName("icon") val icon: String? = null,
    @SerializedName("label") val label: String? = null,
    @SerializedName("placement") val placement: String = "center",
    @SerializedName("text") val text: String? = null,
    @SerializedName("style") val style: String? = "marker", // marker, bold, italic, handwritten, highlight, callout
    @SerializedName("align") val align: String? = "center",
    @SerializedName("size") val size: String? = null, // xs, sm, md, lg
    @SerializedName("color") val color: String? = null,
    @SerializedName("id") val id: String? = null,
    @SerializedName("anim") val anim: String? = "hand_draw", // hand_draw, pop_scale, slide_in, top_down_wipe, circle_loop, number_counter, fade
    @SerializedName("numberValue") val numberValue: Double? = null,
    @SerializedName("prefix") val prefix: String? = null,
    @SerializedName("suffix") val suffix: String? = null
) {
    fun displayLabel(): String = when (type) {
        "text" -> text ?: ""
        "number" -> "${prefix.orEmpty()}${numberValue?.toLong() ?: 0}${suffix.orEmpty()}"
        "icon", "arrow" -> label ?: icon ?: "icon"
        "grid-dividers" -> "Grid layout"
        else -> label ?: text ?: type
    }
}
