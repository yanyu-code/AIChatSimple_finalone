package com.example.aichat.model.api

import com.google.gson.annotations.SerializedName

data class DoubaoRequest(
    @SerializedName("model")
    val model: String = "doubao-seed-1-6-251015",  // 根据实际模型调整

    @SerializedName("messages")
    val messages: List<Message>,

    @SerializedName("stream")
    val stream: Boolean = false
) {
    data class Message(
        @SerializedName("role")
        val role: String,  // "user" 或 "assistant"

        @SerializedName("content")
        val content: String
    )
}