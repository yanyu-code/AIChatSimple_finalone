package com.example.aichat.model

import java.util.Date
import java.util.UUID

// 消息类型
enum class SenderType {
    USER, AI
}

// 消息数据类
data class Message(
    val id: String = UUID.randomUUID().toString(),
    val content: String,
    val sender: SenderType,
    val timestamp: Long = Date().time,
    var isLiked: Boolean = false,
    var isCollected: Boolean = false,
    var isLoading: Boolean = false,
    val isThinking: Boolean = false,
    var tag: Any? = null
) {

    fun copy(
        id: String = this.id,
        content: String = this.content,
        senderType: SenderType = this.sender,
        isLiked: Boolean = this.isLiked,
        isCollected: Boolean = this.isCollected,
        isLoading: Boolean = this.isLoading,
        isThinking: Boolean = this.isThinking
    ): Message {
        return Message(
            id = id,
            content = content,
            sender = senderType,
            isLiked = isLiked,
            isCollected = isCollected,
            isLoading = isLoading,
            isThinking = isThinking // 新增
        )
    }
    companion object {
        fun createUserMessage(content: String): Message {
            return Message(content = content, sender = SenderType.USER)
        }

        fun createAiMessage(content: String): Message {
            return Message(content = content, sender = SenderType.AI)
        }



    }
}