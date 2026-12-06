package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.lovebrain.app.ui.media.rememberPrivateAvatar

/** 画人物立绘或自定义照片：[photoFileName] 非空且读得出来时用照片，否则用第 [avatarIndex] 套立绘。 */
@Composable
fun PersonPortrait(
    avatarIndex: Int,
    photoFileName: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxEdgePx: Int = 720
) {
    val image = rememberPrivateAvatar(photoFileName, maxEdgePx)
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        RoleAvatar(avatarIndex = avatarIndex, modifier = modifier, contentScale = contentScale)
    }
}
