package com.lovebrain.app.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.lovebrain.app.model.PersonSummary

/**
 * 切换人物页：按知识库给定的顺序列出人物，点谁就把谁设为当前。
 * 「当前」与 [ResolveContext.person] 用同一套解析规则（最近选择 → 置顶 → 首位），保证首页实际在用的那个人在本页被标出来。
 */
@Composable
fun HomePeoplePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val currentId = ResolveContext.person(state.knowledge, state.personId)?.id
    HomeSubPage(
        title = stringResource(R.string.home7_page_people),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.PEOPLE_LIST),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            val people = state.knowledge.people
            if (people.isEmpty()) {
                PeopleEmptyState()
            } else {
                people.forEach { person ->
                    key(person.id) {
                        PersonRow(person = person, isCurrent = person.id == currentId, onIntent = onIntent)
                    }
                }
            }
        }
    }
}

/**
 * 单个人物行。
 * 置顶人物不加标记：首页没有可用的「置顶」文案资源，一个无标签的色点只会让人误读，而置顶者本就排在列表前部。
 */
@Composable
private fun PersonRow(person: PersonSummary, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(15.dp)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.SelectPerson(person.id)) },
        role = Role.Button,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.card)
            .border(1.dp, palette.line, shape)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Why: 头像槽写死 53×58 并显式裁圆角。AssetImage 解码完成前不产出任何布局节点，
            // 若把尺寸挂在它身上，解码前后行高会跳一下，所以尺寸由这个外层 Box 恒定持有。
            Box(
                modifier = Modifier
                    .size(53.dp, 58.dp)
                    .clip(RoundedCornerShape(12.dp))
            ) {
                AssetImage(
                    assetPath = AssetRegistry.roleAvatarPath(person.avatarIndex),
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = person.name,
                    style = HomeText.Small.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (person.bio.isNotBlank()) {
                    Text(text = person.bio, style = HomeText.Small, color = palette.textSecondary)
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    // Why: 只给非首个子项加间距：一个人物没有标签时只剩阶段胶囊，spacedBy 不会给它留悬空的外边距。
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.Start),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Why: 阶段胶囊不参与 weight，行宽再紧也保持完整；标签按剩余空间分宽（fill=false：够宽时贴内容，
                    // 不够时才收窄省略），于是长标签只会截断自己，不会把阶段或右侧的「当前」挤掉。
                    PersonChip(text = person.phase.wireValue, contentColor = palette.dark)
                    person.tags.take(2).forEach { tag ->
                        PersonChip(
                            text = tag,
                            contentColor = palette.textSecondary,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
            Spacer(Modifier.width(Spacing.sm))
            if (isCurrent) {
                Pill(text = stringResource(R.string.home7_people_current), tone = TagTone.ACTIVE)
            } else {
                ChevronGlyph()
            }
        }
    }
}

/** 空态只陈述现状：首页没有「去知识库」的意图可派发，这张卡不做可点。 */
@Composable
private fun PeopleEmptyState() {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .background(palette.soft)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.home7_people_empty),
            style = HomeText.PageTitle,
            color = palette.dark,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = stringResource(R.string.home7_people_empty_action),
            style = HomeText.Small,
            color = palette.textSecondary,
            textAlign = TextAlign.Center
        )
    }
}

/** 阶段与标签共用的小胶囊：9sp，比通用 [Pill] 低一档，避免和右侧「当前」抢注意力。 */
@Composable
private fun PersonChip(text: String, contentColor: Color, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = HomeText.Tiny,
        color = contentColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(LoveBrainTheme.colors.soft)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

/** 向右箭头：这一行可以切过去。当前人物在同一个位置换成「当前」胶囊，不再画箭头。 */
@Composable
private fun ChevronGlyph(modifier: Modifier = Modifier) {
    val color = LoveBrainTheme.colors.textSecondary
    Canvas(modifier.size(16.dp)) {
        val tailX = size.width * 0.32f
        val tip = Offset(size.width * 0.68f, size.height / 2f)
        drawLine(color, Offset(tailX, 2f), tip, strokeWidth = 1.8f, cap = StrokeCap.Round)
        drawLine(color, tip, Offset(tailX, size.height - 2f), strokeWidth = 1.8f, cap = StrokeCap.Round)
    }
}
