package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.AppDimens
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.feature.knowledge.CatalogKind

/** 未选时展牌副标题位的文案。 */
internal const val CATALOG_EMPTY_SUBTITLE = "未填写"

/** 未选时展牌主标题位的文案。 */
internal fun catalogEmptyLabel(kind: CatalogKind): String = when (kind) {
    CatalogKind.MBTI -> "MBTI"
    CatalogKind.ZODIAC -> "星座"
}

/** 展牌的点击标签，读屏念「选择MBTI」/「选择星座」。 */
internal fun catalogPickLabel(kind: CatalogKind): String = "选择${catalogEmptyLabel(kind)}"

/**
 * 一枚 MBTI / 星座展牌要画的字：主标题 + 副标题。
 *
 * 《我的》页与人物详情封面共用同一份规则：同一个落盘值在两页必须得到完全相同的两行文案。
 * 纯数据、不碰 Compose，JVM 单测直接覆盖。
 */
data class CatalogSymbolText(
    val title: String,
    val subtitle: String
) {
    companion object {
        /**
         * 落盘值 → 两行文案。
         *
         * 大小写与首尾空白一律不纠正：落盘值就是图鉴键，`"intj"`、`" INTJ "`、`"牡羊座"` 都不在目录里，
         * 按「未选」显示占位主标题 + [CATALOG_EMPTY_SUBTITLE]，与选择器的取值域一致；展示层不替用户猜一个类型。
         */
        fun of(kind: CatalogKind, value: String?): CatalogSymbolText {
            val entry = KnowledgeCatalog.find(kind, value)
            return if (entry == null) {
                CatalogSymbolText(catalogEmptyLabel(kind), CATALOG_EMPTY_SUBTITLE)
            } else {
                CatalogSymbolText(
                    title = entry.value,
                    // MBTI 的中文名在 title；星座的 title 与 value 同为星座名，取它会两行重复，所以取 note（象限）
                    subtitle = if (kind == CatalogKind.MBTI) entry.title else entry.note
                )
            }
        }
    }
}

/** 展牌的结构常量：两页一致，不进皮肤。 */
internal object CatalogSymbolLayout {
    val PLATE_RADIUS = 10.dp
    val PLATE_PADDING_H = 3.dp
    val PLATE_PADDING_V = 6.dp
    /** 主标题与副标题之间的间距（原稿 `.symbol{gap:1px}`）。 */
    val TEXT_GAP = 1.dp
    /** 图可缩到的最小高度：空间不足时先缩图，两行文字永不缩。 */
    val ART_MIN = 16.dp
    /** 未选时的占位图标占格子高度的比例：原《我的》页是 56dp 格子里画 34dp。 */
    const val ART_PLACEHOLDER_FRACTION = 34f / 56f
}

/**
 * 展牌在给定区域内给图分配的高度：图吃掉扣掉上下内边距与两行文字之后的剩余高度，最多 [artSize]。
 *
 * [maxHeight] 为 [Dp.Infinity]（调用方不限高，例如《我的》页的滚动容器）时直接取 [artSize]。
 * [textHeight] 是两行文字的高度，由调用方按当前字体缩放换算（见 [CatalogSymbol.textHeight]）：
 * 系统字体放大时文字块变高，图必须让位，否则会被挤出区域。
 *
 * 空间不足时图缩到 [CatalogSymbolLayout.ART_MIN] 为止——两行文字不缩，所以剩余高度连最小图都放不下时
 * 展牌会超出 [maxHeight]：这是调用方给的空间本身不够，交由布局暴露而不是把文字截掉。
 */
internal fun catalogArtHeight(artSize: Dp, maxHeight: Dp, textHeight: Dp): Dp {
    if (maxHeight == Dp.Infinity) return artSize
    val room = maxHeight - CatalogSymbolLayout.PLATE_PADDING_V * 2 - textHeight
    return room.coerceIn(CatalogSymbolLayout.ART_MIN, artSize)
}

/**
 * 两页必须完全一致、不允许各页自定的展牌规格：字阶、图的圆角与金边。
 * 皮肤只负责随页面主题变的颜色；这里改一处，两页同时生效。
 */
object CatalogSymbolSpec {
    /** 主标题：10sp / 650（原稿 `.symbol b{font-weight:650}`）。 */
    val VALUE_STYLE: TextStyle = TextStyle(
        fontFamily = LoveBrainType.BodySans,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight(650)
    )

    /** 副标题：9sp（原稿 `.symbol small{font-size:9px}`）。 */
    val SUBTITLE_STYLE: TextStyle = TextStyle(
        fontFamily = LoveBrainType.BodySans,
        fontSize = 9.sp,
        lineHeight = 11.sp
    )

    /** 展牌图圆角：`.lb-art{border-radius:22%}`。 */
    val ART_SHAPE: Shape = RoundedCornerShape(percent = 22)

    /** 展牌图细金边：`#d8b98be6`（09-lb-plan-a.css `.lb-art{border:1px solid #d8b98be6}`）。 */
    val ART_BORDER: Color = Color(0xE6D8B98B)

    /** 图鉴展牌图的统一缩放：等比缩放、不变形、不裁切（原稿 `object-fit:contain`）。 */
    val ART_CONTENT_SCALE: ContentScale = ContentScale.Fit
}


/**
 * 展牌皮肤：两页**只允许**在颜色上不同。结构、间距、字阶、图的圆角 / 金边 / 缩放全部由
 * [CatalogSymbol] 与 [CatalogSymbolSpec] 统一决定，页面无从自定。
 *
 * @property ink 主标题颜色。
 * @property subInk 副标题颜色。
 * @property plate 展牌底色，null 为无底。
 * @property plateBorder 展牌描边，null 为无边。
 */
data class CatalogSymbolSkin(
    val ink: Color,
    val subInk: Color,
    val plate: Color?,
    val plateBorder: Color?
)

/**
 * MBTI / 星座展牌的唯一 Compose 实现：图在上，下面两行——主标题（MBTI 码 / 星座名）与副标题（中文名 / 象限；未选为「未填写」）。
 *
 * 《我的》页与人物详情封面共用。两页的差异只能通过 [skin]（颜色）、[artSize]（图的期望高度，由版位决定）
 * 与 [modifier]（宽度、testTag 与可用高度约束）表达。
 *
 * 两行文字按真实字度量高、永不缩；图吃掉剩余高度，并在 [CatalogSymbolLayout.ART_MIN] 与 [artSize] 之间收缩——
 * 系统字体放大时文字块变高，图自动让位，展牌不会被挤出调用方给的区域。
 */
@Composable
fun CatalogSymbol(
    kind: CatalogKind,
    value: String?,
    skin: CatalogSymbolSkin,
    artSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val entry = KnowledgeCatalog.find(kind, value)
    val text = CatalogSymbolText.of(kind, value)
    val plateShape = RoundedCornerShape(CatalogSymbolLayout.PLATE_RADIUS)
    val textHeight = with(LocalDensity.current) {
        CatalogSymbolSpec.VALUE_STYLE.lineHeight.toDp() +
            CatalogSymbolLayout.TEXT_GAP +
            CatalogSymbolSpec.SUBTITLE_STYLE.lineHeight.toDp()
    }
    PressScaleBox(
        onClick = onClick,
        enabled = enabled,
        role = Role.Button,
        contentDescription = catalogPickLabel(kind),
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            // 48dp 触控热区是下限：内容不足时撑高展牌底
            .heightIn(min = AppDimens.TOUCH_TARGET_MIN_DP.dp)
            .clip(plateShape)
            .then(skin.plate?.let { Modifier.background(it) } ?: Modifier)
            .then(skin.plateBorder?.let { Modifier.border(1.dp, it, plateShape) } ?: Modifier)
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            // 图的格子：扣掉内边距与两行文字后的剩余高度，最多 [artSize]、最少 [ART_MIN]
            val artHeight = catalogArtHeight(artSize, maxHeight, textHeight)
            // 展牌内宽 = 可用宽 − 左右内边距；调用方给得再窄也不许出现负尺寸
            val artWidth = (maxWidth - CatalogSymbolLayout.PLATE_PADDING_H * 2).coerceAtLeast(0.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CatalogSymbolLayout.PLATE_PADDING_H,
                        vertical = CatalogSymbolLayout.PLATE_PADDING_V
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier.size(artWidth, artHeight),
                    contentAlignment = Alignment.Center
                ) {
                    if (entry == null) {
                        Icon(
                            imageVector = if (kind == CatalogKind.MBTI) LbIcons.BadgeBook else LbIcons.Sun,
                            contentDescription = null,
                            // 占位图标取格子高度的 34/56（原《我的》页是 56dp 格子里画 34dp）
                            modifier = Modifier.size(artHeight * CatalogSymbolLayout.ART_PLACEHOLDER_FRACTION),
                            tint = skin.ink.copy(alpha = 0.73f)
                        )
                    } else {
                        CatalogArt(entry.assetPath, artWidth, artHeight)
                    }
                }
                Text(
                    text = text.title,
                    style = CatalogSymbolSpec.VALUE_STYLE,
                    color = skin.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = CatalogSymbolLayout.TEXT_GAP)
                )
                Text(
                    text = text.subtitle,
                    style = CatalogSymbolSpec.SUBTITLE_STYLE,
                    color = skin.subInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

/**
 * 图片在「宽 [boxWidth] × 高 [boxHeight]」的格子里按真实宽高比 [aspect]（宽/高）适配后的框：
 * 等比缩放到恰好贴住格子的一对边，另一方向居中留白。返回 (宽, 高)。
 *
 * 图鉴图并非正方形——MBTI 是横图（约 1.05–1.16），星座是竖图（约 0.85）。格子固定、图片等比适配，
 * 圆角与描边贴着图片本身画，两枚图的高度才一致。
 *
 * 做主的那条边直接取格子尺寸，不由另一条边乘除回来：`(w ÷ a) × a` 不保证逐位回到 `w`，
 * 框就会差一个 ulp 而贴不齐格子边。
 */
internal fun catalogArtFrame(boxWidth: Dp, boxHeight: Dp, aspect: Float): Pair<Dp, Dp> {
    require(aspect > 0f) { "图片宽高比必须为正：$aspect" }
    return if (boxWidth / aspect < boxHeight) {
        // 格子太窄：图按宽度缩放，高度随之变小
        boxWidth to boxWidth / aspect
    } else {
        // 格子够宽（或正好）：图顶满高度
        boxHeight * aspect to boxHeight
    }
}

/**
 * 展牌图：图解码出来之前不画（与 [KnowledgeAssetImage] 一致，不占位）；解码后按真实宽高比适配进
 * 「宽 [boxWidth] × 高 [boxHeight]」的格子，圆角与描边贴着图片本身。
 *
 * 直接画 [KnowledgeImageState.Ready] 里的位图而不再套一层 [KnowledgeAssetImage]：这里要读位图的宽高来定框，
 * 套一层会让同一路径订阅两次解码状态。
 */
@Composable
private fun CatalogArt(assetPath: String, boxWidth: Dp, boxHeight: Dp) {
    val state = rememberKnowledgeImage(assetPath).value
    if (state !is KnowledgeImageState.Ready) return
    val (width, height) = catalogArtFrame(boxWidth, boxHeight, state.image.width.toFloat() / state.image.height)
    Image(
        bitmap = state.image,
        contentDescription = null,
        modifier = Modifier
            .size(width, height)
            .clip(CatalogSymbolSpec.ART_SHAPE)
            .border(1.dp, CatalogSymbolSpec.ART_BORDER, CatalogSymbolSpec.ART_SHAPE),
        contentScale = CatalogSymbolSpec.ART_CONTENT_SCALE
    )
}
