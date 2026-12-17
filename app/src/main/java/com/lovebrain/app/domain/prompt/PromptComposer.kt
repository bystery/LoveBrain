package com.lovebrain.app.domain.prompt

import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.GuideCache
import com.lovebrain.app.model.GuidePromptOutput
import com.lovebrain.app.model.GuideTopic
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PromptTask
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.ReplyPromptOutput
import com.lovebrain.app.model.SharePromptOutput
import com.lovebrain.app.model.ShareResult
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.util.Jsons
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.Normalizer
import java.util.Locale

data class ComposedPromptPayload(
    val task: PromptTask,
    val system: String,
    val user: String
)

data class ParsedReplyOutput(
    val candidates: List<ReplyCandidate>,
    val imageSummaries: List<String>
)

/**
 * 5 任务 Prompt 拼装与严格 JSON 解析器。
 *
 * 前缀缓存规则：
 * 1. System Prompt 逐字节固定，不插入任何动态变量；缺失时 fail-closed 抛 [PromptAssetMissingException]。
 * 2. User Message 低频静态上下文在前，本轮动态输入在后；绝不在开头拼 `<current_time>`。
 * 3. 空内容整块剪枝，不输出空 XML 标签；用户输入中的闭合围栏标签转义防注入。
 */
class PromptComposer(
    private val promptSource: PromptSourcePort
) {
    private val strictJson = Json {
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
    }

    private val replyJson = Json(strictJson) { ignoreUnknownKeys = true }

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun loadSystemPrompt(task: PromptTask): String {
        val raw = promptSource.read(task.promptPath).trim()
        if (raw.isEmpty()) throw PromptAssetMissingException(task.promptPath)
        return raw
    }

    fun loadSchemaJson(task: PromptTask): String {
        val raw = promptSource.read(task.schemaPath).trim()
        if (raw.isEmpty()) throw PromptAssetMissingException(task.schemaPath)
        return raw
    }

    fun buildReplyPayload(
        chatMessages: List<String>,
        selfProfile: String = "",
        partnerProfile: String = "",
        recentContext: String = "",
        historyLines: List<String> = emptyList(),
        remark: String = "",
        intention: String = "",
        supplementLines: List<String> = emptyList(),
        messageImageNumbers: List<Int?> = emptyList()
    ): ComposedPromptPayload {
        require(messageImageNumbers.isEmpty() || messageImageNumbers.size == chatMessages.size) {
            "messageImageNumbers 长度必须与 chatMessages 一致"
        }
        val sanitizedChat = chatMessages.mapIndexed { index, raw ->
            val trimmed = raw.trim()
            val colonIdx = trimmed.indexOf(':')
            val hasSpeaker = colonIdx > 0 && trimmed.substring(0, colonIdx).none { it.isWhitespace() }
            val speaker = if (hasSpeaker) trimmed.substring(0, colonIdx + 1) else ""
            val rawBody = sanitizeLine(if (hasSpeaker) trimmed.substring(colonIdx + 1) else trimmed)
            val imageTag = messageImageNumbers.getOrNull(index)?.let { "[图片#$it]" }
            val body = if (imageTag != null && rawBody == "[图片]") "" else rawBody
            val bodyWithImage = when {
                imageTag != null && body.isNotEmpty() -> "$imageTag $body"
                imageTag != null -> imageTag
                else -> body
            }
            when {
                speaker.isNotEmpty() && bodyWithImage.isNotEmpty() -> "$speaker $bodyWithImage"
                else -> bodyWithImage
            }
        }.filter { it.isNotEmpty() }.toMutableList()
        require(sanitizedChat.isNotEmpty()) { "chatMessages 为空时应由业务层拦截，不调用模型" }

        val cleanRemark = sanitizeLine(remark)
        if (cleanRemark.isNotEmpty()) {
            sanitizedChat.add("REMARK: $cleanRemark")
        }
        val cleanIntention = sanitizeLine(intention)
        if (cleanIntention.isNotEmpty()) {
            sanitizedChat.add("INTENTION: $cleanIntention")
        }

        val userMsg = joinBlocks(
            xmlBlock("self_profile", sanitizeBlock(selfProfile)),
            xmlBlock("profile", sanitizeBlock(partnerProfile)),
            xmlBlock(
                "context",
                recentContext.trim().takeIf { it.isNotEmpty() }?.let { "对方近况：${sanitizeBlock(it)}" }.orEmpty()
            ),
            xmlBlock("history", historyLines.map { sanitizeLine(it) }),
            xmlBlock("supplements", supplementLines.map { sanitizeLine(it) }),
            xmlBlock("chat", sanitizedChat)
        )
        return ComposedPromptPayload(
            task = PromptTask.REPLY,
            system = loadSystemPrompt(PromptTask.REPLY),
            user = userMsg
        )
    }

    fun buildSharePayload(
        material: String = "",
        shareTypes: List<String> = emptyList(),
        shareStyles: List<String> = emptyList(),
        shareGoals: List<String> = emptyList(),
        selfProfile: String = "",
        partnerProfile: String = "",
        recentContext: String = "",
        historyLines: List<String> = emptyList(),
        supplementLines: List<String> = emptyList()
    ): ComposedPromptPayload {
        val cleanMaterial = sanitizeLine(material)
        val types = shareTypes.map { sanitizeLine(it) }.filter { it.isNotEmpty() }
        val styles = shareStyles.map { sanitizeLine(it) }.filter { it.isNotEmpty() }
        val goals = shareGoals.map { sanitizeLine(it) }.filter { it.isNotEmpty() }
        require(cleanMaterial.isNotEmpty() || types.isNotEmpty() || styles.isNotEmpty() || goals.isNotEmpty()) {
            "分享素材与三行标签不能同时为空"
        }

        val shareLines = mutableListOf<String>()
        if (cleanMaterial.isNotEmpty()) shareLines.add("分享素材：$cleanMaterial")
        if (types.isNotEmpty()) shareLines.add("分享类型：${types.joinToString("、")}")
        if (styles.isNotEmpty()) shareLines.add("表达风格：${styles.joinToString("、")}")
        if (goals.isNotEmpty()) shareLines.add("表达目的：${goals.joinToString("、")}")

        val userMsg = joinBlocks(
            xmlBlock("self_profile", sanitizeBlock(selfProfile)),
            xmlBlock("profile", sanitizeBlock(partnerProfile)),
            xmlBlock(
                "context",
                recentContext.trim().takeIf { it.isNotEmpty() }?.let { "对方近况：${sanitizeBlock(it)}" }.orEmpty()
            ),
            xmlBlock("history", historyLines.map { sanitizeLine(it) }),
            xmlBlock("supplements", supplementLines.map { sanitizeLine(it) }),
            xmlBlock("share_input", shareLines)
        )
        return ComposedPromptPayload(
            task = PromptTask.SHARE,
            system = loadSystemPrompt(PromptTask.SHARE),
            user = userMsg
        )
    }

    fun buildGuidePayload(
        selfProfile: String = "",
        partnerProfile: String = "",
        recentContext: String = "",
        historyLines: List<String> = emptyList(),
        supplementLines: List<String> = emptyList()
    ): ComposedPromptPayload {
        val userMsg = joinBlocks(
            xmlBlock("self_profile", sanitizeBlock(selfProfile)),
            xmlBlock("profile", sanitizeBlock(partnerProfile)),
            xmlBlock(
                "context",
                recentContext.trim().takeIf { it.isNotEmpty() }?.let { "对方近况：${sanitizeBlock(it)}" }.orEmpty()
            ),
            xmlBlock("history", historyLines.map { sanitizeLine(it) }),
            xmlBlock("supplements", supplementLines.map { sanitizeLine(it) })
        )
        return ComposedPromptPayload(
            task = PromptTask.GUIDE,
            system = loadSystemPrompt(PromptTask.GUIDE),
            user = userMsg
        )
    }

    fun buildBgFactsPayload(
        newEvents: List<String>,
        existingIdentity: JsonObject? = null,
        existingLife: List<String> = emptyList(),
        existingMemories: List<String> = emptyList(),
        existingRecent: String = ""
    ): ComposedPromptPayload {
        val cleanEvents = newEvents.map { sanitizeLine(it) }.filter { it.isNotEmpty() }
        require(cleanEvents.isNotEmpty()) { "newEvents 为空，不应调用 04_bg_facts" }
        val identityText = existingIdentity?.takeIf { it.isNotEmpty() }?.toString().orEmpty()

        val userMsg = joinBlocks(
            xmlBlock("existing_identity", identityText),
            xmlBlock("existing_life", existingLife.map { sanitizeLine(it) }),
            xmlBlock("existing_memories", existingMemories.map { sanitizeLine(it) }),
            xmlBlock("existing_recent", sanitizeBlock(existingRecent)),
            xmlBlock("new_events", cleanEvents)
        )
        return ComposedPromptPayload(
            task = PromptTask.BG_FACTS,
            system = loadSystemPrompt(PromptTask.BG_FACTS),
            user = userMsg
        )
    }

    fun buildBgProfilePayload(
        windowEvents: List<String>,
        partnerFacts: String = "",
        oldProfile: String = "",
        oldRelation: String = ""
    ): ComposedPromptPayload {
        val cleanEvents = windowEvents.map { sanitizeLine(it) }.filter { it.isNotEmpty() }
        require(cleanEvents.isNotEmpty()) { "windowEvents 为空，不应调用 05_bg_profile" }

        val userMsg = joinBlocks(
            xmlBlock("partner_facts", sanitizeBlock(partnerFacts)),
            xmlBlock("old_profile", sanitizeBlock(oldProfile)),
            xmlBlock("old_relation", sanitizeBlock(oldRelation)),
            xmlBlock("window_events", cleanEvents)
        )
        return ComposedPromptPayload(
            task = PromptTask.BG_PROFILE,
            system = loadSystemPrompt(PromptTask.BG_PROFILE),
            user = userMsg
        )
    }

    // ═══════════ 5 任务响应解析与拍平 ═══════════

    /** 校验全部 15 分支顺序并解析末尾可选的 image_summaries（每张图多行逐行对话描述）。 */
    fun parseAndFlattenReply(
        rawJson: String,
        generationId: GenerationId,
        personId: PersonId,
        createdAtMillis: Long,
        streamed: List<ReplyCandidate> = emptyList()
    ): ParsedReplyOutput {
        val cleaned = Jsons.extractJsonObject(rawJson) ?: rawJson.trim()
        val parsed = replyJson.decodeFromString<ReplyPromptOutput>(cleaned)
        val orderedPairs = listOf(
            "recommended" to parsed.recommended,
            "tones.bad_boy" to parsed.tones.badBoy,
            "tones.playful" to parsed.tones.playful,
            "tones.warm" to parsed.tones.warm,
            "tones.calm" to parsed.tones.calm,
            "social_moves.courtesy" to parsed.socialMoves.courtesy,
            "social_moves.share_self" to parsed.socialMoves.shareSelf,
            "escalation.flirt" to parsed.escalation.flirt,
            "escalation.invite" to parsed.escalation.invite,
            "escalation.boundary" to parsed.escalation.boundary,
            "escalation.pull_back" to parsed.escalation.pullBack,
            "directions.follow" to parsed.directions.follow,
            "directions.expand" to parsed.directions.expand,
            "directions.express" to parsed.directions.express,
            "directions.pivot" to parsed.directions.pivot
        )
        val all = orderedPairs.associate { (key, text) ->
            key to replyCandidate(key, text, generationId, personId, createdAtMillis)
        }
        require(streamed.all { all[it.key] == it }) { "01_reply 流式分支与完整输出不一致" }
        val candidates = (streamed + all.values).distinctBy { normalizedReplyText(it.text) }
        // 摘要与图片按位一一对应，空白位必须原位保留（过滤会让后面的摘要前移挂到错的图上）；
        // 保留逐行对话结构中的 \n，再截断到存储上限内，否则「下一轮」归档会被 ChatMediaSummary 上限的 require 卡死
        val imageSummaries = parsed.imageSummaries.map { sanitizeMultilineSummary(it, IMAGE_SUMMARY_LIMIT) }
        return ParsedReplyOutput(
            candidates = candidates,
            imageSummaries = imageSummaries
        )
    }

    /** Validate all 15 branches and preserve the order of cards already displayed by the stream. */
    fun parseAndFlattenReplyCandidates(
        rawJson: String,
        generationId: GenerationId,
        personId: PersonId,
        createdAtMillis: Long,
        streamed: List<ReplyCandidate> = emptyList()
    ): List<ReplyCandidate> = parseAndFlattenReply(
        rawJson = rawJson,
        generationId = generationId,
        personId = personId,
        createdAtMillis = createdAtMillis,
        streamed = streamed
    ).candidates

    /** 01_reply 分支键 → 界面语气标签。分支键只来自词表，出现表外键说明解析器与词表分叉，直接失败。 */
    fun replyToneLabel(key: String): String =
        REPLY_TONE_LABELS[key] ?: error("01_reply 流式分支 $key 不在语气词表里")

    internal fun replyCandidate(
        key: String,
        text: String,
        generationId: GenerationId,
        personId: PersonId,
        createdAtMillis: Long
    ): ReplyCandidate {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "01_reply 分支 $key 不能为空" }
        return ReplyCandidate(
            id = CandidateId("${generationId.value}:${REPLY_TONE_LABELS.keys.indexOf(key)}"),
            generationId = generationId,
            personId = personId,
            key = key,
            tone = REPLY_TONE_LABELS.getValue(key),
            text = trimmed,
            createdAtMillis = createdAtMillis
        )
    }

    fun parseShareResults(rawJson: String): List<ShareResult> {
        val cleaned = Jsons.extractJsonObject(rawJson) ?: rawJson.trim()
        val parsed = strictJson.decodeFromString<SharePromptOutput>(cleaned)
        require(parsed.results.size >= MIN_SHARE_RESULTS) {
            "02_share 返回条数不足：期望 >=$MIN_SHARE_RESULTS，实际 ${parsed.results.size}"
        }
        return parsed.results.map { item ->
            require(item.text.isNotBlank()) { "02_share 存在空白开场白" }
            require(item.path.size == 3 && item.path.all { it.isNotBlank() }) {
                "02_share 延伸路径必须恰好包含 3 个非空节点"
            }
            ShareResult(text = item.text.trim(), path = item.path.map { it.trim() })
        }
    }

    fun parseGuideCache(rawJson: String, personId: PersonId?, updatedAtMillis: Long): GuideCache {
        val cleaned = Jsons.extractJsonObject(rawJson) ?: rawJson.trim()
        val parsed = strictJson.decodeFromString<GuidePromptOutput>(cleaned)
        require(parsed.defaultAdvice.title.isNotBlank() && parsed.defaultAdvice.text.isNotBlank()) {
            "03_guide defaultAdvice 不能为空"
        }
        val topics = parsed.topics.take(6).mapIndexed { index, raw ->
            val normalizedLabel = raw.label.trim().let { if (it.startsWith("#")) it else "#$it" }
            require(raw.steps.size == 3 && raw.steps.all { it.isNotBlank() }) {
                "03_guide topic[$index] 必须包含 3 步非空指引"
            }
            GuideTopic(
                id = "topic_${index}_${normalizedLabel.hashCode().toUInt().toString(16)}",
                label = normalizedLabel,
                steps = raw.steps.map { it.trim() }
            )
        }
        val shareTypes = parsed.shareTypes.map { it.trim() }.filter { it.isNotEmpty() }.take(8)
        return GuideCache(
            personId = personId,
            defaultAdvice = parsed.defaultAdvice.copy(
                title = parsed.defaultAdvice.title.trim(),
                text = parsed.defaultAdvice.text.trim()
            ),
            topics = topics,
            shareTypes = shareTypes,
            updatedAtMillis = updatedAtMillis
        )
    }

    fun parseBgFacts(rawJson: String): BgFactsPromptOutput =
        lenientJson.decodeFromString(Jsons.extractJsonObject(rawJson) ?: rawJson.trim())

    fun parseBgProfile(rawJson: String): BgProfilePromptOutput =
        lenientJson.decodeFromString(Jsons.extractJsonObject(rawJson) ?: rawJson.trim())

    // ═══════════ 人物详情摘要辅助 ═══════════

    fun formatPartnerProfile(detail: PersonDetail): String {
        val lines = mutableListOf<String>()
        val header = listOfNotNull(
            detail.summary.name.takeIf { it.isNotBlank() },
            detail.summary.phase.wireValue,
            detail.ageText.takeIf { it.isNotBlank() }?.let { "${it}岁" },
            detail.city.takeIf { it.isNotBlank() },
            detail.job.takeIf { it.isNotBlank() },
            detail.summary.mbti?.takeIf { it.isNotBlank() },
            detail.summary.zodiac?.takeIf { it.isNotBlank() }
        )
        if (header.isNotEmpty()) lines.add(header.joinToString(" · "))
        if (detail.summary.tags.isNotEmpty()) {
            lines.add("标签：${detail.summary.tags.joinToString("、")}")
        }
        if (detail.life.isNotEmpty()) {
            lines.add("生活切片：" + detail.life.takeLast(8).joinToString("；") { "${it.category}:${it.content}" })
        }
        val memories = activeMemories(detail.memories, PARTNER_PROFILE_MEMORY_LIMIT)
        if (memories.isNotEmpty()) {
            lines.add("共同记忆（日期 | 状态 | 标题 | 内容）：")
            memories.forEach { memory -> lines.add(memoryLine(memory)) }
        }
        detail.observation?.let { obs ->
            val observation = listOf(obs.title, obs.description, obs.advice).filter { it.isNotBlank() }
            if (observation.isNotEmpty()) lines.add("人格观察：${observation.joinToString("；")}")
            if (obs.traits.isNotEmpty()) {
                lines.add("特质：" + obs.traits.joinToString("；") { "${it.label}：${it.value}" })
            }
        }
        detail.insight?.let { insight ->
            val content = listOf(insight.title, insight.description).filter { it.isNotBlank() }
            if (content.isNotEmpty()) lines.add("关系洞察：${content.joinToString("；")}")
        }
        return lines.joinToString("\n")
    }

    fun formatRecentContext(detail: PersonDetail): String = detail.recent?.let { recent ->
        buildList {
            val overview = listOf(recent.title, recent.description).filter { it.isNotBlank() }
            if (overview.isNotEmpty()) add(overview.joinToString("："))
            recent.highlights.filter { it.isNotBlank() }.forEach { add("- $it") }
        }.joinToString("\n")
    }.orEmpty()

    fun formatSupplementLines(detail: PersonDetail): List<String> = detail.supplements.asSequence()
        .filter { it.text.isNotBlank() }
        .sortedWith(compareBy(SupplementItem::date, SupplementItem::createdAtMillis, SupplementItem::id))
        .toList()
        .takeLast(PARTNER_SUPPLEMENT_LIMIT)
        .map { "${it.date} ${it.kind.label}：${it.text.trim()}" }

    fun formatExistingIdentity(detail: PersonDetail): JsonObject = buildJsonObject {
        if (detail.summary.name.isNotBlank()) put("name", detail.summary.name)
        detail.ageText.toIntOrNull()?.let { put("age", JsonPrimitive(it)) }
        if (detail.city.isNotBlank()) put("city", detail.city)
        if (detail.job.isNotBlank()) put("job", detail.job)
        detail.summary.mbti?.takeIf { it.isNotBlank() }?.let { put("mbti", it) }
        detail.summary.zodiac?.takeIf { it.isNotBlank() }?.let { put("zodiac", it) }
    }

    private fun xmlBlock(tag: String, content: String): String {
        val body = content.trim()
        if (body.isEmpty()) return ""
        return "<$tag>\n$body\n</$tag>"
    }

    private fun xmlBlock(tag: String, lines: List<String>): String {
        val body = lines.map { it.trim('\r', '\n') }.filter { it.isNotBlank() }.joinToString("\n")
        if (body.isEmpty()) return ""
        return "<$tag>\n$body\n</$tag>"
    }

    private fun joinBlocks(vararg blocks: String): String =
        blocks.filter { it.isNotEmpty() }.joinToString("\n\n")

    /** 清洗单行用户输入：折叠换行并幂等转义可能闭合 XML 围栏的标签，守住提示词注入边界 */
    private fun sanitizeLine(raw: String): String =
        escapeClosingTag(singleLine(raw)).trim()

    /** 清洗多行图片摘要：保留逐行对话的 \n 与中间空行，标准化换行、去每行首尾缩进、逐行幂等转义 </ 防注入，再按上限截断 */
    private fun sanitizeMultilineSummary(raw: String, limit: Int): String {
        val cleaned = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { line -> if (line.isBlank()) line else escapeClosingTag(line.trimStart()).trimEnd() }
            .dropWhile { it.isBlank() }
            .dropLastWhile { it.isBlank() }
            .joinToString("\n")
        if (cleaned.length <= limit) return cleaned
        // 边界刚好落在 `<\/` 中间的 `\` 时一并退格，避免截出孤立反斜杠
        val cutLength = if (cleaned[limit - 1] == '\\' && cleaned.getOrNull(limit) == '/') {
            limit - 1
        } else {
            limit
        }
        return cleaned.substring(0, cutLength).trimEnd()
    }

    private fun sanitizeBlock(raw: String): String =
        escapeClosingTag(raw).trim()

    companion object {
        const val BG_FACTS_INTERVAL_ROUNDS = 10
        const val BG_PROFILE_INTERVAL_ROUNDS = 20
        const val MIN_SHARE_RESULTS = 8
        const val REPLY_CANDIDATE_COUNT = 15
        const val PARTNER_PROFILE_MEMORY_LIMIT = 12
        /** 每条图片摘要的存储上限（字符数），与 Room 层 CHAT_MEDIA_SUMMARY_LIMIT 的 require 同口径 */
        const val IMAGE_SUMMARY_LIMIT = 2000
        private const val PARTNER_SUPPLEMENT_LIMIT = 8
        /** 05_bg_profile 评估关系阶段时参考的共同记忆条数上限 */
        const val BG_PROFILE_MEMORY_LIMIT = 20

        /**
         * 喂给模型的「有效记忆」唯一口径，前台 <profile> 与 05_bg_profile 的 <partner_facts> 必须同源。
         * 已取消的约定不再是有效的计划或事实，喂给模型会诱导它沿用失效信息；存储序为旧→新，
         * Prompt 最需要的是较新的约定与事件，故取最新 N 条并保持时间顺序。
         */
        fun activeMemories(all: List<MemoryItem>, limit: Int): List<MemoryItem> =
            all.filter { it.status != MemoryStatus.CANCELLED }.takeLast(limit)

        /** sanitizeBlock 不折叠换行，而 profile 内一条记忆必须独占一行，否则会被拆成多条 */
        private fun singleLine(raw: String): String =
            raw.replace('\r', ' ').replace('\n', ' ')

        fun memoryLine(memory: MemoryItem): String =
            "- ${singleLine(memory.fullDate)} | ${PARTNER_PROFILE_MEMORY_STATUS[memory.status]} | " +
                "${singleLine(memory.title)} | ${singleLine(memory.content)}"

        /** System Prompt 不解释 profile 结构，故记忆状态必须用自描述的中文词；未标注状态视为已发生的事实（与 04 口径一致） */
        val PARTNER_PROFILE_MEMORY_STATUS: Map<MemoryStatus?, String> = mapOf(
            MemoryStatus.PLANNED to "计划中",
            MemoryStatus.OCCURRED to "已发生",
            null to "已发生"
        )

        val REPLY_TONE_LABELS: Map<String, String> = linkedMapOf(
            "recommended" to "推荐",
            "tones.bad_boy" to "推拉",
            "tones.playful" to "逗趣",
            "tones.warm" to "走心",
            "tones.calm" to "高冷",
            "social_moves.courtesy" to "礼貌",
            "social_moves.share_self" to "分享",
            "escalation.flirt" to "暧昧",
            "escalation.invite" to "邀约",
            "escalation.boundary" to "边界",
            "escalation.pull_back" to "抽离",
            "directions.follow" to "顺接",
            "directions.expand" to "延展",
            "directions.express" to "表达",
            "directions.pivot" to "转场"
        )

        private val CLOSING_TAG_REGEX = Regex("""(?<!\\)((?:\\\\)*)</""")
        private val replyNoise = Regex("[\\p{P}\\p{Z}\\p{Cf}\\s]+")

        private fun escapeClosingTag(raw: String): String =
            CLOSING_TAG_REGEX.replace(raw) { match -> "${match.groupValues[1]}<\\/" }

        internal fun normalizedReplyText(text: String): String {
            val normalized = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)
            return normalized.replace(replyNoise, "").ifEmpty { normalized }
        }
    }
}
