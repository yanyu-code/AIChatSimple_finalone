package com.example.aichat.util

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

object ApiConfig {
    private const val PREFS_NAME = "doubao_config"
    private const val KEY_API_KEY = "api_key"
    private const val KEY_MODEL_ID = "model_id"
    private const val KEY_BASE_URL = "base_url"

    // 默认配置
    private const val DEFAULT_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3/"
    private const val DEFAULT_MODEL_ID = "doubao-seed-1-6-251015"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // API Key
    fun saveApiKey(apiKey: String) {
        prefs.edit().putString(KEY_API_KEY, apiKey).apply()
    }

    fun getApiKey(): String {
        return prefs.getString(KEY_API_KEY, "") ?: ""
    }



    // Model ID
    fun saveModelId(modelId: String) {
        prefs.edit().putString(KEY_MODEL_ID, modelId).apply()
    }

    fun getModelId(): String {
        return prefs.getString(KEY_MODEL_ID, DEFAULT_MODEL_ID) ?: DEFAULT_MODEL_ID
    }

    // Base URL
    fun saveBaseUrl(baseUrl: String) {
        prefs.edit { putString(KEY_BASE_URL, baseUrl) }
    }

    fun getBaseUrl(): String {
        return prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL
    }

    // 检查配置
    fun isConfigured(): Boolean {
        return getApiKey().isNotBlank() && getModelId().isNotBlank()
    }

    // 获取配置信息
    fun getConfigInfo(): String {
        val apiKey = getApiKey()
        val modelId = getModelId()
        val baseUrl = getBaseUrl()

        return """
            配置状态: ${if (isConfigured()) "✅ 已配置" else "❌ 未配置"}
            API Key: ${if (apiKey.isNotBlank()) "✅ (长度: ${apiKey.length})" else "❌ 未设置"}
            模型ID: $modelId
            Base URL: $baseUrl
        """.trimIndent()
    }

    // 重置配置
    fun reset() {
        prefs.edit().clear().apply()
    }



}