package com.lovebrain.app.ui.profile

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.RoleAvatar
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
internal fun ProfileCoverHeader(
    profile: UserProfile,
    height: Dp,
    reveal: Float,
    expanded: Boolean,
    onToggle: () -> Unit,
    onEdit: () -> Unit
) {
    val palette = LoveBrainTheme.colors
    val description = if (expanded) "收起封面" else "展开封面"
    Box(
        Modifier.fillMaxWidth().height(height).clipToBounds().background(palette.wall)
            .clickable(onClickLabel = description, onClick = onToggle).testTag("profile_cover")
    ) {
        ProfilePortrait(profile.avatarIndex, profile.photoPath, Modifier.fillMaxSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.6f to Color.Transparent,
                    1f to palette.paper.copy(alpha = 1f - 0.84f * reveal)
                )
            )
        )
        TextButton(
            onClick = onEdit,
            modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.lg).clip(CircleShape)
                .background(palette.paper.copy(alpha = 0.88f))
        ) {
            Text("编辑资料", color = palette.dark, style = LoveBrainText.Subtitle)
        }
    }
}

@Composable
internal fun ProfilePortrait(avatarIndex: Int, photoPath: String?, modifier: Modifier) {
    val photo = rememberPrivateAvatar(photoPath)
    if (photo == null) {
        RoleAvatar(avatarIndex, modifier, ContentScale.Crop)
    } else {
        Image(photo, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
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
            val expanded = when {
                fraction == 0f -> false
                fraction == 1f -> true
                available.y > velocityThreshold -> true
                available.y < -velocityThreshold -> false
                else -> fraction >= 0.45f
            }
            val consumed = if (fraction > 0f) available.y else 0f
            settle(expanded)
            onExpanded(expanded)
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
