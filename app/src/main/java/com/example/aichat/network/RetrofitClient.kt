package com.example.aichat.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {
    private const val BASE_URL = "https://ark.cn-beijing.volces.com/api/v3/"

    // 创建OkHttpClient
    private fun getOkHttpClient(): OkHttpClient {
        val loggingInterceptor = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BODY  // 查看完整的请求和响应
        }

        return OkHttpClient.Builder()
            .connectTimeout(120, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .addInterceptor(loggingInterceptor)
            .addInterceptor { chain ->
                val originalRequest = chain.request()
                val requestBuilder = originalRequest.newBuilder()
                    .header("Accept", "application/json")

                // 打印请求信息
                println("🌐 [NETWORK] 请求URL: ${originalRequest.url}")
                println("🌐 [NETWORK] 请求方法: ${originalRequest.method}")

                chain.proceed(requestBuilder.build())
            }
            .build()
    }

    // 创建Retrofit实例
    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(getOkHttpClient())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    // 获取ApiService实例
    val apiService: ApiService by lazy {
        retrofit.create(ApiService::class.java)
    }
}