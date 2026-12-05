package com.lovebrain.app.model

import kotlinx.serialization.Serializable

/** 5 套全局主题标识（默认 GREEN，对齐 Phase 7.8 themes.json） */
@Serializable
enum class ThemeId(val wireValue: String, val displayName: String, val englishName: String) {
    ROSE("rose", "玫瑰收藏", "Rose Archive"),
    CHAMPAGNE("champagne", "香槟奶油", "Champagne Linen"),
    LILAC("lilac", "雾紫珍珠", "Lilac Pearl"),
    BLUE("blue", "海盐蓝", "Sea Glass"),
    GREEN("green", "鼠尾草绿", "Sage Garden");

    companion object {
        val DEFAULT: ThemeId = GREEN

        fun fromWire(raw: String?): ThemeId =
            raw?.let { w -> entries.firstOrNull { it.wireValue.equals(w.trim(), ignoreCase = true) } }
                ?: DEFAULT
    }
}

@Serializable
@JvmInline
value class PersonId(val value: String)

@Serializable
@JvmInline
value class ProviderId(val value: String)

@Serializable
@JvmInline
value class ModelId(val value: String)

@Serializable
@JvmInline
value class CredentialRef(val value: String)

@Serializable
@JvmInline
value class GenerationId(val value: String)

@Serializable
@JvmInline
value class CandidateId(val value: String)

@Serializable
@JvmInline
value class RoundId(val value: String)

sealed interface CommitResult {
    data object Success : CommitResult
    data class Failure(val message: String) : CommitResult
}

/** 流式生成事件（AiGateway 边界输出） */
sealed class StreamEvent {
    data class Chunk(val text: String) : StreamEvent()
    data class Complete(val fullText: String, val usage: StreamUsage? = null) : StreamEvent()
    data class Error(
        val failure: ProviderFailure,
        val partialText: String
    ) : StreamEvent() {
        val message: String get() = failure.message
    }
}

@Serializable
data class StreamUsage(
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val costYuan: Double? = null,
    val firstTokenMillis: Long? = null
)

data class ApiStats(
    val totalRequests: Int = 0,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val totalPromptTokens: Long = 0L,
    val totalCompletionTokens: Long = 0L,
    val totalCacheHitTokens: Long = 0L,
    val totalCacheMissTokens: Long = 0L
) {
    val successRate: Float get() = if (totalRequests == 0) 0f else successCount.toFloat() / totalRequests
    val totalTokens: Long get() = totalPromptTokens + totalCompletionTokens
}

enum class CostScope {
    FOREGROUND,
    BACKGROUND
}

data class UsageCostEvent(
    val yuan: Double,
    val timestampMs: Long,
    val scope: CostScope
)
