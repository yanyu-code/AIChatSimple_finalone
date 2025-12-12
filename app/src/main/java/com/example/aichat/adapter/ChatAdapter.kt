package com.example.aichat.adapter

import android.animation.ValueAnimator
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.airbnb.lottie.LottieAnimationView
import com.example.aichat.R
import com.example.aichat.model.Message
import com.example.aichat.model.SenderType
import java.text.SimpleDateFormat
import java.util.*
import android.util.Log

class ChatAdapter(
    private var messages: List<Message> = emptyList(),
    private val onLikeClick: (String, Int) -> Unit,
    private val onCollectClick: (String, Int) -> Unit,
    private val onCopyClick: (String) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TAG = "ChatAdapter"
        private const val VIEW_TYPE_USER = 1
        private const val VIEW_TYPE_AI = 2
        private const val VIEW_TYPE_THINKING = 3
    }

    // 记录当前正在显示的思考ViewHolder
    private var currentThinkingHolder: ThinkingMessageViewHolder? = null

    // 更新数据的方法，不重新创建适配器
    fun updateMessages(newMessages: List<Message>) {
        // 检查是否有思考消息消失
        val oldHasThinking = messages.any { it.isLoading }
        val newHasThinking = newMessages.any { it.isLoading }

        // 如果思考状态结束，停止所有加载动画并隐藏
        if (oldHasThinking && !newHasThinking) {
            stopAllThinkingAnimation()
            Log.d(TAG, "AI开始输出，停止加载动画")
        }

        this.messages = newMessages
        notifyDataSetChanged()
        Log.d(TAG, "更新消息列表，共${newMessages.size}条消息")
    }

    // 手动停止所有思考动画
    fun stopAllThinkingAnimation() {
        currentThinkingHolder?.stopThinking()
        currentThinkingHolder = null
        Log.d(TAG, "主动停止所有思考动画")
    }

    // 更新单个消息
    fun updateMessage(position: Int, message: Message) {
        if (position in 0 until messages.size) {
            notifyItemChanged(position)
        }
    }

    // 更新单条消息内容
    fun updateSingleMessage(position: Int, newContent: String) {
        if (position in 0 until messages.size) {
            val newMessages = messages.toMutableList()
            val oldMessage = newMessages[position]
            val updatedMessage = oldMessage.copy(
                content = newContent,
                isLoading = false
            )
            newMessages[position] = updatedMessage
            this.messages = newMessages

            // 停止思考动画
            stopAllThinkingAnimation()

            notifyItemChanged(position, "content")
            Log.d(TAG, "AI输出内容，更新消息位置$position: ${newContent.take(20)}...")
        }
    }

    override fun getItemViewType(position: Int): Int {
        val message = messages[position]
        return when {
            message.isLoading -> VIEW_TYPE_THINKING
            message.sender == SenderType.USER -> VIEW_TYPE_USER
            else -> VIEW_TYPE_AI
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            VIEW_TYPE_USER -> UserMessageViewHolder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_message_user, parent, false)
            )
            VIEW_TYPE_THINKING -> ThinkingMessageViewHolder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_message_thinking, parent, false)
            )
            else -> AiMessageViewHolder(
                LayoutInflater.from(parent.context)
                    .inflate(R.layout.item_message_ai, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messages[position]
        if (holder is ThinkingMessageViewHolder) {
            // 仅绑定思考消息，且由Message的isThinking状态控制动画
            holder.bind(message)
        } else {
        when (holder) {
            is UserMessageViewHolder -> holder.bind(message, position)
            is AiMessageViewHolder -> holder.bind(message, position)
            is ThinkingMessageViewHolder -> {
                // 记录当前思考ViewHolder，方便后续停止
                currentThinkingHolder = holder
                holder.bind(message)
            }}
        }
    }

    override fun getItemCount() = messages.size

    // 思考状态ViewHolder
    inner class ThinkingMessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val lottieAnimation: LottieAnimationView =
            itemView.findViewById(R.id.lottieAnimation)
        private val tvThinking: TextView = itemView.findViewById(R.id.tvThinking)

        private val thinkingTexts = listOf(
            "正在思考中...",
            "整理思路中...",
            "生成回复...",
            "几乎完成了...",
            "最后润色..."
        )

        private var currentTextIndex = 0
        private var textUpdateRunnable: Runnable? = null
        // 新增：记录当前绑定的消息ID，避免复用错误
        private var boundMessageId: String? = null
        // 修改 bind 方法：关联消息ID + 仅在思考状态时启动动画
        fun bind(message: Message) {
            Log.d(TAG, "绑定思考消息ViewHolder，消息ID: ${message.id}")
            // 记录绑定的消息ID
            boundMessageId = message.id
            // 仅当消息处于思考状态时，显示并启动动画
            if (message.isThinking) {
                // 确保视图可见
                itemView.visibility = View.VISIBLE
                lottieAnimation.visibility = View.VISIBLE
                tvThinking.visibility = View.VISIBLE
                // 设置动画和文本
                setupLottieAnimation()
                startTextRotation()
            } else {
                // 可选：直接隐藏整个思考项
                itemView.visibility = View.GONE
                // 非思考状态：停止动画并隐藏
                stopThinking()

            }
        }
        private fun setupLottieAnimation() {
            try {
                if (lottieAnimation.animation == null) {
                    lottieAnimation.setAnimation(R.raw.thinking_animation)
                    Log.d(TAG, "加载Lottie动画")
                }
                // 修复INFINITE常量报错
                lottieAnimation.repeatCount = ValueAnimator.INFINITE
                lottieAnimation.speed = 1.0f

                if (!lottieAnimation.isAnimating) {
                    lottieAnimation.playAnimation()
                    Log.d(TAG, "开始播放Lottie动画")
                }
            } catch (e: Exception) {
                Log.e(TAG, "设置Lottie动画失败: ${e.message}", e)
                tvThinking.text = "思考中..."
            }
        }

        private fun startTextRotation() {
            stopTextUpdate()
            currentTextIndex = 0
            tvThinking.text = thinkingTexts[currentTextIndex]

            textUpdateRunnable = object : Runnable {
                override fun run() {
                    // 校验：仅当当前ViewHolder仍绑定该消息且处于思考状态时，才更新文本
                    if (boundMessageId != null) {
                        currentTextIndex = (currentTextIndex + 1) % thinkingTexts.size
                        tvThinking.text = thinkingTexts[currentTextIndex]
                        itemView.postDelayed(this, 1500)
                    }
                }
            }
            itemView.postDelayed(textUpdateRunnable!!, 1500)
            Log.d(TAG, "开始文本轮换")
        }

        // 停止文本更新
        private fun stopTextUpdate() {
            textUpdateRunnable?.let {
                itemView.removeCallbacks(it)
                textUpdateRunnable = null
            }
        }

        // 核心修改：停止动画并隐藏视图
        fun stopThinking() {
            Log.d(TAG, "停止思考动画并隐藏视图")
            // 1. 停止文本轮换
            stopTextUpdate()
            if (lottieAnimation.isAnimating) {
                lottieAnimation.cancelAnimation()
            }
            lottieAnimation.progress = 0f
            lottieAnimation.visibility = View.GONE
            // 3. 隐藏思考文本
            tvThinking.visibility = View.GONE
            // 4. 隐藏整个思考项
            // itemView.visibility = View.GONE
        }

        // 清理资源
        fun clear() {
            stopThinking()
            currentThinkingHolder = null
        }
    }

    // 回收ViewHolder时清理资源
    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        when (holder) {
            is ThinkingMessageViewHolder -> holder.clear()
        }
    }

    // 用户消息ViewHolder
    inner class UserMessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tvMessage)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvLike: TextView = itemView.findViewById(R.id.tvLike)
        private val tvCollect: TextView = itemView.findViewById(R.id.tvCollect)
        private val tvCopy: TextView = itemView.findViewById(R.id.tvCopy)

        fun bind(message: Message, position: Int) {
            tvMessage.text = message.content
            tvTime.text = formatTime(message.timestamp)

            updateLikeButton(message.isLiked)
            updateCollectButton(message.isCollected)

            tvLike.tag = message.id
            tvCollect.tag = message.id

            tvLike.setOnClickListener {
                val currentMessageId = tvLike.tag as? String
                currentMessageId?.let {
                    onLikeClick(it, position)
                    message.isLiked = !message.isLiked
                    updateLikeButton(message.isLiked)
                }
            }

            tvCollect.setOnClickListener {
                val currentMessageId = tvCollect.tag as? String
                currentMessageId?.let {
                    onCollectClick(it, position)
                    message.isCollected = !message.isCollected
                    updateCollectButton(message.isCollected)
                }
            }

            tvCopy.setOnClickListener {
                onCopyClick(message.content)
                tvCopy.text = "✅"
                itemView.postDelayed({
                    tvCopy.text = "📋"
                }, 1000)
            }
        }

        private fun updateLikeButton(isLiked: Boolean) {
            if (isLiked) {
                tvLike.text = "👍❤️"
                tvLike.setTextColor(ContextCompat.getColor(itemView.context, R.color.like_active))
            } else {
                tvLike.text = "👍"
                tvLike.setTextColor(ContextCompat.getColor(itemView.context, R.color.text_secondary))
            }
        }

        private fun updateCollectButton(isCollected: Boolean) {
            if (isCollected) {
                tvCollect.text = "⭐🌟"
                tvCollect.setTextColor(ContextCompat.getColor(itemView.context, R.color.star_active))
            } else {
                tvCollect.text = "⭐"
                tvCollect.setTextColor(ContextCompat.getColor(itemView.context, R.color.text_secondary))
            }
        }
    }

    // AI消息ViewHolder
    inner class AiMessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvMessage: TextView = itemView.findViewById(R.id.tvMessage)
        private val tvTime: TextView = itemView.findViewById(R.id.tvTime)
        private val tvLike: TextView = itemView.findViewById(R.id.tvLike)
        private val tvCollect: TextView = itemView.findViewById(R.id.tvCollect)
        private val tvCopy: TextView = itemView.findViewById(R.id.tvCopy)

        fun bind(message: Message, position: Int) {
            tvMessage.text = message.content
            tvTime.text = formatTime(message.timestamp)

            updateLikeButton(message.isLiked)
            updateCollectButton(message.isCollected)

            tvLike.tag = message.id
            tvCollect.tag = message.id

            tvLike.setOnClickListener {
                val currentMessageId = tvLike.tag as? String
                currentMessageId?.let {
                    onLikeClick(it, position)
                    message.isLiked = !message.isLiked
                    updateLikeButton(message.isLiked)
                }
            }

            tvCollect.setOnClickListener {
                val currentMessageId = tvCollect.tag as? String
                currentMessageId?.let {
                    onCollectClick(it, position)
                    message.isCollected = !message.isCollected
                    updateCollectButton(message.isCollected)
                }
            }

            tvCopy.setOnClickListener {
                onCopyClick(message.content)
                tvCopy.text = "✅"
                itemView.postDelayed({
                    tvCopy.text = "📋"
                }, 1000)
            }
        }

        private fun updateLikeButton(isLiked: Boolean) {
            if (isLiked) {
                tvLike.text = "👍❤️"
                tvLike.setTextColor(ContextCompat.getColor(itemView.context, R.color.like_active))
            } else {
                tvLike.text = "👍"
                tvLike.setTextColor(ContextCompat.getColor(itemView.context, R.color.text_secondary))
            }
        }

        private fun updateCollectButton(isCollected: Boolean) {
            if (isCollected) {
                tvCollect.text = "⭐🌟"
                tvCollect.setTextColor(ContextCompat.getColor(itemView.context, R.color.star_active))
            } else {
                tvCollect.text = "⭐"
                tvCollect.setTextColor(ContextCompat.getColor(itemView.context, R.color.text_secondary))
            }
        }
    }

    // 时间格式化
    private fun formatTime(timestamp: Long): String {
        val now = Date().time
        val diff = now - timestamp

        return when {
            diff < 60000 -> "刚刚"
            diff < 3600000 -> "${diff / 60000}分钟前"
            diff < 86400000 -> "${diff / 3600000}小时前"
            else -> {
                val sdf = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                sdf.format(Date(timestamp))
            }
        }
    }

    // 适配器销毁时清理资源
    fun release() {
        stopAllThinkingAnimation()
        currentThinkingHolder = null
    }
}