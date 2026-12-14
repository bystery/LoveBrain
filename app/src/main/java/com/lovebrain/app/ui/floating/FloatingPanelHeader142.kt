package com.lovebrain.app.ui.floating

/*
 * ────────────────────────────────────────────────────────────────────────────────────────
 * 给串行合入官：`FloatingPanel.kt` 接线（本文件归 B13-02 独占，`FloatingPanel.kt` 归 B13-01）
 * ────────────────────────────────────────────────────────────────────────────────────────
 *
 * 在 `FloatingPanel()` 里，把这一行调用
 *
 *     PanelHeader(state, onIntent, onCollapse)
 *
 * 替换为下面**两行**（统计行在页头之上，与 142 的自上而下顺序一致）：
 *
 *     FloatingUsageStatBar142(state.usageStat.toUsageStatFields(), Modifier.fillMaxWidth().height(4.dp), onGeometryGestureStart, onGeometryGestureEnd)
 *     FloatingPanelHeader142(state, onIntent, onCollapse)
 *
 * 统计条自己 `wrapContentHeight(unbounded = true)`：`height(4.dp)` 只是槽位锚点，一行 14dp 的字以它
 * 为中线居中溢出绘制，**不额外占高度**。它叠在 40dp 拖动带（`FloatingTags.GRAB`）下半部之上时，
 * 拖动带是父层、统计条是兄弟层——兄弟命中按 z 序倒着走，统计条矩形内的竖向事件可能进不到拖动带。
 * 所以**首选**挂法是把它放进拖动带那只 Box 的 `content` 里（父子层级 ⇒ 手势按轴分家：横向换组归子、
 * 竖向拖窗归父，与 142 `DragHandle.content` 同构）。若 B13-01 重画拖动带时已把统计条挂进带子内
 * （蓝图 T5），则**只接 `FloatingPanelHeader142` 那一行**，不要重复挂两次。
 *
 * 合完后 `FloatingPanel.kt` 内原 `private fun PanelHeader` / `PanelStatus` 成为死代码，由 B13-01 删除。
 * `FloatingPanelTest` 里「compact header …」「unbilled ledger …」「before the ledger has loaded …」
 * 三条用例断言的 `¥1.23` / `已归档 12 轮` / `回复 4 次` / `记忆 1 次` 在 142 页头里**不存在**
 * （142 页头没有金额与状态行，花费全在统计条），需在测试整合步骤按统计条口径改写。
 *
 * ── 与 v1.4.2 `ui/panel/PanelHeader.kt` 的对应关系 ──────────────────────────────────
 * 逐项复刻：行高 30dp；齿轮 24dp 盒 / 16dp 字形 / `TextSecondary`、无底；收起 24dp 盒 / 20dp 字形 /
 * `ic_chevron_down`；胶囊视觉 20dp、`SurfaceInset` 轨、1dp `Border` 描边、1dp 内衬；
 * 段文字 `labelMedium` 11sp Medium、`TextPrimary`。
 *
 * 两处与 142 不同，都是 v1.5 的硬约束、不是抄漏：
 * - **中段是人物切换器**（蓝图 §1.6 决策 D2 / Q3 默认方案）：142 的「回复/谈心」两段指向 v1.5
 *   已不存在的谈心页；这里保留 `FloatingIntent.SelectPerson`，只把皮换成 142 胶囊语言。
 * - **触控热区取 `PanelTouch.MIN`(40dp) 下限**（`fix/ux-chat` 红线）：142 的 24dp / 整行 30dp
 *   是**可视**尺寸，这里一律「142 可视尺寸 + 40dp 触控地板」。
 */

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.FloatingTokens142
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.ui.knowledge.PersonPortrait

/**
 * 面板页头（142 `PanelHeader` 的移植）。布局 `[齿轮或返回] [人物切换胶囊 weight] [收起]`。
 *
 * 这一行**不装拖动手势**：整扇窗的拖动归顶部 `FloatingTags.GRAB` 那条带子（142 的 `onHeaderDrag`
 * 管的是页头内部没被 clickable 占走的空白，v1.5 里那条 40dp 带子已够拖，不另起第二个拖动 owner）。
 */
@Composable
internal fun FloatingPanelHeader142(
    state: FloatingUiState,
    onIntent: (FloatingIntent) -> Unit,
    onCollapse: () -> Unit
) {
    val settings = state.screen == PanelScreen.SETTINGS
    var switchingPerson by remember(state.screen, state.activePerson?.id) { mutableStateOf(false) }
    val person = state.activePerson

    Row(
        Modifier.fillMaxWidth().heightIn(min = PanelTouch.MIN),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (settings) {
            HeaderAction(rememberVectorPainter(LbIcons.FloatingBack), "返回", glyph = 16.dp) {
                onIntent(FloatingIntent.CloseSettings)
            }
            // 142 设置页页头：2dp 间距 +「设置」titleMedium 15sp SemiBold
            Text(
                "设置",
                Modifier.weight(1f).padding(start = 2.dp),
                style = FloatingTokens142.TitleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = FloatingTokens142.TextPrimary,
                maxLines = 1
            )
        } else {
            HeaderAction(rememberVectorPainter(LbIcons.Gear), "设置") {
                onIntent(FloatingIntent.SwitchScreen(PanelScreen.SETTINGS))
            }
            PersonSwitchPill(state) { switchingPerson = !switchingPerson }
        }
        // 收起：142 同一颗 drawable `ic_chevron_down`，24dp 盒 / 20dp 字形
        HeaderAction(painterResource(R.drawable.ic_chevron_down), "收起悬浮窗", glyph = 20.dp, onClick = onCollapse)
    }
    AnimatedVisibility(switchingPerson, enter = LoveBrainMotion.drawerIn, exit = LoveBrainMotion.drawerOut) {
        FloatingPersonSwitcher(
            state.people, person?.id,
            onSelect = {
                switchingPerson = false
                onIntent(FloatingIntent.SelectPerson(it))
            },
            modifier = Modifier.padding(horizontal = 10.dp),
            enabled = switchingPerson
        )
    }
}

/**
 * 齿轮 / 返回 / 收起：142 的「24dp 见方盒 + 居中字形」。可视盒 24dp，热区补到 [PanelTouch.MIN]；
 * 无底色、无按压指示，tint `TextSecondary`。读屏名字只在热区盒上声明一次，图标当装饰。
 * 齿轮与返回是 `LbIcons` 里的矢量，收起是 drawable（与 142 同一颗 `ic_chevron_down`），所以图标走 [Painter]。
 */
@Composable
private fun HeaderAction(
    icon: Painter,
    label: String,
    glyph: Dp = FloatingTokens142.GearGlyph,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .sizeIn(minWidth = PanelTouch.MIN, minHeight = PanelTouch.MIN)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(FloatingTokens142.HeaderHotzone), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, Modifier.size(glyph), tint = FloatingTokens142.TextSecondary)
        }
    }
}

/**
 * 人物切换胶囊（142 `ModeSegmentTwo` 的皮）：`SurfaceInset` 轨道 + 1dp `Border` 描边 + 1dp 内衬，
 * 视觉高 20dp 垂直居中；整格是交互层，热区整行高。
 *
 * 142 在这里放的是「回复 / 谈心」两段各占 1/2 宽、`Primary` 高亮块在两段之间平移。v1.5 没有
 * 第二个页面，所以胶囊里是「头像 + 姓名」这一个可点的格子，没有「选中哪一段」也就没有高亮块。
 * 「生成中」是 v1.5 的运行态（142 画在回复区的 `GeneratingLabel`），以 10sp `TextHint` 缩在姓名右侧，
 * 不改变 142 的胶囊版式。
 */
@Composable
private fun RowScope.PersonSwitchPill(state: FloatingUiState, onToggle: () -> Unit) {
    val person = state.activePerson
    val pillShape = RoundedCornerShape(FloatingTokens142.RadiusFull)
    Box(
        Modifier.weight(1f)
            .heightIn(min = PanelTouch.MIN)
            .clip(pillShape)
            .clickable(state.people.isNotEmpty(), role = Role.Button, onClickLabel = "切换当前人物", onClick = onToggle)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxWidth().height(FloatingTokens142.HeaderControl)
                .clip(pillShape)
                .background(FloatingTokens142.SurfaceInset, pillShape)
                .border(1.dp, FloatingTokens142.Border, pillShape)
                .padding(1.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.fillMaxSize().clip(pillShape).padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (person != null) {
                    Box(Modifier.size(16.dp).clip(CircleShape)) {
                        PersonPortrait(person.avatarIndex, person.photoPath, Modifier.matchParentSize(), maxEdgePx = 96)
                    }
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    person?.name ?: "选择人物",
                    Modifier.weight(1f, fill = false),
                    color = FloatingTokens142.TextPrimary,
                    style = FloatingTokens142.LabelMedium.copy(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (state.generating) {
                    Spacer(Modifier.width(5.dp))
                    Text("生成中", style = FloatingTokens142.LabelSmall, color = FloatingTokens142.TextHint, maxLines = 1)
                }
            }
        }
    }
}
