package com.lovebrain.app.domain.prompt

import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.model.BgFactsPromptOutput
import com.lovebrain.app.model.BgProfilePromptOutput
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.ChatStyle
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

/**
 * 全任务 Prompt 拼装与结构化响应解析器。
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

    private val replyJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = false
    }

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun loadSystemPrompt(task: PromptTask, style: ChatStyle = ChatStyle.DEFAULT): String {
        val path = task.promptPathFor(style)
        val raw = promptSource.read(path).trim()
        if (raw.isEmpty()) throw PromptAssetMissingException(path)
        return raw
    }

    fun loadSchemaJson(task: PromptTask): String {
        val raw = promptSource.read(task.schemaPath).trim()
        if (raw.isEmpty()) throw PromptAssetMissingException(task.schemaPath)
        return raw
    }

    /** 06_vision_parse：单张截图/图片还原与解读（无 schema.json，直接返回文本摘要）。 */
    fun buildVisionParsePayload(): ComposedPromptPayload = ComposedPromptPayload(
        task = PromptTask.VISION_PARSE,
        system = loadSystemPrompt(PromptTask.VISION_PARSE),
        user = VISION_PARSE_USER_PROMPT
    )

    fun buildReplyPayload(
        chatMessages: List<String>,
        style: ChatStyle = ChatStyle.DEFAULT,
        selfProfile: String = "",
        partnerProfile: String = "",
        recentContext: String = "",
        historyLines: List<String> = emptyList(),
        remark: String = "",
        intention: String = "",
        supplementLines: List<String> = emptyList()
    ): ComposedPromptPayload {
        val sanitizedChat = chatMessages.mapNotNull { raw ->
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return@mapNotNull null
            // 图片看图解析记录：以中性标识整体承接（含内部换行与 `对方：/我：` 标注），
            // 绝不按 `X:` 疑似发言人重排，也不加外层 USER/PARTNER 前缀覆盖内部视角
            if (trimmed.startsWith(MEDIA_RECORD_PREFIX)) {
                return@mapNotNull escapeClosingTag(
                    trimmed.replace("\r\n", "\n").replace('\r', '\n')
                )
            }
            // 其余行只认约定发言人前缀（USER:/PARTNER:，且冒号后为空白或行尾），其余含冒号的
            // 纯文本（如「注意:https://example.com」）整行走 sanitizeLine，绝不拆成发言人改写
            val speaker = CHAT_SPEAKER_PREFIXES.firstOrNull { trimmed.startsWith(it) }?.let { prefix ->
                prefix.takeIf { trimmed.length == prefix.length || trimmed[prefix.length].isWhitespace() }
            }.orEmpty()
            val body = sanitizeLine(if (speaker.isNotEmpty()) trimmed.substring(speaker.length) else trimmed)
            when {
                speaker.isNotEmpty() && body.isNotEmpty() -> "$speaker $body"
                speaker.isNotEmpty() -> speaker
                else -> body
            }
        }.toMutableList()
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
            system = loadSystemPrompt(PromptTask.REPLY, style),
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

    // ═══════════ 任务响应解析与拍平 ═══════════

    /**
     * 解析 01_reply 响应（recommended + ideas[]）：
     * - 数量宽松验收：要求 recommended 非空且至少有 1 条非空 idea，不写死 ideas 条数；
     * - 按 rawArrayIndex + 1 生成稳定 CandidateId 与 key（"recommended" / "idea_$index"）；
     * - 严格保留已流式上屏 [streamed] 的顺序与稳定 id，终态补齐非空 tag 时仅原地更新同 id 的 tone，
     *   不闪烁不重排，再追加未流式到达的有效项并按 [normalizedReplyText] 去重。
     */
    fun parseAndFlattenReply(
        rawJson: String,
        generationId: GenerationId,
        personId: PersonId,
        createdAtMillis: Long,
        streamed: List<ReplyCandidate> = emptyList()
    ): List<ReplyCandidate> {
        val cleaned = Jsons.extractJsonObject(rawJson) ?: rawJson.trim()
        val parsed = replyJson.decodeFromString<ReplyPromptOutput>(cleaned)
        require(parsed.recommended.isNotBlank()) { "01_reply recommended 不能为空" }
        val validIdeas = parsed.ideas.mapIndexedNotNull { rawIndex, idea ->
            val trimmed = idea.text.trim()
            if (trimmed.isEmpty()) null
            else ValidIdea(
                index = rawIndex + 1,
                key = "idea_${rawIndex + 1}",
                tag = idea.tag,
                text = trimmed
            )
        }
        require(validIdeas.isNotEmpty()) { "01_reply ideas 至少需要 1 条非空回复" }

        val recommendedText = parsed.recommended.trim()
        val parsedById = LinkedHashMap<CandidateId, ReplyCandidate>(validIdeas.size + 1)
        parsedById[CandidateId("${generationId.value}:0")] = replyCandidate(
            index = 0,
            key = "recommended",
            tag = "推荐",
            text = recommendedText,
            generationId = generationId,
            personId = personId,
            createdAtMillis = createdAtMillis
        )
        validIdeas.forEach { idea ->
            val id = CandidateId("${generationId.value}:${idea.index}")
            parsedById[id] = replyCandidate(
                index = idea.index,
                key = idea.key,
                tag = idea.tag,
                text = idea.text,
                generationId = generationId,
                personId = personId,
                createdAtMillis = createdAtMillis
            )
        }

        val result = ArrayList<ReplyCandidate>(parsedById.size)
        val seenIds = HashSet<CandidateId>(parsedById.size)
        val seenNormalized = HashSet<String>(parsedById.size)

        for (candidate in streamed) {
            if (candidate.text.isBlank()) continue
            val normalized = normalizedReplyText(candidate.text)
            if (!seenIds.add(candidate.id) || !seenNormalized.add(normalized)) continue
            val authoritative = parsedById[candidate.id]
            val merged = if (authoritative != null) {
                val resolvedText = authoritative.text
                val resolvedTone = when {
                    authoritative.tone == "推荐" -> "推荐"
                    authoritative.tone != "灵感" -> authoritative.tone
                    candidate.tone.isNotBlank() && candidate.tone != "灵感" -> candidate.tone
                    else -> "灵感"
                }
                candidate.copy(text = resolvedText, tone = resolvedTone)
            } else {
                candidate
            }
            result.add(merged)
        }

        for (candidate in parsedById.values) {
            if (candidate.id in seenIds) continue
            val normalized = normalizedReplyText(candidate.text)
            if (seenNormalized.add(normalized)) {
                result.add(candidate)
            }
        }
        return result
    }

    fun replyCandidate(
        index: Int,
        key: String,
        tag: String,
        text: String,
        generationId: GenerationId,
        personId: PersonId,
        createdAtMillis: Long
    ): ReplyCandidate {
        require(index >= 0) { "01_reply 候选下标不能为负数: $index" }
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "01_reply 分支 $key 不能为空" }
        val resolvedTone = tag.trim().ifEmpty { if (index == 0) "推荐" else "灵感" }
        return ReplyCandidate(
            id = CandidateId("${generationId.value}:$index"),
            generationId = generationId,
            personId = personId,
            key = key,
            tone = resolvedTone,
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

    private data class ValidIdea(
        val index: Int,
        val key: String,
        val tag: String,
        val text: String
    )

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

    /** 清洗多行块输入：标准化换行、逐行幂等转义闭合 XML 围栏标签 */
    private fun sanitizeBlock(raw: String): String =
        escapeClosingTag(raw.replace("\r\n", "\n").replace("\r", "\n")).trim()

    companion object {
        /** 01_reply 目标候选条数（recommended + 14 条 ideas = 15 条，仅供流式进度展示，非硬性崩盘下限）。 */
        const val REPLY_CANDIDATE_COUNT = 15

        /**
         * 图片看图解析文本在 `<chat>` 中的中性承接标识。带此前缀的消息行跳过发言人重排与
         * 外层 USER/PARTNER 前缀，发言人视角由 06_vision_parse 输出内部的 `对方：/我：` 标注决定。
         */
        const val MEDIA_RECORD_PREFIX = "[图片记录]"

        /**
         * `<chat>` 中唯一认可的发言人前缀，与生产者同源：`USER:/PARTNER:` 由
         * `formatChatMessageForPrompt` 与知识库历史行产出，且冒号后须为空白或行尾。
         * `REMARK:/INTENTION:` 由本类在清洗后直接追加，媒体记录行的内部标注是全角冒号
         * 「对方：/我：」，二者都不经过发言人识别，故不在此列。
         */
        private val CHAT_SPEAKER_PREFIXES = listOf("USER:", "PARTNER:")
        const val BG_FACTS_INTERVAL_ROUNDS = 10
        const val BG_PROFILE_INTERVAL_ROUNDS = 20
        const val MIN_SHARE_RESULTS = 8
        const val PARTNER_PROFILE_MEMORY_LIMIT = 12
        const val VISION_PARSE_USER_PROMPT = "请按要求还原并解读这张图片。"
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
