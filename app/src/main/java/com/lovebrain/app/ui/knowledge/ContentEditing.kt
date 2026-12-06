package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.ObservationTrait
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight

/**
 * 内容编辑抽屉的文本解析（对齐原型 `DetailUseCase.edit`）：每行一条，竖线分隔字段。
 *
 * 抽成纯函数是为了让「多行文本 → 结构化数据」这条转换能被直接断言，
 * 也让 Compose 层只负责收集输入、不掺业务规则。
 */
object ContentEditing {

    /** `名称 | 内容` → 生活切片；字段不全的行丢弃。 */
    fun parseLife(text: String, existing: List<LifeItem>): List<LifeItem> {
        val rows = text.lines()
            .map { it.split('|').map(String::trim) }
            .filter { it.size == 2 && it.all(String::isNotEmpty) }
        val nextId = IdSequence(existing.map { it.id }, "L")
        return rows.map { (category, content) ->
            // 与原项逐字段相同的行才继承原 id：后台增量更新按 id 定位，改过的行不能冒用别人的 id
            val unchanged = existing.firstOrNull { it.category == category && it.content == content }
            LifeItem(id = unchanged?.id ?: nextId.next(), category = category, content = content)
        }
    }

    /**
     * 新条目的取号器：从现有最大序号之后递增。
     *
     * Why 取最大序号而不是 `size`：原 id 可能不连续（`L1, L5`），按条数取号会撞上已有的 `L5`；
     * 同一批里的多条新项各自取到不同的号。
     */
    private class IdSequence(existingIds: List<String>, private val prefix: String) {
        private var next: Int = (existingIds.mapNotNull { it.removePrefix(prefix).toIntOrNull() }.maxOrNull() ?: 0) + 1
        fun next(): String = "$prefix${next++}"
    }

    /** 生活切片 → 编辑框文本。 */
    fun formatLife(items: List<LifeItem>): String =
        items.joinToString("\n") { "${it.category} | ${it.content}" }

    /** `日期 | 标题 | 内容` → 共同记忆；与原项逐字段相同的行继承原 id 与状态，新行为「已发生」。 */
    fun parseMemories(text: String, existing: List<MemoryItem>): List<MemoryItem> {
        val rows = text.lines()
            .map { it.split('|').map(String::trim) }
            .filter { it.size == 3 && it.all(String::isNotEmpty) }
        val nextId = IdSequence(existing.map { it.id }, "M")
        return rows.map { (date, title, content) ->
            val unchanged = existing.firstOrNull { it.fullDate == date && it.title == title && it.content == content }
            MemoryItem(
                id = unchanged?.id ?: nextId.next(),
                fullDate = date,
                title = title,
                content = content,
                status = unchanged?.status ?: MemoryStatus.OCCURRED
            )
        }
    }

    /** 共同记忆 → 编辑框文本。 */
    fun formatMemories(items: List<MemoryItem>): String =
        items.joinToString("\n") { "${it.fullDate} | ${it.title} | ${it.content}" }

    /** `名称 | 内容` → 观察小项，最多 4 项。 */
    fun parseTraits(text: String): List<ObservationTrait> =
        text.lines()
            .map { it.split('|').map(String::trim) }
            .filter { it.size == 2 && it.all(String::isNotEmpty) }
            .take(4)
            .map { (label, value) -> ObservationTrait(label = label, value = value) }

    /** 观察小项 → 编辑框文本。 */
    fun formatTraits(traits: List<ObservationTrait>): String =
        traits.joinToString("\n") { "${it.label} | ${it.value}" }

    /** 观察卡 5 个字段 → [Observation]；全空返回 null（表示清空观察）。 */
    fun buildObservation(label: String, title: String, description: String, traitsText: String, advice: String): Observation? {
        if (label.isBlank() && title.isBlank() && description.isBlank() && advice.isBlank() && traitsText.isBlank()) return null
        return Observation(
            label = label.trim(),
            title = title.trim(),
            description = description.trim(),
            traits = parseTraits(traitsText),
            advice = advice.trim()
        )
    }

    /** 逗号或中文逗号分隔的状态关键词，最多 6 个、每个 ≤22 字（与后台写入同一把尺）。 */
    fun parseHighlights(text: String): List<String> =
        text.split(',', '，').map(String::trim).filter(String::isNotEmpty).take(6).map { it.take(22) }

    /** 关键词 → 编辑框文本。 */
    fun formatHighlights(highlights: List<String>): String = highlights.joinToString("，")

    /** 近况：全空返回 null。 */
    fun buildRecent(title: String, description: String, highlightsText: String): RecentStatus? {
        if (title.isBlank() && description.isBlank()) return null
        return RecentStatus(title = title.trim(), description = description.trim(), highlights = parseHighlights(highlightsText))
    }

    /** 近期观察：全空返回 null。 */
    fun buildInsight(title: String, description: String): RelationshipInsight? {
        if (title.isBlank() && description.isBlank()) return null
        return RelationshipInsight(title = title.trim(), description = description.trim())
    }
}
