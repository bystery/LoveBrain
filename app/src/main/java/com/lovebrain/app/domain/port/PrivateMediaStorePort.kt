package com.lovebrain.app.domain.port

import java.io.IOException
import java.io.InputStream
import java.util.UUID

object PrivateMediaKey {
    const val AVATAR_PREFIX = "lb_avatar_"

    private val suffix = Regex("[A-Za-z0-9_-]{1,120}\\.[a-z0-9]{1,5}")

    fun isAvatar(key: String): Boolean = key.startsWith(AVATAR_PREFIX) &&
        suffix.matches(key.removePrefix(AVATAR_PREFIX))

    fun avatar(extension: String): String = "$AVATAR_PREFIX${UUID.randomUUID()}.$extension"
}

object PrivateMediaFormat {
    const val AVATAR_LIMIT = 8L * 1024 * 1024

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

    /** 规范化已知静态图片 MIME；未知后缀或系统未返回 MIME（null/空/*）返回 null，由解码器最终判定。 */
    fun avatarMime(value: String?): String? {
        val normalized = value?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return canonicalMimes[normalized]
    }

    /** 明确的非图片 MIME 直接拒绝；null/空/octet-stream 及 image/* 交由 BitmapFactory 解码验证。 */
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
    suspend fun discardUnreferenced(keys: Collection<String>)
}
