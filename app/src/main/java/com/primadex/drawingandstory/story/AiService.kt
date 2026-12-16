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
    @SerializedName("reasoning_effort") val reasoningEffort: String? = null,
    @SerializedName("action_type") val actionType: String? = null,
    @SerializedName("duration_preset") val durationPreset: String? = null,
    @SerializedName("video_seconds") val videoSeconds: Int? = null,
    @SerializedName("request_id") val requestId: String? = null
)

data class Message(
    val role: String,
    val content: String
)

data class InkMotionMeta(
    @SerializedName("request_id") val requestId: String? = null,
    @SerializedName("is_admin") val isAdmin: Boolean = false,
    @SerializedName("seconds_charged") val secondsCharged: Long? = null,
    @SerializedName("seconds_balance") val secondsBalance: Long? = null,
    @SerializedName("latency_ms") val latencyMs: Long? = null
)

data class AiResponse(
    val choices: List<Choice> = emptyList(),
    @SerializedName("inkmotion_meta") val inkMotionMeta: InkMotionMeta? = null
)

data class Choice(
    val message: Message
)

data class AiSettleRequest(
    @SerializedName("request_id") val requestId: String,
    val status: String,
    val error: String? = null
)

data class AiSettleResponse(
    val ok: Boolean = false,
    @SerializedName("is_admin") val isAdmin: Boolean = false,
    @SerializedName("seconds_balance") val secondsBalance: Long? = null,
    @SerializedName("seconds_charged") val secondsCharged: Long? = null
)

interface DeepSeekService {
    @POST("v1/chat/completions")
    suspend fun generateStory(
        @Header("Authorization") authorization: String,
        @Body request: AiRequest
    ): AiResponse
}

interface InkMotionProxyService {
    @POST("v1/ai/generate")
    suspend fun generateViaProxy(
        @Header("Authorization") authorization: String,
        @Body request: AiRequest
    ): AiResponse

    @POST("v1/ai/settle")
    suspend fun settleGeneration(
        @Header("Authorization") authorization: String,
        @Body request: AiSettleRequest
    ): AiSettleResponse
}
