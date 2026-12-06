package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** 私有照片的字节上限（与选图时的校验一致）。 */
const val PHOTO_MAX_BYTES: Long = 8L * 1024 * 1024

/** 允许的照片 MIME；表驱动，新增格式只加一行。 */
val ACCEPTED_PHOTO_MIME: Set<String> = setOf("image/png", "image/jpeg", "image/webp")

/** 把照片 MIME 归一（去掉 `;charset=…` 之类的参数并转小写）；不在白名单返回 null。 */
fun acceptedPhotoMime(mime: String?): String? =
    mime?.substringBefore(';')?.trim()?.lowercase()?.let { if (it in ACCEPTED_PHOTO_MIME) it else null }

/** 私有照片的缓存键：与 assets 路径共用一张缓存，但两种来源、不同目标尺寸的键绝不碰撞。 */
private fun photoCacheKey(fileName: String, maxEdgePx: Int): String = "private-photo:$maxEdgePx:$fileName"

/**
 * 把一张私有照片的字节解码并缩到不超过 [maxEdgePx]。
 *
 * 相册原图动辄 4000×3000，直接解码一张就是 48MB；卡片与封面最宽不过屏幕宽，
 * 按目标尺寸降采样后内存占用与展示质量都合理。`inSampleSize` 取 2 的整数次幂，是平台的标准做法。
 * 不是一张能解码的图时返回 null。
 */
fun decodePrivatePhoto(bytes: ByteArray, maxEdgePx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxEdgePx && bounds.outHeight / (sample * 2) >= maxEdgePx) {
        sample *= 2
    }
    return BitmapFactory.decodeByteArray(
        bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample }
    )
}

/**
 * 按相对文件名加载一张私有照片（经 `openFileInput`，不触碰 `java.io.File`）。
 *
 * 读不出来时返回 null 而不抛：照片文件可能已被系统清理或随旧版本卸载丢失，
 * 这时应当回落到默认立绘，而不是让整个人物卡片从列表里消失。
 * [StreamTooLargeException] 是 [IOException] 的子类，同样走这条回落——文件超过上限与文件不存在一样是数据问题。
 */
suspend fun loadPrivatePhoto(context: Context, fileName: String, maxEdgePx: Int): Bitmap? =
    withContext(Dispatchers.IO) {
        try {
            context.openFileInput(fileName).use { stream ->
                decodePrivatePhoto(readBounded(stream, PHOTO_MAX_BYTES), maxEdgePx)
            }
        } catch (e: IOException) {
            null
        }
    }

/**
 * 显示一张私有照片；读不出或还没读完时返回 [KnowledgeImageState.Loading]（调用方负责在底下垫默认立绘）。
 *
 * Why 不复用 [rememberKnowledgeImage]：那条通道读 assets，这条读应用私有目录，
 * 两者的键空间、异常语义都不同——资产读不出是程序错误应当崩，照片读不出是可恢复的数据丢失。
 */
@Composable
fun rememberPrivatePhoto(fileName: String, maxEdgePx: Int): State<KnowledgeImageState> {
    val context = LocalContext.current.applicationContext
    val dispatcher = LocalKnowledgeImageDispatcher.current
    val key = photoCacheKey(fileName, maxEdgePx)
    val cached = remember(key) { KnowledgeImageCache.get(key) }
    return produceState<KnowledgeImageState>(
        initialValue = cached?.let(KnowledgeImageState::Ready) ?: KnowledgeImageState.Loading,
        key1 = key
    ) {
        if (cached != null) return@produceState
        val bitmap = withContext(dispatcher) { loadPrivatePhoto(context, fileName, maxEdgePx) }
            ?: return@produceState
        val image = bitmap.asImageBitmap()
        KnowledgeImageCache.put(key, image)
        value = KnowledgeImageState.Ready(image)
    }
}

/** 画人物立绘或自定义照片：[photoFileName] 非空且读得出来时用照片，否则用第 [avatarIndex] 套立绘。 */
@Composable
fun PersonPortrait(
    avatarIndex: Int,
    photoFileName: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxEdgePx: Int = 720
) {
    val state = if (photoFileName.isNullOrBlank()) null else rememberPrivatePhoto(photoFileName, maxEdgePx).value
    val image = (state as? KnowledgeImageState.Ready)?.image
    if (image != null) {
        Image(bitmap = image, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        RoleAvatar(avatarIndex = avatarIndex, modifier = modifier, contentScale = contentScale)
    }
}
