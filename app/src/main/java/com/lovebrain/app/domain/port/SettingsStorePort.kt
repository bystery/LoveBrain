package com.lovebrain.app.domain.port

import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.ThemeId

/**
 * 统一安全偏好与配置存储端口（SecurePrefs 为唯一实现，彻底消灭 ViewModel/Service 直连 SecurePrefs）。
 */
interface SettingsStorePort {
    /**
     * 加密存储是否可用。false = Keystore 不可用、API Key 只存在进程内存里（绝不落明文），进程被杀即丢。
     * 默认 true 只为让不关心这件事的测试替身零改动；唯一生产实现（SecurePrefs）显式给出真实值。
     */
    val isEncryptedStorageReady: Boolean get() = true

    var themeId: ThemeId
    var selectedPersonId: String?
    var activeTicketId: String?

    // 悬浮窗几何与交互偏好（全部持久化）
    var panelWidth: Int
    var panelHeight: Int
    var panelBackdropOpacityPercent: Int
    var autoCollapseOutside: Boolean
    var replyCardLayout: ReplyCardLayout
    var bubbleSizeDp: Int

    // 悬浮窗设置页独立持续意图
    var persistentIntention: PersistentIntention

    // 无障碍消息捕获设置（默认 fail-closed）
    var captureEnabled: Boolean
    var accessibilityDisclosureVersion: Int
    var captureAllowedPackages: Set<String>

    // 引导/灵感状态
    var inspirationCurrentId: String?
    var inspirationSavedIds: Set<String>

    // 一次性 v1.4.2 -> v1.5 迁移完成标记
    var v15MigrationCompleted: Boolean
    var v15MigrationV2Completed: Boolean

    // 统计快照 JSON
    fun saveApiStats(json: String)
    fun loadApiStats(): String?

    // 供应商工单与加密分条 API Key
    fun getWorkerTickets(): List<ProviderTicket>
    fun setWorkerTickets(tickets: List<ProviderTicket>)
    fun getWorkerApiKey(ticketId: String): String?
    fun saveWorkerApiKey(ticketId: String, apiKey: String)
    fun deleteWorkerApiKey(ticketId: String)

    /** 监听底层偏好变更（返回取消订阅句柄，供 CopyCaptureService 同步 packageNames） */
    fun onAnyPreferenceChanged(listener: () -> Unit): () -> Unit
}
