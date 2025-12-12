package com.example.aichat.model.api

import com.google.gson.annotations.SerializedName

/**
 * 流式响应数据模型
 * 豆包API流式响应格式示例：
 * data: {"id":"chatcmpl-xxx","object":"chat.completion.chunk","created":12345,"model":"doubao","choices":[{"index":0,"delta":{"content":"你"},"finish_reason":null}]}
 */
data class StreamResponse(
    @SerializedName("id")
    val id: String,

    @SerializedName("object")
    val objectType: String,

    @SerializedName("created")
    val created: Long,

    @SerializedName("model")
    val model: String,

    @SerializedName("choices")
    val choices: List<Choice>
) {
    data class Choice(
        @SerializedName("index")
        val index: Int,

        @SerializedName("delta")
        val delta: Delta,

        @SerializedName("finish_reason")
        val finishReason: String?
    )

    data class Delta(
        @SerializedName("role")
        val role: String?,

        @SerializedName("content")
        val content: String?
    )
}