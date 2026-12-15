package com.lovebrain.app.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.domain.usecase.ResolveContext
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.ui.home.HomeSpec as Spec
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
/**
 * 顶部画报封面：底层主题房间图铺满，右侧叠当前人物立绘并左缘羽化；
 * 其上是「横向压暗 + 纵向融入 wall」的双层遮罩，封面文字各自带投影，可读性不依赖图片本身。
 * 封面文字一律是固定暖白 [Spec.COVER_INK]，压在左侧深色压暗层上保证对比度。
 *
 * 封面本体不吃顶部安全区，只有品牌栏与标题按 [homeTopInset] 让开状态栏。
 */
@Composable
internal fun CoverSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit, height: Dp) {
    val palette = LoveBrainTheme.colors
    val topInset = homeTopInset()
    val roomArt = themeArtPath(state.themeId, ThemeArtSlot.ROOM)
    val person = ResolveContext.person(state.knowledge, state.personId)
    // 大屏上封面收成居中窄画报：只限封面本身，不拉伸高度；手机宽度小于上限时几何与守卫不变。
    // 主题钮、人物胶囊等热区都在这块容器里，随之整体居中，不会留在屏幕边缘。
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(
            modifier = Modifier
                .widthIn(max = Spec.COVER_MAX_WIDTH)
                .fillMaxWidth()
                .height(height)
        ) {
            // 封面底色：图片就绪前与立绘切换的间隙都由它垫着，取房间图的平均色调（wall 偏 dark），
            // 与下方压暗层、羽化层同源，不出现突兀的 wall 色空白
            Box(Modifier.matchParentSize().background(coverBackdrop(palette)))
            AssetImage(
                assetPath = roomArt,
                modifier = Modifier
                    .fillMaxSize()
                    // 底部羽化渐隐
                    .feather {
                        Brush.verticalGradient(
                            0f to Color.Black,
                            0.73f to Color.Black,
                            0.79f to Color.Black.copy(alpha = 0.92f),
                            0.88f to Color.Black.copy(alpha = 0.52f),
                            0.96f to Color.Black.copy(alpha = 0.12f),
                            1f to Color.Transparent
                        )
                    },
                retain = true
            )
            CoverPortrait(
                person = person,
                roomArt = roomArt,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(0.65f)
                    // 左缘羽化融进房间图
                    .feather { Brush.horizontalGradient(0f to Color.Transparent, 0.34f to Color.Black) }
            )
            // 横向压暗：dark 94% → 57%(35%) → 78% 处透明
            Box(Modifier.matchParentSize().background(Spec.coverSideShade(palette)))
            // 纵向融入：底部 23% 由 wall 渐入，封面底缘与页面底色无缝衔接
            Box(Modifier.matchParentSize().background(Spec.coverFeather(palette)))
            CoverBrandRow(onIntent = onIntent, modifier = Modifier.padding(top = topInset))
            CoverHeadline(person = person, onIntent = onIntent, modifier = Modifier.padding(top = topInset))
            Text(
                text = issueNo(),
                style = HomeText.IssueNo.copy(shadow = LoveBrainShadows.CoverTextSoft),
                color = Spec.COVER_INK,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = Spec.COVER_ISSUE_END, bottom = Spec.COVER_ISSUE_BOTTOM)
            )
        }
    }
}

/**
 * 封面底色：房间图与立绘就绪前的那几帧、以及切换人物时两张图交接的间隙，都由它垫着。
 * 取 `wall` 向 `dark` 压 35%——实测 5 张房间图的平均亮度都落在这个色调附近，
 * 图片淡入时是从一块同色底的「变清晰」而不是「从空白里冒出来」。
 */
private fun coverBackdrop(palette: LoveBrainPalette): Color = lerp(palette.wall, palette.dark, 0.35f)

/**
 * 右侧人物层：有当前人物叠其立绘/照片，没有则叠房间图。
 * Why 不复用 [HomePersonAvatar]：它只负责「人物 → 图」；这里要处理无人物的回退与整幅裁切，是封面的职责。
 *
 * 立绘（或无人物时的房间图）与房间底图一起划入首页驻留工作集：切走再切回首页时两张图都命中缓存，
 * 不会先露底色再淡入。
 */
@Composable
private fun CoverPortrait(person: PersonSummary?, roomArt: String, modifier: Modifier = Modifier) {
    val privatePhoto = person?.let { rememberPrivateAvatar(it.photoPath, maxEdge = 720) }
    val artPath = person?.let { AssetRegistry.roleAvatarPath(it.avatarIndex) } ?: roomArt
    // 立绘取偏上构图，避免人脸被裁切
    val alignment = if (person != null) Alignment.TopCenter else Alignment.Center
    Box(modifier) {
        if (privatePhoto != null) {
            Image(
                bitmap = privatePhoto,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = alignment
            )
        } else {
            AssetImage(
                assetPath = artPath,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = alignment,
                retain = true
            )
        }
    }
}

@Composable
private fun CoverBrandRow(onIntent: (HomeIntent) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spec.COVER_HORIZONTAL)
            .padding(top = Spec.COVER_BRAND_TOP),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
            // 字标分两段（首词粗斜、`Brain.` 细正），故拆成两颗资源。
            Row(verticalAlignment = Alignment.Bottom) {
                Text(stringResource(R.string.home7_brand_head), style = HomeText.BrandName.copy(shadow = LoveBrainShadows.CoverText), color = Spec.COVER_INK, modifier = Modifier.offset(y = (-1).dp))
                Text(stringResource(R.string.home7_brand_tail), style = HomeText.BrandNameLight.copy(shadow = LoveBrainShadows.CoverText), color = Spec.COVER_INK)
            }
            Spacer(Modifier.height(Spec.BRAND_CAPTION_TOP))
            Text(
                text = stringResource(R.string.home7_brand_caption),
                style = HomeText.BrandCaption.copy(shadow = LoveBrainShadows.CoverTextSoft),
                color = Spec.COVER_INK
            )
        }
        IconButton(
            label = stringResource(R.string.home7_change_theme),
            onClick = { onIntent(HomeIntent.Open(HomePage.THEME)) },
            icon = LbIcons.Palette,
            iconSize = Spec.BRAND_ICON,
            size = Spec.BRAND_BUTTON_SIZE,
            containerColor = LoveBrainTheme.colors.dark.copy(alpha = 0.48f),
            borderColor = Color.White.copy(alpha = Spec.COVER_BUTTON_BORDER_ALPHA),
            iconTint = Color.White,
            modifier = Modifier.testTag(HomeTags.THEME_BUTTON)
        )
    }
}

@Composable
private fun CoverHeadline(person: PersonSummary?, onIntent: (HomeIntent) -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = Spec.COVER_HORIZONTAL)
            .padding(top = Spec.COVER_HEADLINE_TOP)
    ) {
        Column(modifier = Modifier.fillMaxWidth(Spec.COVER_HEADLINE_MAX_WIDTH)) {
            PersonPill(person = person, onIntent = onIntent)
            Spacer(Modifier.height(9.dp))
            Text(
                text = stringResource(R.string.home7_cover_subtitle),
                style = HomeText.CoverSubtitle.copy(shadow = LoveBrainShadows.CoverTextSoft),
                color = Spec.COVER_INK
            )
        }
    }
}

/** 人物胶囊：29sp 衬线人名 + 23dp 圆形描边下拉箭头；无人时显示占位文案，点击进切换人物页。 */
@Composable
private fun PersonPill(person: PersonSummary?, onIntent: (HomeIntent) -> Unit) {
    val personLabel = person?.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.home7_no_person)
    PressScaleBox(
        onClick = { onIntent(HomeIntent.Open(HomePage.RECENT_PEOPLE)) },
        role = Role.Button,
        modifier = Modifier
            .testTag(HomeTags.PERSON_PILL)
            .semantics { contentDescription = personLabel }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = personLabel,
                style = HomeText.CoverTitle.copy(shadow = LoveBrainShadows.CoverText),
                color = Spec.COVER_INK,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = Spec.NAME_PILL_TEXT_MAX_WIDTH)
            )
            Spacer(Modifier.width(Spec.NAME_PILL_GAP))
            Box(
                modifier = Modifier
                    .size(Spec.NAME_PILL_CHEVRON_SIZE)
                    .border(1.dp, Color.White.copy(alpha = Spec.NAME_PILL_CHEVRON_BORDER_ALPHA), CircleShape)
                    .padding(5.dp),
                contentAlignment = Alignment.Center
            ) {
                HomeIcon(LbIcons.ChevronDown, tint = Color.White, modifier = Modifier.size(Spec.NAME_PILL_CHEVRON_INNER))
            }
        }
    }
}

/**
 * 期号是版面装饰字（杂志刊号），固定英文 Locale 保证月份缩写不随系统语言变成中文。
 */
@Composable
private fun issueNo(): String {
    val month = remember { SimpleDateFormat("MMM", Locale.ENGLISH).format(Date()) }
    return "Vol. 01 / $month."
}
