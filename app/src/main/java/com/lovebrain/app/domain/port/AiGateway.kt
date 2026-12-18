package com.lovebrain.app.domain.port

import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.InlineImageAttachment
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.StreamEvent
import kotlinx.coroutines.flow.Flow

/**
 * 统一 AI 模型网关端口：隔离 domain/viewmodel 与 data 具体实现。
 */
interface AiGateway {
    fun snapshotProviderConfig(): ProviderRequestConfig?
    fun configForTicket(ticketId: String): ProviderRequestConfig?

    fun generateStream(
        systemPrompt: String,
        userPrompt: String,
        enableThinking: Boolean = false,
        config: ProviderRequestConfig? = null,
        imageAttachments: List<InlineImageAttachment> = emptyList(),
        temperature: Double? = null
    ): Flow<StreamEvent>

    suspend fun generateRawWithMetadata(
        systemPrompt: String,
        userPrompt: String,
        config: ProviderRequestConfig,
        enableThinking: Boolean = false,
        imageAttachments: List<InlineImageAttachment> = emptyList(),
        temperature: Double? = null
    ): RawGenerationResult

    /**
     * 用一组草稿凭据对 [baseUrl] 做最小探测。地址不补路径、不猜候选：
     * [baseUrl] 必须已是收敛后的完整端点，成功时 [ConnectionTestResult.resolvedUrl] 即它。
     */
    suspend fun testConnection(
        apiKey: String,
        model: String,
        baseUrl: String
    ): ConnectionTestResult
}
