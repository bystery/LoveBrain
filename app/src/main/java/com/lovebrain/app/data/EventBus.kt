package com.lovebrain.app.data

import android.os.SystemClock
import com.lovebrain.app.domain.port.CaptureMessageBusPort
import com.lovebrain.app.domain.port.CapturedBusEvent
import com.lovebrain.app.util.L
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * 进程内无障碍捕获消息总线（实现 [CaptureMessageBusPort] 端口）。
 */
object EventBus : CaptureMessageBusPort {

    private val _capturedMessages = MutableSharedFlow<CapturedBusEvent>(replay = 1, extraBufferCapacity = 16)
    override val capturedMessages: SharedFlow<CapturedBusEvent> = _capturedMessages.asSharedFlow()

    override fun emitCapturedMessage(text: String, uptimeMillis: Long): Boolean {
        val event = CapturedBusEvent(text = text, uptimeMillis = uptimeMillis)
        val accepted = _capturedMessages.tryEmit(event)
        if (!accepted) {
            L.w("捕获事件投递失败：buffer busy，长度=${text.length}")
        } else if (_capturedMessages.subscriptionCount.value == 0) {
            L.w("捕获事件暂无实时订阅者，已保留最近事件供迟订阅消费，长度=${text.length}")
        }
        return accepted
    }

    fun emitCapturedMessage(text: String): Boolean =
        emitCapturedMessage(text, SystemClock.uptimeMillis())
}
