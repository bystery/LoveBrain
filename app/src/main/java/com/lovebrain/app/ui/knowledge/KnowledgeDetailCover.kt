package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.PersonPalette
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.feature.knowledge.CatalogKind
import com.lovebrain.app.model.PersonSummary

/** 沉浸封面：立绘或照片铺底 + 渐变 + 阶段胶囊 + 姓名与摘要 + 能量环 + 双展牌。 */
@Composable
internal fun DetailCover(
    summary: PersonSummary?,
    trait: String?,
    ratio: Int?,
    callbacks: DetailCallbacks
) {
    val tone: PersonPalette = LoveBrainDesignTokens.personPalette(summary?.paletteIndex ?: 0)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .background(tone.bg)
            .testTag(KnowledgeTags.COVER)
    ) {
        if (summary != null) {
            PersonPortrait(
                avatarIndex = summary.avatarIndex,
                photoFileName = summary.photoPath,
                modifier = Modifier.fillMaxSize(),
                maxEdgePx = 1080
            )
        }
        // 自下而上的暗渐变，保证白字在任何立绘上都可读
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.18f),
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f)
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(label = "返回知识库", onClick = callbacks.onBack) { BackGlyph(color = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("人物志", style = KnowledgeText.Small, color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.weight(1f))
            IconButton(label = "人物管理", onClick = callbacks.onManage) { MoreGlyph() }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        summary?.name ?: "人物详情",
                        style = KnowledgeText.HeroName,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        trait?.takeIf { it.isNotBlank() } ?: "慢慢认识 TA",
                        style = KnowledgeText.Caption,
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                // ratio 为 null 时环内自己显「待积累」，页面层不重复判断
                EnergyRing(ratio = ratio, tint = tone.light)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        summary?.phase?.wireValue ?: "待了解",
                        style = KnowledgeText.Caption,
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color.White.copy(alpha = 0.2f))
                            .padding(horizontal = Spacing.md, vertical = Spacing.xs)
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    // scores 为 null 时雷达自己显「待分析」，不用 0 假装有值
                    RadarChart(
                        scores = summary?.scores,
                        tint = tone.light,
                        modifier = Modifier.size(116.dp),
                        showLabels = true,
                        labelColor = Color.White
                    )
                }
                AssetBadge(kindText = "MBTI", value = summary?.mbti, detailText = summary?.mbti?.let { KnowledgeCatalog.find(CatalogKind.MBTI, it)?.title }, onClick = callbacks.onPickMbti, tag = KnowledgeTags.MBTI_BADGE)
                AssetBadge(kindText = "星座", value = summary?.zodiac, detailText = summary?.zodiac?.let { KnowledgeCatalog.find(CatalogKind.ZODIAC, it)?.note }, onClick = callbacks.onPickZodiac, tag = KnowledgeTags.ZODIAC_BADGE)
            }
        }
    }
}

/** MBTI / 星座展牌：图 + 值 + 一行小注，点击打开图鉴选择器。 */
@Composable
private fun AssetBadge(kindText: String, value: String?, detailText: String?, onClick: () -> Unit, tag: String) {
    PressScaleBox(
        onClick = onClick,
        modifier = Modifier
            .width(96.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(Spacing.sm)
            .testTag(tag)
            .semantics { contentDescription = "选择$kindText" }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val entry = if (value == null) null else KnowledgeCatalog.entries(
                if (kindText == "MBTI") CatalogKind.MBTI else CatalogKind.ZODIAC
            ).firstOrNull { it.value == value }
            if (entry != null) {
                KnowledgeAssetImage(assetPath = entry.assetPath, modifier = Modifier.size(44.dp))
            }
            Text(value ?: kindText, style = KnowledgeText.CardTitle, color = Color.White, maxLines = 1)
            Text(detailText ?: "待填写", style = KnowledgeText.Tiny, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 右上角「⋯」字形。 */
@Composable
private fun MoreGlyph() {
    Canvas(Modifier.size(16.dp)) {
        val c = Color.White
        listOf(0.2f, 0.5f, 0.8f).forEach { fraction ->
            drawCircle(c, radius = 1.6f, center = Offset(size.width * fraction, size.height / 2f))
        }
    }
}
