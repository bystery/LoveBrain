package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.RecentStatus
import com.lovebrain.app.model.RelationshipInsight

/** 一张内容卡片的编辑种类；每种自带标题与字段定义。 */
enum class ContentEditorKind(val title: String) {
    OBSERVATION("编辑人格观察"),
    LIFE("编辑生活切片"),
    MEMORIES("编辑共同记忆"),
    RECENT("编辑最近状态"),
    INSIGHT("编辑近期观察")
}

/** 一个可编辑字段：[initial] 取自现有数据，[maxLines] 大于 1 时是多行文本域。 */
class ContentField(val label: String, val initial: String, val maxLines: Int = 1)

/** 保存时交回的字段值，顺序与字段声明一致。 */
class ContentEditorResult(val values: List<String>)

/**
 * 内容编辑抽屉（对齐原型 `08-detail-editors.js`）：一份骨架承载 5 种卡片的编辑。
 *
 * 字段初值在进入时从 [detail] 取一次并驻留在本组合里，只在保存时整体提交——
 * 不每敲一个字就派发意图，避免整表替换类意图（生活切片/共同记忆）在输入过程中反复落库。
 */
@Composable
fun ContentEditorSheet(
    kind: ContentEditorKind,
    detail: PersonDetail,
    onSave: (ContentEditorKind, ContentEditorResult) -> Unit,
    onDismiss: () -> Unit
) {
    val fields: List<ContentField> = remember(kind, detail.summary.id.value) { initialFields(kind, detail) }
    // 输入草稿要挺过旋转：用字段初值做 key，数据换了（比如换人）草稿就重置
    var values by rememberSaveable(kind, fields.map { it.initial }) {
        mutableStateOf(fields.map { it.initial })
    }

    KnowledgeSheet(
        title = kind.title,
        subtitle = null,
        closeLabel = "关闭编辑",
        onDismiss = onDismiss,
        tag = KnowledgeTags.CONTENT_EDITOR,
        footer = {
            PrimaryButton(
                text = "保存",
                onClick = { onSave(kind, ContentEditorResult(values)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.CONTENT_EDITOR_SAVE)
            )
        }
    ) {
        fields.forEachIndexed { index, field ->
            FieldLabel(text = field.label)
            LbFieldInput(
                value = values[index],
                onValueChange = { text ->
                    values = values.toMutableList().also { it[index] = text }
                },
                placeholder = if (field.maxLines > 1) "每行一条" else "",
                maxLines = field.maxLines
            )
            Spacer(Modifier.height(Spacing.sm))
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = KnowledgeText.Small,
        color = LoveBrainTheme.colors.textSecondary,
        modifier = Modifier.padding(vertical = Spacing.xs)
    )
}

/** 每种编辑的字段定义与初值，全部取自现有 [detail]。 */
internal fun initialFields(kind: ContentEditorKind, detail: PersonDetail): List<ContentField> = when (kind) {
    ContentEditorKind.OBSERVATION -> {
        val observation = detail.observation
        listOf(
            ContentField("人格倾向", observation?.label.orEmpty()),
            ContentField("标题", observation?.title.orEmpty()),
            ContentField("封面摘要", detail.trait),
            ContentField("观察描述", observation?.description.orEmpty(), maxLines = 5),
            ContentField("观察小项（每行：名称 | 内容）", ContentEditing.formatTraits(observation?.traits.orEmpty()), maxLines = 5),
            ContentField("相处指南", observation?.advice.orEmpty(), maxLines = 5)
        )
    }
    ContentEditorKind.LIFE -> listOf(
        ContentField("每行：类别 | 内容", ContentEditing.formatLife(detail.life), maxLines = 8)
    )
    ContentEditorKind.MEMORIES -> listOf(
        ContentField("每行：日期 | 标题 | 内容", ContentEditing.formatMemories(detail.memories), maxLines = 8)
    )
    ContentEditorKind.RECENT -> {
        val recent: RecentStatus? = detail.recent
        listOf(
            ContentField("标题", recent?.title.orEmpty()),
            ContentField("内容", recent?.description.orEmpty(), maxLines = 5),
            ContentField("状态关键词（逗号分隔）", ContentEditing.formatHighlights(recent?.highlights.orEmpty()))
        )
    }
    ContentEditorKind.INSIGHT -> {
        val insight: RelationshipInsight? = detail.insight
        listOf(
            ContentField("标题", insight?.title.orEmpty()),
            ContentField("内容", insight?.description.orEmpty(), maxLines = 5)
        )
    }
}
