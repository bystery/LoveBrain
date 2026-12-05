package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.UsageEntry
import com.lovebrain.app.model.UsageFilter
import com.lovebrain.app.model.UsageKind
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 累计使用：总额、两格拆分、可筛选的明细账。筛选与数据都在 [HomeUiState]，本页只渲染并转发意图。 */
@Composable
fun HomeUsagePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val usage = state.usage
    HomeSubPage(
        title = stringResource(R.string.home7_page_usage),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) },
        eyebrow = stringResource(R.string.home7_page_usage_en)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(palette.soft)
        ) {
            // 装饰图先声明并压在下层；金额文字后声明，保证可读
            AssetImage(
                assetPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .fillMaxWidth(0.45f)
                    .height(90.dp)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(17.dp)
            ) {
                Text(stringResource(R.string.home7_usage_total_en), style = HomeText.Eyebrow, color = palette.accent)
                Spacer(Modifier.height(Spacing.xs))
                val priced = usage.measuredAmountMicros != null
                Text(
                    text = stringResource(if (priced) R.string.home7_usage_total else R.string.home7_usage_unpriced),
                    style = HomeText.Small,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(Spacing.xs))
                // 未计费时显示「—」：null 是未知，不是 0，绝不能画成 ¥0.00
                Text(
                    text = formatAmount(usage.measuredAmountMicros),
                    style = HomeText.BigAmount,
                    color = palette.dark,
                    modifier = Modifier.testTag(HomeTags.USAGE_AMOUNT)
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    text = stringResource(R.string.home7_usage_replies_meta, usage.replyCount),
                    style = HomeText.Small,
                    color = palette.textSecondary
                )
                Text(
                    text = stringResource(R.string.home7_usage_memory_meta, usage.memoryCount),
                    style = HomeText.Small,
                    color = palette.textSecondary
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SplitCell(
                title = stringResource(R.string.home7_usage_split_replies),
                value = stringResource(R.string.home7_usage_replies_meta, usage.replyCount),
                modifier = Modifier.weight(1f)
            )
            SplitCell(
                title = stringResource(R.string.home7_usage_split_memory),
                value = stringResource(R.string.home7_usage_memory_meta, usage.memoryCount),
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(Spacing.md))
        SectionTitle(title = stringResource(R.string.home7_usage_recent))
        Spacer(Modifier.height(Spacing.xs))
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
            onSelect = { onIntent(HomeIntent.FilterUsage(it)) }
        )
        Spacer(Modifier.height(Spacing.sm))
        UsageEntryList(entries = state.usageEntries)
    }
}

/** null → 「—」（未计费/未知）；非 null → 元，保留两位小数。 */
@Composable
private fun formatAmount(amountMicros: Long?): String =
    if (amountMicros == null) stringResource(R.string.cost_unknown)
    else AMOUNT_FORMAT.format(amountMicros / MICROS_PER_UNIT)

// U+00A5（货币符号）是标点而非文案，资源表没有带占位符的金额格式串；写码位转义，免得被编码链路改写
private const val AMOUNT_FORMAT = "\u00A5%.2f"
private const val MICROS_PER_UNIT = 1_000_000.0

@Composable
private fun SplitCell(title: String, value: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(title, style = HomeText.Caption, color = palette.textSecondary)
        Spacer(Modifier.height(Spacing.xs))
        Text(value, style = HomeText.CardTitle, color = palette.dark)
    }
}

@Composable
private fun UsageEntryList(entries: List<UsageEntry>) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(15.dp))
            .testTag(HomeTags.USAGE_LIST)
    ) {
        if (entries.isEmpty()) {
            Text(
                text = stringResource(R.string.home7_usage_empty),
                style = HomeText.Body,
                color = palette.textSecondary,
                modifier = Modifier.padding(13.dp)
            )
            return@Column
        }
        entries.forEachIndexed { index, entry ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = palette.line)
            UsageEntryRow(entry)
        }
    }
}

@Composable
private fun UsageEntryRow(entry: UsageEntry) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 13.dp, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(29.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.soft)
        )
        Spacer(Modifier.width(Spacing.sm))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(usageKindLabel(entry.kind)),
                style = HomeText.CardTitle,
                color = palette.dark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.home7_usage_entry_meta, formatEntryTime(entry.epochMillis), entryDisplayNames(entry)),
                style = HomeText.Caption,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        Text(
            text = formatAmount(entry.amountMicros),
            style = HomeText.EntryAmount,
            color = palette.dark,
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
private const val ENTRY_TIME_PATTERN = "MM.dd HH:mm"

private fun formatEntryTime(epochMillis: Long): String =
    SimpleDateFormat(ENTRY_TIME_PATTERN, Locale.getDefault()).format(Date(epochMillis))
