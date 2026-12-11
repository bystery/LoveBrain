package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import java.time.LocalDate

/** 补充互动抽屉对外的事件。 */
class SupplementCallbacks(
    val onSave: (SupplementItem) -> Unit,
    val onDelete: (SupplementItem) -> Unit,
    val onDismiss: () -> Unit
)

/** 今天，`YYYY-MM-DD`。 */
fun todayIso(): String = LocalDate.now().toString()

/** 用户输入是否是合法日期。 */
fun isValidSupplementDate(raw: String): Boolean =
    runCatching { LocalDate.parse(raw.trim()) }.isSuccess

@Composable
fun SupplementSheet(
    personId: PersonId,
    supplementId: String,
    existing: SupplementItem?,
    callbacks: SupplementCallbacks
) {
    val palette = LoveBrainTheme.colors

    var date by rememberSaveable { mutableStateOf(existing?.date ?: todayIso()) }
    var kind: SupplementKind by rememberSaveable { mutableStateOf(existing?.kind ?: SupplementKind.MEET) }
    var text by rememberSaveable { mutableStateOf(existing?.text.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    KnowledgeSheet(
        title = if (existing != null) "编辑互动" else "补充互动",
        subtitle = null,
        closeLabel = "关闭补充互动",
        onDismiss = callbacks.onDismiss,
        tag = KnowledgeTags.SUPPLEMENT_SHEET,
        // 这张抽屉的头距（7dp）与页脚顶距（10dp）比通用值更紧凑
        headBottom = KnowledgeSpec.SUPP_SHEET_HEAD_BOTTOM,
        footerTop = KnowledgeSpec.SUPP_SHEET_FOOTER_TOP,
        footer = {
            PrimaryButton(
                text = "保存互动",
                onClick = {
                    val trimmedDate = date.trim()
                    val cleanedDate = isValidSupplementDate(trimmedDate).let { if (it) trimmedDate else "" }
                    when {
                        cleanedDate.isEmpty() -> error = "请选择发生日期。"
                        text.isBlank() -> error = "请输入内容。"
                        else -> callbacks.onSave(
                            SupplementItem(
                                id = supplementId,
                                personId = personId,
                                date = cleanedDate,
                                kind = kind,
                                text = text.trim(),
                                // 编辑已有互动时保住原创建时间，否则仓库会用 now 覆盖
                                createdAtMillis = existing?.createdAtMillis ?: 0L
                            )
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.SUPPLEMENT_SAVE)
            )
            if (existing != null) {
                SecondaryButton(
                    text = "删除这条互动",
                    onClick = { callbacks.onDelete(existing) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = KnowledgeSpec.FIELD_GAP)
                )
            }
        }
    ) {
        // 引言放在标题下方，与通用抽屉的副标区分样式
        Text(
            text = "记下微信聊天之外发生的事。",
            style = KnowledgeSpec.INTRO_LINE,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            modifier = Modifier.padding(bottom = KnowledgeSpec.INTRO_LINE_BOTTOM)
        )

        PersonEditorFieldLabel(text = "发生日期")
        LbFieldInput(
            value = date,
            onValueChange = { date = it.take(10) },
            placeholder = "YYYY-MM-DD",
            textStyle = KnowledgeText.FieldInput
        )

        PersonEditorFieldLabel(text = "活动类型")
        KindGrid(
            selected = kind,
            onSelect = { kind = it }
        )

        PersonEditorFieldLabel(text = "发生了什么？")
        LbFieldInput(
            value = text,
            onValueChange = { if (it.length <= 5000) text = it },
            placeholder = "比如：昨天一起吃了晚饭，聊了旅行计划……",
            maxLines = 5,
            textStyle = KnowledgeText.FieldInput,
            modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
        )

        error?.let {
            Text(
                text = it,
                style = KnowledgeText.Error,
                color = palette.error,
                modifier = Modifier
                    .padding(top = KnowledgeSpec.ERROR_TOP)
                    .testTag(KnowledgeTags.SUPPLEMENT_ERROR)
            )
        }
    }
}
