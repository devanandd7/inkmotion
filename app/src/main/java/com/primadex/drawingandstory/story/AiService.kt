package com.primadex.drawingandstory.story

import com.google.gson.annotations.SerializedName
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

data class AiRequest(
    val model: String,
    val messages: List<Message>,
    val temperature: Double = 0.55,
    val stream: Boolean = false,
    @SerializedName("max_tokens") val maxTokens: Int = 2600,
    @SerializedName("reasoning_effort") val reasoningEffort: String? = null
)

data class Message(
    val role: String,
    val content: String
)

data class AiResponse(
    val choices: List<Choice> = emptyList()
)

data class Choice(
    val message: Message
)

interface AiService {
    @POST("v1/chat/completions")
    suspend fun generateStory(
        @Body request: AiRequest
    ): AiResponse
}

interface DeepSeekService {
    @POST("v1/chat/completions")
    suspend fun generateStory(
        @Header("Authorization") authorization: String,
        @Body request: AiRequest
    ): AiResponse
}
