package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbFieldInput
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.knowledge.ContentEditorSubmission
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.PersonDetail
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 一张内容卡片的编辑种类；每种自带标题。 */
enum class ContentEditorKind(val title: String) {
    OBSERVATION("编辑人格观察"),
    LIFE("编辑生活切片"),
    MEMORIES("编辑共同记忆"),
    RECENT("编辑最近状态"),
    INSIGHT("编辑近期观察")
}

private inline fun <reified T> contentRowsSaver() = Saver<List<T>, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<List<T>>(it) }
)

private val LIFE_CATEGORY_PRESETS = listOf("日常", "兴趣", "饮食", "近期")

/**
 * 结构化内容编辑抽屉：逐条增删改观察小项、生活切片、共同记忆（支持计划中/已发生/已取消三种状态，
 * 不丢行、不改旧状态）、状态关键词与近期观察，带脏检查防草稿误丢。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ContentEditorSheet(
    kind: ContentEditorKind,
    detail: PersonDetail,
    saving: Boolean,
    onSave: (ContentEditorSubmission) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val personKey = detail.summary.id.value
    var keyCounter by rememberSaveable(personKey, kind) { mutableIntStateOf(0) }
    fun nextKey(prefix: String): String = "${prefix}_${keyCounter++}"

    // —— OBSERVATION ——
    val initialObs = detail.observation
    var obsLabel by rememberSaveable(personKey, kind) { mutableStateOf(initialObs?.label.orEmpty()) }
    var obsTitle by rememberSaveable(personKey, kind) { mutableStateOf(initialObs?.title.orEmpty()) }
    var obsTrait by rememberSaveable(personKey, kind) { mutableStateOf(detail.trait) }
    var obsDesc by rememberSaveable(personKey, kind) { mutableStateOf(initialObs?.description.orEmpty()) }
    var obsAdvice by rememberSaveable(personKey, kind) { mutableStateOf(initialObs?.advice.orEmpty()) }
    val initialTraitRows = remember(personKey, kind) {
        initialObs?.traits.orEmpty().mapIndexed { idx, t ->
            EditableTraitRow(key = "trait_init_$idx", label = t.label, value = t.value)
        }
    }
    var obsTraits by rememberSaveable(personKey, kind, stateSaver = contentRowsSaver<EditableTraitRow>()) {
        mutableStateOf(initialTraitRows)
    }

    // —— LIFE ——
    val originalLife by rememberSaveable(personKey, kind, stateSaver = contentRowsSaver<LifeItem>()) {
        mutableStateOf(if (kind == ContentEditorKind.LIFE) detail.life else emptyList())
    }
    val initialLifeRows = remember(originalLife) {
        originalLife.mapIndexed { idx, item ->
            EditableLifeRow(key = "life_init_${item.id}_$idx", id = item.id, category = item.category, content = item.content)
        }
    }
    var lifeRows by rememberSaveable(personKey, kind, stateSaver = contentRowsSaver<EditableLifeRow>()) {
        mutableStateOf(initialLifeRows)
    }

    // —— MEMORIES ——
    val originalMemories by rememberSaveable(personKey, kind, stateSaver = contentRowsSaver<MemoryItem>()) {
        mutableStateOf(if (kind == ContentEditorKind.MEMORIES) detail.memories else emptyList())
    }
    val initialMemoryRows = remember(originalMemories) {
        originalMemories.mapIndexed { idx, item ->
            EditableMemoryRow(
                key = "mem_init_${item.id}_$idx",
                id = item.id,
                fullDate = item.fullDate,
                title = item.title,
                content = item.content,
                status = item.status,
                originalDate = item.fullDate
            )
        }
    }
    var memoryRows by rememberSaveable(personKey, kind, stateSaver = contentRowsSaver<EditableMemoryRow>()) {
        mutableStateOf(initialMemoryRows)
    }

    // —— RECENT ——
    val initialRecent = detail.recent
    var recentTitle by rememberSaveable(personKey, kind) { mutableStateOf(initialRecent?.title.orEmpty()) }
    var recentDesc by rememberSaveable(personKey, kind) { mutableStateOf(initialRecent?.description.orEmpty()) }
    var recentHighlights by rememberSaveable(personKey, kind) { mutableStateOf(initialRecent?.highlights.orEmpty()) }
    var pendingHighlight by rememberSaveable(personKey, kind) { mutableStateOf("") }

    // —— INSIGHT ——
    val initialInsight = detail.insight
    var insightTitle by rememberSaveable(personKey, kind) { mutableStateOf(initialInsight?.title.orEmpty()) }
    var insightDesc by rememberSaveable(personKey, kind) { mutableStateOf(initialInsight?.description.orEmpty()) }

    var error by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }

    val isDirty = when (kind) {
        ContentEditorKind.OBSERVATION ->
            obsLabel != initialObs?.label.orEmpty() ||
                obsTitle != initialObs?.title.orEmpty() ||
                obsTrait != detail.trait ||
                obsDesc != initialObs?.description.orEmpty() ||
                obsAdvice != initialObs?.advice.orEmpty() ||
                obsTraits.map { it.label to it.value } != initialTraitRows.map { it.label to it.value }
        ContentEditorKind.LIFE ->
            lifeRows.map { Triple(it.id, it.category, it.content) } !=
                initialLifeRows.map { Triple(it.id, it.category, it.content) }
        ContentEditorKind.MEMORIES ->
            memoryRows.map { listOf(it.id, it.fullDate, it.title, it.content, it.status) } !=
                initialMemoryRows.map { listOf(it.id, it.fullDate, it.title, it.content, it.status) }
        ContentEditorKind.RECENT ->
            recentTitle != initialRecent?.title.orEmpty() ||
                recentDesc != initialRecent?.description.orEmpty() ||
                recentHighlights != initialRecent?.highlights.orEmpty() ||
                pendingHighlight.isNotBlank()
        ContentEditorKind.INSIGHT ->
            insightTitle != initialInsight?.title.orEmpty() ||
                insightDesc != initialInsight?.description.orEmpty()
    }

    val requestClose: () -> Unit = {
        if (isDirty) confirmDiscard = true else onDismiss()
    }

    fun submit() {
        error = null
        when (kind) {
            ContentEditorKind.OBSERVATION -> {
                when (val built = ContentEditing.buildStructuredObservation(obsLabel, obsTitle, obsDesc, obsTraits, obsAdvice)) {
                    is StructuredBuildResult.Error -> error = built.message
                    is StructuredBuildResult.Success -> {
                        LoveBrainHaptics.confirm(haptics)
                        onSave(ContentEditorSubmission.ObservationResult(obsTrait, built.value))
                    }
                }
            }
            ContentEditorKind.LIFE -> {
                when (val built = ContentEditing.buildStructuredLife(lifeRows, originalLife)) {
                    is StructuredBuildResult.Error -> error = built.message
                    is StructuredBuildResult.Success -> {
                        LoveBrainHaptics.confirm(haptics)
                        onSave(ContentEditorSubmission.LifeResult(originalLife, built.value))
                    }
                }
            }
            ContentEditorKind.MEMORIES -> {
                when (val built = ContentEditing.buildStructuredMemories(memoryRows, originalMemories)) {
                    is StructuredBuildResult.Error -> error = built.message
                    is StructuredBuildResult.Success -> {
                        LoveBrainHaptics.confirm(haptics)
                        onSave(ContentEditorSubmission.MemoriesResult(originalMemories, built.value))
                    }
                }
            }
            ContentEditorKind.RECENT -> {
                LoveBrainHaptics.confirm(haptics)
                onSave(
                    ContentEditorSubmission.RecentResult(
                        ContentEditing.buildStructuredRecent(
                            title = recentTitle,
                            description = recentDesc,
                            highlights = recentHighlights,
                            pendingHighlight = pendingHighlight,
                            validUntil = initialRecent?.validUntil
                        )
                    )
                )
            }
            ContentEditorKind.INSIGHT -> {
                LoveBrainHaptics.confirm(haptics)
                onSave(ContentEditorSubmission.InsightResult(ContentEditing.buildInsight(insightTitle, insightDesc)))
            }
        }
    }

    KnowledgeSheet(
        title = kind.title,
        subtitle = null,
        closeLabel = "关闭编辑",
        onDismiss = requestClose,
        dismissEnabled = !saving,
        tag = KnowledgeTags.CONTENT_EDITOR,
        // 校验错误进页脚：正文会滚动，排在表单末尾时按了保存看不到反馈
        error = error,
        errorTag = KnowledgeTags.CONTENT_EDITOR_ERROR,
        // 保存期间正文保持组合、只被锁住：原先 `if (saving) return` 会把表单整张移出，
        // 滚动区塌成 0 高、抽屉缩一下，失败后输入框的光标位置也全丢。
        // 锁定层只拦触摸与滚动；读屏点击与硬件键盘走的是各控件自己的 `enabled`，所以正文里
        // 每个输入框、每颗操作钮都必须传 `enabled = !saving`
        contentLocked = saving,
        footer = {
            PrimaryButton(
                text = if (saving) "保存中…" else "保存",
                enabled = !saving,
                onClick = {
                    focusManager.clearFocus()
                    submit()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(KnowledgeTags.CONTENT_EDITOR_SAVE)
            )
        }
    ) {
        when (kind) {
            ContentEditorKind.OBSERVATION -> {
                PersonEditorFieldLabel(text = "人格倾向")
                LbFieldInput(
                    value = obsLabel,
                    onValueChange = { obsLabel = it.take(30); error = null },
                    placeholder = "例如：外冷内热",
                    enabled = !saving,
                    textStyle = KnowledgeText.FieldInput
                )
                PersonEditorFieldLabel(text = "标题")
                LbFieldInput(
                    value = obsTitle,
                    onValueChange = { obsTitle = it.take(100); error = null },
                    placeholder = "例如：慢热但真诚",
                    enabled = !saving,
                    textStyle = KnowledgeText.FieldInput
                )
                PersonEditorFieldLabel(text = "一句话印象")
                LbFieldInput(
                    value = obsTrait,
                    onValueChange = { obsTrait = it.take(60); error = null },
                    placeholder = "简短概括 TA 的特质",
                    enabled = !saving,
                    textStyle = KnowledgeText.FieldInput
                )
                PersonEditorFieldLabel(text = "观察描述")
                LbFieldInput(
                    value = obsDesc,
                    onValueChange = { obsDesc = it.take(1200); error = null },
                    placeholder = "详细描述对方性格与互动感受",
                    enabled = !saving,
                    maxLines = 5,
                    textStyle = KnowledgeText.FieldInput,
                    modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                )
                PersonEditorFieldLabel(text = "观察小项", hint = "${obsTraits.size}/4")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    obsTraits.forEachIndexed { index, item ->
                        StructuredItemCard(
                            title = "小项 ${index + 1}",
                            enabled = !saving,
                            onDelete = {
                                obsTraits = obsTraits.toMutableList().also { it.removeAt(index) }
                                error = null
                            }
                        ) {
                            LbFieldInput(
                                value = item.label,
                                onValueChange = { v ->
                                    obsTraits = obsTraits.toMutableList().also { it[index] = item.copy(label = v.take(30)) }
                                    error = null
                                },
                                placeholder = "维度（如：沟通）",
                                enabled = !saving,
                                textStyle = KnowledgeText.FieldInput
                            )
                            LbFieldInput(
                                value = item.value,
                                onValueChange = { v ->
                                    obsTraits = obsTraits.toMutableList().also { it[index] = item.copy(value = v.take(200)) }
                                    error = null
                                },
                                placeholder = "表现内容",
                                enabled = !saving,
                                maxLines = 3,
                                textStyle = KnowledgeText.FieldInput
                            )
                        }
                    }
                    if (obsTraits.size < 4) {
                        SecondaryButton(
                            text = "+ 添加观察小项",
                            enabled = !saving,
                            onClick = {
                                obsTraits = obsTraits + EditableTraitRow(key = nextKey("trait"))
                                error = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                PersonEditorFieldLabel(text = "相处指南")
                LbFieldInput(
                    value = obsAdvice,
                    onValueChange = { obsAdvice = it.take(1200); error = null },
                    placeholder = "给自己的相处提示",
                    enabled = !saving,
                    maxLines = 5,
                    textStyle = KnowledgeText.FieldInput,
                    modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                )
            }

            ContentEditorKind.LIFE -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    lifeRows.forEachIndexed { index, item ->
                        StructuredItemCard(
                            title = "生活切片 ${index + 1}",
                            enabled = !saving,
                            onDelete = {
                                lifeRows = lifeRows.toMutableList().also { it.removeAt(index) }
                                error = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LIFE_CATEGORY_PRESETS.forEach { preset ->
                                    MiniFilterChip(
                                        label = preset,
                                        selected = item.category == preset,
                                        enabled = !saving,
                                        onClick = {
                                            lifeRows = lifeRows.toMutableList().also { it[index] = item.copy(category = preset) }
                                            error = null
                                        }
                                    )
                                }
                            }
                            LbFieldInput(
                                value = item.category,
                                onValueChange = { v ->
                                    lifeRows = lifeRows.toMutableList().also { it[index] = item.copy(category = v.take(20)) }
                                    error = null
                                },
                                placeholder = "类别（如：日常 / 兴趣 / 饮食）",
                                enabled = !saving,
                                textStyle = KnowledgeText.FieldInput
                            )
                            LbFieldInput(
                                value = item.content,
                                onValueChange = { v ->
                                    lifeRows = lifeRows.toMutableList().also { it[index] = item.copy(content = v.take(500)) }
                                    error = null
                                },
                                placeholder = "具体内容",
                                enabled = !saving,
                                maxLines = 4,
                                textStyle = KnowledgeText.FieldInput,
                                modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                            )
                        }
                    }
                    SecondaryButton(
                        text = "+ 添加生活切片",
                        enabled = !saving,
                        onClick = {
                            lifeRows = lifeRows + EditableLifeRow(key = nextKey("life"), id = null, category = "日常", content = "")
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            ContentEditorKind.MEMORIES -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    memoryRows.forEachIndexed { index, item ->
                        StructuredItemCard(
                            title = "共同记忆 ${index + 1}",
                            enabled = !saving,
                            onDelete = {
                                memoryRows = memoryRows.toMutableList().also { it.removeAt(index) }
                                error = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LbFieldInput(
                                    value = item.fullDate,
                                    onValueChange = { v ->
                                        memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(fullDate = v.take(10)) }
                                        error = null
                                    },
                                    placeholder = "YYYY-MM-DD",
                                    enabled = !saving,
                                    textStyle = KnowledgeText.FieldInput,
                                    modifier = Modifier.weight(1f)
                                )
                                MiniFilterChip(
                                    label = "今天",
                                    selected = item.fullDate == todayIso(),
                                    enabled = !saving,
                                    onClick = {
                                        memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(fullDate = todayIso()) }
                                        error = null
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                MemoryStatusOptionChip(
                                    label = "计划中",
                                    selected = item.status == MemoryStatus.PLANNED,
                                    enabled = !saving,
                                    accentColor = palette.warning,
                                    onClick = {
                                        memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(status = MemoryStatus.PLANNED) }
                                        LoveBrainHaptics.threshold(haptics)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                MemoryStatusOptionChip(
                                    label = "已发生",
                                    selected = item.status == MemoryStatus.OCCURRED,
                                    enabled = !saving,
                                    accentColor = palette.success,
                                    onClick = {
                                        memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(status = MemoryStatus.OCCURRED) }
                                        LoveBrainHaptics.threshold(haptics)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                MemoryStatusOptionChip(
                                    label = "已取消",
                                    selected = item.status == MemoryStatus.CANCELLED,
                                    enabled = !saving,
                                    accentColor = palette.textHint,
                                    onClick = {
                                        memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(status = MemoryStatus.CANCELLED) }
                                        LoveBrainHaptics.threshold(haptics)
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            LbFieldInput(
                                value = item.title,
                                onValueChange = { v ->
                                    memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(title = v.take(100)) }
                                    error = null
                                },
                                placeholder = "事件标题",
                                enabled = !saving,
                                textStyle = KnowledgeText.FieldInput
                            )
                            LbFieldInput(
                                value = item.content,
                                onValueChange = { v ->
                                    memoryRows = memoryRows.toMutableList().also { it[index] = item.copy(content = v.take(1000)) }
                                    error = null
                                },
                                placeholder = "详细描述（选填）",
                                enabled = !saving,
                                maxLines = 4,
                                textStyle = KnowledgeText.FieldInput,
                                modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                            )
                        }
                    }
                    SecondaryButton(
                        text = "+ 添加共同记忆",
                        enabled = !saving,
                        onClick = {
                            memoryRows = memoryRows + EditableMemoryRow(
                                key = nextKey("mem"),
                                id = null,
                                fullDate = todayIso(),
                                title = "",
                                content = "",
                                status = MemoryStatus.OCCURRED,
                                originalDate = null
                            )
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            ContentEditorKind.RECENT -> {
                PersonEditorFieldLabel(text = "标题")
                LbFieldInput(
                    value = recentTitle,
                    onValueChange = { recentTitle = it.take(100); error = null },
                    placeholder = "最近状态一句话概括",
                    enabled = !saving,
                    textStyle = KnowledgeText.FieldInput
                )
                PersonEditorFieldLabel(text = "内容")
                LbFieldInput(
                    value = recentDesc,
                    onValueChange = { recentDesc = it.take(1200); error = null },
                    placeholder = "补充近期动态或节奏变化",
                    enabled = !saving,
                    maxLines = 5,
                    textStyle = KnowledgeText.FieldInput,
                    modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                )
                PersonEditorFieldLabel(text = "状态关键词", hint = "${recentHighlights.size}/6")
                if (recentHighlights.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        recentHighlights.forEachIndexed { index, tag ->
                            val shape = RoundedCornerShape(14.dp)
                            PressScaleBox(
                                onClick = {
                                    recentHighlights = recentHighlights.toMutableList().also { it.removeAt(index) }
                                },
                                enabled = !saving,
                                role = Role.Button,
                                contentDescription = "移除 $tag",
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .clip(shape)
                                    .background(KnowledgeSpec.tile(palette))
                                    .border(KnowledgeSpec.CARD_BORDER_WIDTH, palette.line, shape)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(tag, style = KnowledgeText.StateChip, color = palette.dark)
                                    KnowledgeIcon(imageVector = LbIcons.Close, tint = palette.accent, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }
                if (recentHighlights.size < 6) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LbFieldInput(
                            value = pendingHighlight,
                            onValueChange = { pendingHighlight = it.take(22) },
                            placeholder = "输入关键词后点添加",
                            enabled = !saving,
                            textStyle = KnowledgeText.FieldInput,
                            modifier = Modifier.weight(1f)
                        )
                        SecondaryButton(
                            text = "添加",
                            enabled = pendingHighlight.isNotBlank() && !saving,
                            onClick = {
                                val next = pendingHighlight.trim().take(22)
                                if (next.isNotEmpty() && next !in recentHighlights) {
                                    recentHighlights = (recentHighlights + next).take(6)
                                }
                                pendingHighlight = ""
                            }
                        )
                    }
                }
            }

            ContentEditorKind.INSIGHT -> {
                PersonEditorFieldLabel(text = "标题")
                LbFieldInput(
                    value = insightTitle,
                    onValueChange = { insightTitle = it.take(100); error = null },
                    placeholder = "关系走势标题",
                    enabled = !saving,
                    textStyle = KnowledgeText.FieldInput
                )
                PersonEditorFieldLabel(text = "内容")
                LbFieldInput(
                    value = insightDesc,
                    onValueChange = { insightDesc = it.take(1200); error = null },
                    placeholder = "近期互动趋势观察",
                    enabled = !saving,
                    maxLines = 5,
                    textStyle = KnowledgeText.FieldInput,
                    modifier = Modifier.heightIn(min = KnowledgeSpec.TEXTAREA_MIN_HEIGHT)
                )
            }
        }
    }

    if (confirmDiscard) {
        ConfirmLayer(
            title = "放弃未保存的编辑？",
            body = "尚未保存的改动将丢失。",
            cancelText = "继续编辑",
            confirmText = "放弃",
            danger = true,
            confirmTag = KnowledgeTags.DISCARD_CONFIRM,
            onCancel = { confirmDiscard = false },
            onConfirm = {
                confirmDiscard = false
                onDismiss()
            }
        )
    }
}

@Composable
private fun StructuredItemCard(
    title: String,
    enabled: Boolean,
    onDelete: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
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
            Text(title, style = KnowledgeText.FieldLabel, color = palette.dark)
            PressScaleBox(
                onClick = onDelete,
                enabled = enabled,
                role = Role.Button,
                contentDescription = "删除$title",
                modifier = Modifier.heightIn(min = 36.dp).padding(horizontal = 6.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KnowledgeIcon(imageVector = LbIcons.Trash, tint = palette.error, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("删除", fontSize = 11.sp, color = palette.error)
                }
            }
        }
        content()
    }
}

@Composable
private fun MiniFilterChip(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(14.dp)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.RadioButton,
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) palette.accent else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) palette.accent else palette.line, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = KnowledgeText.ChatDayChip,
            color = if (selected) KnowledgeSpec.TAB_ACTIVE_INK else palette.dark,
            maxLines = 1
        )
    }
}

@Composable
private fun MemoryStatusOptionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(10.dp)
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.RadioButton,
        modifier = modifier
            .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
            .clip(shape)
            .background(if (selected) accentColor.copy(alpha = 0.16f) else palette.card)
            .border(KnowledgeSpec.CARD_BORDER_WIDTH, if (selected) accentColor else palette.line, shape)
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accentColor else KnowledgeInk.ink(palette, KnowledgeInk.SUB),
            maxLines = 1
        )
    }
}
