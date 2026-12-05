package com.lovebrain.app.domain.port

import com.lovebrain.app.model.ApiStats
import com.lovebrain.app.model.ConnectionTestResult
import com.lovebrain.app.model.ProviderRequestConfig
import com.lovebrain.app.model.RawGenerationResult
import com.lovebrain.app.model.StreamEvent
import com.lovebrain.app.model.UsageCostEvent
import kotlinx.coroutines.flow.Flow

/**
 * 统一 AI 模型网关端口：彻底隔离 domain/viewmodel 与 data/DeepSeekRepository 具体实现。
 */
interface AiGateway {
    val costEvents: Flow<UsageCostEvent>

    fun snapshotProviderConfig(): ProviderRequestConfig?
    fun configForTicket(ticketId: String): ProviderRequestConfig?
    fun apiStats(): ApiStats

    fun generateStream(
        systemPrompt: String,
        userPrompt: String,
        thinkingOverride: Int? = null,
        thinkingShapeIndex: Int = 0,
        config: ProviderRequestConfig? = null
    ): Flow<StreamEvent>

    suspend fun generateRaw(systemPrompt: String, userPrompt: String): String

    suspend fun generateRawWithMetadata(
        systemPrompt: String,
        userPrompt: String,
        config: ProviderRequestConfig? = null
    ): RawGenerationResult

    suspend fun testConnectionWithProbe(
        apiKey: String,
        model: String,
        baseUrl: String
    ): ConnectionTestResult
}
