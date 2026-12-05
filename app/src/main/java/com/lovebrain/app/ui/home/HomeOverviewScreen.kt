package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.AssistantBlocker
import com.lovebrain.app.model.AssistantState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ThemeId

/** 概览页：封面 → 启动玻璃卡 → 缺项提示 → 双工具条 → 2×2 宫格；只渲染 state 并派发意图。 */
@Composable
fun HomeOverviewScreen(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTags.OVERVIEW)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.paper)
                .verticalScroll(rememberScrollState())
        ) {
            CoverSection(state = state, onIntent = onIntent)
            Column(
                modifier = Modifier.padding(horizontal = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)
            ) {
                Spacer(Modifier.height(6.dp))
                LaunchCard(state = state, onIntent = onIntent)
                SetupHints(state = state, onIntent = onIntent)
                UtilityBar(state = state, onIntent = onIntent)
                MagazineGrid(state = state, onIntent = onIntent)
                Spacer(Modifier.height(Spacing.md))
            }
        }
        if (state.showOverlayPermissionSheet) {
            OverlayPermissionSheet(onIntent = onIntent)
        }
    }
}

// ───────────────────────── 封面 ─────────────────────────

@Composable
private fun CoverSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(255.dp)
    ) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.ROOM),
            modifier = Modifier.fillMaxSize()
        )
        // 左侧压暗层：封面图随主题换，白字可读性不能依赖图片本身
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to palette.dark.copy(alpha = 0.85f),
                        0.34f to palette.dark.copy(alpha = 0.6f),
                        0.78f to Color.Transparent
                    )
                )
        )
        CoverBrandRow(onIntent = onIntent)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = Spacing.lg, top = 105.dp)
        ) {
            PersonPill(person = ResolveContext.person(state.knowledge, state.personId), onIntent = onIntent)
            Spacer(Modifier.height(9.dp))
            Text(
                text = stringResource(R.string.home7_cover_subtitle),
                style = HomeText.Caption.copy(letterSpacing = 2.sp),
                color = Color.White.copy(alpha = 0.85f)
            )
        }
        Text(
            text = "Vol. 01 / DEC.",
            style = HomeText.Tiny.copy(fontFamily = HomeText.Eyebrow.fontFamily, fontStyle = FontStyle.Italic),
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 15.dp, bottom = 40.dp)
        )
    }
}

@Composable
private fun CoverBrandRow(onIntent: (HomeIntent) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Spacing.lg, top = 46.dp, end = Spacing.lg),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("Love", style = HomeText.BrandName.copy(fontStyle = FontStyle.Italic), color = Color.White)
            Text("Brain.", style = HomeText.BrandName, color = Color.White)
        }
        IconButton(
            label = stringResource(R.string.home7_change_theme),
            onClick = { onIntent(HomeIntent.Open(HomePage.THEME)) },
            modifier = Modifier
                .testTag(HomeTags.THEME_BUTTON)
                .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
            icon = { PaletteGlyph() }
        )
    }
}

@Composable
private fun PersonPill(person: PersonSummary?, onIntent: (HomeIntent) -> Unit) {
    val personLabel = person?.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home7_no_person)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE)) },
        role = Role.Button,
        modifier = Modifier
            .testTag(HomeTags.PERSON_PILL)
            .clip(RoundedCornerShape(20.dp))
            .background(LoveBrainTheme.colors.dark.copy(alpha = 0.55f))
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
            .height(37.dp)
            .padding(start = 7.dp, end = 14.dp)
            .semantics { contentDescription = personLabel }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(23.dp)
                    .clip(CircleShape)
                    .border(1.8.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                DownChevronGlyph()
            }
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = personLabel,
                style = HomeText.Small.copy(fontWeight = FontWeight.Medium),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 180.dp)
            )
        }
    }
}

// ───────────────────────── 自绘字形 ─────────────────────────

/** 主题按钮的调色图标：四色小方块。 */
@Composable
private fun PaletteGlyph() {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = Modifier.size(17.dp)) {
        val cell = (size.width - 1.5f) / 2f
        val tint = listOf(palette.accent, palette.wall, palette.soft, palette.dark)
        tint.forEachIndexed { index, color ->
            val x = (index % 2) * (cell + 1.5f)
            val y = (index / 2) * (cell + 1.5f)
            drawRoundRect(color, topLeft = Offset(x, y), size = Size(cell, cell), cornerRadius = CornerRadius(2.5f, 2.5f))
        }
    }
}

@Composable
private fun DownChevronGlyph() {
    Canvas(modifier = Modifier.size(10.dp)) {
        val mid = size.height - 3.5f
        drawLine(Color.White, Offset(2f, 3.5f), Offset(size.width / 2f, mid), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(size.width / 2f, mid), Offset(size.width - 2f, 3.5f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}

// ───────────────────────── 启动玻璃卡 ─────────────────────────

/** 助手四态 → 卡面文案与灯色，集中一处，页面别处不再各判一遍。 */
private class LaunchFace(val title: String, val status: String, val lamp: Color)

@Composable
private fun launchFace(state: HomeUiState): LaunchFace {
    val palette = LoveBrainTheme.colors
    val launch = stringResource(R.string.home7_launch)
    val running = stringResource(R.string.home7_launch_stop)
    val needsSetup = stringResource(R.string.home7_status_needs_setup)
    return when (val assistant = state.assistant) {
        AssistantState.Idle -> LaunchFace(launch, stringResource(R.string.home7_status_idle), palette.textHint)
        AssistantState.Checking -> LaunchFace(stringResource(R.string.home7_launch_cancel), stringResource(R.string.home7_status_checking), palette.warning)
        AssistantState.Running ->
            if (ResolveContext.model(state.providers) == null) LaunchFace(running, needsSetup, palette.warning)
            else LaunchFace(running, stringResource(R.string.home7_status_running), palette.success)
        is AssistantState.Blocked -> when (assistant.reason) {
            AssistantBlocker.OVERLAY_PERMISSION -> LaunchFace(launch, stringResource(R.string.home7_hint_overlay), palette.error)
            AssistantBlocker.SERVICE_FAILURE -> LaunchFace(launch, stringResource(R.string.home7_status_idle), palette.error)
            AssistantBlocker.PROVIDER_CONFIGURATION -> LaunchFace(launch, needsSetup, palette.warning)
        }
    }
}

@Composable
private fun LaunchCard(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val face = launchFace(state)
    PressScaleBoxScope(
        onClick = { onIntent(HomeIntent.ToggleAssistant) },
        role = Role.Button,
        modifier = Modifier
            .testTag(HomeTags.LAUNCH_CARD)
            .fillMaxWidth()
            .heightIn(min = 90.dp)
            .clip(RoundedCornerShape(37.dp))
            .background(palette.soft)
            .border(1.5.dp, palette.card, RoundedCornerShape(37.dp))
            .semantics { stateDescription = face.status }
    ) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.CHESS),
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp)
                .size(80.dp, 83.dp)
                .alpha(0.86f)
        )
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.FLOWERS),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 9.dp)
                .size(105.dp, 73.dp)
                .alpha(0.61f)
        )
        Column(
            modifier = Modifier.padding(horizontal = 110.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(face.title, style = HomeText.LaunchTitle, color = palette.dark, maxLines = 1)
                if (state.assistant == AssistantState.Idle) {
                    Spacer(Modifier.width(7.dp))
                    ArrowBadge()
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusLamp(color = face.lamp)
                Spacer(Modifier.width(5.dp))
                Text(face.status, style = HomeText.Caption.copy(fontWeight = FontWeight.Medium), color = palette.textSecondary)
            }
        }
    }
}

/** Idle 态标题右侧的圆形箭头。 */
@Composable
private fun ArrowBadge() {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(palette.accent, palette.dark))),
        contentAlignment = Alignment.Center
    ) {
        RightArrowGlyph()
    }
}

@Composable
private fun RightArrowGlyph() {
    Canvas(modifier = Modifier.size(14.dp)) {
        val midY = size.height / 2f
        val tipX = size.width - 3.5f
        drawLine(Color.White, Offset(3.5f, midY), Offset(tipX, midY), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(tipX, midY), Offset(tipX - 4f, midY - 4f), strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(tipX, midY), Offset(tipX - 4f, midY + 4f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}

// ───────────────────────── 缺项提示条 ─────────────────────────

@Composable
private fun SetupHints(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    if (!state.capture.permissions.overlayGranted) {
        HintBar(
            text = stringResource(R.string.home7_hint_overlay),
            action = stringResource(R.string.home7_go_authorize),
            tag = HomeTags.HINT_OVERLAY
        ) { onIntent(HomeIntent.ToggleAssistant) }
    }
    if (ResolveContext.model(state.providers) == null) {
        HintBar(
            text = stringResource(R.string.home7_hint_provider),
            action = stringResource(R.string.home7_go_configure),
            tag = HomeTags.HINT_PROVIDER
        ) { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) }
    }
}

@Composable
private fun HintBar(text: String, action: String, tag: String, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(palette.warning.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = HomeText.Small, color = palette.warning, modifier = Modifier.weight(1f))
        PressScaleBox(
            onClick = onClick,
            role = Role.Button,
            modifier = Modifier
                .testTag(tag)
                .heightIn(min = 34.dp)
                .padding(horizontal = 4.dp)
        ) {
            Text(action, style = HomeText.Small.copy(fontWeight = FontWeight.SemiBold), color = palette.warning)
        }
    }
}

// ───────────────────────── 双工具条 ─────────────────────────

/** 工具条一格的文案三元组：标题 / 状态词 / 灯色。 */
private class UtilityFace(val title: String, val status: String, val lamp: Color)

@Composable
private fun providerFace(state: HomeUiState): UtilityFace {
    val palette = LoveBrainTheme.colors
    val model = ResolveContext.model(state.providers)
    val provider = state.providers.providers.firstOrNull { it.id == state.providers.activeId }
    return if (model == null) {
        UtilityFace(stringResource(R.string.home7_provider_add_config), stringResource(R.string.home7_provider_pending), palette.warning)
    } else {
        UtilityFace("${provider?.name.orEmpty()} · ${model.modelName}", stringResource(R.string.home7_provider_ready), palette.success)
    }
}

@Composable
private fun captureFace(state: HomeUiState): UtilityFace {
    val palette = LoveBrainTheme.colors
    // 真值只认 effectiveEnabled：requestedEnabled 为真但缺授权/范围时，捕获实际并未生效
    return if (state.capture.effectiveEnabled) {
        UtilityFace(stringResource(R.string.home7_capture_on), stringResource(R.string.home7_capture_enabled), palette.success)
    } else {
        UtilityFace(stringResource(R.string.home7_capture_pick), stringResource(R.string.home7_capture_disabled), palette.textHint)
    }
}

@Composable
private fun UtilityBar(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(20.dp))
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        UtilityButton(
            face = providerFace(state),
            icon = { ProviderGlyph() },
            tag = HomeTags.UTIL_PROVIDERS,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.Open(HomePage.PROVIDERS)) }
        )
        Box(
            modifier = Modifier
                .height(40.dp)
                .width(1.dp)
                .background(palette.line)
        )
        UtilityButton(
            face = captureFace(state),
            icon = { CaptureGlyph() },
            tag = HomeTags.UTIL_CAPTURE,
            modifier = Modifier.weight(1f),
            onClick = { onIntent(HomeIntent.Open(HomePage.CAPTURE)) }
        )
    }
}

@Composable
private fun UtilityButton(
    face: UtilityFace,
    icon: @Composable () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    PressScaleBox(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .testTag(tag)
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(25.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(9.dp))
            Column {
                Text(face.title, style = HomeText.UtilityTitle, color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusLamp(color = face.lamp, modifier = Modifier.size(6.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(face.status, style = HomeText.Caption, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 供应商图标：圆角方块叠两道横线（模型列表）。 */
@Composable
private fun ProviderGlyph() {
    // Canvas 的绘制 lambda 不是 composable，颜色必须在进入前取好
    val accent = LoveBrainTheme.colors.accent
    Canvas(modifier = Modifier.size(25.dp)) {
        drawRoundRect(
            color = accent,
            topLeft = Offset(3f, 3f),
            size = Size(size.width - 6f, size.height - 6f),
            cornerRadius = CornerRadius(6f, 6f),
            style = Stroke(width = 1.6f)
        )
        drawLine(accent, Offset(8f, 10f), Offset(size.width - 8f, 10f), strokeWidth = 1.6f, cap = StrokeCap.Round)
        drawLine(accent, Offset(8f, 15f), Offset(size.width - 8f, 15f), strokeWidth = 1.6f, cap = StrokeCap.Round)
    }
}

/** 捕获图标：圆点加一段弧（捕捉信号）。 */
@Composable
private fun CaptureGlyph() {
    val accent = LoveBrainTheme.colors.accent
    Canvas(modifier = Modifier.size(25.dp)) {
        val center = Offset(size.width / 2f, size.height * 0.62f)
        drawCircle(accent, radius = 3.2f, center = center)
        drawArc(
            color = accent,
            startAngle = 205f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(center.x - 8.5f, center.y - 8.5f),
            size = Size(17f, 17f),
            style = Stroke(width = 1.6f, cap = StrokeCap.Round)
        )
    }
}

// ───────────────────────── 2×2 杂志宫格 ─────────────────────────

@Composable
private fun MagazineGrid(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val person = ResolveContext.person(state.knowledge, state.personId)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GridCard(
                title = stringResource(R.string.home7_card_inspiration),
                tag = HomeTags.CARD_INSPIRATION,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.INSPIRATION)) }
            ) {
                InspirationCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_recent),
                tag = HomeTags.CARD_RECENT,
                modifier = Modifier.weight(1f),
                onClick = {
                    if (person != null) onIntent(HomeIntent.SelectPerson(person.id))
                    else onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE))
                }
            ) {
                RecentPersonCardContent(person)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GridCard(
                title = stringResource(R.string.home7_card_week),
                tag = HomeTags.CARD_WEEK,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.WEEK)) }
            ) {
                WeekCardContent(state)
            }
            GridCard(
                title = stringResource(R.string.home7_card_usage),
                tag = HomeTags.CARD_USAGE,
                modifier = Modifier.weight(1f),
                onClick = { onIntent(HomeIntent.Open(HomePage.USAGE)) }
            ) {
                UsageCardContent(state)
            }
        }
    }
}

/** 宫格卡壳：卡头（图标位 + 标题 + chevron）+ 正文槽；整卡可点。 */
@Composable
private fun GridCard(
    title: String,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val palette = LoveBrainTheme.colors
    PressScaleBoxScope(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .testTag(tag)
            .heightIn(min = 140.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(palette.card)
            .border(1.dp, palette.line, RoundedCornerShape(22.dp))
            .semantics { contentDescription = title }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(palette.accent.copy(alpha = 0.35f))
                )
                Spacer(Modifier.width(6.dp))
                Text(title, style = HomeText.CardTitle, color = palette.dark, maxLines = 1)
                Spacer(Modifier.weight(1f))
                Text("›", style = HomeText.Body, color = palette.textSecondary)
            }
            Spacer(Modifier.height(7.dp))
            Box(modifier = Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun InspirationCardContent(state: HomeUiState) {
    val quote = state.inspiration.items.firstOrNull { it.id == state.inspiration.currentId }?.quote.orEmpty()
    Box(modifier = Modifier.height(96.dp)) {
        AssetImage(
            assetPath = themeArtPath(state.themeId, ThemeArtSlot.COFFEE),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(60.dp)
        )
        if (quote.isNotBlank()) {
            Text(
                text = quote,
                style = HomeText.Body.copy(lineHeight = 18.sp),
                color = paletteDark(),
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
    }
}

@Composable
private fun paletteDark(): Color = LoveBrainTheme.colors.dark

@Composable
private fun RecentPersonCardContent(person: PersonSummary?) {
    val palette = LoveBrainTheme.colors
    if (person == null) {
        Column(modifier = Modifier.padding(top = 14.dp)) {
            Text(stringResource(R.string.home7_recent_empty), style = HomeText.Body, color = palette.textSecondary)
            Text(stringResource(R.string.home7_recent_empty_action), style = HomeText.Caption, color = palette.textHint)
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssetImage(
            assetPath = AssetRegistry.roleAvatarPath(person.avatarIndex),
            modifier = Modifier
                .size(53.dp, 74.dp)
                .clip(RoundedCornerShape(24.dp))
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(person.name, style = HomeText.Body.copy(fontWeight = FontWeight.SemiBold), color = palette.dark, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val bioPreview = person.bio.split(" · ").filter { it.isNotBlank() }.take(2).joinToString(" · ")
            if (bioPreview.isNotBlank()) {
                Text(bioPreview, style = HomeText.Tiny, color = palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                person.mbti?.takeIf { it.isNotBlank() }?.let {
                    AssetImage(assetPath = "images/mbti-$it.webp", modifier = Modifier.size(32.dp).clip(RoundedCornerShape(22)))
                }
                person.phase.wireValue.let {
                    Text(
                        text = it,
                        style = HomeText.Tiny,
                        color = palette.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(palette.soft)
                            .padding(horizontal = 5.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    Column {
        Text(stringResource(R.string.home7_week_motto), style = HomeText.Caption, color = palette.textSecondary)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WeekStat(value = state.weekly.replyCount, label = stringResource(R.string.home7_stat_replies), modifier = Modifier.weight(1f))
            Box(modifier = Modifier.width(1.dp).height(30.dp).background(palette.accent.copy(alpha = 0.24f)))
            WeekStat(value = state.weekly.profileUpdateCount, label = stringResource(R.string.home7_stat_updates), modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        WeekSparkline(
            values = state.weekly.dailyPoints.map { it.replyCount },
            modifier = Modifier.fillMaxWidth().height(36.dp)
        )
    }
}

@Composable
private fun WeekStat(value: Int, label: String, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), style = HomeText.StatNumber, color = palette.dark)
        Text(label, style = HomeText.Tiny, color = palette.textSecondary)
    }
}

/** 7 日回复折线；全 0 时画一条贴底平线，不假装有值。 */
@Composable
private fun WeekSparkline(values: List<Int>, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = modifier) {
        if (values.isEmpty()) return@Canvas
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
        val stepX = if (values.size == 1) 0f else size.width / (values.size - 1)
        val points = values.mapIndexed { index, value ->
            Offset(index * stepX, size.height - (value.toFloat() / max) * (size.height - 4f) - 2f)
        }
        val area = Path().apply {
            moveTo(points.first().x, size.height)
            points.forEach { lineTo(it.x, it.y) }
            lineTo(points.last().x, size.height)
            close()
        }
        drawPath(area, palette.accent.copy(alpha = 0.13f))
        val line = Path().apply {
            moveTo(points.first().x, points.first().y)
            points.drop(1).forEach { lineTo(it.x, it.y) }
        }
        drawPath(line, palette.accent, style = Stroke(width = 2f, cap = StrokeCap.Round))
    }
}

@Composable
private fun UsageCardContent(state: HomeUiState) {
    val palette = LoveBrainTheme.colors
    val micros = state.usage.measuredAmountMicros
    val amount = if (micros == null) stringResource(R.string.cost_unknown) else "¥%.2f".format(micros / 1_000_000.0)
    val total = state.usage.replyCount + state.usage.memoryCount
    val replyFraction = if (total == 0) 0f else state.usage.replyCount.toFloat() / total
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.size(78.dp), contentAlignment = Alignment.Center) {
            UsageRing(replyFraction = replyFraction, modifier = Modifier.fillMaxSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                // 未计费时显示「—」；绝不能把 null 画成 ¥0.00
                Text(amount, style = HomeText.Caption, color = palette.dark)
                Text(stringResource(R.string.home7_usage_total), style = HomeText.Tiny, color = palette.textSecondary)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            UsageLegend(color = palette.accent, label = stringResource(R.string.home7_stat_replies), value = state.usage.replyCount)
            UsageLegend(color = palette.wall, label = stringResource(R.string.home7_usage_memory), value = state.usage.memoryCount)
        }
    }
}

@Composable
private fun UsageLegend(color: Color, label: String, value: Int) {
    val palette = LoveBrainTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(5.dp))
        Text(label, style = HomeText.Tiny, color = palette.textSecondary, modifier = Modifier.weight(1f))
        Text(value.toString(), style = HomeText.Caption, color = palette.dark)
    }
}

/** 用量圆环：底环 + 回复占比段 + 余下的记忆段，起于 12 点方向。 */
@Composable
private fun UsageRing(replyFraction: Float, modifier: Modifier = Modifier) {
    val palette = LoveBrainTheme.colors
    Canvas(modifier = modifier) {
        val stroke = 11.dp.toPx()
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        drawArc(palette.soft, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        if (replyFraction > 0f) {
            drawArc(palette.accent, -90f, 360f * replyFraction, false, topLeft, arcSize, style = Stroke(stroke))
        }
        if (replyFraction < 1f) {
            drawArc(palette.wall, -90f + 360f * replyFraction, 360f * (1f - replyFraction), false, topLeft, arcSize, style = Stroke(stroke))
        }
    }
}

// ───────────────────────── 悬浮窗权限引导浮层 ─────────────────────────

/** 自绘底部浮层：无 Activity token 的 AlertDialog 会崩，且红线明令内弹窗禁用 AlertDialog。 */
@Composable
private fun OverlayPermissionSheet(onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.dark.copy(alpha = 0.4f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onIntent(HomeIntent.DismissPermissionSheet) },
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .testTag(HomeTags.PERMISSION_SHEET)
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(palette.paper)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(start = 16.dp, end = 16.dp, bottom = 21.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.line)
                    .align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(Spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.home7_sheet_overlay_title),
                    style = HomeText.PageTitle,
                    color = palette.dark,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    label = stringResource(R.string.home7_page_close),
                    onClick = { onIntent(HomeIntent.DismissPermissionSheet) },
                    icon = { CloseGlyph() }
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = stringResource(R.string.home7_sheet_overlay_body),
                style = HomeText.Body,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(Spacing.lg))
            PrimaryButton(
                text = stringResource(R.string.home7_sheet_go_settings),
                onClick = { onIntent(HomeIntent.ToggleAssistant) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
