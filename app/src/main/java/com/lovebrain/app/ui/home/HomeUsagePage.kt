package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import com.lovebrain.app.ui.home.HomeSpec as Spec
import com.lovebrain.app.util.UsagePricer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 累计使用：总额、两格拆分、可筛选的明细账。筛选与数据都在 [HomeUiState]，本页只渲染并转发意图。 */
@Composable
fun HomeUsagePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val usage = state.usage
    // 顶部与筛选口径一致：回复=REPLY+SHARE，记忆=MEMORY+SUPPLEMENT。明细的 filter 也是按这两组过滤的。
    val replyTotal = usage.replyCount + usage.shareCount
    val memoryTotal = usage.memoryCount + usage.supplementCount
    HomeSubPage(
        title = stringResource(R.string.home7_page_usage),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_usage_en)
    ) {
        LedgerHero(state = state, modifier = Modifier.padding(bottom = Spec.LEDGER_BOTTOM))
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SplitCell(
                icon = LbIcons.Chat,
                title = stringResource(R.string.home7_usage_split_replies),
                value = replyTotal.toString(),
                note = stringResource(R.string.home7_usage_replies_meta, replyTotal),
                valueTag = HomeTags.USAGE_SPLIT_REPLY,
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
            SplitCell(
                icon = LbIcons.Notebook,
                title = stringResource(R.string.home7_usage_split_memory),
                value = memoryTotal.toString(),
                note = stringResource(R.string.home7_usage_memory_meta, memoryTotal),
                valueTag = HomeTags.USAGE_SPLIT_MEMORY,
                modifier = Modifier.weight(1f).fillMaxHeight()
            )
        }
        SectionTitle(title = stringResource(R.string.home7_usage_recent))
        HomeSegmentTabs(
            options = UsageFilter.entries,
            selected = state.usageFilter,
            label = { filter ->
                stringResource(
                    when (filter) {
                        UsageFilter.ALL -> R.string.home7_usage_tab_all
                        UsageFilter.REPLY -> R.string.home7_usage_tab_reply
                        UsageFilter.MEMORY -> R.string.home7_usage_tab_memory
                    }
                )
            },
            onSelect = { onIntent(HomeIntent.FilterUsage(it)) },
            modifier = Modifier.padding(bottom = Spec.SEG_BUTTON_BOTTOM)
        )
        UsageEntryList(entries = state.usageEntries)
    }
}

/**
 * 总额卡。两格拆分只报次数、不报金额：[com.lovebrain.app.model.UsageSummary] 没有按类拆分的金额，
 * 不能拿总额拆算成虚假分项。
 */
@Composable
private fun LedgerHero(state: HomeUiState, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    val usage = state.usage
    val shape = RoundedCornerShape(Spec.LEDGER_RADIUS)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(palette.card.copy(alpha = 0.74f), palette.accent.copy(alpha = 0.36f))))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
    ) {
        // Why 外面再包一层 matchParentSize 的 Box：本页在 verticalScroll 里，高度约束无限，直接 fillMaxHeight 不生效，
        // 花枝只能按原图高度画；容器跟卡片一起量出高度后，图片才铺得满
        Box(modifier = Modifier.matchParentSize()) {
            AssetImage(
                assetPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(y = 10.dp)
                    .fillMaxWidth(Spec.LEDGER_ART_WIDTH)
                    .fillMaxHeight()
                    .feather { size ->
                        Brush.radialGradient(
                            0f to Color.Black,
                            0.75f to Color.Transparent,
                            center = Offset(size.width * 0.90f, size.height * 0.60f),
                            radius = size.maxDimension
                        )
                    }
                    .alpha(Spec.LEDGER_ART_ALPHA)
            )
        }
        Column(
            modifier = Modifier.padding(horizontal = Spec.LEDGER_PADDING_H, vertical = Spec.LEDGER_PADDING_V)
        ) {
            Text(stringResource(R.string.home7_usage_total_en), style = HomeText.Eyebrow, color = palette.accent)
            // 未计费时说明是「未计费」：null 是未知，不是 0
            val priced = usage.measuredAmountMicros != null
            Text(
                text = stringResource(if (priced) R.string.home7_usage_total else R.string.home7_usage_unpriced),
                style = HomeText.Small,
                color = Spec.subText(palette),
                modifier = Modifier.padding(top = 7.dp)
            )
            // 未计费显示「—」：null 是未知，绝不能画成 ¥0.00
            Text(
                text = formatAmount(usage.measuredAmountMicros),
                style = HomeText.BigAmount,
                color = palette.action,
                modifier = Modifier
                    .padding(top = 4.dp, bottom = 10.dp)
                    .testTag(HomeTags.USAGE_AMOUNT)
            )
            // 卡片底部的两格小字与两格拆分、筛选明细同一口径
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home7_usage_replies_meta, usage.replyCount + usage.shareCount),
                    style = HomeText.Caption,
                    color = Spec.subText(palette)
                )
                Text(
                    stringResource(R.string.home7_usage_memory_meta, usage.memoryCount + usage.supplementCount),
                    style = HomeText.Caption,
                    color = Spec.subText(palette)
                )
            }
        }
    }
}

/** null → 「—」（未计费/未知）；非 null → 元，保留两位小数。 */
@Composable
private fun formatAmount(amountMicros: Long?): String =
    if (amountMicros == null) stringResource(R.string.cost_unknown)
    else UsagePricer.formatYuanMicros(amountMicros)

/** 拆分格：图标 + 类别 / 次数 / 说明。 */
@Composable
private fun SplitCell(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    note: String,
    valueTag: String? = null,
    modifier: Modifier = Modifier
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.EXPENSE_BOX_RADIUS)
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.card.copy(alpha = 0.50f))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .padding(horizontal = Spec.EXPENSE_BOX_PADDING_H, vertical = Spec.EXPENSE_BOX_PADDING_V),
        verticalArrangement = Arrangement.spacedBy(Spec.EXPENSE_BOX_GAP)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            HomeIcon(icon, tint = palette.accent, modifier = Modifier.size(14.dp))
            Text(title, style = HomeText.Caption, color = Spec.subText(palette), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            value,
            style = HomeText.BoxAmount,
            color = Spec.stateText(palette),
            modifier = if (valueTag != null) Modifier.testTag(valueTag) else Modifier
        )
        Text(note, style = HomeText.Caption, color = Spec.subText(palette))
    }
}

@Composable
private fun UsageEntryList(entries: List<UsageEntry>) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(Spec.FORM_GROUP_RADIUS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card.copy(alpha = 0.42f))
            .border(1.dp, LoveBrainGlass.BorderGlass, shape)
            .testTag(HomeTags.USAGE_LIST)
            .padding(horizontal = 10.dp)
    ) {
        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.home7_usage_empty),
                style = HomeText.Body,
                color = Spec.subText(palette),
                modifier = Modifier.padding(vertical = 13.dp)
            )
        } else {
            // 本页在 verticalScroll 里，高度约束无限：LazyColumn 必须给有界高度，否则子项无法测量。
            // 行间分割线画在行自己的底边；末行不画，免得紧贴容器边框出现双线。
            LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = Spec.LIST_MAX_HEIGHT)) {
                items(items = entries, key = { it.id }) { entry ->
                    UsageEntryRow(
                        entry = entry,
                        divider = entry.id != entries.last().id,
                        dividerColor = palette.line
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageEntryRow(entry: UsageEntry, divider: Boolean, dividerColor: Color) {
    val palette = LoveBrainTheme.colors
    val iconShape = RoundedCornerShape(Spec.EXPENSE_ICON_RADIUS)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Spec.EXPENSE_ROW_MIN_HEIGHT)
            .drawBehind {
                if (divider) drawLine(dividerColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            }
            .padding(vertical = Spec.EXPENSE_ROW_PADDING_V),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 回复/分享走对话图标，记忆/互动记录走笔记本
        val icon = if (entry.kind == UsageKind.REPLY || entry.kind == UsageKind.SHARE) LbIcons.Chat else LbIcons.Notebook
        Box(
            modifier = Modifier
                .size(Spec.EXPENSE_ICON)
                .clip(iconShape)
                .background(palette.accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            HomeIcon(icon, tint = palette.action, modifier = Modifier.size(15.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(usageKindLabel(entry.kind)),
                style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold),
                color = Spec.stateText(palette),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.home7_usage_entry_meta, formatEntryTime(entry.epochMillis), entryDisplayNames(entry)),
                style = HomeText.Small.copy(lineHeight = 18.sp),
                color = Spec.subText(palette),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(2.dp))
        Text(
            text = formatAmount(entry.amountMicros),
            style = HomeText.EntryAmount,
            color = Spec.stateText(palette),
            maxLines = 1
        )
    }
}

private fun usageKindLabel(kind: UsageKind): Int = when (kind) {
    UsageKind.REPLY -> R.string.home7_usage_kind_reply
    UsageKind.SHARE -> R.string.home7_usage_kind_share
    UsageKind.MEMORY -> R.string.home7_usage_kind_memory
    UsageKind.SUPPLEMENT -> R.string.home7_usage_kind_supplement
}

/**
 * 人物显示名在前，模型名在后，都非空才出现。
 * 已删除人物的账单 personId 为 null、personDisplayLabel 为「已删除人物」——这里只看显示名，不过滤、不降级。
 */
private fun entryDisplayNames(entry: UsageEntry): String =
    listOfNotNull(entry.personDisplayLabel.takeIf { it.isNotBlank() }, entry.modelName?.takeIf { it.isNotBlank() })
        .joinToString(SEPARATOR)

// U+00B7 是标点而非文案，资源表没有它的 key；与 home7_usage_entry_meta 里的间隔点同一码位
private const val SEPARATOR = " \u00B7 "
// SimpleDateFormat 非线程安全：每次格式化各建各的，不共享实例
private fun formatEntryTime(epochMillis: Long): String =
    SimpleDateFormat("MM.dd HH:mm", Locale.getDefault()).format(Date(epochMillis))
