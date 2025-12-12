package com.example.aichat.ohr

import android.content.Context
import android.view.MotionEvent
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import android.util.Log
import kotlin.math.exp

/**
 * 适配参考项目的序列模型
 * 输入: [1, 9, 6] - 9个时间步，每个时间步6个特征
 * 输出: [1, 1] - 右手概率（sigmoid输出，0-1）
 */
class ReferenceModelAdapter(context: Context) {

    companion object {

        private const val TAG = "ReferenceModelAdapter"
        const val MODEL_NAME = "mymodel.tflite"


        // 根据模型分析结果设置
        const val BATCH_SIZE = 1
        const val SEQUENCE_LENGTH = 9
        const val FEATURE_SIZE = 6

        // 特征顺序
        const val FEATURE_X = 0
        const val FEATURE_Y = 1
    }

    private var interpreter: Interpreter? = null

    // 历史触摸事件队列
    private val touchHistory = ArrayDeque<FloatArray>(SEQUENCE_LENGTH)

    // 检测结果历史队列
    private val detectionHistory = mutableListOf<Pair<Boolean, Float>>()

    // 上次触摸时间，用于计算时间间隔
    private var lastTouchTime: Long = 0

    // 历史输出概率记录
    private val probabilityHistory = mutableListOf<Float>()
    private val MAX_HISTORY_SIZE = 5 // 保存最近5次检测结果

    // 触摸位置记录（用于辅助判断）
    private val touchPositions = mutableListOf<Pair<Float, Float>>()  // (x, y)
    private var screenWidth: Int = 0
    private var screenHeight: Int = 0

    // 辅助判断：基于触摸位置的简单逻辑
    private fun getHandFromTouchPosition(x: Float): Boolean {
        // 简单逻辑：触摸在屏幕右边50%区域是右手
        return x > screenWidth * 0.5
    }

    /**
     * 增强版检测：结合模型输出和触摸位置
     */
    fun enhancedDetectFromHistory(screenWidth: Int, screenHeight: Int): Pair<Boolean, Float> {
        this.screenWidth = screenWidth
        this.screenHeight = screenHeight

        // 1. 获取模型原始输出
        val (modelIsRightHand, modelConfidence) = detectFromHistory()
        val modelProbability = if (modelIsRightHand) modelConfidence else 1 - modelConfidence

        // 2. 保存到历史记录
        probabilityHistory.add(modelProbability)
        if (probabilityHistory.size > MAX_HISTORY_SIZE) {
            probabilityHistory.removeAt(0)
        }

        // 3. 计算触摸位置辅助判断
        val positionBasedProbability = calculatePositionBasedProbability()

        // 4. 融合两种判断（加权平均）
        val finalProbability = if (probabilityHistory.size >= 5) {
            // 如果有足够的历史数据，使用加权融合
            val modelWeight = 0.7f  // 模型权重70%
            val positionWeight = 0.3f  // 位置权重30%

            val avgModelProbability = probabilityHistory.average().toFloat()
            (avgModelProbability * modelWeight + positionBasedProbability * positionWeight)
        } else {
            // 数据不足时，主要依赖位置
            positionBasedProbability
        }

        // 5. 添加置信度增强（如果历史数据稳定）
        val enhancedConfidence = enhanceConfidence(finalProbability)

        val isRightHand = finalProbability > 0.5
        val confidence = if (isRightHand) enhancedConfidence else 1 - enhancedConfidence

        println("🤖 增强检测 - 模型: ${"%.3f".format(modelProbability)}, 位置: ${"%.3f".format(positionBasedProbability)}, 最终: ${"%.3f".format(finalProbability)}, 置信度: ${"%.2f".format(confidence)}")

        return Pair(isRightHand, confidence.coerceIn(0.5f, 1.0f))
    }

    /**
     * 基于触摸位置计算概率
     */
    private fun calculatePositionBasedProbability(): Float {
        if (touchPositions.isEmpty()) return 0.5f

        // 计算最近触摸的平均位置
        val recentPositions = touchPositions.takeLast(5)
        val avgX = recentPositions.map { it.first }.average()

        // 归一化到0-1
        val normalizedX = (avgX / screenWidth.toDouble()).coerceIn(0.0, 1.0).toFloat()

        // 右侧触摸越多，右手概率越高（S型曲线）
        val probability = 1 / (1 + exp(-10 * (normalizedX - 0.5))).toFloat()

        return probability.coerceIn(0.3f, 0.7f)  // 限制在30-70%，不极端
    }

    /**
     * 增强置信度（如果历史数据稳定）
     */
    private fun enhanceConfidence(probability: Float): Float {
        if (probabilityHistory.size < 3) return probability

        // 计算历史数据的方差
        val variance = calculateVariance(probabilityHistory)

        // 方差小说明稳定，可以提高置信度
        val stability = 1.0f - (variance * 10).coerceIn(0f, 1f)

        // 调整概率：如果稳定，向0或1靠拢
        val adjustedProbability = if (probability > 0.5) {
            val diff = probability - 0.5f
            // 防止diff为0的情况
            if (diff <= 0.001f) 0.5f
            else 0.5f + diff * (1 + stability * 0.5f)
        } else if (probability < 0.5) {
            val diff = 0.5f - probability
            // 防止diff为0的情况
            if (diff <= 0.001f) 0.5f
            else 0.5f - diff * (1 + stability * 0.5f)
        } else {
            // probability == 0.5 的情况
            0.5f
        }

        return adjustedProbability.coerceIn(0f, 1f)
    }

    private fun calculateVariance(values: List<Float>): Float {
        if (values.size < 2) return 0f
        val mean = values.average()
        // 防止除零
        if (mean == 0.0 && values.all { it == 0f }) return 0f
        val sum = values.sumOf { (it - mean) * (it - mean) }
        return (sum / values.size).toFloat()
    }

    // 检测结果回调
    interface DetectionListener {
        fun onDetectionResult(isRightHand: Boolean, confidence: Float, collectedSamples: Int)
        fun onDetectionError(error: String)
    }

    private var listener: DetectionListener? = null

    init {
        try {
            interpreter = createInterpreter(context)
            Log.d(TAG, "✅ 序列模型加载成功")
            Log.d(TAG, "  输入形状: [1, $SEQUENCE_LENGTH, $FEATURE_SIZE]")
            Log.d(TAG, "  输出形状: [1, 1]")
            Log.d(TAG, "  特征顺序: [x, y, w, h, density, dtime]")

            // 检查模型是否真的加载了
            if (interpreter == null) {
                Log.e(TAG, "❌ 解释器创建失败，interpreter为null")
            } else {
                Log.d(TAG, "✅ 解释器创建成功")
            }

        } catch (e: Exception) {
            Log.e(TAG, "❌ 模型加载失败: ${e.message}", e)
        }
    }

    /**
     * 添加触摸事件并检测
     * @return Pair(是否右手, 置信度, 已收集样本数)
     */
    /**
     * 添加触摸事件并检测（异步版本）
     */
    fun addTouchAndDetect(
        event: MotionEvent,
        screenWidth: Int,
        screenHeight: Int
    ): Triple<Boolean, Float, Int> {
        // 1. 计算时间间隔
        val currentTime = System.currentTimeMillis()
        val dtime = if (lastTouchTime > 0&& currentTime - lastTouchTime < 50) {
            return Triple(true, 0.5f, touchHistory.size)
        } else {
            0f
        }
        lastTouchTime = currentTime

        // 2. 提取特征
        val features = extractFeaturesFromEvent(event, screenWidth, screenHeight, dtime)

        Log.d(TAG, "提取特征: ${features.joinToString(", ") { "%.4f".format(it) }}")

        // 3. 添加到历史队列
        touchHistory.addLast(features)
        if (touchHistory.size > SEQUENCE_LENGTH) {
            touchHistory.removeFirst()
        }

        // 记录触摸位置
        touchPositions.add(Pair(event.x, event.y))
        if (touchPositions.size > 20) {
            touchPositions.removeAt(0)
        }

        // 4. 保持队列大小为SEQUENCE_LENGTH（滑动窗口）
        if (touchHistory.size > SEQUENCE_LENGTH) {
            touchHistory.removeFirst()
        }

        Log.d(TAG, "历史队列大小: ${touchHistory.size}/$SEQUENCE_LENGTH")

        // 5. 如果收集了足够的样本，进行检测
        return if (touchHistory.size == SEQUENCE_LENGTH) {
            Log.d(TAG, "✅ 收集足够样本，开始检测")
            // 异步检测，避免阻塞主线程
            asyncDetectFromHistory()
            Triple(true, 0.5f, SEQUENCE_LENGTH)  // 先返回默认值
        } else {
            Triple(true, 0.5f, touchHistory.size)
        }
    }

    /**
     * 异步检测
     */
    private fun asyncDetectFromHistory() {
        // 使用线程池或协程执行异步任务
        Thread {
            try {
                val (isRightHand, confidence) = detectFromHistory()

                // 通过Handler或runOnUiThread在主线程更新UI
                val handler = android.os.Handler(android.os.Looper.getMainLooper())
                handler.post {
                    listener?.onDetectionResult(isRightHand, confidence, SEQUENCE_LENGTH)
                }
            } catch (e: Exception) {
                println("❌ 异步检测失败: ${e.message}")
                e.printStackTrace()
            }
        }.start()
    }


    /**
     * 从历史数据中检测左右手（加权版本）
     */
    private fun detectFromHistory(): Pair<Boolean, Float> {
        if (interpreter == null) {
            return Pair(true, 0.5f)
        }

        try {
            // 1. 输入数据标准化（新增）
            val normalizedHistory = touchHistory.map { features ->
                // 对每个特征进行Z-score标准化（需要预先计算均值和标准差）
                floatArrayOf(
                    (features[0] - 0.5f) / 0.3f,  // 假设x坐标均值0.5，标准差0.3
                    (features[1] - 0.5f) / 0.3f,  // 假设y坐标均值0.5，标准差0.3
                    (features[2] - 0.1f) / 0.1f,  // 宽度特征标准化
                    (features[3] - 0.1f) / 0.1f,  // 高度特征标准化
                    (features[4] - 0.5f) / 0.3f,  // 压力特征标准化
                    (features[5] - 0.2f) / 0.2f   // 时间间隔标准化
                )
            }

            // 2. 准备输入数据
            val inputBuffer = ByteBuffer.allocateDirect(
                BATCH_SIZE * SEQUENCE_LENGTH * FEATURE_SIZE * 4
            ).order(ByteOrder.nativeOrder())

            normalizedHistory.forEach { features ->
                features.forEach { inputBuffer.putFloat(it) }
            }

            // 3. 填充数据
            for (timeStep in 0 until SEQUENCE_LENGTH) {
                val features = touchHistory.toList()[timeStep]
                features.forEach { inputBuffer.putFloat(it) }
            }

            // 4. 运行推理
            val outputArray = Array(1) { FloatArray(1) }
            interpreter?.run(inputBuffer, outputArray)

            // 5. 解析结果
            val outputValue = outputArray[0][0]
            val rightHandProbability = outputValue.coerceIn(0f, 1f)

            // 6. 加权处理：结合历史结果
            val isRightHand = rightHandProbability > 0.5
            val confidence = if (isRightHand) rightHandProbability else 1 - rightHandProbability


            // 添加到历史记录
            detectionHistory.add(Pair(isRightHand, confidence))
            if (detectionHistory.size > MAX_HISTORY_SIZE) {
                detectionHistory.removeAt(0)
            }

            // 6. 计算加权平均结果（最近的结果权重更高）
            return calculateWeightedResult()

        } catch (e: Exception) {
            println("❌ 序列推断失败: ${e.message}")
            return Pair(true, 0.5f)
        }
    }

    /**
     * 计算加权平均结果
     */
    // 修改calculateWeightedResult方法
    private fun calculateWeightedResult(): Pair<Boolean, Float> {
        if (detectionHistory.isEmpty()) {
            return Pair(true, 0.5f)
        }

        // 指数加权（更强调最近的结果）
        val totalWeight = (1 until detectionHistory.size).sumOf { Math.pow(2.0, it.toDouble()) }
        var rightScore = 0.0
        var leftScore = 0.0

        detectionHistory.forEachIndexed { index, (isRightHand, confidence) ->
            val weight = if (index == detectionHistory.size - 1) 10.0 else 1.0

            if (isRightHand) {
                rightScore += confidence * weight
            } else {
                leftScore += confidence * weight
            }
        }

        // 增加置信度阈值过滤
        val threshold = 0.6f
        return when {
            rightScore > leftScore && rightScore > threshold -> Pair(true, rightScore.toFloat())
            leftScore > rightScore && leftScore > threshold -> Pair(false, leftScore.toFloat())
            else -> {
                // 低置信度时使用位置辅助判断
                val lastX = touchPositions.lastOrNull()?.first ?: 0f
                val posBased = getHandFromTouchPosition(lastX)
                Pair(posBased, 0.6f) // 给一个中等置信度
            }
        }
    }
    /**
     * 清空检测历史
     */
    fun clearDetectionHistory() {
        detectionHistory.clear()
    }

    /**
     * 获取当前检测稳定性
     */
    fun getDetectionStability(): Float {
        if (detectionHistory.size < 2) return 0f

        // 检查最近几次检测是否一致
        val recentResults = detectionHistory.takeLast(3)
        val firstResult = recentResults.first().first
        val sameCount = recentResults.count { it.first == firstResult }

        return sameCount.toFloat() / recentResults.size
    }


    /**
     * 从MotionEvent提取6个特征（顺序必须与notebook一致）
     */
    private fun extractFeaturesFromEvent(
        event: MotionEvent,
        screenWidth: Int,
        screenHeight: Int,
        dtime: Float  // 时间间隔（毫秒）
    ): FloatArray {
        // 获取触摸椭圆的半长轴和半短轴（API 29+）
        val touchMajor = event.getTouchMajor()
        val touchMinor = event.getTouchMinor()

        // 如果无法获取触摸椭圆尺寸，使用size近似
        val width = if (touchMajor > 0) touchMajor else event.size * screenWidth
        val height = if (touchMinor > 0) touchMinor else event.size * screenHeight

        // 新增：计算速度特征（基于前后位置差和时间差）
        val velocityX = if (touchHistory.isNotEmpty() && dtime > 0) {
            (event.x - touchHistory.last()[FEATURE_X] * screenWidth) / dtime
        } else 0f

        val velocityY = if (touchHistory.isNotEmpty() && dtime > 0) {
            (event.y - touchHistory.last()[FEATURE_Y] * screenHeight) / dtime
        } else 0f

        // 对速度进行归一化处理
        val maxSpeed = screenWidth.coerceAtLeast(screenHeight).toFloat() / 100 // 合理最大值
        val normVelocityX = (velocityX / maxSpeed).coerceIn(-1f, 1f)
        val normVelocityY = (velocityY / maxSpeed).coerceIn(-1f, 1f)

        // 3. 创建特征数组
        val features = floatArrayOf(
            // 1. 归一化x坐标 (0-1)
            event.x / screenWidth,

            // 2. 归一化y坐标 (0-1)
            event.y / screenHeight,

            // 3. 归一化宽度 (0-1)
            (width / screenWidth).coerceIn(0f, 1f),

            // 4. 归一化高度 (0-1)
            (height / screenHeight).coerceIn(0f, 1f),

            // 5. 压力/密度 (0-1)
            event.pressure.coerceIn(0f, 1f),

            // 6. 时间间隔（秒）- 转换为秒
            (dtime / 1000f).coerceIn(0f, 1f)


        )

        // 4. 打印调试信息
        Log.d(TAG, "🎯 提取特征:")
        Log.d(TAG, "  x: ${features[0]} (原始: ${event.x})")
        Log.d(TAG, "  y: ${features[1]} (原始: ${event.y})")
        Log.d(TAG, "  w: ${features[2]} (原始: $width)")
        Log.d(TAG, "  h: ${features[3]} (原始: $height)")
        Log.d(TAG, "  p: ${features[4]} (原始: ${event.pressure})")
        Log.d(TAG, "  t: ${features[5]} (原始: ${dtime}ms)")

        return features
    }

    /**
     * 设置检测监听器
     */
    fun setDetectionListener(listener: DetectionListener) {
        this.listener = listener
        Log.d(TAG, "✅ 设置检测监听器")
    }

    /**
     * 清空历史数据
     */
    fun clearHistory() {
        touchHistory.clear()
        lastTouchTime = 0
        Log.d(TAG, "🗑️ 清空历史数据")
    }

    /**
     * 获取当前收集的样本数
     */
    fun getCollectedSamples(): Int {
        return touchHistory.size
    }

    /**
     * 获取历史特征（用于调试）
     */
    fun getHistoryFeatures(): List<FloatArray> {
        return touchHistory.toList()
    }

    /**
     * 手动触发检测（使用当前历史数据）
     */
    fun manualDetect(): Pair<Boolean, Float> {
        Log.d(TAG, "🔍 手动触发检测，历史大小: ${touchHistory.size}")
        return if (touchHistory.size == SEQUENCE_LENGTH) {
            detectFromHistory()
        } else {
            Log.d(TAG, "❌ 样本不足: ${touchHistory.size}/$SEQUENCE_LENGTH")
            Pair(true, 0.5f)
        }
    }

    fun setManualPreference(isRightHand: Boolean) {
        // 模拟高置信度的检测结果
        val confidence = 0.95f
        Log.d(TAG, "🤖 手动设置偏好: ${if (isRightHand) "右手" else "左手"}")
        listener?.onDetectionResult(isRightHand, confidence, SEQUENCE_LENGTH)
    }
    /**
     * 创建解释器
     */
    private fun createInterpreter(context: Context): Interpreter {
        Log.d(TAG, "📁 尝试加载模型文件: models/$MODEL_NAME")


        val model = try {
            loadModelFile(context, "models/$MODEL_NAME")
        } catch (e: Exception) {
            Log.e(TAG, "尝试路径 models/$MODEL_NAME 失败: ${e.message}")
            // 尝试直接加载
            try {
                Log.d(TAG, "📁 尝试加载模型文件: $MODEL_NAME")
                loadModelFile(context, MODEL_NAME)
            } catch (e2: Exception) {
                Log.e(TAG, "尝试路径 $MODEL_NAME 也失败: ${e2.message}")
                throw e2
            }
        }

        val options = Interpreter.Options().apply {
            setNumThreads(4)
        }

        return Interpreter(model, options)
    }

    /**
     * 加载模型文件
     */
    private fun loadModelFile(context: Context, path: String): ByteBuffer {
        Log.d(TAG, "🔍 加载模型文件: $path")

        try {
            // 列出assets下的所有文件，帮助调试
            val assetManager = context.assets
            val files = assetManager.list("")
            Log.d(TAG, "📁 assets根目录文件: ${files?.joinToString(", ")}")

            val modelFiles = assetManager.list("models")
            Log.d(TAG, "📁 models目录文件: ${modelFiles?.joinToString(", ")}")

            val fileDescriptor = assetManager.openFd(path)
            val inputStream = FileInputStream(fileDescriptor.fileDescriptor)
            val fileChannel = inputStream.channel
            val startOffset = fileDescriptor.startOffset
            val declaredLength = fileDescriptor.declaredLength

            Log.d(TAG, "✅ 找到模型文件: $path")
            Log.d(TAG, "📊 模型文件大小: ${declaredLength} bytes")

            return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength)
        } catch (e: Exception) {
            Log.e(TAG, "❌ 加载模型文件失败: ${e.message}", e)
            throw e
        }
    }
    /**
     * 释放资源
     */
    fun close() {
        interpreter?.close()
        interpreter = null
        touchHistory.clear()
        Log.d(TAG, "🔒 释放资源")
    }

    /**
     * 获取模型信息
     */
    fun getModelInfo(): String {
        return """
            模型信息:
            - 名称: OperatingHandRecognition
            - 类型: Conv1D 序列模型
            - 输入: [1, 9, 6] (9个时间步 × 6个特征)
            - 输出: [1, 1] (右手概率)
            - 特征: [x, y, w, h, density, dtime]
            - 状态: ${if (interpreter != null) "已加载" else "未加载"}
            - 样本数: ${touchHistory.size}/$SEQUENCE_LENGTH
        """.trimIndent()
    }
}