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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LbIcons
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
 * 顶部画报封面（原型 `.scene`）：底层主题房间图铺满，右侧叠当前人物立绘并左缘羽化；
 * 其上是「横向压暗 + 纵向融入 wall」的双层遮罩，封面文字各自带投影，可读性不依赖图片本身。
 * 封面文字一律是固定暖白 [Spec.COVER_INK]：`home-legacy-base.css` 末尾用 `!important` 把
 * `.brandname` / `.brandcap` / `.brandbtn` / `.issue-no` 统一钉成 `#fffaf6`，压在 B8 铺的左侧 `dark@94%` 压暗层上。
 *
 * 通顶：封面本体不吃顶部安全区（包 3 撤掉壳层 `statusBarsPadding()` 后画报自动延伸到屏幕顶），
 * 只有品牌栏与标题按 [homeTopInset] 让开状态栏。
 */
@Composable
internal fun CoverSection(state: HomeUiState, onIntent: (HomeIntent) -> Unit) {
    val palette = LoveBrainTheme.colors
    val topInset = homeTopInset()
    val roomArt = themeArtPath(state.themeId, ThemeArtSlot.ROOM)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Spec.COVER_HEIGHT + topInset)
    ) {
        AssetImage(
            assetPath = roomArt,
            modifier = Modifier
                .fillMaxSize()
                // 底部羽化：`mask-image:linear-gradient(to bottom,#000 73%,…,.12 96%,transparent 100%)`
                .feather {
                    Brush.verticalGradient(
                        0f to Color.Black,
                        0.73f to Color.Black,
                        0.79f to Color.Black.copy(alpha = 0.92f),
                        0.88f to Color.Black.copy(alpha = 0.52f),
                        0.96f to Color.Black.copy(alpha = 0.12f),
                        1f to Color.Transparent
                    )
                }
        )
        CoverPortrait(
            person = ResolveContext.person(state.knowledge, state.personId),
            roomArt = roomArt,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .fillMaxWidth(0.65f)
                // `mask-image:linear-gradient(90deg,transparent,#000 34%)`：左缘融进房间图
                .feather { Brush.horizontalGradient(0f to Color.Transparent, 0.34f to Color.Black) }
        )
        // 横向压暗（08-B）：dark 94% → 57%(35%) → 78% 处透明
        Box(Modifier.matchParentSize().background(Spec.coverSideShade(palette)))
        // 纵向融入（08-B 第二层）：底部 23% 由 wall 渐入，封面底缘与页面底色无缝衔接
        Box(Modifier.matchParentSize().background(Spec.coverFeather(palette)))
        CoverBrandRow(onIntent = onIntent, modifier = Modifier.padding(top = topInset))
        CoverHeadline(person = ResolveContext.person(state.knowledge, state.personId), onIntent = onIntent, modifier = Modifier.padding(top = topInset))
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

/**
 * 右侧人物层（原型 `.face` + `originalCoverPhoto`）：有当前人物叠其立绘/照片，没有则叠房间图。
 * Why 不复用 [HomePersonAvatar]：它只负责「人物 → 图」；这里要处理无人物的回退与整幅裁切，是封面的职责。
 */
@Composable
private fun CoverPortrait(person: PersonSummary?, roomArt: String, modifier: Modifier = Modifier) {
    val privatePhoto = person?.let { rememberPrivateAvatar(it.photoPath, maxEdge = 720) }
    val artPath = person?.let { AssetRegistry.roleAvatarPath(it.avatarIndex) } ?: roomArt
    // 原型 `object-position:center 28%`：立绘取偏上的构图，人脸不被裁掉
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
                alignment = alignment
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
        // `.phone .scene .brandname,.brandcap{color:#fffaf6!important;text-shadow:0 1px 4px #30233350}`
        Column {
            // 字标分两段（原型 `Love<i>Brain.</i>`：首词粗斜、`Brain.` 细正）。
            // Why 暂为字面量：资源表只有无分隔的紧凑名 `home7_brand`（"LoveBrain."），切不出这两段；
            // 分段资源需要动 `res/strings.xml`，不在首页重制包的写域内——待资源补齐后改为取资源。
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Love", style = HomeText.BrandName.copy(shadow = LoveBrainShadows.CoverText), color = Spec.COVER_INK, modifier = Modifier.offset(y = (-1).dp))
                Text("Brain.", style = HomeText.BrandNameLight.copy(shadow = LoveBrainShadows.CoverText), color = Spec.COVER_INK)
            }
            Spacer(Modifier.height(Spec.BRAND_CAPTION_TOP))
            Text(
                text = stringResource(R.string.home7_brand_caption),
                style = HomeText.BrandCaption.copy(shadow = LoveBrainShadows.CoverTextSoft),
                color = Spec.COVER_INK
            )
        }
        // `.phone .scene .brandbtn{color:#fff!important;background:rgba(48,30,43,.48)!important;border:1px solid #fff9!important;
        //  box-shadow:0 2px 6px #0002}`：圆形暗底、白边、纯白图标。
        IconButton(
            label = stringResource(R.string.home7_change_theme),
            onClick = { onIntent(HomeIntent.Open(HomePage.THEME)) },
            icon = LbIcons.Palette,
            iconSize = Spec.BRAND_ICON,
            size = Spec.BRAND_BUTTON_SIZE,
            containerColor = Spec.COVER_BUTTON_BG,
            borderColor = Color.White.copy(alpha = Spec.COVER_BUTTON_BORDER_ALPHA),
            iconTint = Color.White,
            elevation = Spec.COVER_BUTTON_ELEVATION,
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

/** 人物胶囊（原型 `.lb-name`）：29px 衬线人名 + 23dp 圆形描边下拉箭头；无人时显示占位文案，点击进切换人物页。 */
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
 * 期号是版面装饰字（杂志刊号），不是文案：卷号沿用原型 `Vol. 01`，月份取当前系统月份的英文缩写
 * （原型 `.issue-no` 是静态字面量 `DEC.`，指导书要求随日期变动）。固定英文 Locale——月份缩写是版面设计的一部分，
 * 不随系统语言切换，否则中文系统下会变成「十二月」。
 */
@Composable
private fun issueNo(): String {
    val month = remember { SimpleDateFormat("MMM", Locale.ENGLISH).format(Date()) }
    return "Vol. 01 / $month."
}
