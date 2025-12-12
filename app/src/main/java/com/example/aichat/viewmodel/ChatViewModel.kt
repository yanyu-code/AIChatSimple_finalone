package com.example.aichat.viewmodel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.aichat.model.Message
import com.example.aichat.repository.DoubaoRepository
import com.example.aichat.network.RetrofitClient
import com.example.aichat.util.ApiConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.buffer

class ChatViewModel : ViewModel() {

    // ========== 原有LiveData（完全不变）==========
    private val _messages = MutableLiveData<MutableList<Message>>()
    val messages: LiveData<MutableList<Message>> = _messages

    private val _isLoading = MutableLiveData<Boolean>()
    val isLoading: LiveData<Boolean> = _isLoading

    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    // 添加左右手识别相关
    private var currentHand: String = "right_hand"  // 默认右手

    // Repository
    private val repository = DoubaoRepository(RetrofitClient.apiService)

    // ========== 新增：流式相关变量 ==========
    private var currentStreamingMessageId: String? = null
    private var currentStreamJob: Job? = null
    private var useStreamingMode: Boolean = true  // 默认使用流式模式

    private var streamingMessageIndex: Int = -1  // 记录当前流式消息的索引

    //  新增：防抖相关变量
    private var lastUpdateTime: Long = 0  // 记录上次更新时间

    init {
        // 初始化消息列表，添加欢迎消息
        val initialMessages = mutableListOf(
            Message.createAiMessage("你好！我是AI助手，支持逐字输出效果。有什么可以帮你的吗？")
        )
        _messages.value = initialMessages
        _isLoading.value = false

        // 打印当前模式
        if (ApiConfig.isConfigured()) {
            println("✅ [ChatViewModel] 使用真实API模式")
        } else {
            println("🎭 [ChatViewModel] 使用模拟模式")
        }

        // 打印流式模式状态
        println("🌀 [ChatViewModel] 流式模式: $useStreamingMode")
    }


    // 发送消息
    fun sendMessage(content: String) {
        if (content.isBlank()) return

        // 如果使用流式模式，调用流式方法
        if (useStreamingMode) {
            sendMessageStream(content)
        } else {
            // 使用原有普通模式
            sendMessageNormal(content)
        }
    }

    private fun sendMessageNormal(content: String) {
        if (content.isBlank()) return

        // 添加用户消息
        val userMessage = Message.createUserMessage(content)
        addMessage(userMessage)

        // 设置加载状态
        _isLoading.value = true

        // 使用协程处理AI回复
        viewModelScope.launch {
            try {
                println("🚀 [ChatViewModel] 发送消息到AI: ${content.take(20)}...")
                val result = repository.sendMessage(content)

                when {
                    result.isSuccess -> {
                        val aiMessage = Message.createAiMessage(result.getOrNull() ?: "收到回复")
                        addMessage(aiMessage)
                        println("✅ [ChatViewModel] AI回复成功")
                    }
                    result.isFailure -> {
                        val errorMsg = result.exceptionOrNull()?.message ?: "未知错误"
                        _errorMessage.value = "AI回复失败: $errorMsg"
                        println("❌ [ChatViewModel] AI回复失败: $errorMsg")

                        // 添加错误消息
                        val errorMessage = Message.createAiMessage("抱歉，暂时无法连接到AI服务。请稍后再试。")
                        addMessage(errorMessage)
                    }
                }

            } catch (e: Exception) {
                _errorMessage.value = "发送失败: ${e.message}"
                println("❌ [ChatViewModel] 发送失败: ${e.message}")

                // 添加错误消息
                val errorMessage = Message.createAiMessage("网络连接出现问题。请检查网络后重试。")
                addMessage(errorMessage)
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun sendMessageStream(content: String) {
        if (content.isBlank()) return

        // 1. 先清空旧的思考消息（避免多个思考项）
        val currentMessages = _messages.value ?: mutableListOf()
        val oldThinkingIndex = currentMessages.indexOfFirst { it.isThinking }
        if (oldThinkingIndex != -1) {
            currentMessages.removeAt(oldThinkingIndex)
        }

        // 添加用户消息
        val userMessage = Message.createUserMessage(content)
        addMessage(userMessage)

        // 添加思考中的AI消息
        val thinkingMessage = Message.createAiMessage("").copy(
            isLoading = true,
            isThinking = true
        )
        currentMessages.add(thinkingMessage)

        // 设置加载状态
        _messages.value = currentMessages
        _isLoading.value = true

        // 取消之前的流式任务
        currentStreamJob?.cancel()
        currentStreamJob = null

        // 创建一条空的AI消息
        val aiMessage = Message.createAiMessage("")
        currentMessages.add(aiMessage)
        currentStreamingMessageId = aiMessage.id
        streamingMessageIndex = _messages.value?.indexOf(aiMessage) ?: -1

        // 记录当前消息的索引
        streamingMessageIndex = currentMessages.indexOf(aiMessage)

        // 启动流式响应任务
        currentStreamJob = viewModelScope.launch {
            try {
                println("🌀 [ChatViewModel] 开始流式请求")

                // 使用buffer优化流式接收
                repository.sendMessageStream(content)
                    .buffer(3)  // 缓冲3个元素，减少更新频率
                    .collect { partialText ->
                        updateStreamingMessageSmoothly(partialText)
                        delay(50)  // 稍微增加延迟，减少更新频率
                    }
                // 流式完成：修改思考消息状态为 false
                val currentMessages = _messages.value ?: mutableListOf()
                val thinkingIndex = currentMessages.indexOfFirst { it.isThinking }
                if (thinkingIndex != -1) {
                    val updatedThinkingMsg = currentMessages[thinkingIndex].copy(isThinking = false)
                    currentMessages[thinkingIndex] = updatedThinkingMsg
                    _messages.value = currentMessages
                }

            } catch (e: Exception) {
                // 异常时也修改思考状态
                val currentMessages = _messages.value ?: mutableListOf()
                val thinkingIndex = currentMessages.indexOfFirst { it.isThinking }
                if (thinkingIndex != -1) {
                    val updatedThinkingMsg = currentMessages[thinkingIndex].copy(isThinking = false)
                    currentMessages[thinkingIndex] = updatedThinkingMsg
                    _messages.value = currentMessages
                }
                _errorMessage.value = "流式请求失败: ${e.message}"
                println("❌ [ChatViewModel] 流式请求失败: ${e.message}")

                // 更新错误消息
                updateStreamingMessageSmoothly("抱歉，流式响应出现问题。")
            } finally {
                _isLoading.value = false
                currentStreamingMessageId = null
                currentStreamJob = null
                streamingMessageIndex = -1
            }
        }
    }

    // 平滑更新流式消息
    private fun updateStreamingMessageSmoothly(newContent: String) {
        val currentMessages = _messages.value ?: return

        // 如果索引有效，直接更新该位置
        if (streamingMessageIndex >= 0 && streamingMessageIndex < currentMessages.size) {
            val message = currentMessages[streamingMessageIndex]
            if (message.id == currentStreamingMessageId) {
                // 创建新列表并更新
                val newMessages = currentMessages.toMutableList()
                val updatedMessage = message.copy(content = newContent)
                newMessages[streamingMessageIndex] = updatedMessage

                val thinkingIndex = newMessages.indexOfFirst { it.isThinking }
                if (thinkingIndex != -1) {
                    newMessages.removeAt(thinkingIndex)
                }

                // 更新LiveData
                _messages.value = newMessages
                return
            }
        }

        // 回退到原来的方法
        updateStreamingMessage(newContent)
    }

    //  新增：更新流式消息
    private fun updateStreamingMessage(newContent: String) {
        val messageId = currentStreamingMessageId ?: return
        val currentMessages = _messages.value ?: return

        // 查找当前流式消息的索引
        val messageIndex = currentMessages.indexOfFirst { it.id == messageId }
        if (messageIndex == -1) {
            println("❌ [ChatViewModel] 找不到消息ID: $messageId")
            return
        }

        // 防抖：检查是否在短时间内频繁更新
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastUpdateTime < 100) {
            return
        }
        lastUpdateTime = currentTime

        // 创建新列表
        val newMessages = currentMessages.toMutableList()
        val message = newMessages[messageIndex]
        val updatedMessage = message.copy(content = newContent)
        newMessages[messageIndex] = updatedMessage

        val thinkingIndex = newMessages.indexOfFirst { it.isThinking }
        if (thinkingIndex != -1) {
            newMessages.removeAt(thinkingIndex)
        }

        // 更新LiveData，触发UI刷新
        _messages.value = newMessages
    }

    // 切换点赞状态
    fun toggleLike(messageId: String) {
        val currentMessages = _messages.value ?: return
        val index = currentMessages.indexOfFirst { it.id == messageId }

        if (index != -1) {
            // 创建新列表（不可变数据）
            val newMessages = currentMessages.toMutableList()
            val message = newMessages[index]
            val updatedMessage = message.copy(isLiked = !message.isLiked)
            newMessages[index] = updatedMessage

            // 更新LiveData，触发UI刷新
            _messages.value = newMessages

            // 打印日志，便于调试
            println("✅ [ChatViewModel] 切换点赞状态: 消息ID=$messageId, 位置=$index, 新状态=${updatedMessage.isLiked}")
        }
    }

    // 切换收藏状态
    fun toggleCollect(messageId: String) {
        val currentMessages = _messages.value ?: return
        val index = currentMessages.indexOfFirst { it.id == messageId }

        if (index != -1) {
            // 创建新列表
            val newMessages = currentMessages.toMutableList()
            val message = newMessages[index]
            val updatedMessage = message.copy(isCollected = !message.isCollected)
            newMessages[index] = updatedMessage

            // 更新LiveData，触发UI刷新
            _messages.value = newMessages

            // 打印日志，便于调试
            println("✅ [ChatViewModel] 切换收藏状态: 消息ID=$messageId, 位置=$index, 新状态=${updatedMessage.isCollected}")
        }
    }

    // 复制消息到剪贴板
    fun copyMessage(content: String, context: Context) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("AI消息", content)
        clipboard.setPrimaryClip(clip)
    }

    // 清除错误信息
    fun clearError() {
        _errorMessage.value = null
    }

    // 更新使用的手
    fun updateHand(hand: String) {
        currentHand = hand
    }

    // 添加消息到列表
    private fun addMessage(message: Message) {
        val currentMessages = _messages.value ?: mutableListOf()
        currentMessages.add(message)
        _messages.value = currentMessages
    }

    // 新增：清理资源
    override fun onCleared() {
        super.onCleared()
        // 取消流式任务
        currentStreamJob?.cancel()
        currentStreamJob = null
    }
}