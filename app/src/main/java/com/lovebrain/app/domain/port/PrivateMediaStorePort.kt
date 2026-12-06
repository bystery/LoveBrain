package com.lovebrain.app.domain.port

import java.io.Closeable
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.util.UUID

object PrivateMediaKey {
    const val AVATAR_PREFIX = "lb_avatar_"
    const val AUDIO_PREFIX = "lb_audio_"

    private val suffix = Regex("[A-Za-z0-9_-]{1,120}\\.[a-z0-9]{1,5}")

    fun isAvatar(key: String): Boolean = key.startsWith(AVATAR_PREFIX) &&
        suffix.matches(key.removePrefix(AVATAR_PREFIX))

    fun isAudio(key: String): Boolean = key.startsWith(AUDIO_PREFIX) &&
        suffix.matches(key.removePrefix(AUDIO_PREFIX))

    fun avatar(extension: String): String = "$AVATAR_PREFIX${UUID.randomUUID()}.$extension"

    fun audio(extension: String): String = "$AUDIO_PREFIX${UUID.randomUUID()}.$extension"
}

data class ImportedAudio(val key: String, val mime: String)

object PrivateMediaFormat {
    const val AUDIO_LIMIT = 2_900_000L
    const val AVATAR_LIMIT = 8L * 1024 * 1024

    private val avatarMimes = setOf("image/jpeg", "image/png", "image/webp")
    private val audioExtensions = mapOf(
        "audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/x-m4a" to "m4a",
        "audio/aac" to "aac", "audio/wav" to "wav", "audio/x-wav" to "wav",
        "audio/webm" to "webm", "audio/ogg" to "ogg", "audio/3gpp" to "3gpp"
    )

    fun avatarMime(value: String?): String? = normalize(value)?.takeIf { it in avatarMimes }

    fun audioMime(value: String?): String? = normalize(value)?.takeIf { it in audioExtensions }

    fun audioExtension(value: String?): String? = audioExtensions[normalize(value)]

    private fun normalize(value: String?): String? = value?.substringBefore(';')?.trim()?.lowercase()
}

class MediaImportException(message: String, cause: Throwable? = null) : IOException(message, cause)

interface MediaFileHandle : Closeable {
    val descriptor: FileDescriptor
}

interface PrivateMediaStorePort {
    suspend fun saveAvatar(sourceUri: String): String
    suspend fun saveAudio(sourceUri: String): ImportedAudio
    fun openAvatar(key: String): InputStream?
    fun openAudio(key: String): MediaFileHandle?
    fun createRecording(key: String): MediaFileHandle
    fun discardRecording(key: String)
    suspend fun discardUnreferenced(keys: Collection<String>)
}
