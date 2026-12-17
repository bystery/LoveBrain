package com.lovebrain.app.domain.port

import java.io.IOException
import java.io.InputStream
import java.util.UUID

object PrivateMediaKey {
    const val AVATAR_PREFIX = "lb_avatar_"
    const val CHAT_PREFIX = "lb_chat_"

    private val suffix = Regex("[A-Za-z0-9_-]{1,120}\\.[a-z0-9]{1,5}")

    fun isAvatar(key: String): Boolean = key.startsWith(AVATAR_PREFIX) &&
        suffix.matches(key.removePrefix(AVATAR_PREFIX))

    fun isChatMedia(key: String): Boolean = key.startsWith(CHAT_PREFIX) &&
        suffix.matches(key.removePrefix(CHAT_PREFIX))

    fun isAnyMedia(key: String): Boolean = isAvatar(key) || isChatMedia(key)

    fun avatar(extension: String): String = "$AVATAR_PREFIX${UUID.randomUUID()}.$extension"

    fun chatMedia(extension: String = "jpg"): String = "$CHAT_PREFIX${UUID.randomUUID()}.$extension"
}

object PrivateMediaFormat {
    const val AVATAR_LIMIT = 8L * 1024 * 1024
    const val CHAT_IMAGE_LIMIT = 4L * 1024 * 1024

    private val canonicalMimes = mapOf(
        "image/jpeg" to "image/jpeg",
        "image/jpg" to "image/jpeg",
        "image/png" to "image/png",
        "image/webp" to "image/webp",
        "image/heic" to "image/heic",
        "image/heif" to "image/heif",
        "image/heic-sequence" to "image/heic",
        "image/heif-sequence" to "image/heif"
    )

    /**
     * 规范化已知静态图片 MIME；未知后缀或系统未返回 MIME（null、空串或星号通配）返回 null，
     * 由解码器最终判定。
     * 注：此处不能写字面的「斜杠+星号」——Kotlin 块注释可嵌套，那会在 KDoc 里再开一层。
     */
    fun avatarMime(value: String?): String? {
        val normalized = value?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return canonicalMimes[normalized]
    }

    /** 明确的非图片 MIME 直接拒绝；null、空串、octet-stream 及 image 通配交由 BitmapFactory 解码验证。 */
    fun isSupportedAvatarMime(value: String?): Boolean {
        val normalized = value?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return true
        if (normalized == "application/octet-stream" || normalized == "binary/octet-stream") return true
        return normalized.startsWith("image/")
    }

    fun isHeifMime(value: String?): Boolean = when (avatarMime(value)) {
        "image/heic", "image/heif" -> true
        else -> false
    }
}

class MediaImportException(message: String, cause: Throwable? = null) : IOException(message, cause)

interface PrivateMediaStorePort {
    suspend fun saveAvatar(sourceUri: String): String
    fun openAvatar(key: String): InputStream?
    suspend fun saveChatImageBytes(jpegOrPngBytes: ByteArray): String
    fun openChatMedia(key: String): InputStream?
    suspend fun readChatMediaBytes(key: String): ByteArray?
    suspend fun discardUnreferenced(keys: Collection<String>)
    suspend fun sweepOrphanAvatars(gracePeriodMs: Long = 5 * 60_000L): Int = 0
    suspend fun sweepOrphanChatMedia(gracePeriodMs: Long = 5 * 60_000L): Int = 0
}
