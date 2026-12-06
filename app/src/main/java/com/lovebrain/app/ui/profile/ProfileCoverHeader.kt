package com.lovebrain.app.ui.profile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainElevation
import com.lovebrain.app.core.designsystem.LoveBrainGlass
import com.lovebrain.app.core.designsystem.LoveBrainShadows
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.KnowledgeImageState
import com.lovebrain.app.ui.knowledge.rememberKnowledgeImage
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun ProfileWallpaper(profile: UserProfile, seam: Dp, fullCoverHeight: Dp, reveal: Float, topInset: Dp) {
    val dusk = LoveBrainTheme.colors.dusk
    val portrait = rememberProfilePortrait(profile.avatarIndex, profile.photoPath)
    Box(Modifier.fillMaxSize().drawWithCache {
        val seamY = seam.toPx()
        val artwork = portrait?.takeIf { size.width > 0f }?.let {
            val naturalHeight = size.width * it.height / it.width
            // 只有超过满展高度的照片需要缩小；普通立绘保持同一裁切基准。
            val height = naturalHeight - (naturalHeight - fullCoverHeight.toPx()).coerceAtLeast(0f) * reveal
            IntSize((size.width * height / naturalHeight).roundToInt(), height.roundToInt())
        }
        val fadeEnd = minOf(seamY + 100.dp.toPx(), artwork?.height?.toFloat() ?: size.height)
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
            if (portrait != null && artwork != null && artwork.width > 0 && fadeEnd > 0f) {
                drawImage(
                    portrait, dstOffset = IntOffset(((size.width - artwork.width) / 2).roundToInt(), 0),
                    dstSize = artwork
                )
                drawRect(photoFade)
                drawRect(heroFade)
                drawRect(topShade)
            }
        }
    })
}

@Composable
internal fun ProfileEditPill(modifier: Modifier, onClick: () -> Unit) {
    val palette = LoveBrainTheme.colors
    Row(
        modifier.shadow(LoveBrainElevation.FloatingButton, CircleShape)
            .clip(CircleShape)
            .background(Brush.verticalGradient(listOf(
                Color.White.copy(alpha = 0.20f),
                palette.dusk.copy(alpha = 0.44f)
            )))
            .border(1.dp, LoveBrainGlass.BorderGlass, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 35.dp).padding(horizontal = 13.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(LbIcons.Edit, contentDescription = null, modifier = Modifier.size(13.dp), tint = Color.White)
        Text(
            "编辑资料", color = Color.White,
            style = LoveBrainType.Button.copy(fontSize = 11.sp, shadow = LoveBrainShadows.CoverTextSoft)
        )
    }
}

@Composable
internal fun ProfilePortrait(avatarIndex: Int, photoPath: String?, modifier: Modifier) {
    rememberProfilePortrait(avatarIndex, photoPath)?.let {
        Image(it, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
    }
}

@Composable
private fun rememberProfilePortrait(avatarIndex: Int, photoPath: String?): ImageBitmap? {
    val photo = rememberPrivateAvatar(photoPath)
    if (photo != null) return photo
    val path = AssetRegistry.roleAvatarPath(avatarIndex)
    return key(path) {
        (rememberKnowledgeImage(path).value as? KnowledgeImageState.Ready)?.image
    }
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
