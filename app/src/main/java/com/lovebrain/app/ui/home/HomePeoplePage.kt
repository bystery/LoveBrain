package com.lovebrain.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainHaptics
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.home.HomeSpec as Spec

/**
 * 切换人物页：一块 flush 面板，内含每个人物一行，行间 1dp 分割线。
 * 按知识库给定的顺序列出人物，点谁就把谁设为当前。
 * 「当前」与 [ResolveContext.person] 用同一套解析规则（最近选择 → 置顶 → 首位），保证首页实际在用的那个人在本页被标出来。
 */
@Composable
fun HomePeoplePage(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val currentId = ResolveContext.person(state.knowledge, state.personId)?.id
    val shape = RoundedCornerShape(Spec.CARD_INNER_RADIUS)
    HomeSubPage(
        title = stringResource(R.string.home7_page_people),
        backLabel = stringResource(R.string.home7_page_close),
        onBack = { onIntent(HomeIntent.Back) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(HomeTags.PEOPLE_LIST)
                .clip(shape)
                .background(palette.card)
                .border(1.dp, palette.line, shape)
        ) {
            val people = state.knowledge.people
            if (people.isEmpty()) {
                PeopleEmptyState(onIntent = onIntent)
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
 * 单个人物行：47×52 头像 + 姓名/简介/标签胶囊 + 右端「当前」或箭头。
 * 置顶人物不加标记：首页没有可用的「置顶」文案资源，一个无标签的色点只会让人误读，而置顶者本就排在列表前部。
 */
@Composable
private fun PersonRow(person: PersonSummary, isCurrent: Boolean, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val haptics = LocalHapticFeedback.current
    val faceShape = RoundedCornerShape(Spec.PERSON_FACE_RADIUS)
    PressScaleBox(
        onClick = {
            if (!isCurrent) LoveBrainHaptics.threshold(haptics)
            onIntent(HomeIntent.SelectPerson(person.id))
        },
        role = Role.Button,
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                drawLine(palette.line.copy(alpha = 0.31f), Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spec.ROW_PADDING_H, vertical = Spec.ROW_FLUSH_PADDING_V),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomePersonAvatar(
                person = person,
                modifier = Modifier
                    .size(Spec.PERSON_FACE_WIDTH, Spec.PERSON_FACE_HEIGHT)
                    .clip(faceShape)
                    .border(1.dp, LoveBrainGlass.BorderGlass, faceShape)
            )
            Spacer(Modifier.width(Spec.PERSON_FACE_GAP))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = person.name,
                    style = HomeText.PageTitle.copy(fontSize = 18.sp, lineHeight = 24.sp),
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (person.bio.isNotBlank()) {
                    Text(
                        text = person.bio,
                        style = HomeText.Small,
                        color = Spec.subText(palette),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.Start),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Why 阶段胶囊不参与 weight，行宽再紧也保持完整；标签按剩余空间分宽（fill=false：够宽时贴内容，
                    // 不够时才收窄省略），于是长标签只会截断自己，不会把阶段或右侧的「当前」挤掉。
                    Pill(text = person.phase.wireValue, tone = TagTone.NEUTRAL)
                    person.tags.take(2).forEach { tag ->
                        Pill(text = tag, tone = TagTone.NEUTRAL, modifier = Modifier.weight(1f, fill = false))
                    }
                }
            }
            Spacer(Modifier.width(Spec.ROW_TRAILING_GAP))
            if (isCurrent) {
                Pill(text = stringResource(R.string.home7_people_current), tone = TagTone.ACTIVE)
            } else {
                // 这一行可以切过去；当前人物在同一个位置换成「当前」胶囊，不再画箭头
                HomeIcon(LbIcons.ChevronRight, tint = palette.action, modifier = Modifier.size(Spec.ROW_ARROW))
            }
        }
    }
}

/** 空态给出一条可点的引导：没有人可切时，把用户直接送到知识库去添加第一位人物。 */
@Composable
private fun PeopleEmptyState(onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp, 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        IconBox(LbIcons.Person, modifier = Modifier.size(44.dp))
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.home7_people_empty), style = HomeText.SectionTitle, color = palette.dark, textAlign = TextAlign.Center)
        Spacer(Modifier.height(7.dp))
        PressScaleBox(
            onClick = { onIntent(HomeIntent.NavigateToKnowledgeList) },
            role = Role.Button,
            modifier = Modifier.testTag(HomeTags.PEOPLE_EMPTY_ACTION)
        ) {
            Text(
                stringResource(R.string.home7_people_empty_action),
                style = HomeText.Small,
                color = palette.action,
                textAlign = TextAlign.Center
            )
        }
    }
}
