package com.lovebrain.app.ui.shell

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import kotlinx.coroutines.delay

/** 轻提示视觉基调：常规纸面提示 / 警示错误提示 / 正向状态提示。 */
enum class LoveBrainNoticeTone {
    Neutral,
    Error,
    Success
}

/** 壳层轻提示条目；[id] 单调递增，确保连续相同文案也能重置 2.4s 计时。 */
data class LoveBrainNoticeItem(
    val id: Long,
    val message: String,
    val tone: LoveBrainNoticeTone = LoveBrainNoticeTone.Neutral
)

/**
 * 轻提示纯状态机：过滤空白消息、规范化文案，并在新提示到达时覆盖旧提示。
 * 抽离为纯 Kotlin 逻辑以便 JVM 单测覆盖。
 */
internal class LoveBrainNoticeState {
    private var lastId: Long = 0L

    fun next(
        current: LoveBrainNoticeItem?,
        message: String,
        tone: LoveBrainNoticeTone = LoveBrainNoticeTone.Neutral
    ): LoveBrainNoticeItem? {
        val normalized = normalizeNoticeMessage(message) ?: return current
        lastId += 1L
        return LoveBrainNoticeItem(id = lastId, message = normalized, tone = tone)
    }

    fun dismissIfMatches(current: LoveBrainNoticeItem?, id: Long): LoveBrainNoticeItem? =
        if (current?.id == id) null else current
}

/** 裁剪首尾空白；空白消息不弹出空浮条。 */
internal fun normalizeNoticeMessage(raw: String): String? =
    raw.trim().takeIf { it.isNotEmpty() }

/**
 * 统一壳层轻提示派发入口（默认无操作，便于独立预览与单测）。
 * 宿主在 [AppShellScreen] 根层提供真实实现，子页面通过 `LocalLoveBrainNotice.current(message)` 触发。
 */
val LocalLoveBrainNotice = compositionLocalOf<(String) -> Unit> { {} }

object LoveBrainNoticeDefaults {
    const val DURATION_MS: Long = 2_400L
}

/**
 * 贴合 LoveBrain 五套主题的杂志纸感轻提示浮条：
 * - 纸感 `paper` 底 + 柔和 `line` 描边 + 轻阴影 + 深墨高对比文字；
 * - 2.4s 自动消失，新消息即时覆盖并重置倒计时；
 * - 遵守 [LoveBrainMotion] 进出场与 `LiveRegionMode.Polite` 无障碍播报；
 * - 挂载在主壳内容区底部，自然避让底部胶囊导航栏与弹出输入法。
 */
@Composable
fun LoveBrainNoticeOverlay(
    notice: LoveBrainNoticeItem?,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    // 主壳已消费底栏高度，ime 在此处反映的是超出底栏的剩余键盘高度，浮条始终落在键盘与底栏之上。
    val imeBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (imeBottom > 0.dp) {
        maxOf(NOTICE_BOTTOM_GAP, imeBottom + NOTICE_BOTTOM_GAP)
    } else {
        NOTICE_BOTTOM_GAP
    }

    LaunchedEffect(notice?.id) {
        val activeId = notice?.id ?: return@LaunchedEffect
        delay(LoveBrainNoticeDefaults.DURATION_MS)
        onDismiss(activeId)
    }

    // 用 updateTransition 持有退场中的最后一条文案，避免 visible 变 false 时内容提前清空导致退场动画丢失。
    val transition = updateTransition(targetState = notice, label = "shell notice overlay")
    val displayed = transition.targetState ?: transition.currentState
    val density = LocalDensity.current
    val liftPx = with(density) { NOTICE_LIFT_DP.dp.toPx() }

    Box(
        modifier = modifier.padding(top = topInset, bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter
    ) {
        if (displayed != null) {
            val progress by transition.animateFloat(
                transitionSpec = {
                    if (targetState != null) {
                        tween(
                            durationMillis = LoveBrainMotion.COMPONENT_MS,
                            easing = LoveBrainMotion.StandardEasing
                        )
                    } else {
                        tween(
                            durationMillis = LoveBrainMotion.EXIT_MS,
                            easing = LoveBrainMotion.StandardEasing
                        )
                    }
                },
                label = "shellNoticeProgress"
            ) { if (it != null) 1f else 0f }

            // Why: 轻提示卡片自身必须接住触摸，防止浮在底部按钮上方时点击卡片穿透误触底层控件；
            //      外层全屏容器不挂 pointerInput，保持卡片外空白区域触摸透传。
            Box(
                modifier = Modifier
                    .pointerInput(Unit) {}
                    .graphicsLayer {
                        alpha = progress
                        val scale = NOTICE_HIDDEN_SCALE + (1f - NOTICE_HIDDEN_SCALE) * progress
                        scaleX = scale
                        scaleY = scale
                        translationY = liftPx * (1f - progress)
                    }
            ) {
                LoveBrainNoticeCard(item = displayed)
            }
        }
    }
}

@Composable
private fun LoveBrainNoticeCard(item: LoveBrainNoticeItem) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(16.dp)
    val icon = if (item.tone == LoveBrainNoticeTone.Success) LbIcons.Check else LbIcons.Info
    val iconTint = when (item.tone) {
        LoveBrainNoticeTone.Neutral -> palette.accent
        LoveBrainNoticeTone.Error -> palette.error
        LoveBrainNoticeTone.Success -> palette.success
    }
    val surfaceColor = lerp(palette.card, palette.paper, 0.35f)
    val paperTextShadow = Shadow(
        color = surfaceColor.copy(alpha = 0.65f),
        offset = Offset(0f, 1f),
        blurRadius = 0f
    )

    Surface(
        modifier = Modifier
            .widthIn(max = 344.dp)
            .heightIn(min = 40.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = shape,
        color = surfaceColor,
        border = BorderStroke(1.dp, palette.line.copy(alpha = 0.92f)),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = item.message,
                style = LoveBrainText.Body.copy(shadow = paperTextShadow),
                color = palette.textPrimary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 主壳内容区已扣除底栏高度，12dp 留白恰落在胶囊上方，不遮挡导航操作。 */
private val NOTICE_BOTTOM_GAP = 12.dp
private const val NOTICE_HIDDEN_SCALE = 0.94f
private const val NOTICE_LIFT_DP = 8f
