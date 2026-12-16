package com.lovebrain.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaFormat.AVATAR_LIMIT
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.util.L
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
            val rawMime = resolver.getType(uri)
            if (!PrivateMediaFormat.isSupportedAvatarMime(rawMime)) {
                throw MediaImportException("请选择 JPG、PNG、WebP 或 HEIC 图片。")
            }
            val mime = PrivateMediaFormat.avatarMime(rawMime)
            resolver.openInputStream(uri)?.use { input ->
                // decodeAvatar 已按 EXIF 方向校正并下采样，这里拿到的就是最终朝向
                val oriented = decodeAvatar(input, rawMime)
                    ?: throw MediaImportException("图片读取失败，请重试。")
                val usePng = mime == "image/png" || oriented.hasAlpha()
                val key = PrivateMediaKey.avatar(if (usePng) "png" else "jpg")
                try {
                    write(key, AVATAR_LIMIT) { stream ->
                        val format = if (usePng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                        if (!oriented.compress(format, 90, stream)) throw MediaImportException("图片压缩失败。")
                    }
                } finally {
                    oriented.recycle()
                }
                key
            } ?: throw MediaImportException("所选文件无法读取。")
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
            deleteUnreferencedKeys(avatars)
        }
    }

    override suspend fun sweepOrphanAvatars(gracePeriodMs: Long): Int = withContext(Dispatchers.IO) {
        val dir = child(child(root, "media"), "avatars")
        if (!dir.isDirectory) return@withContext 0
        val cutoff = System.currentTimeMillis() - gracePeriodMs.coerceAtLeast(0L)
        val candidates = dir.listFiles()
            ?.filter { it.isFile && PrivateMediaKey.isAvatar(it.name) && it.lastModified() <= cutoff }
            ?.map { it.name }
            .orEmpty()
        if (candidates.isEmpty()) return@withContext 0
        val deleted = deleteUnreferencedKeys(candidates)
        if (deleted > 0) L.w("swept $deleted orphan avatar(s)")
        deleted
    }

    private suspend fun deleteUnreferencedKeys(avatars: List<String>): Int = db.withTransaction {
        val self = db.userProfileDao().getSelf()?.photoPath
        val keep = avatars.chunked(500).flatMap { db.personDao().referencedPhotoKeys(it) }.toSet() +
            listOfNotNull(self)
        val orphans = avatars - keep
        orphans.forEach { key ->
            delete(canonical(key))
            delete(child(root, key))
        }
        orphans.size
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

    internal companion object {
        const val AVATAR_MAX_EDGE = 1080
        private const val EXIF_HEADER_BYTES = 64 * 1024
        private val HEIF_STILL_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis")

        internal class DecodedAvatar(
            val bitmap: Bitmap,
            val rotationDegrees: Int
        )

        /**
         * 下采样解码：先探测尺寸再按 2 的幂降采样，长边压到 [AVATAR_MAX_EDGE] 内；
         * 同时截取前 64KB 头部用于 JPEG/HEIF 的 EXIF 方向校正。
         *
         * 尺寸探测与真解码都要读完整图像数据，而 [InputStream] 只能消费一次——
         * 所以这里把源读成字节数组供两次解码复用。头像源上限就是 [AVATAR_LIMIT]（8MB），
         * 这块内存本来就要在压缩落盘时过一遍，不会引入新的内存峰值。
         */
        fun decodeAvatar(input: InputStream, rawMime: String?): Bitmap? {
            val decoded = decodeOrientedAvatar(input, rawMime) ?: return null
            if (decoded.rotationDegrees == 0) return decoded.bitmap
            val oriented = orientAvatar(decoded.bitmap, decoded.rotationDegrees)
            if (oriented !== decoded.bitmap) decoded.bitmap.recycle()
            return oriented
        }

        internal fun decodeOrientedAvatar(input: InputStream, rawMime: String?): DecodedAvatar? {
            val bytes = input.use { it.readBytes() }
            if (bytes.isEmpty()) return null
            val headerSize = minOf(bytes.size, EXIF_HEADER_BYTES)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val edge = maxOf(bounds.outWidth, bounds.outHeight)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (edge / sample > AVATAR_MAX_EDGE * 2) sample *= 2
            val original = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            val scaled = scaleToMaxEdge(original)
            val rotation = readOrientationDegrees(bytes, headerSize, rawMime, bounds.outWidth, bounds.outHeight)
            return DecodedAvatar(scaled, rotation)
        }

        private fun scaleToMaxEdge(original: Bitmap): Bitmap {
            val longEdge = maxOf(original.width, original.height)
            if (longEdge <= AVATAR_MAX_EDGE) return original
            val targetWidth = (original.width.toLong() * AVATAR_MAX_EDGE / longEdge).toInt().coerceAtLeast(1)
            val targetHeight = (original.height.toLong() * AVATAR_MAX_EDGE / longEdge).toInt().coerceAtLeast(1)
            return Bitmap.createScaledBitmap(original, targetWidth, targetHeight, true).also { original.recycle() }
        }

        private fun orientAvatar(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
            val normalized = ((rotationDegrees % 360) + 360) % 360
            if (normalized == 0) return bitmap
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
                if (it !== bitmap) bitmap.recycle()
            }
        }

        private fun readOrientationDegrees(
            header: ByteArray,
            headerSize: Int,
            rawMime: String?,
            width: Int,
            height: Int
        ): Int {
            val isHeif = PrivateMediaFormat.isHeifMime(rawMime) || hasHeifBrand(header, headerSize)
            val isJpeg = headerSize >= 2 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte()
            if (!isHeif && !isJpeg) return 0
            val fallback = if (isHeif && height > width) 90 else 0
            return try {
                val exif = ExifInterface(ByteArrayInputStream(header, 0, headerSize))
                val orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    ExifInterface.ORIENTATION_NORMAL -> 0
                    else -> fallback
                }
            } catch (_: Throwable) {
                fallback
            }
        }

        private fun hasHeifBrand(header: ByteArray, size: Int): Boolean {
            if (size < 12) return false
            val isFtyp = header[4] == 'f'.code.toByte() &&
                header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() &&
                header[7] == 'p'.code.toByte()
            if (!isFtyp) return false
            val major = String(header, 8, 4, Charsets.US_ASCII)
            if (major in HEIF_STILL_BRANDS) return true
            val boxSize = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int
            var offset = 16
            while (offset + 4 <= size && (boxSize <= 0 || offset < boxSize)) {
                val brand = String(header, offset, 4, Charsets.US_ASCII)
                if (brand in HEIF_STILL_BRANDS) return true
                offset += 4
            }
            return false
        }
    }
}
