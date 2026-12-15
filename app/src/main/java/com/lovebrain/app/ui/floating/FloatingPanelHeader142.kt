package com.lovebrain.app.ui.floating

/*
 * ────────────────────────────────────────────────────────────────────────────────────────
 * Phase 7 单行紧凑顶栏（参考稿 `.panel-head` / `.head-btn` / `.cost` 的移植）。
 * 旧版 40dp 拖动带 + 40dp 页头两层叠放（浪费 80dp）废除，改为：
 *
 *   [10dp 极细拖动手柄 —— 挂在 FloatingPanel.kt，整条可拖动移动悬浮窗]
 *   [⚙️ 设置/返回]  [横滑花费统计（weight=1）]  [⌄ 收起]
 *
 * - 左按钮：30dp 圆角软底（`soft` × 面板透明度）、无黑波纹；设置页时是「返回」（FloatingBack）。
 * - 中段：FloatingUsageStatBar142 直接入驻顶栏（今日/本次/首字/累计/已统计），主题色、
 *   无浅灰不透明渐隐遮罩；设置页时居中显示「设置」标题。
 * - 右按钮：⌄ 收起，30dp。
 * - 主页顶栏的人物胶囊废除：人物切换移到设置页（`FloatingPersonSwitcher`，归设置页改动包）。
 *
 * 主题 100% 跟随主 App：本文件不再引用任何 `FloatingTokens142` 固定色，
 * 全部走 `LoveBrainTheme.colors`。触控热区仍取 [PanelTouch.MIN](40dp) 下限（`fix/ux-chat` 红线）：
 * 30dp 是**可视**尺寸，热区补足到触控下限。
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.loveBrainHover
import com.lovebrain.app.core.designsystem.loveBrainPress
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen

/** 顶栏行高（参考稿 `.panel-head` 的 36px）。 */
internal val PanelHeaderRowHeight = 36.dp

/** 头部按钮的可视方盒与字形（参考稿 `.head-btn`：30px 盒 / 17px 字形）。 */
internal val PanelHeadButtonSize = 30.dp
private val PanelHeadButtonGlyph = 17.dp
private val PanelHeadButtonRadius = 9.dp

/**
 * Phase 7 单行顶栏：`[⚙️/返回] [花费统计 或 「设置」标题] [⌄]`。
 * 这一行**不装拖动手势**：整扇窗的拖动归上面那条 10dp 手柄（[FloatingTags.GRAB]）。
 */
@Composable
internal fun FloatingPanelHeader142(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val settings = state.screen == PanelScreen.SETTINGS
    Row(
        // 行高取触控下限 40dp 而不是可视行高 36dp：父约束会把子节点的 sizeIn(min = 40) 压回 36，
        // 热区就真的只有 36。多出的上下各 2dp 是透明热区，可视盒仍 30dp 居中。
        // 触控下限是红线（fix/ux-chat），顶栏行比参考稿高 4dp 是有意的取舍
        Modifier.fillMaxWidth().heightIn(min = PanelTouch.MIN),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (settings) {
            PanelHeadButton(rememberVectorPainter(LbIcons.FloatingBack), "返回设置页") {
                onIntent(FloatingIntent.CloseSettings)
            }
            // 设置页：中段居中显示标题（参考稿 `.cost.setting-title`：居中、无渐隐、600 字重）
            Text(
                "设置",
                Modifier.weight(1f),
                style = PanelLabel.copy(fontWeight = FontWeight.SemiBold),
                color = LoveBrainTheme.colors.textPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        } else {
            PanelHeadButton(rememberVectorPainter(LbIcons.Gear), "设置") {
                onIntent(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
            }
            Box(Modifier.weight(1f)) {
                // 顶栏即统计条：一行放得下只居中平铺，放不下整组横滑轮播（横向手势归统计条自己那颗粒子）
                FloatingUsageStatBar142(
                    state.usageStat.toUsageStatFields(),
                    Modifier.fillMaxWidth().height(PanelHeaderRowHeight)
                )
            }
        }
        PanelHeadButton(painterResource(R.drawable.ic_chevron_down), "收起悬浮窗", onClick = onCollapse)
    }
}

/**
 * ⚙️ / 返回 / 收起：参考稿 `.head-btn` 的「30dp 圆角软底 + 居中字形」。
 * 底色 `soft` × 面板透明度、tint `accentDeep`；无黑波纹（按压走 [loveBrainPress] 的缩放）。
 * 触控热区整格补到 [PanelTouch.MIN] 下限；读屏名字只在热区盒上声明一次，图标当装饰。
 */
@Composable
private fun PanelHeadButton(
    icon: Painter,
    label: String,
    onClick: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val alpha = LocalPanelSurfaceAlpha.current
    val shape = RoundedCornerShape(PanelHeadButtonRadius)
    Box(
        modifier = Modifier
            .sizeIn(minWidth = PanelTouch.MIN, minHeight = PanelTouch.MIN)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(PanelHeadButtonSize).loveBrainPress().clip(shape)
                .background(palette.soft.copy(alpha = alpha), shape)
                .loveBrainHover(palette.accentDeep),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, Modifier.size(PanelHeadButtonGlyph), tint = palette.accentDeep)
        }
    }
}
