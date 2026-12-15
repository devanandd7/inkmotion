package com.primadex.drawingandstory.story

import com.google.gson.annotations.SerializedName

data class Story(
    @SerializedName("title") val title: String,
    @SerializedName("scenes") val scenes: List<Scene>,
    val languageCode: String = "en"
)

data class Scene(
    @SerializedName("name") val name: String,
    @SerializedName("layout") val layout: String = "3-col-flow",
    @SerializedName("holdSec") val holdSec: Float = 1.6f,
    @SerializedName("narration") val narration: String,
    @SerializedName("items") val items: List<StoryItem> = emptyList()
)

data class StoryItem(
    @SerializedName("type") val type: String, // "text", "icon", "arrow", "grid-dividers"
    @SerializedName("icon") val icon: String? = null,
    @SerializedName("label") val label: String? = null,
    @SerializedName("placement") val placement: String = "center",
    @SerializedName("text") val text: String? = null,
    @SerializedName("style") val style: String = "marker", // marker, bold, italic, handwritten, highlight, callout
    @SerializedName("align") val align: String = "center",
    @SerializedName("size") val size: String? = null, // xs, sm, md, lg
    @SerializedName("color") val color: String? = null
) {
    fun displayLabel(): String = when (type) {
        "text" -> text ?: ""
        "icon", "arrow" -> label ?: icon ?: "icon"
        "grid-dividers" -> "Grid layout"
        else -> label ?: text ?: type
    }
}
