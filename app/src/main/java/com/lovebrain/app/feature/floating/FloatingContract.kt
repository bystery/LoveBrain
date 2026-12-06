package com.lovebrain.app.feature.floating

import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CandidateFeedback
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GuideAdvice
import com.lovebrain.app.model.GuideCache
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.ShareResult
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary

/** 悬浮窗 4 个核心屏幕 */
enum class PanelScreen {
    INITIAL,
    MESSAGES,
    RESULTS,
    SETTINGS
}

/** 初始态「有事分享」子状态 */
enum class SharePhase {
    IDLE,
    TAGS,
    RESULTS
}

sealed interface RoundState {
    data object Empty : RoundState
    data class Editing(
        val context: RoundContext,
        val messages: List<CapturedMessage>,
        val advisorNote: String = ""
    ) : RoundState
    data class Results(
        val context: RoundContext,
        val capturedMessages: List<CapturedMessage>,
        val allCandidates: List<ReplyCandidate>,
        val batchIndex: Int = 0,
        val selectedIds: Set<CandidateId> = emptySet(),
        val feedbackMap: Map<CandidateId, CandidateFeedback> = emptyMap()
    ) : RoundState {
        val batchSize: Int get() = PromptComposer.REPLY_BATCH_SIZE
        val totalBatches: Int
            get() = if (allCandidates.isEmpty()) 0 else (allCandidates.size + batchSize - 1) / batchSize

        /** 当前页展示的 3 条候选（本地 0 费用翻页） */
        val visibleCandidates: List<ReplyCandidate>
            get() {
                if (allCandidates.isEmpty()) return emptyList()
                val start = (batchIndex.coerceAtLeast(0) * batchSize).coerceAtMost(allCandidates.size)
                return allCandidates.subList(start, (start + batchSize).coerceAtMost(allCandidates.size))
            }

        /** 是否还有未翻完的本地批次 */
        val hasNextLocalBatch: Boolean
            get() = batchIndex + 1 < totalBatches
    }
}

/**
 * 悬浮窗状态（1:1 对齐 Phase 7.8 + 拍板决议）：
 * - 决策 3：彻底删除回复卡改写（无本地编辑框、无 AI 改写状态）；
 * - 决策 4B：SETTINGS 屏包含独立「持续意图（persistentIntention）」输入并透传至 01_reply INTENTION；
 * - 01_reply 15 条本地每批 3 条零费翻页，耗尽后调用 Regenerate 才重调模型；
 * - 顶栏费用与用量来自同进程 UsageRepository 真源：[usage] 为 null 表示账本尚未加载，
 *   非 null 但未计费同样显示「—」——两种情况都不是 ¥0.00，绝不伪造金额。
 */
data class FloatingUiState(
    val theme: ThemeId = ThemeId.DEFAULT,
    val activePerson: PersonSummary? = null,
    val screen: PanelScreen = PanelScreen.INITIAL,
    val sharePhase: SharePhase = SharePhase.IDLE,
    val inputDraft: String = "",
    val editingAdvisorNote: Boolean = false,
    val advisorNoteDraft: String = "",
    val shareMaterial: String = "",
    val selectedShareTypes: Set<String> = emptySet(),
    val selectedShareStyles: Set<String> = emptySet(),
    val selectedShareGoals: Set<String> = emptySet(),
    val shareResults: List<ShareResult> = emptyList(),
    val guideCache: GuideCache? = null,
    val selectedTopicId: String? = null,
    val round: RoundState = RoundState.Empty,
    val generating: Boolean = false,
    val providerReady: Boolean = false,
    val settings: FloatingSettings = FloatingSettings(),
    val archivedCandidateCount: Int = 0,
    val archivedRoundCount: Int? = null,
    val usage: UsageSummary? = null,
    val lastError: String? = null
) {
    val activeAdvice: GuideAdvice
        get() = guideCache?.defaultAdvice ?: DEFAULT_LOCAL_ADVICE

    companion object {
        val DEFAULT_LOCAL_ADVICE = GuideAdvice(
            title = "先自然接住当下状态",
            text = "从对方刚发的消息里挑一个小细节轻接过去；没自然话头时也可以点下方「有事分享」主动聊件日常小事。"
        )
    }
}

sealed interface FloatingIntent {
    data class SwitchScreen(val screen: PanelScreen) : FloatingIntent
    data object CloseSettings : FloatingIntent
    data class UpdateInputDraft(val text: String) : FloatingIntent
    data class AddManualMessage(val role: MessageRole = MessageRole.OTHER) : FloatingIntent
    data class CaptureMessage(val text: String, val role: MessageRole = MessageRole.OTHER) : FloatingIntent
    data class ToggleMessageRole(val messageId: String, val role: MessageRole) : FloatingIntent
    data class RemoveMessage(val messageId: String) : FloatingIntent
    data class SetEditingAdvisorNote(val editing: Boolean) : FloatingIntent
    data class UpdateAdvisorNoteDraft(val note: String) : FloatingIntent
    data object ConfirmAdvisorNote : FloatingIntent
    data object ClearAdvisorNote : FloatingIntent

    // 01_reply 前台生成、本地 3 条/批翻页、耗尽重调、反馈、下一轮双轨落库
    data object GenerateReply : FloatingIntent
    data object NextLocalBatch : FloatingIntent
    data object RegenerateReply : FloatingIntent
    data object StopGeneration : FloatingIntent
    data class ToggleSelectCandidate(val id: CandidateId) : FloatingIntent
    data class ToggleCandidateFeedback(val id: CandidateId, val feedback: CandidateFeedback) : FloatingIntent
    data object NextRound : FloatingIntent
    data object DiscardRound : FloatingIntent

    // 02_share 有事分享
    data object OpenShareTags : FloatingIntent
    data object ExitShare : FloatingIntent
    data class UpdateShareMaterial(val text: String) : FloatingIntent
    data class ToggleShareType(val tag: String) : FloatingIntent
    data class ToggleShareStyle(val tag: String) : FloatingIntent
    data class ToggleShareGoal(val tag: String) : FloatingIntent
    data object GenerateShare : FloatingIntent

    // 03_guide 初始态话题选择
    data class SelectTopic(val topicId: String?) : FloatingIntent

    // 设置页（含决策 4B 独立持续意图输入）
    data class UpdateBackdropOpacity(val percent: Int) : FloatingIntent
    data class UpdateAutoCollapseOutside(val enabled: Boolean) : FloatingIntent
    data class UpdateReplyCardLayout(val layout: ReplyCardLayout) : FloatingIntent
    data class UpdateBubbleSize(val sizeDp: Int) : FloatingIntent
    data class UpdatePersistentIntention(val text: String, val enabled: Boolean) : FloatingIntent
    data object DismissError : FloatingIntent
}

sealed interface FloatingEffect {
    data class ShowMessage(val message: String) : FloatingEffect
    data class CopyText(val text: String) : FloatingEffect
}
