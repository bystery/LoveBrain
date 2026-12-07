package com.lovebrain.app.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * 模型供应商配置（配置与凭据分离，API Key 由安全存储按 ticketId 分条保存）。
 *
 * @property id 唯一标识（UUID）
 * @property name 供应商名称（用户可读）
 * @property baseUrl 完整的 chat/completions 端点。保存时由 `OpenAiChatEndpointResolver.resolve` 收敛，
 *   正式生成与连接探测直接 POST 该地址，不再补路径
 * @property model 当前生效模型（生成/计费/就绪判定读取该字段）
 * @property models 模型列表（一供应商多模型；老数据只有 model 时读取阶段补齐 `models = [model]`）
 * @property generateTimeoutSec 生成总超时档位（秒），仅取 [com.lovebrain.app.GenerationTimeoutTier]
 *   白名单值；null 表示历史数据未写过该项，消费侧回落到默认档 120 秒
 */
@Serializable
data class ProviderTicket(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val model: String = "",
    val models: List<String> = emptyList(),
    val generateTimeoutSec: Int? = null,
)
