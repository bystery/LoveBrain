package com.lovebrain.app.model

import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 新版 5 套 Prompt 与 Schema 唯一任务枚举 */
enum class PromptTask(val taskId: String) {
    REPLY("01_reply"),
    SHARE("02_share"),
    GUIDE("03_guide"),
    BG_FACTS("04_bg_facts"),
    BG_PROFILE("05_bg_profile");

    val promptPath: String get() = "prompts/$taskId.md"
    val schemaPath: String get() = "schemas/$taskId.schema.json"
}

/** 悬浮窗消息条目（支持横滑切换 SELF/OTHER，及按需截屏图片附件） */
@Serializable
data class CapturedMessage(
    val id: String,
    val role: MessageRole,
    val text: String,
    val mediaKey: String? = null,
    val mediaSummary: String? = null
) {
    val hasMedia: Boolean get() = !mediaKey.isNullOrBlank()
}

data class RoundContext(
    val roundId: RoundId,
    val personId: PersonId
)

data class SelectedModel(
    val providerId: ProviderId,
    val modelId: ModelId,
    val modelName: String,
    val credentialRef: CredentialRef,
    val endpoint: String,
    val timeoutSeconds: Int = 120
)

/** 回复卡反馈（仅保留赞/踩） */
@Serializable
enum class CandidateFeedback { NONE, LIKED, DISLIKED }

@Serializable
data class ReplyCandidate(
    val id: CandidateId,
    val generationId: GenerationId,
    val personId: PersonId,
    val key: String,
    val tone: String,
    val text: String,
    val createdAtMillis: Long = 0L,
    val feedback: CandidateFeedback = CandidateFeedback.NONE
)

/** 02_share 单条主动开场白 + 3 节点延伸路径（不入库、不增轮次） */
@Serializable
data class ShareResult(
    val text: String,
    val path: List<String>
)

@Serializable
data class GuideAdvice(
    val title: String,
    val text: String
)

@Serializable
data class GuideTopic(
    val id: String,
    val label: String,
    val steps: List<String>
)

/** 03_guide 初始态本地缓存（topic id 在本地确定性生成） */
@Serializable
data class GuideCache(
    val personId: PersonId?,
    val defaultAdvice: GuideAdvice,
    val topics: List<GuideTopic>,
    val shareTypes: List<String>,
    val updatedAtMillis: Long = 0L
)

/**
 * 悬浮窗设置页独立「持续意图」配置。
 * 启用且非空时透传至 01_reply `<chat>` 的 `INTENTION:` 行；关闭时保留文本但不注入。
 */
@Serializable
data class PersistentIntention(
    val text: String = "",
    val enabled: Boolean = false
) {
    val effectiveText: String get() = if (enabled) text.trim() else ""
}

data class FloatingSettings(
    val backdropOpacityPercent: Int = PanelBackdropOpacity.DEFAULT_PERCENT,
    val autoCollapseOutside: Boolean = false,
    val replyCardLayout: ReplyCardLayout = ReplyCardLayout.DEFAULT,
    val bubbleSizeDp: Int = BubbleSizeTier.DEFAULT_DP,
    val persistentIntention: PersistentIntention = PersistentIntention()
)

/** 悬浮球纯数据 UI 状态（位于 model 层，避免 service 反向依赖 ui） */
data class BubbleUiState(
    val sizeDp: Int = BubbleSizeTier.DEFAULT_DP,
    val backdropOpacityPercent: Int = PanelBackdropOpacity.DEFAULT_PERCENT,
    val badgeCount: Int = 0,
    val dragging: Boolean = false,
    val idleDimmed: Boolean = false,
    val snapLeft: Boolean = true
)

/** 01_reply 生成请求快照（绑定不可变轮次、模型与完整上下文） */
data class GenerationRequest(
    val id: GenerationId,
    val round: RoundContext,
    val selectedModel: SelectedModel,
    val kind: UsageKind,
    val messages: List<CapturedMessage>,
    val advisorNote: String = "",
    val persistentIntention: String = "",
    val selfProfileSummary: String = "",
    val partnerProfileSummary: String = "",
    val recentContextSummary: String = "",
    val historyLines: List<String> = emptyList(),
    val supplementLines: List<String> = emptyList()
)

/** 02_share 生成请求快照 */
data class ShareGenerationRequest(
    val id: GenerationId,
    val personId: PersonId?,
    val selectedModel: SelectedModel,
    val material: String = "",
    val shareTypes: List<String> = emptyList(),
    val shareStyles: List<String> = emptyList(),
    val shareGoals: List<String> = emptyList(),
    val selfProfileSummary: String = "",
    val partnerProfileSummary: String = "",
    val recentContextSummary: String = "",
    val historyLines: List<String> = emptyList(),
    val supplementLines: List<String> = emptyList()
)

data class GenerationResult(
    val generationId: GenerationId,
    val candidates: List<ReplyCandidate>,
    val usage: UsageEntry,
    val imageSummaries: List<String> = emptyList()
)

sealed interface GenerationOutcome {
    data class Completed(val result: GenerationResult) : GenerationOutcome
    data class Failure(val message: String, val kind: ReplyFailureKind = ReplyFailureKind.Unknown(message)) : GenerationOutcome
}

data class ShareGenerationResult(
    val generationId: GenerationId,
    val results: List<ShareResult>,
    val usage: UsageEntry
)

sealed interface ShareGenerationOutcome {
    data class Completed(val result: ShareGenerationResult) : ShareGenerationOutcome
    data class Failure(val message: String, val kind: ReplyFailureKind = ReplyFailureKind.Unknown(message)) : ShareGenerationOutcome
}

// ═══════════ 5 份 Prompt 严格 JSON Schema 解析模型 ═══════════

@Serializable
data class ReplyPromptOutput(
    val recommended: String,
    val tones: ReplyTonesOutput,
    @SerialName("social_moves") val socialMoves: ReplySocialMovesOutput,
    val escalation: ReplyEscalationOutput,
    val directions: ReplyDirectionsOutput,
    @SerialName("image_summaries") val imageSummaries: List<String> = emptyList()
)

@Serializable
data class ReplyTonesOutput(
    @SerialName("bad_boy") val badBoy: String,
    val playful: String,
    val warm: String,
    val calm: String
)

@Serializable
data class ReplySocialMovesOutput(
    val courtesy: String,
    @SerialName("share_self") val shareSelf: String
)

@Serializable
data class ReplyEscalationOutput(
    val flirt: String,
    val invite: String,
    val boundary: String,
    @SerialName("pull_back") val pullBack: String
)

@Serializable
data class ReplyDirectionsOutput(
    val follow: String,
    val expand: String,
    val express: String,
    val pivot: String
)

@Serializable
data class SharePromptOutput(
    val results: List<ShareResult>
)

@Serializable
data class GuidePromptOutput(
    val defaultAdvice: GuideAdvice,
    val topics: List<GuideTopicRaw>,
    val shareTypes: List<String>
)

@Serializable
data class GuideTopicRaw(
    val label: String,
    val steps: List<String>
)

@Serializable
data class BgFactsPromptOutput(
    val identity: BgIdentityPatch? = null,
    val life: List<BgLifeOp> = emptyList(),
    val memories: List<BgMemoryOp> = emptyList(),
    val recent: BgRecentOp? = null
)

@Serializable
data class BgIdentityPatch(
    val name: String? = null,
    val age: Int? = null,
    val city: String? = null,
    val job: String? = null,
    val mbti: String? = null,
    val zodiac: String? = null
)

@Serializable
data class BgLifeOp(
    val op: String,
    @SerialName("target_id") val targetId: String? = null,
    val category: String? = null,
    val content: String? = null
)

@Serializable
data class BgMemoryOp(
    val op: String,
    @SerialName("target_id") val targetId: String? = null,
    val date: String? = null,
    val title: String? = null,
    val content: String? = null,
    val status: String? = null
)

@Serializable
data class BgRecentOp(
    val op: String,
    val title: String? = null,
    val description: String? = null,
    val highlights: List<String> = emptyList(),
    @SerialName("valid_until") val validUntil: String? = null
)

@Serializable
data class BgProfilePromptOutput(
    val tags: List<String>? = null,
    val observation: BgObservationOutput? = null,
    val phase: String? = null,
    val scores: BgScoresOutput? = null,
    val insight: RelationshipInsight? = null
)

@Serializable
data class BgObservationOutput(
    val trait: String? = null,
    val label: String? = null,
    val title: String? = null,
    val description: String? = null,
    val traits: List<ObservationTrait>? = null,
    val advice: String? = null
)

@Serializable
data class BgScoresOutput(
    val intimacy: Int? = null,
    val emotion: Int? = null,
    val trust: Int? = null,
    val safety: Int? = null,
    val initiative: Int? = null
)
