package com.lovebrain.app.feature.floating

import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GuideAdvice
import com.lovebrain.app.model.GuideCache
import com.lovebrain.app.model.MediaParseStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.ShareResult
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UsageSummary
import com.lovebrain.app.model.UserProfile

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

/** 01_reply 流式增量 15 卡进度快照 */
data class ReplyGenerationProgress(
    val receivedCount: Int = 0,
    val totalCount: Int = PromptComposer.REPLY_CANDIDATE_COUNT
)

/**
 * 正在逐字到达、尚未闭合的那一条候选（01_reply 真流式）。
 *
 * 候选的字符串值一闭合，[GenerateReplyUseCase][com.lovebrain.app.domain.usecase.GenerateReplyUseCase]
 * 就把它作为完整 [ReplyCandidate] 发布并进入 `candidates`，这一份随之清空——同一时刻至多一条，
 * 且**永远不进候选列表**：没有 id、不可选、不可复制，只供结果屏逐字吐字。
 *
 * @param index 候选序号（0 = recommended，1..N = ideas 元素）
 * @param key 01_reply 分支键（`recommended` / `idea_1`..`idea_N`），与闭合后候选的 `key` 同值
 * @param tone 候选标签（由流式事件透传，UI 不认识分支键）
 * @param text 当前已解码的文本前缀
 */
data class StreamingCandidate(
    val index: Int = 0,
    val key: String,
    val tone: String,
    val text: String
)

/**
 * 本轮指纹：把「生成这批候选时的输入」压成一个字符串——每条消息的 `id + role + text + mediaKey + mediaSummary`（按顺序）
 * 加上助手备注。消息增删改序、换归属、换图、改看图解析文案或改备注都会让指纹变化，与 `Results.isStale` 配对使用：
 * 指纹不一致 ⇒ 候选已过期，下一轮不许拿旧候选直接入库。
 */
fun roundFingerprint(messages: List<CapturedMessage>, advisorNote: String): String =
    messages.joinToString(separator = "\u0000") {
        "${it.id}\u0001${it.role}\u0001${it.text}\u0001${it.mediaKey.orEmpty()}\u0001${it.mediaSummary.orEmpty()}"
    } + "\u0000note\u0001$advisorNote"

/** 轮次当前的消息列表，三种状态各自的消息承载字段的统一出口（UI 只问这个，不摸内部字段名） */
val RoundState.roundMessages: List<CapturedMessage>
    get() = when (this) {
        RoundState.Empty -> emptyList()
        is RoundState.Editing -> messages
        is RoundState.Results -> capturedMessages
    }

/** 轮次当前的助手备注，与 [roundMessages] 同一套统一出口 */
val RoundState.roundAdvisorNote: String
    get() = when (this) {
        RoundState.Empty -> ""
        is RoundState.Editing -> advisorNote
        is RoundState.Results -> advisorNote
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
        val candidates: List<ReplyCandidate>,
        val selectedId: CandidateId? = null,
        val advisorNote: String = "",
        val generatedMessageIds: Set<String> = emptySet(),
        /** 生成这批候选时的 [roundFingerprint]；空 = 旧数据没有指纹，回退到 id 集合比对 */
        val generatedFingerprint: String = ""
    ) : RoundState {
        val isStale: Boolean
            get() = if (generatedFingerprint.isNotEmpty()) {
                roundFingerprint(capturedMessages, advisorNote) != generatedFingerprint
            } else {
                capturedMessages.map { it.id }.toSet() != generatedMessageIds
            }

        /** 下一轮入库的候选：显式选中的；一个都没点过就默认第 1 条 */
        val effectiveSelectedId: CandidateId?
            get() = selectedId ?: candidates.firstOrNull()?.id
    }
}

/** 悬浮窗一次「删除消息」被撤销的窗口期内，界面上要显示的那一条待撤销记录 */
data class PendingMessageRemoval(
    val message: CapturedMessage,
    val originalIndex: Int
)

/**
 * 悬浮窗顶部那一行花费统计（[FloatingUsageStat] 的五格），数值全部是**已经格式化好的整串**：
 * 费用怎么念（「—」未知 /「不足 ¥0.01」/ 金额）在聚合那一步一次定型，界面只负责摆，不认识 Double。
 *
 * - [todayCost] 今日 · [lastCost] 本次 · [totalCost] 已统计：未知一律「—」，绝不念成 ¥0.00（未知 ≠ 免费）；
 * - [firstTokenSeconds] 首字耗时；null = 还没有可读的首字耗时，这一格**不画**；
 * - [generateCount] 累计前台生成次数（回复 + 有事分享）。
 */
data class FloatingUsageStat(
    val todayCost: String,
    val lastCost: String,
    val firstTokenSeconds: String?,
    val generateCount: Int,
    val totalCost: String
)

/**
 * 悬浮窗状态：
 * - SETTINGS 屏包含独立「持续意图（persistentIntention）」草稿、开关与保存回执；
 * - 01_reply 真流式：正在吐字的那一条经 [FloatingUiState.streamingCandidate] 逐字直出，
 *   闭合一条进一条候选并带实时进度，「换一批」真实重调模型；
 * - 顶栏费用与用量来自同进程 UsageRepository 真源：[usage] 为 null 表示账本尚未加载，
 *   非 null 但未计费同样显示「—」——两种情况都不是 ¥0.00，绝不伪造金额；
 * - 顶部花费统计行同样来自 UsageRepository 真源：[usageStat] 为 null 表示逐条账本尚未加载。
 */
data class FloatingUiState(
    val theme: ThemeId = ThemeId.DEFAULT,
    val people: List<PersonSummary> = emptyList(),
    val activePerson: PersonSummary? = null,
    val selfProfile: UserProfile? = null,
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
    val replyProgress: ReplyGenerationProgress? = null,
    /** 正在逐字到达、尚未闭合的那一条候选；null = 此刻没有在吐字的候选 */
    val streamingCandidate: StreamingCandidate? = null,
    val committingRound: Boolean = false,
    val providerReady: Boolean = false,
    val settings: FloatingSettings = FloatingSettings(),
    val captureSettings: CaptureSettings? = null,
    val intentionDraft: String = settings.persistentIntention.text,
    val intentionSaving: Boolean = false,
    val intentionSaveReceipt: Int = 0,
    val archivedCandidateCount: Int = 0,
    val archivedRoundCount: Int? = null,
    val usage: UsageSummary? = null,
    val lastError: String? = null,
    val lastErrorKind: ReplyFailureKind? = null,
    /** 刚被横滑删掉、还能撤销的那一条；null = 没有可撤销的删除 */
    val pendingMessageRemoval: PendingMessageRemoval? = null,
    /**
     * 「放弃本轮」已点了一下、正在等用户确认——记的是它针对的那一轮。
     * 换了一批候选、回了消息屏、进了下一轮，这个 id 就对不上当前轮次，确认条自然失效，
     * 各条离开结果屏的路径不必各自记得去清它。
     */
    val confirmDiscardRoundId: RoundId? = null,
    /** 顶部花费统计行；null = 逐条账本尚未加载 */
    val usageStat: FloatingUsageStat? = null,
    /** 气泡态下捕获被拒（如未选人物）时的待展示提示，打开面板后消费展示 */
    val pendingCaptureNotice: String? = null,
    /** 一键截屏进行中（面板已瞬隐、正在取屏或落盘）：为真时再次点击「截屏」必须被防重入挡住 */
    val capturingScreenshot: Boolean = false,
    /** 一键截屏真实可用态（由 requestedEnabled && consentAgreed && accessibilityGranted && supportsScreenshotCapture 同步） */
    val screenshotCaptureEnabled: Boolean = false,
    /** 相册/图片选择器进行中 */
    val pickingImage: Boolean = false
) {
    val hasParsingMedia: Boolean
        get() = round.roundMessages.any {
            it.hasMedia && it.mediaParseStatus == MediaParseStatus.PARSING
        }

    /** 当前结果屏上是否正挂着「确认放弃」条 */
    val confirmDiscardRound: Boolean
        get() = confirmDiscardRoundId != null &&
            (round as? RoundState.Results)?.context?.roundId == confirmDiscardRoundId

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
    data object BackToMessages : FloatingIntent
    data class UpdateInputDraft(val text: String) : FloatingIntent
    data class AddManualMessage(val role: MessageRole = MessageRole.OTHER) : FloatingIntent
    data class ToggleMessageRole(val messageId: String, val role: MessageRole) : FloatingIntent
    data class UpdateMessageMediaSummary(val messageId: String, val summary: String) : FloatingIntent
    data class RetryVisionParse(val messageId: String) : FloatingIntent
    data class CancelVisionParse(val messageId: String) : FloatingIntent
    data class RemoveMessage(val messageId: String) : FloatingIntent
    data object UndoRemoveMessage : FloatingIntent
    data class MoveMessage(val messageId: String, val toIndex: Int) : FloatingIntent
    data class SetEditingAdvisorNote(val editing: Boolean) : FloatingIntent
    data class UpdateAdvisorNoteDraft(val note: String) : FloatingIntent
    data object ConfirmAdvisorNote : FloatingIntent
    data object ClearAdvisorNote : FloatingIntent

    // 01_reply 真流式增量 15 卡、换一批真重调、单选/复制自动单选、下一轮独占持久化
    data object GenerateReply : FloatingIntent
    data object RegenerateReply : FloatingIntent
    data object StopGeneration : FloatingIntent
    data class ToggleSelectCandidate(val id: CandidateId) : FloatingIntent
    data class CopyCandidate(val id: CandidateId) : FloatingIntent
    /**
     * 结果卡单击语义：未选中 → 选中并复制；已选中同一条 → 仅取消选中，绝不重复复制。
     */
    data class TapCandidate(val id: CandidateId) : FloatingIntent
    data object NextRound : FloatingIntent
    /** 有候选时只进入确认态；没有候选（或正在生成）才直接放弃 */
    data object DiscardRound : FloatingIntent
    data object ConfirmDiscardRound : FloatingIntent
    data object CancelDiscardRound : FloatingIntent

    // 02_share 有事分享
    data object OpenShareTags : FloatingIntent
    data object ExitShare : FloatingIntent
    data class UpdateShareMaterial(val text: String) : FloatingIntent
    data class ToggleShareType(val tag: String) : FloatingIntent
    data class ToggleShareStyle(val tag: String) : FloatingIntent
    data class ToggleShareGoal(val tag: String) : FloatingIntent
    data object GenerateShare : FloatingIntent
    /** 从分享生成中返回标签页：中断在途生成，仅切 phase，素材与已选标签全保留 */
    data object BackToShareTags : FloatingIntent

    // 03_guide 初始态话题选择
    data class SelectTopic(val topicId: String?) : FloatingIntent

    // 设置页（含独立持续意图草稿/开关/保存回执）
    sealed interface Settings : FloatingIntent
    data class SelectPerson(val personId: PersonId) : Settings
    data class UpdateBackdropOpacity(val percent: Int) : Settings
    data class UpdateAutoCollapseOutside(val enabled: Boolean) : Settings
    data class UpdateReplyCardLayout(val layout: ReplyCardLayout) : Settings
    data class UpdateBubbleSize(val sizeDp: Int) : Settings
    data class UpdatePersistentIntentionDraft(val text: String) : Settings
    data class TogglePersistentIntention(val enabled: Boolean) : Settings
    data object SavePersistentIntention : Settings
    data object ClearPersistentIntention : Settings
    /** 静默落盘当前持续意图草稿与开关：不发「已保存」提示 */
    data object AutoSavePersistentIntention : Settings
    /** 清空持续意图草稿并静默落盘：不弹任何提示 */
    data object ClearPersistentIntentionSilent : Settings
    data object DismissError : FloatingIntent
    data object ConsumeCaptureNotice : FloatingIntent
}

sealed interface FloatingEffect {
    data class ShowMessage(val message: String) : FloatingEffect
    data class CopyText(val text: String) : FloatingEffect
    data object RoundArchived : FloatingEffect
}
