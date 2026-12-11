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

    private val avatarMimes = setOf("image/jpeg", "image/png", "image/webp")

    fun avatarMime(value: String?): String? =
        value?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it in avatarMimes }
}

class MediaImportException(message: String, cause: Throwable? = null) : IOException(message, cause)

interface PrivateMediaStorePort {
    suspend fun saveAvatar(sourceUri: String): String
    fun openAvatar(key: String): InputStream?
    suspend fun discardUnreferenced(keys: Collection<String>)
}
