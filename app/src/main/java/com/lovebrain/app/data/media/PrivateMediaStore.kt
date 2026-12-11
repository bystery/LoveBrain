package com.lovebrain.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.room.withTransaction
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaFormat.AVATAR_LIMIT
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class PrivateMediaStore(
    context: Context,
    private val db: LoveBrainDatabase
) : PrivateMediaStorePort {
    private val resolver = context.contentResolver
    private val root = context.filesDir.canonicalFile

    override suspend fun saveAvatar(sourceUri: String): String {
        return importFile {
            val uri = Uri.parse(sourceUri)
            val mime = PrivateMediaFormat.avatarMime(resolver.getType(uri))
                ?: throw MediaImportException("请选择 JPG、PNG 或 WebP 图片。")
            val bytes = read(uri, AVATAR_LIMIT, "图片需小于 8 MB。")
            val bitmap = decodeAvatar(bytes) ?: throw MediaImportException("图片读取失败，请重试。")
            val usePng = mime == "image/png" || bitmap.hasAlpha()
            val key = PrivateMediaKey.avatar(if (usePng) "png" else "jpg")
            try {
                write(key, AVATAR_LIMIT) { stream ->
                    val format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (!bitmap.compress(format, 90, stream)) throw MediaImportException("图片压缩失败。")
                }
            } finally {
                bitmap.recycle()
            }
            key
        }
    }

    override fun openAvatar(key: String): InputStream? {
        if (!PrivateMediaKey.isAvatar(key)) return null
        val file = find(key) ?: return null
        return file.takeIf { it.length() <= AVATAR_LIMIT }?.inputStream()
    }

    internal fun openAttachment(key: String): InputStream? {
        require(PrivateMediaKey.isAvatar(key)) { "备份头像标识无效" }
        return find(key)?.inputStream()
    }

    internal fun stageAttachment(sourceKey: String, persist: (OutputStream) -> Unit): String {
        require(PrivateMediaKey.isAvatar(sourceKey)) { "备份头像标识无效" }
        val key = PrivateMediaKey.avatar(sourceKey.substringAfterLast('.'))
        write(key, AVATAR_LIMIT, persist)
        var verified = false
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            canonical(key).inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("备份包含损坏的头像")
            verified = true
        } finally {
            if (!verified) delete(canonical(key))
        }
        return key
    }

    override suspend fun discardUnreferenced(keys: Collection<String>) {
        val avatars = keys.filter(PrivateMediaKey::isAvatar).distinct()
        if (avatars.isEmpty()) return
        withContext(Dispatchers.IO) {
            db.withTransaction {
                val self = db.userProfileDao().getSelf()?.photoPath
                val keep = avatars.chunked(500).flatMap { db.personDao().referencedPhotoKeys(it) }.toSet() +
                    listOfNotNull(self)
                (avatars - keep).forEach { key ->
                    delete(canonical(key))
                    delete(child(root, key))
                }
            }
        }
    }

    private suspend fun importFile(import: suspend () -> String): String {
        var saved: String? = null
        try {
            return withContext(Dispatchers.IO) {
                import().also {
                    saved = it
                    currentCoroutineContext().ensureActive()
                }
            }
        } catch (e: CancellationException) {
            saved?.let {
                try {
                    delete(canonical(it))
                } catch (cleanup: IOException) {
                    e.addSuppressed(cleanup)
                }
            }
            throw e
        } catch (e: SecurityException) {
            throw MediaImportException("没有权限读取所选文件。", e)
        }
    }

    private fun read(uri: Uri, limit: Long, oversizeMessage: String): ByteArray {
        val bytes = resolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > limit) throw MediaImportException(oversizeMessage)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
            ?: throw MediaImportException("所选文件无法读取。")
        if (bytes.isEmpty()) throw MediaImportException("所选文件为空。")
        return bytes
    }

    private fun write(key: String, limit: Long, copy: (OutputStream) -> Unit) {
        val file = newFile(key)
        var completed = false
        try {
            file.outputStream().use(copy)
            if (file.length() !in 1..limit) throw MediaImportException("媒体转存后的大小超出限制。")
            completed = true
        } finally {
            if (!completed) delete(file)
        }
    }

    private fun find(key: String): File? =
        canonical(key).takeIf { it.isFile } ?: child(root, key).takeIf { it.isFile }

    private fun canonical(key: String): File = child(child(child(root, "media"), "avatars"), key)

    private fun newFile(key: String): File {
        val file = canonical(key)
        val directory = checkNotNull(file.parentFile)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("无法创建私密媒体目录")
        }
        if (!file.createNewFile()) throw IOException("私密媒体标识已存在")
        return file
    }

    private fun child(parent: File, name: String): File {
        val file = File(parent, name)
        if (file.canonicalFile != file) throw IOException("私密媒体路径无效")
        return file
    }

    private fun delete(file: File) {
        if (file.exists() && !file.delete()) throw IOException("无法移除未引用的私密媒体")
    }

    private companion object {
        const val AVATAR_MAX_EDGE = 1080

        fun decodeAvatar(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val edge = maxOf(bounds.outWidth, bounds.outHeight)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (edge / sample > AVATAR_MAX_EDGE * 2) sample *= 2
            val original = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val longEdge = maxOf(original.width, original.height)
            if (longEdge <= AVATAR_MAX_EDGE) return original
            return Bitmap.createScaledBitmap(
                original,
                (original.width * AVATAR_MAX_EDGE / longEdge).coerceAtLeast(1),
                (original.height * AVATAR_MAX_EDGE / longEdge).coerceAtLeast(1),
                true
            ).also { original.recycle() }
        }
    }
}
