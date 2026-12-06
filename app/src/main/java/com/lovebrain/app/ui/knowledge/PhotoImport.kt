package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID

/** 本层写入的人物照片统一前缀（任务 E 的孤儿清理以此为识别依据）。 */
const val AVATAR_FILE_PREFIX: String = "lb_avatar_"

/** 每次选图唯一的扁平私有名：不复用会话名、不按人物 id。 */
fun newAvatarFileName(mime: String): String {
    val extension = when (mime) {
        "image/png" -> "png"
        "image/webp" -> "webp"
        else -> "jpg"
    }
    return "$AVATAR_FILE_PREFIX${UUID.randomUUID()}.$extension"
}

/** 照片降采样的目标最长边：封面最宽不过屏幕宽，1080 足够清晰且内存可控。 */
const val AVATAR_MAX_EDGE_PX: Int = 1080

/** 选图流程的失败原因；作为异常抛出，调用方转成面向用户的内联提示。 */
sealed class PhotoFailure(override val message: String) : Exception(message) {
    data object UnsupportedType : PhotoFailure("请选择 JPG、PNG 或 WebP 图片。")
    data object TooLarge : PhotoFailure("图片需小于 8 MB，请换一张或先压缩。")
    data object Unreadable : PhotoFailure("图片读取失败，请重试。")
}

/**
 * 把系统选择器返回的一张照片落成本应用的私有文件，返回相对文件名。
 *
 * Why 不直接把 SAF 的 Uri 存进 `photoPath`：相册 URI 的读取授权会随进程失效，
 * 而 `openFileOutput` 写出的私有文件是本应用独占且持久的。
 *
 * 流程：校验 MIME → 有界读入（挡住超大文件与无界读）→ 降采样解码 → 按来源格式压缩写出。
 * 任何一步失败都会把刚建的文件删掉，不留半成品。
 *
 * @throws CancellationException 协程被取消时原样抛出——调用方据此丢弃晚到的结果
 */
suspend fun importPickedPhoto(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime = acceptedPhotoMime(resolver.getType(uri)) ?: throw PhotoFailure.UnsupportedType
    val bytes = try {
        resolver.openInputStream(uri)?.use { readBounded(it, PHOTO_MAX_BYTES) }
    } catch (e: StreamTooLargeException) {
        throw PhotoFailure.TooLarge
    } ?: throw PhotoFailure.Unreadable
    val bitmap = decodePrivatePhoto(bytes, AVATAR_MAX_EDGE_PX) ?: throw PhotoFailure.Unreadable

    val name = newAvatarFileName(mime)
    val format = if (mime == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
    try {
        context.openFileOutput(name, Context.MODE_PRIVATE).use { stream ->
            if (!bitmap.compress(format, 90, stream)) throw PhotoFailure.Unreadable
        }
    } catch (e: CancellationException) {
        context.deleteFile(name)
        throw e
    } catch (e: IOException) {
        context.deleteFile(name)
        throw PhotoFailure.Unreadable
    }
    name
}

/**
 * 删除一个由本层写入的私有文件。
 *
 * 前缀校验是一道保险：调用方的台账只可能装本层写的文件，但删除是不可逆动作，
 * 宁可在这里多挡一次，也不让任何路径误删别人的文件。
 */
fun deleteOwnedPrivateFile(context: Context, fileName: String) {
    if (!fileName.startsWith(AVATAR_FILE_PREFIX) && !fileName.startsWith(SupplementAudioFiles.PREFIX)) {
        throw IllegalArgumentException("拒绝删除非本层写入的文件：$fileName")
    }
    context.deleteFile(fileName)
}
