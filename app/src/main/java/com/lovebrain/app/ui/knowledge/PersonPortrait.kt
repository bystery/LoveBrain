package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.lovebrain.app.ui.media.rememberPrivateAvatar

/**
 * 画人物立绘或自定义照片：[photoFileName] 非空且读得出来时用照片，否则用第 [avatarIndex] 套立绘。
 *
 * [alignment] 是裁切时的锚点（CSS `object-position`），默认居中；详情封面按原型取偏上 25%。
 * 它排在参数表末尾并带默认值，既有调用的位置与具名两种写法都不受影响。
 */
@Composable
fun PersonPortrait(
    avatarIndex: Int,
    photoFileName: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxEdgePx: Int = 720,
    alignment: Alignment = Alignment.Center
) {
    val image = rememberPrivateAvatar(photoFileName, maxEdgePx)
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = modifier, contentScale = contentScale, alignment = alignment)
    } else {
        RoleAvatar(avatarIndex = avatarIndex, modifier = modifier, contentScale = contentScale, alignment = alignment)
    }
}
