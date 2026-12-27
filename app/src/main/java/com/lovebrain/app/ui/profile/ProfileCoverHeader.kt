package com.lovebrain.app.ui.profile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.ui.knowledge.KnowledgeImageState
import com.lovebrain.app.ui.knowledge.rememberKnowledgeImage
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun ProfileWallpaper(portrait: ImageBitmap?, seam: Dp, coverHeight: Dp, topInset: Dp) {
    val dusk = LoveBrainTheme.colors.dusk
    Box(Modifier.fillMaxSize().drawWithCache {
        val seamY = seam.toPx()
        val crop = portrait?.takeIf { size.width > 0f }?.let {
            profileWallpaperCrop(IntSize(it.width, it.height), size.width, coverHeight.toPx())
        }
        val fadeEnd = minOf(seamY + 100.dp.toPx(), crop?.drawHeight ?: size.height)
        val fadeStart = minOf(seamY - 55.dp.toPx(), fadeEnd - 55.dp.toPx())
        val photoFade = Brush.verticalGradient(listOf(Color.Transparent, dusk), startY = fadeStart, endY = fadeEnd)
        val heroFade = Brush.verticalGradient(
            0f to Color.Transparent,
            29f / 188f to dusk.copy(alpha = 0.25f),
            58f / 188f to dusk.copy(alpha = 0.65f),
            120f / 188f to dusk.copy(alpha = 0.87f),
            1f to dusk,
            startY = seamY - 58.dp.toPx(),
            endY = seamY + 130.dp.toPx()
        )
        val topShade = if (topInset > 0.dp) {
            Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.48f), Color.Transparent),
                startY = topInset.toPx(), endY = topInset.toPx() + 95.dp.toPx()
            )
        } else {
            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent), endY = 95.dp.toPx())
        }
        onDrawBehind {
            drawRect(dusk)
            if (portrait != null && crop != null && fadeEnd > 0f) {
                drawImage(
                    portrait, srcOffset = crop.sourceOffset, srcSize = crop.sourceSize,
                    dstSize = crop.destinationSize
                )
                drawRect(photoFade)
                drawRect(heroFade)
                drawRect(topShade)
            }
        }
    })
}

internal data class ProfileWallpaperCrop(
    val sourceOffset: IntOffset,
    val sourceSize: IntSize,
    val destinationSize: IntSize,
    val drawHeight: Float
)

internal fun profileWallpaperCrop(image: IntSize, width: Float, seamY: Float): ProfileWallpaperCrop {
    val naturalHeight = width * image.height / image.width
    // 07-lb-profile-seam-B.css 在封面超出原图自然高度时仍要求顶居中、全出血的 cover。
    val drawHeight = maxOf(naturalHeight, seamY.coerceAtLeast(0f))
    val scale = maxOf(width / image.width, drawHeight / image.height)
    val sourceWidth = (width / scale).roundToInt().coerceIn(1, image.width)
    val sourceHeight = (drawHeight / scale).roundToInt().coerceIn(1, image.height)
    return ProfileWallpaperCrop(
        sourceOffset = IntOffset((image.width - sourceWidth) / 2, 0),
        sourceSize = IntSize(sourceWidth, sourceHeight),
        destinationSize = IntSize(width.roundToInt(), drawHeight.roundToInt()),
        drawHeight = drawHeight
    )
}

@Composable
internal fun ProfileEditPill(modifier: Modifier, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    ProfilePressButton(
        onClick = onClick,
        role = Role.Button,
        modifier = modifier
            .clip(CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.20f),
                        palette.dusk.copy(alpha = 0.44f)
                    )
                )
            )
            .border(1.dp, palette.accent.copy(alpha = 0.35f), CircleShape)
            .heightIn(min = 48.dp)
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(LbIcons.Edit, contentDescription = null, modifier = Modifier.size(13.dp), tint = Color.White)
            Text(
                "编辑资料",
                color = Color.White,
                style = LoveBrainType.Button.copy(fontSize = 11.sp, shadow = LoveBrainShadows.CoverTextSoft),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ProfilePortrait(avatarIndex: Int, photoPath: String?, modifier: Modifier) {
    rememberProfilePortrait(avatarIndex, photoPath)?.let {
        Image(it, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    }
}

@Composable
internal fun rememberProfilePortrait(avatarIndex: Int, photoPath: String?): ImageBitmap? {
    // 私有照片取不到（文件损坏 / key 非法 / 解码失败）时不能恒返回 null——否则壁纸、预览、上传格三处全空且无法自愈；
    // 与 PersonPortrait 的 image ?: RoleAvatar 同一口径，回落到第 avatarIndex 套资产立绘。
    val assetPath = AssetRegistry.roleAvatarPath(avatarIndex)
    val roleAvatar = key(assetPath) {
        (rememberKnowledgeImage(assetPath).value as? KnowledgeImageState.Ready)?.image
    }
    return rememberPrivateAvatar(photoPath) ?: roleAvatar
}

@Composable
internal fun rememberProfileCoverReveal(expanded: Boolean, onExpanded: (Boolean) -> Unit): ProfileCoverReveal {
    val onSetExpanded by rememberUpdatedState(onExpanded)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val reveal = remember(density, scope) {
        ProfileCoverReveal(expanded, with(density) { 148.dp.toPx() }, with(density) { 520.dp.toPx() }, scope) {
            onSetExpanded(it)
        }
    }
    LaunchedEffect(reveal, expanded) { reveal.sync(expanded) }
    return reveal
}

internal class ProfileCoverReveal(
    expanded: Boolean,
    private val travel: Float,
    private val velocityThreshold: Float,
    private val scope: CoroutineScope,
    private val onExpanded: (Boolean) -> Unit
) {
    var fraction by mutableFloatStateOf(if (expanded) 1f else 0f)
        private set
    private var target = expanded
    private var dragged = false
    private var animation: Job? = null

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.Drag || available.y >= 0f || fraction == 0f) return Offset.Zero
            return Offset(0f, drag(available.y))
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.Drag || available.y <= 0f || fraction == 1f) return Offset.Zero
            // 下拉只吃列表已经到顶后的剩余位移，避免从资料区返回顶部时提前展开封面。
            return Offset(0f, drag(available.y))
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragged) return Velocity.Zero
            dragged = false
            val shouldExpand = when {
                fraction == 0f -> false
                fraction == 1f -> true
                available.y > velocityThreshold -> true
                available.y < -velocityThreshold -> false
                else -> fraction >= 0.45f
            }
            val consumed = if (fraction > 0f) available.y else 0f
            settle(shouldExpand)
            onExpanded(shouldExpand)
            return Velocity(0f, consumed)
        }
    }

    fun sync(expanded: Boolean) {
        if (target != expanded) settle(expanded)
    }

    private fun drag(delta: Float): Float {
        animation?.cancel()
        dragged = true
        val previous = fraction
        fraction = (previous + delta / travel).coerceIn(0f, 1f)
        return (fraction - previous) * travel
    }

    private fun settle(expanded: Boolean) {
        target = expanded
        animation?.cancel()
        animation = scope.launch {
            animate(fraction, if (expanded) 1f else 0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) { value, _ ->
                fraction = value.coerceIn(0f, 1f)
            }
        }
    }
}
