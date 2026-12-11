package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.feature.knowledge.MANUAL_RECORD_LIMIT
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.ObservationTrait
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight
import kotlinx.serialization.Serializable

@Serializable
data class EditableTraitRow(
    val key: String = "",
    val label: String = "",
    val value: String = ""
)

@Serializable
data class EditableLifeRow(
    val key: String = "",
    val id: String? = null,
    val category: String = "日常",
    val content: String = ""
)

@Serializable
data class EditableMemoryRow(
    val key: String = "",
    val id: String? = null,
    val fullDate: String = "",
    val title: String = "",
    val content: String = "",
    val status: MemoryStatus? = MemoryStatus.OCCURRED,
    val originalDate: String? = null
)

sealed interface StructuredBuildResult<out T> {
    data class Success<T>(val value: T) : StructuredBuildResult<T>
    data class Error(val message: String) : StructuredBuildResult<Nothing>
}

/**
 * 内容编辑抽屉的结构化校验与构建。
 */
object ContentEditing {

    private class IdSequence(existingIds: List<String>, private val prefix: String) {
        private var next: Int = (existingIds.mapNotNull { it.removePrefix(prefix).toIntOrNull() }.maxOrNull() ?: 0) + 1
        fun next(): String = "$prefix${next++}"
    }

    /** 结构化构建人格观察：不静默丢弃半填写的观察小项。 */
    fun buildStructuredObservation(
        label: String,
        title: String,
        description: String,
        traits: List<EditableTraitRow>,
        advice: String
    ): StructuredBuildResult<Observation?> {
        if (traits.size > 4) return StructuredBuildResult.Error("观察小项最多保留 4 条。")
        traits.forEachIndexed { index, row ->
            val hasLabel = row.label.isNotBlank()
            val hasValue = row.value.isNotBlank()
            if (hasLabel != hasValue) {
                return StructuredBuildResult.Error("第 ${index + 1} 条观察小项的名称与内容不能只填一项。")
            }
        }
        val validTraits = traits
            .filter { it.label.isNotBlank() && it.value.isNotBlank() }
            .map { ObservationTrait(label = it.label.trim(), value = it.value.trim()) }
        if (label.isBlank() && title.isBlank() && description.isBlank() && advice.isBlank() && validTraits.isEmpty()) {
            return StructuredBuildResult.Success(null)
        }
        return StructuredBuildResult.Success(
            Observation(
                label = label.trim(),
                title = title.trim(),
                description = description.trim(),
                traits = validTraits,
                advice = advice.trim()
            )
        )
    }

    /** 结构化构建生活切片：逐条校验，绝不静默丢行，既有条目保留原 id。 */
    fun buildStructuredLife(
        rows: List<EditableLifeRow>,
        existing: List<LifeItem>
    ): StructuredBuildResult<List<LifeItem>> {
        if (rows.size > MANUAL_RECORD_LIMIT) {
            return StructuredBuildResult.Error("生活切片最多保留 ${MANUAL_RECORD_LIMIT} 条。")
        }
        rows.forEachIndexed { index, row ->
            if (row.category.isBlank() || row.content.isBlank()) {
                return StructuredBuildResult.Error("第 ${index + 1} 条生活切片的类别与内容不能为空。")
            }
        }
        val nextId = IdSequence(existing.map { it.id } + rows.mapNotNull { it.id }, "L")
        val items = rows.map { row ->
            LifeItem(
                id = row.id?.takeIf { it.isNotBlank() } ?: nextId.next(),
                category = row.category.trim(),
                content = row.content.trim()
            )
        }
        return StructuredBuildResult.Success(items)
    }

    /** 结构化构建共同记忆：逐条校验，绝不静默丢行，保留既有 id 与未改动的旧状态（含 null/计划中/已发生/已取消）。 */
    fun buildStructuredMemories(
        rows: List<EditableMemoryRow>,
        existing: List<MemoryItem>
    ): StructuredBuildResult<List<MemoryItem>> {
        if (rows.size > MANUAL_RECORD_LIMIT) {
            return StructuredBuildResult.Error("共同记忆最多保留 ${MANUAL_RECORD_LIMIT} 条。")
        }
        rows.forEachIndexed { index, row ->
            val date = row.fullDate.trim()
            if (date.isEmpty()) {
                return StructuredBuildResult.Error("第 ${index + 1} 条共同记忆的日期不能为空。")
            }
            if (date != row.originalDate && !isValidSupplementDate(date)) {
                return StructuredBuildResult.Error("第 ${index + 1} 条共同记忆日期须采用 YYYY-MM-DD 格式。")
            }
            if (row.title.isBlank()) {
                return StructuredBuildResult.Error("第 ${index + 1} 条共同记忆的标题不能为空。")
            }
        }
        val nextId = IdSequence(existing.map { it.id } + rows.mapNotNull { it.id }, "M")
        val items = rows.map { row ->
            MemoryItem(
                id = row.id?.takeIf { it.isNotBlank() } ?: nextId.next(),
                fullDate = row.fullDate.trim(),
                title = row.title.trim(),
                content = row.content.trim(),
                status = row.status
            )
        }
        return StructuredBuildResult.Success(items)
    }

    fun buildStructuredRecent(
        title: String,
        description: String,
        highlights: List<String>,
        pendingHighlight: String,
        validUntil: String?
    ): RecentStatus? {
        val merged = buildList {
            highlights.map { it.trim().take(22) }.filter { it.isNotEmpty() }.forEach { add(it) }
            val pending = pendingHighlight.trim().take(22)
            if (pending.isNotEmpty() && pending !in this) add(pending)
        }.take(6)
        if (title.isBlank() && description.isBlank() && merged.isEmpty()) return null
        return RecentStatus(
            title = title.trim(),
            description = description.trim(),
            highlights = merged,
            validUntil = validUntil
        )
    }

    /** 近期观察：全空返回 null。 */
    fun buildInsight(title: String, description: String): RelationshipInsight? {
        if (title.isBlank() && description.isBlank()) return null
        return RelationshipInsight(title = title.trim(), description = description.trim())
    }
}
