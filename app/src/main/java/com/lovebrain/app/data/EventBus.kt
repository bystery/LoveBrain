package com.lovebrain.app.data

import android.os.SystemClock
import com.lovebrain.app.domain.port.CaptureMessageBusPort
import com.lovebrain.app.domain.port.CapturedBusEvent
import com.lovebrain.app.domain.port.PanelRequestEvent
import com.lovebrain.app.util.L
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 进程内无障碍捕获与面板打开事件总线（实现 [CaptureMessageBusPort] 端口）。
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

    private val _panelRequest = MutableStateFlow<PanelRequestEvent?>(null)
    override val panelRequest: StateFlow<PanelRequestEvent?> = _panelRequest.asStateFlow()

    override fun requestPanel(mode: Int) {
        _panelRequest.value = PanelRequestEvent(mode)
    }

    override fun consumePanelRequest(): PanelRequestEvent? {
        val r = _panelRequest.value
        _panelRequest.value = null
        return r
    }
}
