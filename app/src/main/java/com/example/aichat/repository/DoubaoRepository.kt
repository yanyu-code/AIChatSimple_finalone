package com.example.aichat.repository

import com.example.aichat.model.api.DoubaoRequest
import com.example.aichat.model.api.DoubaoResponse
import com.example.aichat.network.ApiService
import com.example.aichat.util.ApiConfig
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

import com.example.aichat.util.StreamParser

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class DoubaoRepository(private val apiService: ApiService) {

    companion object {
        private const val TAG = "DoubaoRepository"
    }

    // 添加这个方法判断API是否配置
    fun isApiConfigured(): Boolean {
        return ApiConfig.getApiKey().isNotBlank()
    }

    suspend fun sendMessage(userMessage: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                println("🔵 [$TAG] 开始发送消息到豆包API")
                println("🔵 [$TAG] 用户消息: $userMessage")

                // 获取配置
                val apiKey = ApiConfig.getApiKey()
                val modelId = ApiConfig.getModelId()

                if (apiKey.isBlank()) {
                    println("🔴 [$TAG] API Key未配置，使用模拟模式")
                    return@withContext simulateResponse(userMessage)
                }

                println("🔵 [$TAG] 使用模型: $modelId")
                println("🔵 [$TAG] API Key长度: ${apiKey.length}")

                // 构建请求
                val request = DoubaoRequest(
                    model = modelId,
                    messages = buildMessages(userMessage)
                )

                val requestJson = Gson().toJson(request)
                println("🔵 [$TAG] 请求JSON: $requestJson")

                // 发送请求
                val authHeader = "Bearer $apiKey"
                println("🔵 [$TAG] 认证头: ${authHeader.take(20)}...")

                val response = apiService.chatCompletion(
                    auth = authHeader,
                    request = request
                )

                println("🔵 [$TAG] 响应状态码: ${response.code()}")
                println("🔵 [$TAG] 响应是否成功: ${response.isSuccessful}")

                if (response.isSuccessful) {
                    val responseBody = response.body()
                    if (responseBody != null) {
                        println("🔵 [$TAG] 响应完整JSON: ${Gson().toJson(responseBody)}")

                        // 提取AI回复
                        val aiResponse = extractAiResponse(responseBody)
                        if (aiResponse.isNotEmpty()) {
                            println("🟢 [$TAG] AI回复成功: ${aiResponse.take(50)}...")
                            Result.success(aiResponse)
                        } else {
                            println("🟡 [$TAG] AI回复为空")
                            Result.success("抱歉，我没有收到回复内容")
                        }
                    } else {
                        println("🔴 [$TAG] 响应体为空")
                        Result.failure(Exception("API返回空响应体"))
                    }
                } else {
                    val errorCode = response.code()
                    val errorBody = response.errorBody()?.string() ?: "无错误信息"

                    println("🔴 [$TAG] API请求失败: $errorCode")
                    println("🔴 [$TAG] 错误信息: $errorBody")

                    when (errorCode) {
                        401 -> Result.failure(Exception("API Key无效或已过期"))
                        403 -> Result.failure(Exception("没有权限访问此模型"))
                        404 -> Result.failure(Exception("模型不存在或URL错误"))
                        429 -> Result.failure(Exception("请求频率超限"))
                        else -> Result.failure(Exception("API请求失败 ($errorCode): $errorBody"))
                    }
                }
            } catch (e: JsonSyntaxException) {
                println("🔴 [$TAG] JSON解析错误: ${e.message}")
                Result.failure(Exception("响应格式错误: ${e.message}"))
            } catch (e: HttpException) {
                println("🔴 [$TAG] HTTP异常: ${e.message}")
                Result.failure(Exception("网络请求异常: ${e.message}"))
            } catch (e: Exception) {
                println("🔴 [$TAG] 未知异常: ${e.message}")
                e.printStackTrace()
                Result.failure(Exception("请求失败: ${e.message}"))
            }
        }
    }

    private fun buildMessages(userMessage: String): List<DoubaoRequest.Message> {
        return listOf(
            // 系统提示词
            DoubaoRequest.Message(
                role = "system",
                content = "你是一个有用且友好的AI助手，请用中文回答用户的问题。"
            ),
            // 用户消息
            DoubaoRequest.Message(
                role = "user",
                content = userMessage
            )
        )
    }

    private fun extractAiResponse(response: DoubaoResponse): String {
        return response.choices?.firstOrNull()?.message?.content ?: ""
    }

    private fun simulateResponse(userMessage: String): Result<String> {
        // 模拟延迟
        Thread.sleep(1500)

        val responses = listOf(
            "我理解你说的是：\"$userMessage\"。作为豆包AI助手，我会尽力为你提供帮助。",
            "关于\"${userMessage.take(20)}...\"，这是一个很好的问题！让我为你详细解答。",
            "感谢你的提问！我正在使用模拟模式回复。要使用真实的豆包API，请配置API Key和Model ID。",
            "🔧 提示：此回复来自模拟模式。要体验真实的豆包AI，请在设置中配置API Key。",
            "我收到了你的消息：\"${userMessage.take(30)}...\"。配置真实API后，我将使用豆包大模型为你生成更智能的回复。"
        )

        return Result.success(responses.random())
    }

    //新增方法：流式响应
    fun sendMessageStream(userMessage: String): Flow<String> = flow {
        val apiKey = ApiConfig.getApiKey()
        val modelId = ApiConfig.getModelId()

        if (apiKey.isBlank()) {
            println("🔴 [$TAG] API Key未配置，使用模拟流式模式")
            simulateStreamResponse(userMessage).collect { emit(it) }
            return@flow
        }

        try {
            println("🔵 [$TAG] 开始流式请求")

            // 构建流式请求
            val request = DoubaoRequest(
                model
                = modelId,
                messages
                = buildMessages(userMessage),
                stream
                = true  // 启用流式
            )

            val authHeader = "Bearer $apiKey"
            println("🔵 [$TAG] 发送流式请求")

            val response = apiService.chatCompletionStream(
                auth
                = authHeader,
                request
                =
                    request
            )

            if (response.isSuccessful && response.body() != null) {
                println("🟢 [$TAG] 流式请求成功，开始解析")

                // 使用StreamParser解析流式响应
                StreamParser
                    .parseStreamResponse(response.body()!!)
                    .collect { partialText ->
                        emit(partialText)
                    }

                println("🟢 [$TAG] 流式响应解析完成")
            } else {
                val errorCode = response.code()
                val errorBody = response.errorBody()?.string() ?: "无错误信息"
                println("🔴 [$TAG] 流式API请求失败: $errorCode, $errorBody")
                emit("[流式请求失败] 错误代码: $errorCode")
            }
        } catch (e: Exception) {
            println("🔴 [$TAG] 流式请求异常: ${e.message}")
            emit("[流式请求异常] ${e.message}")
        }
    }

    /**
     * 模拟流式响应（用于演示或API未配置时）
     */
    private fun simulateStreamResponse(userMessage: String): Flow<String> = flow {
        println("🎭 [$TAG] 开始模拟流式响应")

        // 生成模拟回复
        val fullText = when {
            userMessage
                .contains("你好") -> "你好！我是豆包AI助手，很高兴为你服务！"
            userMessage
                .contains("名字") -> "我是豆包AI，是字节跳动开发的AI助手。"
            userMessage
                .contains("天气") -> "今天天气不错，适合出门散步。"
            userMessage
                .contains("?") || userMessage.contains("？") -> "这是一个很好的问题！让我思考一下..."
            else -> "我收到了你的消息：\"${userMessage.take(30)}...\"\n我正在使用模拟流式模式回复。"
        }

        // 使用StreamParser模拟逐字输出
        StreamParser
            .simulateTypewriterEffect(fullText)
            .collect { partialText ->
                emit(partialText)
            }

        println("🎭 [$TAG] 模拟流式响应完成")
    }
}