package com.example.aichat.ui

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.aichat.R
import com.example.aichat.util.ApiConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ConfigActivity : AppCompatActivity() {

    private lateinit var etApiKey: EditText
    private lateinit var etModelId: EditText
    private lateinit var etBaseUrl: EditText
    private lateinit var tvConfigInfo: TextView
    private lateinit var btnSave: Button
    private lateinit var btnReset: Button
    private lateinit var btnClose: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_config)

        // 初始化ApiConfig
        ApiConfig.init(this)

        initViews()
        loadConfig()
        setupClickListeners()
        updateConfigInfo()
    }

    private fun initViews() {
        etApiKey = findViewById(R.id.etApiKey)
        etModelId = findViewById(R.id.etModelId)
        etBaseUrl = findViewById(R.id.etBaseUrl)
        tvConfigInfo = findViewById(R.id.tvConfigInfo)
        btnSave = findViewById(R.id.btnSave)
        btnReset = findViewById(R.id.btnReset)
        btnClose = findViewById(R.id.btnClose)
    }

    private fun loadConfig() {
        etApiKey.setText(ApiConfig.getApiKey())
        etModelId.setText(ApiConfig.getModelId())
        etBaseUrl.setText(ApiConfig.getBaseUrl())
    }

    private fun setupClickListeners() {
        btnSave.setOnClickListener {
            saveConfig()
        }



        btnReset.setOnClickListener {
            resetConfig()
        }

        btnClose.setOnClickListener {
            finish()
        }
    }

    private fun saveConfig() {
        val apiKey = etApiKey.text.toString().trim()
        val modelId = etModelId.text.toString().trim()
        val baseUrl = etBaseUrl.text.toString().trim()

        if (apiKey.isEmpty()) {
            Toast.makeText(this, "API Key不能为空", Toast.LENGTH_SHORT).show()
            return
        }

        if (modelId.isEmpty()) {
            Toast.makeText(this, "Model ID不能为空", Toast.LENGTH_SHORT).show()
            return
        }

        if (baseUrl.isEmpty()) {
            Toast.makeText(this, "Base URL不能为空", Toast.LENGTH_SHORT).show()
            return
        }

        ApiConfig.saveApiKey(apiKey)
        ApiConfig.saveModelId(modelId)
        ApiConfig.saveBaseUrl(baseUrl)

        updateConfigInfo()
        Toast.makeText(this, "配置保存成功", Toast.LENGTH_SHORT).show()
    }


    private fun resetConfig() {
        ApiConfig.reset()
        loadConfig()
        updateConfigInfo()
        Toast.makeText(this, "配置已重置", Toast.LENGTH_SHORT).show()
    }

    private fun updateConfigInfo() {
        val info = ApiConfig.getConfigInfo()
        tvConfigInfo.text = info
    }
}