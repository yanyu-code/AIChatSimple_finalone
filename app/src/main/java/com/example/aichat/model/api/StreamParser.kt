package com.example.aichat.util

import android.util.Log
import com.example.aichat.model.api.StreamResponse
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay

import okhttp3.ResponseBody
import java.io.BufferedReader
import java.io.InputStreamReader

object StreamParser {
    private const val TAG = "StreamParser"
    private val gson = Gson()

    /**
     * 解析流式响应
     * @param responseBody 响应体
     * @return Flow<String> 每个字符串是累积的AI回复
     */
    fun parseStreamResponse(responseBody: ResponseBody): Flow<String> = flow {
        val reader = BufferedReader(InputStreamReader(responseBody.byteStream()))
        var accumulatedText = StringBuilder()

        try {
            reader.useLines { lines ->
                lines.forEach { line ->
                    // 跳过空行
                    if (line.trim().isEmpty()) return@forEach

                    // 检查是否为数据行
                    if (line.startsWith("data: ")) {
                        val data = line.substring(6)  // 去掉"data: "

                        // 检查是否为结束标记
                        if (data == "[DONE]") {
                            Log.d(TAG, "流式响应结束")
                            return@forEach
                        }

                        // 解析JSON
                        try {
                            val streamResponse = gson.fromJson(data, StreamResponse::class.java)

                            // 获取内容增量
                            val content = streamResponse.choices.firstOrNull()?.delta?.content
                            if (!content.isNullOrBlank()) {
                                accumulatedText.append(content)
                                emit(accumulatedText.toString())
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "解析JSON失败: $data", e)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "流式响应处理失败", e)
            throw e
        } finally {
            responseBody.close()
        }
    }

    /**
     * 模拟逐字输出效果
     * @param fullText 完整文本
     * @param delayPerChar 每个字符的延迟（毫秒）
     * @return Flow<String> 逐字输出的文本流
     */
    fun simulateTypewriterEffect(fullText: String): Flow<String> = flow {
        println("🎯 [StreamParser] 开始打字机效果，文本长度: ${fullText.length}")

        // 智能分段输出
        val chunks = splitTextIntoSegments(fullText)
        var accumulatedText = StringBuilder()

        // 初始延迟，让用户看到"思考中"
        delay(500)

        for ((index, chunk) in chunks.withIndex()) {
            // 添加到累计文本
            if (accumulatedText.isNotEmpty() && !chunk.startsWith("。") && !chunk.startsWith("!") &&
                !chunk.startsWith("？") && !chunk.startsWith(".") && !chunk.startsWith("!") && !chunk.startsWith("?")) {
                accumulatedText.append(" ")
            }
            accumulatedText.append(chunk)

            // 发送当前文本
            val displayText = accumulatedText.toString()
            println("🎯 [StreamParser] 输出第${index + 1}/${chunks.size}段: ${displayText.take(40)}...")
            emit(displayText)

            // 根据段落的特性调整延迟
            val delayTime = calculateDelayForChunk(chunk)
            delay(delayTime)
        }

        println("🎯 [StreamParser] 打字机效果完成，共输出${chunks.size}段")
    }

    // 将文本智能分割成段，用于分批输出

    private fun splitTextIntoSegments(text: String): List<String> {
        // 如果文本很短，直接返回
        if (text.length <= 15) {
            return listOf(text)
        }

        val segments = mutableListOf<String>()
        var currentSegment = StringBuilder()

        // 按标点符号优先分割
        val punctuation = listOf("。", "！", "？", "；", "，", ".", "!", "?", ";", ",")
        val words = text.split(" ")

        for (word in words) {
            currentSegment.append(word)

            // 检查当前词是否包含标点
            val hasPunctuation = punctuation.any { word.contains(it) }

            // 分割条件：
            // 1. 包含标点符号
            // 2. 当前段长度超过15个字符
            // 3. 是"你"、"我"等短词单独成段，避免过长
            if (hasPunctuation || currentSegment.length >= 15 ||
                word in listOf("你", "我", "他", "她", "它", "这", "那", "的", "了", "呢", "吗")) {

                segments.add(currentSegment.toString())
                currentSegment = StringBuilder()
            } else {
                currentSegment.append(" ")
            }
        }

        // 添加最后一段
        if (currentSegment.isNotEmpty()) {
            segments.add(currentSegment.toString())
        }

        // 合并过短的段
        return mergeShortSegments(segments)
    }

    //根据段落的特性计算延迟时间

    private fun calculateDelayForChunk(chunk: String): Long {
        return when {
            // 包含句子结束标点，延迟更长
            chunk.contains("。") || chunk.contains("！") || chunk.contains("？") ||
                    chunk.contains(".") || chunk.contains("!") || chunk.contains("?") -> 400L

            // 包含逗号等中间标点
            chunk.contains("，") || chunk.contains("；") || chunk.contains(",") || chunk.contains(";") -> 250L

            // 一般段落
            chunk.length <= 8 -> 180L
            chunk.length <= 15 -> 220L
            else -> 280L
        }
    }

    //合并过短的段落，避免更新太频繁

    private fun mergeShortSegments(segments: List<String>): List<String> {
        if (segments.size <= 2) return segments

        val merged = mutableListOf<String>()
        var tempSegment = StringBuilder()

        for (segment in segments) {
            // 如果当前段很短，合并到下一个段
            if (tempSegment.isNotEmpty() && segment.length <= 6) {
                tempSegment.append(" ").append(segment)
            } else if (tempSegment.isEmpty() && segment.length <= 6) {
                tempSegment.append(segment)
            } else {
                if (tempSegment.isNotEmpty()) {
                    merged.add(tempSegment.toString())
                    tempSegment = StringBuilder()
                }
                merged.add(segment)
            }
        }

        if (tempSegment.isNotEmpty()) {
            merged.add(tempSegment.toString())
        }

        return merged
    }

}