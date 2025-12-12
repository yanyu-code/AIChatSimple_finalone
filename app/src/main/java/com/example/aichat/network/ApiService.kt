package com.example.aichat.network

import com.example.aichat.model.api.DoubaoRequest
import com.example.aichat.model.api.DoubaoResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

import okhttp3.ResponseBody
import retrofit2.http.Streaming  // 新增
interface ApiService {
    // 根据文档，端点是 "chat/completions"
    @POST("chat/completions")
    suspend fun chatCompletion(
        @Header("Authorization") auth: String,
        @Body request: DoubaoRequest
    ): Response<DoubaoResponse>

    // 新增：流式响应接口
    @POST("chat/completions")
    @Streaming
    suspend fun chatCompletionStream(
        @Header("Authorization") auth: String,
        @Body request:
        DoubaoRequest
    ): Response<ResponseBody>
}