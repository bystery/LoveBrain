package com.lovebrain.app.ui.knowledge

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import java.time.LocalDate
import java.time.YearMonth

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

/** 日期输入即时校验的文案。 */
const val SUPPLEMENT_DATE_ERROR: String = "请选择有效的发生日期（YYYY-MM-DD）。"

/**
 * 日期输入的即时错误：非空且不可解析才报——空串是「清空重敲」的中间态，不在此刻打扰。
 * 返回 null 表示合法或尚未输入。保存时的空值另行拒绝（日期是必填项）。
 */
fun supplementDateInputError(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    return if (isValidSupplementDate(trimmed)) null else SUPPLEMENT_DATE_ERROR
}

@Composable
fun SupplementSheet(
    personId: PersonId,
    supplementId: String,
    existing: SupplementItem?,
    callbacks: SupplementCallbacks,
    saving: Boolean = false
) {
    val palette = LoveBrainTheme.colors
    val today = remember { LocalDate.now() }
    val todayStr = today.toString()
    val yesterdayStr = today.minusDays(1).toString()
    val dayBeforeStr = today.minusDays(2).toString()

    val initialDate = remember(existing?.id) { existing?.date ?: todayStr }
    val initialKind = remember(existing?.id) { existing?.kind ?: SupplementKind.MEET }
    val initialText = remember(existing?.id) { existing?.text.orEmpty() }

    var date by rememberSaveable(supplementId) { mutableStateOf(initialDate) }
    var kind: SupplementKind by rememberSaveable(supplementId) { mutableStateOf(initialKind) }
    var text by rememberSaveable(supplementId) { mutableStateOf(initialText) }
    var error by rememberSaveable(supplementId) { mutableStateOf<String?>(null) }
    var showDatePicker by rememberSaveable(supplementId) { mutableStateOf(false) }
    var confirmDelete by rememberSaveable(supplementId) { mutableStateOf(false) }
    var confirmDiscard by rememberSaveable(supplementId) { mutableStateOf(false) }

    val isDirty = if (existing != null) {
        date.trim() != initialDate || kind != initialKind || text.trim() != initialText.trim()
    } else {
        text.isNotBlank() || date.trim() != initialDate || kind != initialKind
    }

    val requestClose: () -> Unit = {
        if (isDirty) {
            confirmDiscard = true
        } else {
            callbacks.onDismiss()
        }
    }

    // 手输日期即时校验：非法值立刻红描边，而不是等按了保存才报
    val dateError = supplementDateInputError(date)

    KnowledgeSheet(
        title = if (existing != null) "编辑互动" else "补充互动",
        subtitle = null,
        closeLabel = "关闭补充互动",
        onDismiss = requestClose,
        dismissEnabled = !saving,
        tag = KnowledgeTags.SUPPLEMENT_SHEET,
        headBottom = KnowledgeSpec.SUPP_SHEET_HEAD_BOTTOM,
        footerTop = KnowledgeSpec.SUPP_SHEET_FOOTER_TOP,
        // 校验错误进页脚：月历展开后正文很长，排在末尾时按了保存看不到反馈。
        // 保存时写入的 error 优先（「请输入内容」这类与日期无关的也要能显示）
        error = error ?: dateError,
        errorTag = KnowledgeTags.SUPPLEMENT_ERROR,
        footer = {
            PrimaryButton(
                text = if (saving) "保存中…" else "保存互动",
                enabled = !saving,
                onClick = {
                    val trimmedDate = date.trim()
                    val cleanedDate = if (isValidSupplementDate(trimmedDate)) trimmedDate else ""
                    when {
                        cleanedDate.isEmpty() -> error = SUPPLEMENT_DATE_ERROR
                        text.isBlank() -> error = "请输入内容。"
                        else -> {
                            showDatePicker = false
                            callbacks.onSave(
                                SupplementItem(
                                    id = supplementId,
                                    personId = personId,
                                    date = cleanedDate,
                                    kind = kind,
                                    text = text.trim(),
                                    createdAtMillis = existing?.createdAtMillis ?: 0L
                                )
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.SUPPLEMENT_SAVE)
            )
            if (existing != null) {
                SecondaryButton(
                    text = "删除这条互动",
                    enabled = !saving,
                    onClick = { confirmDelete = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = KnowledgeSpec.FIELD_GAP)
                )
            }
        }
    ) {
        Text(
            text = "记下微信聊天之外发生的事（纯文字记录）。",
            style = KnowledgeSpec.INTRO_LINE,
            color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
            modifier = Modifier.padding(bottom = KnowledgeSpec.INTRO_LINE_BOTTOM)
        )

        PersonEditorFieldLabel(text = "发生日期", hint = date)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DateQuickChip(
                label = "今天",
                enabled = !saving,
                selected = !showDatePicker && date == todayStr,
                haptic = showDatePicker || date != todayStr,
                onClick = {
                    date = todayStr
                    showDatePicker = false
                    error = null
                },
                modifier = Modifier.weight(1f)
            )
            DateQuickChip(
                label = "昨天",
                enabled = !saving,
                selected = !showDatePicker && date == yesterdayStr,
                haptic = showDatePicker || date != yesterdayStr,
                onClick = {
                    date = yesterdayStr
                    showDatePicker = false
                    error = null
                },
                modifier = Modifier.weight(1f)
            )
            DateQuickChip(
                label = "前天",
                enabled = !saving,
                selected = !showDatePicker && date == dayBeforeStr,
                haptic = showDatePicker || date != dayBeforeStr,
                onClick = {
                    date = dayBeforeStr
                    showDatePicker = false
                    error = null
                },
                modifier = Modifier.weight(1f)
            )
            val customSelected = showDatePicker || (date != todayStr && date != yesterdayStr && date != dayBeforeStr)
            DateQuickChip(
                label = "选日期",
                enabled = !saving,
                selected = customSelected,
                haptic = true,
                onClick = { showDatePicker = !showDatePicker },
                modifier = Modifier.weight(1f)
            )
        }

        AnimatedVisibility(
            visible = showDatePicker,
            enter = LoveBrainMotion.drawerIn,
            exit = LoveBrainMotion.drawerOut
        ) {
            InlineDatePickerPanel(
                selectedDateIso = date,
                hasError = dateError != null,
                enabled = !saving,
                onSelectDate = { picked ->
                    date = picked
                    error = null
                },
                onManualChange = { typed ->
                    date = typed.take(10)
                    error = null
                }
            )
        }

        PersonEditorFieldLabel(text = "活动类型")
        KindGrid(
            selected = kind,
            enabled = !saving,
            onSelect = { kind = it }
        )

        PersonEditorFieldLabel(text = "发生了什么？")
        LbFieldInput(
            value = text,
            enabled = !saving,
            onValueChange = {
                if (it.length <= 5000) text = it
                error = null
            },
            placeholder = "比如：昨天一起吃了晚饭，聊了旅行计划……",
            maxLines = 5,
            textStyle = KnowledgeText.FieldInput,
            modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
        )
    }

    // 与 KnowledgeSheet 的 BackHandler 同源：抽屉退场动画期间确认层也不接返回键
    val drawerActive = LocalKnowledgeDrawerMotion.current?.active != false

    if (confirmDelete && existing != null) {
        ConfirmLayer(
            title = "删除这条互动？",
            body = "删除后无法恢复。",
            cancelText = "取消",
            confirmText = "确认删除",
            danger = true,
            confirmTag = KnowledgeTags.DELETE_CONFIRM,
            enabled = drawerActive,
            onCancel = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                callbacks.onDelete(existing)
            }
        )
    }

    if (confirmDiscard) {
        ConfirmLayer(
            title = "放弃未保存的互动？",
            body = "当前填写的内容尚未保存，离开后将丢失。",
            cancelText = "继续编辑",
            confirmText = "放弃",
            danger = true,
            confirmTag = KnowledgeTags.DISCARD_CONFIRM,
            enabled = drawerActive,
            onCancel = { confirmDiscard = false },
            onConfirm = {
                confirmDiscard = false
                callbacks.onDismiss()
            }
        )
    }
}

@Composable
private fun DateQuickChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    haptic: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(10.dp)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        haptic = haptic,
        role = Role.RadioButton,
        selected = selected,
        modifier = modifier
            .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = 6.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 抽屉内联 Compose 月历 + YYYY-MM-DD 输入：不弹窗、不抢焦点、适配深浅主题。[enabled] 为假时翻月、选日、手输全部锁住（保存期间）。 */
@Composable
private fun InlineDatePickerPanel(
    selectedDateIso: String,
    hasError: Boolean,
    enabled: Boolean,
    onSelectDate: (String) -> Unit,
    onManualChange: (String) -> Unit
) {
    val palette = LoveBrainTheme.colors
    val parsed = runCatching { LocalDate.parse(selectedDateIso.trim()) }.getOrNull() ?: LocalDate.now()
    var visibleMonth by remember(parsed.year, parsed.monthValue) {
        mutableStateOf(YearMonth.of(parsed.year, parsed.monthValue))
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(shape)
            .background(KnowledgeSpec.tile(palette))
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            PressScaleBox(
                onClick = { visibleMonth = visibleMonth.minusMonths(1) },
                enabled = enabled,
                haptic = true,
                role = Role.Button,
                contentDescription = "上个月",
                modifier = Modifier.size(AppDimens.TOUCH_TARGET_MIN_DP.dp)
            ) {
                KnowledgeIcon(imageVector = KnowledgeIcons.ChevronLeft, tint = palette.accent, modifier = Modifier.size(16.dp))
            }
            Text(
                text = "${visibleMonth.year}年${visibleMonth.monthValue}月",
                style = KnowledgeText.CardTitle.copy(fontFeatureSettings = LoveBrainType.TABULAR_NUMS),
                color = palette.dark,
                maxLines = 1
            )
            PressScaleBox(
                onClick = { visibleMonth = visibleMonth.plusMonths(1) },
                enabled = enabled,
                haptic = true,
                role = Role.Button,
                contentDescription = "下个月",
                modifier = Modifier.size(AppDimens.TOUCH_TARGET_MIN_DP.dp)
            ) {
                KnowledgeIcon(imageVector = LbIcons.ChevronRight, tint = palette.accent, modifier = Modifier.size(16.dp))
            }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { dayName ->
                Text(
                    text = dayName,
                    fontSize = 10.sp,
                    color = KnowledgeInk.ink(palette, KnowledgeInk.MUTED),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        val firstDay = visibleMonth.atDay(1)
        val leadingEmpty = firstDay.dayOfWeek.value - 1
        val daysInMonth = visibleMonth.lengthOfMonth()
        val cells: List<LocalDate?> = buildList {
            repeat(leadingEmpty) { add(null) }
            for (d in 1..daysInMonth) add(visibleMonth.atDay(d))
            while (size % 7 != 0) add(null)
        }
        cells.chunked(7).forEach { week ->
            Row(modifier = Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    if (day == null) {
                        Box(modifier = Modifier.weight(1f).heightIn(min = 36.dp))
                    } else {
                        val isSelected = day.toString() == selectedDateIso.trim()
                        PressScaleBox(
                            onClick = { onSelectDate(day.toString()) },
                            enabled = enabled,
                            haptic = !isSelected,
                            role = Role.RadioButton,
                            selected = isSelected,
                            contentDescription = day.toString(),
                            modifier = Modifier.weight(1f).heightIn(min = 38.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(min = 32.dp)
                                    .heightIn(min = 32.dp)
                                    .clip(CircleShape)
                                    .background(if (isSelected) palette.accent else palette.card.copy(alpha = 0f))
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${day.dayOfMonth}",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
        LbFieldInput(
            value = selectedDateIso,
            onValueChange = onManualChange,
            placeholder = "YYYY-MM-DD",
            enabled = enabled,
            hasError = hasError,
            textStyle = KnowledgeText.FieldInput
        )
    }
}
