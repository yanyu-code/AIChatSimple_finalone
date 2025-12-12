package com.example.aichat
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.aichat.adapter.ChatAdapter
import com.example.aichat.util.ApiConfig
import com.example.aichat.viewmodel.ChatViewModel
import kotlin.text.isNotEmpty
import com.example.aichat.ohr.ReferenceModelAdapter
import android.view.MotionEvent
import androidx.constraintlayout.widget.ConstraintLayout
import kotlin.collections.emptyList
import com.example.aichat.ui.ConfigActivity

class MainActivity : AppCompatActivity(), ReferenceModelAdapter.DetectionListener {
    companion object {
        private const val TAG = "MainActivity"
    }

    private lateinit var viewModel: ChatViewModel
    private lateinit var adapter: ChatAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var etMessage: EditText
    private lateinit var btnSend: Button
    private lateinit var btnSettings: ImageButton

    private lateinit var tvHandMode: TextView
    private lateinit var tvDetectionStatus: TextView

    private lateinit var modelAdapter: ReferenceModelAdapter
    private var isRightHandMode = true
    private var collectedSamples = 0

    // 记录当前滚动位置
    private var currentScrollPosition = -1
    private var currentScrollOffset = 0

    // 输入容器
    private lateinit var inputContainer: LinearLayout

    // 添加这些变量用于控制Toast频率和持续推理
    private var lastHandMode: Boolean = true
    private var lastToastTime: Long = 0
    private val TOAST_COOLDOWN = 3000L
    private var continuousDetectionEnabled = true

    private var consecutiveSameDetections = 0
    private val REQUIRED_CONSECUTIVE_DETECTIONS = 2

    // 去抖动相关
    private var detectionDebounceTime: Long = 0
    private val DEBOUNCE_DELAY = 1000L
    private var pendingHandMode: Boolean? = null
    private var pendingConfidence: Float = 0.5f
    private val leftTouchCount = mutableListOf<Long>()
    private val rightTouchCount = mutableListOf<Long>()

    // 手动滚动按钮相关
    private lateinit var btnScrollToBottom: ImageButton


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.activity_main)

        Log.d(TAG, " MainActivity onCreate开始 ")

        ApiConfig.init(this)

        Log.d(TAG, "初始化ReferenceModelAdapter...")
        modelAdapter = ReferenceModelAdapter(this)
        modelAdapter.setDetectionListener(this)
        Log.d(TAG, "模型适配器初始化完成")

        viewModel = ViewModelProvider(this)[ChatViewModel::class.java]
        Log.d(TAG, "ViewModel初始化完成")

        initViews()

        setupRecyclerView()

        setupObservers()

        setupClickListeners()

        setupKeyboardListener()

        setupTouchDetection()

        showCurrentMode()

        updateHandUI(isRightHandMode)

        // 监听输入框焦点变化
        etMessage.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                etMessage.requestFocus()
            }
        }
        tvDetectionStatus.text = "请触摸输入框开始左右手识别"
        startStabilityCheck()
        Log.d(TAG, "=== MainActivity onCreate结束 ===")
    }


    private fun initViews() {
        recyclerView = findViewById(R.id.rvChat)
        etMessage = findViewById(R.id.etMessage)
        btnSend = findViewById(R.id.btnSend)
        btnSettings = findViewById(R.id.btnSettings)
        tvHandMode = findViewById(R.id.tvHandMode)
        tvDetectionStatus = findViewById(R.id.tvDetectionStatus)
        inputContainer = findViewById(R.id.inputContainer)
        btnScrollToBottom = findViewById(R.id.btnScrollToBottom)
        btnScrollToBottom.visibility = View.GONE

        Log.d(TAG, "UI组件初始化完成")
        Log.d(TAG, "输入容器: $inputContainer")
        Log.d(TAG, "输入框: $etMessage")
        Log.d(TAG, "发送按钮: $btnSend")
    }

    private fun setupRecyclerView() {
        val layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
            // 添加这个可以优化性能
            recycleChildrenOnDetach = true
        }
        recyclerView.layoutManager = layoutManager
        // 优化RecyclerView性能
        recyclerView.setHasFixedSize(false)
        recyclerView.itemAnimator = null
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                val firstVisiblePosition = layoutManager.findFirstVisibleItemPosition()
                if (firstVisiblePosition >= 0) {
                    val firstVisibleView = layoutManager.findViewByPosition(firstVisiblePosition)
                    currentScrollPosition = firstVisiblePosition
                    currentScrollOffset = firstVisibleView?.top ?: 0
                    updateScrollToBottomButtonVisibility()
                }
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    updateScrollToBottomButtonVisibility()
                }
            }
        })


        adapter = ChatAdapter (
            messages = emptyList(),
            onLikeClick = { messageId, position ->
                Log.d(TAG, "🔘 点赞按钮点击，消息ID: $messageId, 位置: $position")
                viewModel.toggleLike(messageId)
            },
            onCollectClick = { messageId, position ->
                Log.d(TAG, "🔘 收藏按钮点击，消息ID: $messageId, 位置: $position")
                viewModel.toggleCollect(messageId)
            },
            onCopyClick = { content ->
                Log.d(TAG, "🔘 复制按钮点击，内容长度: ${content.length}")
                viewModel.copyMessage(content, this)
                Toast.makeText(this, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
            })

        recyclerView.adapter = adapter
        recyclerView.setHasFixedSize(true)
        recyclerView.setItemViewCacheSize(30)
        Log.d(TAG, "RecyclerView设置完成")
    }


      //更新滚动到底部按钮的可见性,当用户不在底部时显示按钮，在底部时隐藏
    private fun updateScrollToBottomButtonVisibility() {
        val layoutManager = recyclerView.layoutManager as LinearLayoutManager
        val lastVisiblePosition = layoutManager.findLastVisibleItemPosition()
        val totalItems = adapter.itemCount

        val shouldShowButton = totalItems > 0 && lastVisiblePosition < totalItems - 2

        if (shouldShowButton && btnScrollToBottom.visibility != View.VISIBLE) {
            // 显示按钮，带淡入动画
            btnScrollToBottom.visibility = View.VISIBLE
            btnScrollToBottom.alpha = 0f
            btnScrollToBottom.animate()
                .alpha(1f)
                .setDuration(300)
                .start()
        } else if (!shouldShowButton && btnScrollToBottom.visibility == View.VISIBLE) {
            // 隐藏按钮，带淡出动画
            btnScrollToBottom.animate()
                .alpha(0f)
                .setDuration(300)
                .withEndAction {
                    btnScrollToBottom.visibility = View.GONE
                }
                .start()
        }
    }

    private fun saveScrollPosition() {
        val layoutManager = recyclerView.layoutManager as LinearLayoutManager
        currentScrollPosition = layoutManager.findFirstVisibleItemPosition()
    }

   // private fun restoreScrollPosition() {
   // }

    private fun setupObservers() {
        // 观察消息列表变化
        viewModel.messages.observe(this) { messages ->
            // 保存当前滚动位置
            saveScrollPosition()
            // 更新适配器数据
            adapter.updateMessages(messages)
            Log.d(TAG, "消息列表更新，当前消息数: ${messages.size}")
            // 延迟恢复滚动位置
            recyclerView.postDelayed({
                // 更新按钮可见性
                updateScrollToBottomButtonVisibility()
            }, 50)
        }

        // 观察加载状态
        viewModel.isLoading.observe(this) { isLoading ->

            btnSend.isEnabled = !isLoading
            Log.d(TAG, "加载状态: $isLoading")
        }

        // 观察错误信息
        viewModel.errorMessage.observe(this) { error ->
            error?.let {
                Log.e(TAG, "ViewModel错误: $it")
                Toast.makeText(this, it, Toast.LENGTH_LONG).show()
                viewModel.clearError()
            }
        }
    }

    private fun setupClickListeners() {
        btnSend.setOnClickListener {
            Log.d(TAG, "发送按钮点击")
            sendMessage()
        }

        btnScrollToBottom.setOnClickListener {
            scrollToBottom()
        }

        etMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                Log.d(TAG, "回车键发送")
                sendMessage()
                true
            } else {
                false
            }
        }

        btnSettings.setOnClickListener {
            Log.d(TAG, "设置按钮点击")
            val intent = Intent(this, ConfigActivity::class.java)
            startActivity(intent)
        }

        tvHandMode.setOnClickListener {
            Log.d(TAG, "左右手切换按钮点击")
            // 手动切换左右手模式
            toggleHandMode()
        }

        tvHandMode.setOnLongClickListener {
            continuousDetectionEnabled = !continuousDetectionEnabled
            val modeText = if (continuousDetectionEnabled) "开启" else "关闭"
            tvDetectionStatus.text = "持续检测已$modeText"
            Toast.makeText(this, "持续检测已$modeText", Toast.LENGTH_SHORT).show()
            Log.d(TAG, "持续检测模式: $modeText")
            true
        }
    }

    private fun scrollToBottom() {
        if (adapter.itemCount > 0) {
            val position = adapter.itemCount - 1

            recyclerView.smoothScrollToPosition(position)

            recyclerView.postDelayed({
                updateScrollToBottomButtonVisibility()

                if (adapter.itemCount > 10) {
                    Toast.makeText(this, "已滚动到最新消息", Toast.LENGTH_SHORT).show()
                }
            }, 300)
        }
    }

    private fun sendMessage() {
        val message = etMessage.text.toString().trim()
        Log.d(TAG, "发送消息: '$message'")
        if (message.isNotEmpty()) {
            viewModel.sendMessage(message)
            etMessage.text.clear()
            // 发送消息后，延迟检查是否需要显示滚动按钮
            recyclerView.postDelayed({
                showScrollButtonForNewMessage()
            }, 300)
        }
        else {
            Log.d(TAG, "消息为空，不发送")
        }
    }

    private fun setupKeyboardListener() {
        val rootView = window.decorView.rootView
        rootView.viewTreeObserver.addOnGlobalLayoutListener {
            val rootViewHeight = rootView.height
            val visibleHeight = rootView.rootView.height - rootView.rootView.bottom
            val keyboardHeight = rootViewHeight - visibleHeight
            // 如果键盘高度大于100像素，认为是键盘显示
            if (keyboardHeight > 100 && etMessage.hasFocus()) {
                // 键盘显示时，只确保输入框可见，不自动滚动消息列表
                // 用户可以通过按钮手动滚动
                btnScrollToBottom.visibility = View.GONE
                Log.d(TAG, "键盘弹出，高度: ${keyboardHeight}px")
            } else {
                // 键盘隐藏时，恢复按钮状态
                recyclerView.post {
                    updateScrollToBottomButtonVisibility()
                }
            }
        }
    }

    //当新消息到来时，智能显示按钮
    private fun showScrollButtonForNewMessage() {
        val layoutManager = recyclerView.layoutManager as LinearLayoutManager
        val lastVisiblePosition = layoutManager.findLastVisibleItemPosition()
        val totalItems = adapter.itemCount

        // 如果用户正在查看最新消息，不显示按钮
        // 如果用户在看历史消息，显示按钮提示有新消息
        if (totalItems > 0 && lastVisiblePosition < totalItems - 3) {
            // 显示按钮并添加一个提醒动画
            btnScrollToBottom.visibility = View.VISIBLE
            btnScrollToBottom.alpha = 1f

            // 添加脉动动画提示新消息
            btnScrollToBottom.animate()
                .scaleX(1.2f)
                .scaleY(1.2f)
                .setDuration(200)
                .withEndAction {
                    btnScrollToBottom.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200)
                        .start()
                }
                .start()

            // 显示新消息数量
            val newMessageCount = totalItems - lastVisiblePosition - 1
            if (newMessageCount <= 0) return
        }
    }

    private fun showCurrentMode() {
        if (ApiConfig.isConfigured()) {
            Log.d(TAG, "当前模式: 真实API (${ApiConfig.getModelId()})")
            Toast.makeText(
                this,
                "当前模式: 真实API (${ApiConfig.getModelId()})",
                Toast.LENGTH_LONG
            ).show()
        } else {
            Log.d(TAG, "当前模式: 模拟模式 (未配置API Key)")
            Toast.makeText(
                this,
                "当前模式: 模拟模式 (未配置API Key)",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    private fun setupTouchDetection() {
        // 扩大触摸检测范围到整个聊天界面
        val rootLayout = findViewById<ConstraintLayout>(R.id.rootLayout)

        // 1. 整个根布局的触摸
        rootLayout?.setOnTouchListener { view, event ->
            handleTouchDetection(event)
            false // 不消耗事件
        }

        // 2. RecyclerView的触摸
        recyclerView.setOnTouchListener { view, event ->
            handleTouchDetection(event)
            false // 不消耗事件，让RecyclerView正常处理滚动
        }

        // 3. 输入框的触摸
        etMessage.setOnTouchListener { view, event ->
            handleTouchDetection(event)
            false // 不消耗事件，让输入框正常处理触摸
        }
    }

    // 统一的触摸检测处理

    private fun handleTouchDetection(event: MotionEvent) {
        when (event.action) {

            MotionEvent.ACTION_UP -> {
                // 去抖动：避免过于频繁的检测
                val currentTime = System.currentTimeMillis()
                if (currentTime - detectionDebounceTime > DEBOUNCE_DELAY) {
                    detectionDebounceTime = currentTime
                    // 1. 正常检测
                    detectHandPreference(event)
                    // 2. 紧急切换检查
                    emergencyHandSwitch(event.x)
                }
            }
        }
    }

    private fun emergencyHandSwitch(x: Float) {
        val screenWidth = resources.displayMetrics.widthPixels

        // 紧急切换逻辑：如果用户在某一侧连续触摸多次
        val isRightSide = x > screenWidth * 0.6  // 右侧60%区域

        // 检查是否需要紧急切换
        if (isRightSide != isRightHandMode) {
            val consecutiveTouches = checkConsecutiveTouches(isRightSide)
            if (consecutiveTouches >= 5) {
                // 强制切换
                isRightHandMode = isRightSide
                updateHandUI(isRightHandMode)

                Toast.makeText(
                    this,
                    "已切换到${if (isRightSide) "右手" else "左手"}模式",
                    Toast.LENGTH_SHORT
                ).show()

                // 重置计数器
                resetTouchCounters()
            }
        }
    }



    private fun checkConsecutiveTouches(isRightSide: Boolean): Int {
        val currentTime = System.currentTimeMillis()

        if (isRightSide) {
            rightTouchCount.add(currentTime)
            // 清理5秒前的记录
            rightTouchCount.removeAll { currentTime - it > 5000 }
            return rightTouchCount.size
        } else {
            leftTouchCount.add(currentTime)
            leftTouchCount.removeAll { currentTime - it > 5000 }
            return leftTouchCount.size
        }
    }

    private fun resetTouchCounters() {
        leftTouchCount.clear()
        rightTouchCount.clear()
    }
    private fun detectHandPreference(event: MotionEvent) {
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        Log.d(TAG, "屏幕尺寸: ${screenWidth}x${screenHeight}")
        Log.d(TAG, "触摸位置: (${event.x}, ${event.y})")

        // 1. 添加触摸事件并检测,需要多次触摸才能判断
        val (isRightHand, confidence, samples) = modelAdapter.addTouchAndDetect(
            event,
            screenWidth,
            screenHeight
        )

        collectedSamples = samples
        Log.d(TAG, "触摸检测结果: 样本数=$samples, 右手=$isRightHand, 置信度=$confidence")

        // 2. 更新UI进度
        updateDetectionProgress()

        // 3. 如果收集了足够的样本，立即进行一次检测
        if (samples >= 8 && continuousDetectionEnabled) {
            // 使用增强检测
            val result = modelAdapter.enhancedDetectFromHistory(screenWidth, screenHeight)

            if (result.second > 0.55) {
                // 立即更新UI
                processDetectionResult(result.first, result.second)
            }
        }
    }


    // 处理检测结果（包含去抖动和连续检测逻辑）

    private fun processDetectionResult(isRightHand: Boolean, confidence: Float) {
        val currentTime = System.currentTimeMillis()

        // 检查是否需要切换模式
        if (isRightHand != lastHandMode) {
            // 检测到手部变化，重置连续计数
            consecutiveSameDetections = 1
            lastHandMode = isRightHand
        } else {
            // 连续相同检测
            consecutiveSameDetections++
        }

        // 更新状态显示
        val handText = if (isRightHand) "右手" else "左手"
        tvDetectionStatus.text = "检测到${handText} "

        // 检查是否需要更新UI
        val shouldUpdateUI = consecutiveSameDetections >= REQUIRED_CONSECUTIVE_DETECTIONS &&
                confidence > 0.65 &&
                isRightHand != isRightHandMode

        if (shouldUpdateUI) {
            // 去抖动：检查距离上次切换的时间
            if (currentTime - lastToastTime > TOAST_COOLDOWN) {
                updateHandUIWithConfidence(isRightHand, confidence)
                lastToastTime = currentTime
            } else {
                // 冷却时间内，保存待处理的检测
                pendingHandMode = isRightHand
                pendingConfidence = confidence
            }
        }
    }

    private fun updateDetectionProgress() {
        // 更新进度显示
        if (collectedSamples < 9) {
            // 显示收集进度
            val progressText = "正在收集触摸数据: $collectedSamples/9"
            tvDetectionStatus.text = progressText
        } else {
            // 显示稳定性和模式
            val stability = modelAdapter.getDetectionStability()
            val stabilityPercent = (stability * 100).toInt()
            val modeText = if (isRightHandMode) "右手" else "左手"
            tvDetectionStatus.text = "持续检测中 - 当前: ${modeText} (稳定性: ${stabilityPercent}%)"
        }
    }

    //启动稳定性检查定时器

    private fun startStabilityCheck() {
        // 每3秒检查一次稳定性
        recyclerView.postDelayed({
            checkStabilityAndPendingUpdate()
            startStabilityCheck() // 递归调用，实现定时检查
        }, 3000)
    }

    // 检查稳定性并处理待更新的UI

    private fun checkStabilityAndPendingUpdate() {
        val currentTime = System.currentTimeMillis()

        // 检查是否有待处理的UI更新
        pendingHandMode?.let { mode ->
            if (currentTime - lastToastTime > TOAST_COOLDOWN) {
                updateHandUIWithConfidence(mode, pendingConfidence)
                lastToastTime = currentTime
                pendingHandMode = null
            }
        }

        // 检查稳定性并显示
        if (collectedSamples >= 5) {
            val stability = modelAdapter.getDetectionStability()
            if (stability > 0.8) {
                val stabilityPercent = (stability * 100).toInt()
                val modeText = if (isRightHandMode) "右手" else "左手"
                // 只在稳定时更新状态显示
                if (tvDetectionStatus.text.contains("稳定性") && !tvDetectionStatus.text.contains("${stabilityPercent}%")) {
                    tvDetectionStatus.text = "检测稳定 - 当前: ${modeText} (稳定性: ${stabilityPercent}%)"
                }
            }
        }
    }

    //重置检测

    private fun resetDetection() {
        modelAdapter.clearHistory()
        modelAdapter.clearDetectionHistory()
        collectedSamples = 0
        consecutiveSameDetections = 0
        pendingHandMode = null
        tvDetectionStatus.text = "检测已重置，请重新触摸屏幕"
    }

    // ========== 检测结果回调 ==========
    override fun onDetectionResult(isRightHand: Boolean, confidence: Float, collectedSamples: Int) {
        // 这个回调来自ReferenceModelAdapter的异步检测
        runOnUiThread {
            // 更新收集的样本数
            this.collectedSamples = collectedSamples

            // 使用新的处理逻辑
            processDetectionResult(isRightHand, confidence)
        }
    }

    override fun onDetectionError(error: String) {
        Log.e(TAG, "检测错误: $error")
        runOnUiThread {
            tvDetectionStatus.text = "检测错误: $error"
            // 错误Toast只显示一次
            val currentTime = System.currentTimeMillis()
            if (currentTime - lastToastTime > TOAST_COOLDOWN) {
                Toast.makeText(this, "检测错误: $error", Toast.LENGTH_SHORT).show()
                lastToastTime = currentTime
            }
        }
    }

// ========== 左右手UI相关方法 ==========

    //切换左右手模式

    private fun toggleHandMode() {
        isRightHandMode = !isRightHandMode
        Log.d(TAG, "手动切换手部模式: ${if (isRightHandMode) "右手" else "左手"}")
        updateHandUI(isRightHandMode)
        val handText = if (isRightHandMode) "右手" else "左手"

        // 重置检测历史，避免干扰
        resetDetection()

        // 更新ViewModel
        viewModel.updateHand(if (isRightHandMode) "right_hand" else "left_hand")

        tvDetectionStatus.text = "手动切换到$handText 模式"
        Toast.makeText(this, "已切换到$handText 模式", Toast.LENGTH_SHORT).show()
        lastToastTime = System.currentTimeMillis()
    }

    //更新UI显示（带置信度）

    private fun updateHandUIWithConfidence(isRightHand: Boolean, confidence: Float) {
        val oldMode = isRightHandMode
        isRightHandMode = isRightHand
        updateHandUI(isRightHandMode)

        val handText = if (isRightHand) "右手" else "左手"
        val confidencePercent = (confidence * 100).toInt()

        // 只在模式变化时显示Toast
        if (oldMode != isRightHand) {
            Toast.makeText(
                this,
                "检测到${handText}模式 (置信度: ${confidencePercent}%)",
                Toast.LENGTH_SHORT
            ).show()
        }
        // 更新状态显示
        tvDetectionStatus.text = "当前: ${handText}模式 (置信度: ${confidencePercent}%)"
    }

    // 更新UI显示

    private fun updateHandUI(isRightHand: Boolean) {
        Log.d(TAG, "更新UI: ${if (isRightHand) "右手模式" else "左手模式"}")
        // 更新图标
        tvHandMode.text = if (isRightHand) "🤚" else "🫲"

        // 调整输入布局
        adjustInputLayout(isRightHand)
    }


    //调整输入布局 - 动态改变发送按钮位置

    private fun adjustInputLayout(isRightHand: Boolean) {
        Log.d(TAG, "🔄 调整布局到: ${if (isRightHand) "右手模式" else "左手模式"}")

        // 获取当前的布局参数
        val etParams = etMessage.layoutParams as LinearLayout.LayoutParams
        val btnParams = btnSend.layoutParams as LinearLayout.LayoutParams

        if (isRightHand) {
            Log.d(TAG, "设置为右手模式: 输入框-按钮")
            // 右手模式：输入框在左，按钮在右
            // 重新排序子视图
            if (inputContainer.getChildAt(0) != etMessage) {
                Log.d(TAG, "重新排序子视图为右手模式")
                inputContainer.removeAllViews()
                inputContainer.addView(etMessage)
                inputContainer.addView(btnSend)
            }else {
                Log.d(TAG, "已经是右手模式顺序，无需重新排序")
            }

            // 设置边距
            etParams.weight = 1f
            etParams.marginEnd = 0
            btnParams.marginStart = 12
            btnParams.marginEnd = 0
            btnParams.weight = 0f

        } else {
            // 左手模式：按钮在左，输入框在右
            Log.d(TAG, "设置为左手模式: 按钮-输入框")
            // 重新排序子视图（如果需要）
            if (inputContainer.getChildAt(0) != btnSend) {
                Log.d(TAG, "重新排序子视图为左手模式")
                inputContainer.removeAllViews()
                inputContainer.addView(btnSend)
                inputContainer.addView(etMessage)
            }else {
                Log.d(TAG, "已经是左手模式顺序，无需重新排序")
            }

            // 设置边距
            btnParams.marginStart = 0
            btnParams.marginEnd = 12
            btnParams.weight = 0f
            etParams.weight = 1f
            etParams.marginEnd = 0
        }

        // 应用布局参数
        etMessage.layoutParams = etParams
        btnSend.layoutParams = btnParams

        Log.d(TAG, "布局参数已设置，请求重新布局")

        // 强制重新布局
        inputContainer.requestLayout()

        // 验证布局
        Log.d(TAG, "子视图数量: ${inputContainer.childCount}")
        for (i in 0 until inputContainer.childCount) {
            val child = inputContainer.getChildAt(i)
            Log.d(TAG, "子视图 $i: ${child.javaClass.simpleName} (id=${child.id})")
        }
    }

}