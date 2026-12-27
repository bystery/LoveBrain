package com.lovebrain.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.backup.StreamTooLargeException
import com.lovebrain.app.domain.backup.readBounded
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaFormat.AVATAR_LIMIT
import com.lovebrain.app.domain.port.PrivateMediaFormat.CHAT_IMAGE_LIMIT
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

    override suspend fun saveChatImageBytes(jpegOrPngBytes: ByteArray): String {
        if (jpegOrPngBytes.isEmpty()) throw MediaImportException("图片数据为空，无法保存。")
        if (jpegOrPngBytes.size > CHAT_IMAGE_LIMIT) {
            throw MediaImportException("图片超过 4MB 大小限制，无法保存。")
        }
        return importFile {
            writeCompressedChatImage(jpegOrPngBytes, AndroidChatImageCodec)
        }
    }

    internal fun saveChatImageBytesWithCodec(
        jpegOrPngBytes: ByteArray,
        codec: ChatImageCodec = AndroidChatImageCodec
    ): String {
        if (jpegOrPngBytes.isEmpty()) throw MediaImportException("图片数据为空，无法保存。")
        if (jpegOrPngBytes.size > CHAT_IMAGE_LIMIT) {
            throw MediaImportException("图片超过 4MB 大小限制，无法保存。")
        }
        return writeCompressedChatImage(jpegOrPngBytes, codec)
    }

    private fun writeCompressedChatImage(
        jpegOrPngBytes: ByteArray,
        codec: ChatImageCodec
    ): String {
        val compressed = compressChatImage(jpegOrPngBytes, codec)
        val key = PrivateMediaKey.chatMedia("jpg")
        write(key, CHAT_IMAGE_LIMIT) { stream ->
            stream.write(compressed)
        }
        return key
    }

    override fun openAvatar(key: String): InputStream? {
        if (!PrivateMediaKey.isAvatar(key)) return null
        val file = find(key) ?: return null
        return file.takeIf { it.length() <= AVATAR_LIMIT }?.inputStream()
    }

    override fun openChatMedia(key: String): InputStream? {
        if (!PrivateMediaKey.isChatMedia(key)) return null
        val file = find(key) ?: return null
        return file.takeIf { it.length() <= CHAT_IMAGE_LIMIT }?.inputStream()
    }

    override suspend fun readChatMediaBytes(key: String): ByteArray? = withContext(Dispatchers.IO) {
        if (!PrivateMediaKey.isChatMedia(key)) return@withContext null
        val file = find(key) ?: return@withContext null
        if (!file.isFile) return@withContext null
        val initialLength = file.length()
        if (initialLength > CHAT_IMAGE_LIMIT) {
            L.w("chat media exceeds size limit: $initialLength bytes")
            return@withContext null
        }
        try {
            currentCoroutineContext().ensureActive()
            file.inputStream().use { input ->
                val initialCapacity = if (initialLength in 1..CHAT_IMAGE_LIMIT) {
                    initialLength.toInt()
                } else {
                    DEFAULT_BUFFER_SIZE
                }
                val out = ByteArrayOutputStream(initialCapacity)
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > CHAT_IMAGE_LIMIT) {
                        L.w("chat media exceeded size limit while reading")
                        return@withContext null
                    }
                    out.write(buffer, 0, read)
                }
                if (total == 0L) null else out.toByteArray()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            L.w("failed to read chat media bytes: ${e.javaClass.simpleName}")
            null
        }
    }

    internal fun openAttachment(key: String): InputStream? {
        require(PrivateMediaKey.isAnyMedia(key)) { "备份媒体标识无效" }
        val file = find(key) ?: return null
        return file.takeIf { it.length() <= limitFor(key) }?.inputStream()
    }

    internal fun stageAttachment(sourceKey: String, persist: (OutputStream) -> Unit): String {
        require(PrivateMediaKey.isAnyMedia(sourceKey)) { "备份媒体标识无效" }
        val ext = sourceKey.substringAfterLast('.')
        val isChat = PrivateMediaKey.isChatMedia(sourceKey)
        val key = if (isChat) PrivateMediaKey.chatMedia(ext) else PrivateMediaKey.avatar(ext)
        write(key, limitFor(key), persist)
        var verified = false
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            canonical(key).inputStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("备份包含损坏的媒体附件")
            verified = true
        } finally {
            if (!verified) delete(canonical(key))
        }
        return key
    }

    override suspend fun discardUnreferenced(keys: Collection<String>) {
        val mediaKeys = keys.filter(PrivateMediaKey::isAnyMedia).distinct()
        if (mediaKeys.isEmpty()) return
        withContext(Dispatchers.IO) {
            deleteUnreferenced(mediaKeys)
        }
    }

    override suspend fun sweepOrphanAvatars(gracePeriodMs: Long): Int = withContext(Dispatchers.IO) {
        val dir = child(child(root, "media"), AVATAR_DIR)
        val cutoff = System.currentTimeMillis() - gracePeriodMs.coerceAtLeast(0L)
        val candidates = orphanCandidates(dir, cutoff, PrivateMediaKey::isAvatar)
        if (candidates.isEmpty()) return@withContext 0
        val deleted = deleteUnreferenced(candidates)
        if (deleted > 0) L.w("swept $deleted orphan avatar(s)")
        deleted
    }

    override suspend fun sweepOrphanChatMedia(gracePeriodMs: Long): Int = withContext(Dispatchers.IO) {
        val dir = child(child(root, "media"), CHAT_DIR)
        val cutoff = System.currentTimeMillis() - gracePeriodMs.coerceAtLeast(0L)
        val candidates = orphanCandidates(dir, cutoff, PrivateMediaKey::isChatMedia)
        if (candidates.isEmpty()) return@withContext 0
        val deleted = deleteUnreferenced(candidates)
        if (deleted > 0) L.w("swept $deleted orphan chat media file(s)")
        deleted
    }

    private fun orphanCandidates(
        canonicalDir: File,
        cutoffMs: Long,
        matchesKey: (String) -> Boolean
    ): List<String> = buildSet {
        // 同时扫描新目录 media/<subDir> 与旧根目录 filesDir，保证旧路径删除失败后重启仍可重试回收
        listOf(canonicalDir, root).forEach { dir ->
            if (!dir.isDirectory) return@forEach
            dir.listFiles()
                ?.filter { it.isFile && matchesKey(it.name) && it.lastModified() <= cutoffMs }
                ?.forEach { add(it.name) }
        }
    }.toList()

    private suspend fun deleteUnreferenced(keys: List<String>): Int = db.withTransaction {
        val avatars = keys.filter(PrivateMediaKey::isAvatar)
        val chats = keys.filter(PrivateMediaKey::isChatMedia)
        val keep = buildSet {
            if (avatars.isNotEmpty()) {
                addAll(avatars.chunked(QUERY_CHUNK_SIZE).flatMap { db.personDao().referencedPhotoKeys(it) })
                db.userProfileDao().getSelf()?.photoPath?.let(::add)
            }
            if (chats.isNotEmpty()) {
                addAll(chats.chunked(QUERY_CHUNK_SIZE).flatMap { db.chatDao().referencedMediaKeys(it) })
            }
        }
        val orphans = keys.filterNot { it in keep }
        var removedCount = 0
        var failedCount = 0
        orphans.forEach { key ->
            val okCanonical = deleteBestEffort(canonical(key))
            val okLegacy = deleteBestEffort(child(root, key))
            if (okCanonical && okLegacy) {
                removedCount++
            } else {
                failedCount++
            }
        }
        if (failedCount > 0) {
            // 事务提交后的文件回收属于尽力而为：失败文件由启动 sweep 兜底，不掩盖已成功的 DB 提交
            L.w("media orphan delete incomplete failed=$failedCount total=${orphans.size}")
        }
        removedCount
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

    private fun canonical(key: String): File = when {
        PrivateMediaKey.isAvatar(key) -> child(child(child(root, "media"), AVATAR_DIR), key)
        PrivateMediaKey.isChatMedia(key) -> child(child(child(root, "media"), CHAT_DIR), key)
        else -> throw IOException("私密媒体标识无效")
    }

    private fun limitFor(key: String): Long = when {
        PrivateMediaKey.isAvatar(key) -> AVATAR_LIMIT
        PrivateMediaKey.isChatMedia(key) -> CHAT_IMAGE_LIMIT
        else -> throw IOException("私密媒体标识无效")
    }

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

    private fun deleteBestEffort(file: File): Boolean =
        !file.exists() || file.delete()

    companion object {
        const val AVATAR_MAX_EDGE = 1080
        const val CHAT_IMAGE_MAX_EDGE = 1280
        const val CHAT_JPEG_QUALITY = 82
        private const val AVATAR_DIR = "avatars"
        private const val CHAT_DIR = "chat"
        private const val QUERY_CHUNK_SIZE = 500
        private const val EXIF_HEADER_BYTES = 64 * 1024
        private val HEIF_STILL_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis")

        internal class DecodedAvatar(
            val bitmap: Bitmap,
            val rotationDegrees: Int
        )

        /** 计算 2 的幂次下采样倍率，保证解码后的长边不超过 `maxEdge * 2` 且避免无效除零。 */
        internal fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
            if (maxEdge <= 0 || width <= 0 || height <= 0) return 1
            val longEdge = maxOf(width, height)
            var sample = 1
            while (longEdge / sample > maxEdge * 2) sample *= 2
            return sample
        }

        /**
         * 下采样解码：先探测尺寸再按 2 的幂降采样，长边压到 [AVATAR_MAX_EDGE] 内；
         * 同时截取前 64KB 头部用于 JPEG/HEIF 的 EXIF 方向校正。
         *
         * 尺寸探测与真解码都要读完整图像数据，而 [InputStream] 只能消费一次——
         * 所以这里经 [readBounded] 限流读入（上限 [AVATAR_LIMIT]）供两次解码复用，
         * 超限立即失败以避免无界 `readBytes()` 导致 OOM。
         */
        fun decodeAvatar(input: InputStream, rawMime: String?): Bitmap? {
            val decoded = decodeOrientedAvatar(input, rawMime) ?: return null
            if (decoded.rotationDegrees == 0) return decoded.bitmap
            return try {
                val oriented = orientAvatar(decoded.bitmap, decoded.rotationDegrees)
                if (oriented !== decoded.bitmap) decoded.bitmap.recycle()
                oriented
            } catch (t: Throwable) {
                decoded.bitmap.recycle()
                throw t
            }
        }

        internal fun decodeOrientedAvatar(input: InputStream, rawMime: String?): DecodedAvatar? {
            val bytes = input.use(::readAvatarBytesBounded)
            if (bytes.isEmpty()) return null
            val headerSize = minOf(bytes.size, EXIF_HEADER_BYTES)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val sample = computeInSampleSize(bounds.outWidth, bounds.outHeight, AVATAR_MAX_EDGE)
            var current = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null
            try {
                current = scaleToMaxEdge(current, AVATAR_MAX_EDGE)
                val rotation = readOrientationDegrees(bytes, headerSize, rawMime, bounds.outWidth, bounds.outHeight)
                return DecodedAvatar(current, rotation)
            } catch (t: Throwable) {
                current.recycle()
                throw t
            }
        }

        private fun readAvatarBytesBounded(input: InputStream): ByteArray = try {
            readBounded(input, AVATAR_LIMIT)
        } catch (e: StreamTooLargeException) {
            throw MediaImportException("图片超过 8MB 大小限制，无法保存。", e)
        }

        internal fun compressChatImage(
            bytes: ByteArray,
            codec: ChatImageCodec = AndroidChatImageCodec
        ): ByteArray {
            if (bytes.isEmpty()) throw MediaImportException("图片数据为空，无法保存。")
            if (bytes.size > CHAT_IMAGE_LIMIT) {
                throw MediaImportException("图片超过 4MB 大小限制，无法保存。")
            }
            if (isNormalizedJpeg(bytes, codec)) return bytes
            val bitmap = try {
                decodeChatBitmap(bytes, codec)
            } catch (e: IOException) {
                throw MediaImportException("图片读取失败，请重试。", e)
            } ?: throw MediaImportException("无法解析图片数据，请重试。")
            return try {
                codec.compressJpeg(bitmap, CHAT_JPEG_QUALITY)
            } catch (e: IOException) {
                throw MediaImportException("图片压缩失败，请重试。", e)
            } finally {
                bitmap.recycle()
            }
        }

        /**
         * 判断输入是否已是规范化 JPEG（0xFF 0xD8 魔数、<= 4MB、尺寸合法且长边 <= 1280px、
         * EXIF 方向无需旋转），满足条件时直接透传落盘以跳过二次全量解码与有损重编码。
         */
        internal fun isNormalizedJpeg(
            bytes: ByteArray,
            codec: ChatImageCodec = AndroidChatImageCodec
        ): Boolean {
            if (bytes.size < 2 || bytes.size > CHAT_IMAGE_LIMIT) return false
            if (bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return false
            val bounds = codec.probeBounds(bytes) ?: return false
            if (bounds.width <= 0 || bounds.height <= 0) return false
            if (maxOf(bounds.width, bounds.height) > CHAT_IMAGE_MAX_EDGE) return false
            val headerSize = minOf(bytes.size, EXIF_HEADER_BYTES)
            val orientation = readJpegExifOrientation(bytes, headerSize)
            return orientation == ExifInterface.ORIENTATION_UNDEFINED ||
                orientation == ExifInterface.ORIENTATION_NORMAL
        }

        private fun decodeChatBitmap(bytes: ByteArray, codec: ChatImageCodec): Bitmap? {
            val headerSize = minOf(bytes.size, EXIF_HEADER_BYTES)
            val bounds = codec.probeBounds(bytes) ?: return null
            val sample = computeInSampleSize(bounds.width, bounds.height, CHAT_IMAGE_MAX_EDGE)
            val original = codec.decodeSampled(bytes, sample) ?: return null
            var current = original
            try {
                val scaled = scaleToMaxEdge(current, CHAT_IMAGE_MAX_EDGE)
                current = scaled
                val rotation = readOrientationDegrees(bytes, headerSize, rawMime = null, width = bounds.width, height = bounds.height)
                if (rotation != 0) {
                    val previous = current
                    current = orientAvatar(previous, rotation)
                    if (current !== previous) previous.recycle()
                }
                if (current.config == Bitmap.Config.HARDWARE) {
                    val software = current.copy(Bitmap.Config.ARGB_8888, false)
                    if (software != null) {
                        current.recycle()
                        current = software
                    }
                }
                return current
            } catch (t: Throwable) {
                current.recycle()
                throw t
            }
        }

        private fun scaleToMaxEdge(original: Bitmap, maxEdge: Int): Bitmap {
            val longEdge = maxOf(original.width, original.height)
            if (longEdge <= maxEdge) return original
            val targetWidth = (original.width.toLong() * maxEdge / longEdge).toInt().coerceAtLeast(1)
            val targetHeight = (original.height.toLong() * maxEdge / longEdge).toInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(original, targetWidth, targetHeight, true)
            if (scaled !== original) original.recycle()
            return scaled
        }

        private fun orientAvatar(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
            val normalized = ((rotationDegrees % 360) + 360) % 360
            if (normalized == 0) return bitmap
            val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
                if (it !== bitmap) bitmap.recycle()
            }
        }

        private fun readJpegExifOrientation(header: ByteArray, headerSize: Int): Int {
            if (headerSize < 2 || header[0] != 0xFF.toByte() || header[1] != 0xD8.toByte()) {
                return ExifInterface.ORIENTATION_UNDEFINED
            }
            return try {
                val exif = ExifInterface(ByteArrayInputStream(header, 0, headerSize))
                exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_UNDEFINED
                )
            } catch (_: IOException) {
                ExifInterface.ORIENTATION_UNDEFINED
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
            } catch (_: IOException) {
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

internal data class ImageDimensions(val width: Int, val height: Int)

/** 聊天图片解码与 JPEG 编码抽象：生产使用 Android [BitmapFactory]，纯 JVM 单测可无 Robolectric 覆写验证全流程。 */
internal interface ChatImageCodec {
    fun probeBounds(bytes: ByteArray): ImageDimensions?
    fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap?
    fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray
}

private object AndroidChatImageCodec : ChatImageCodec {
    override fun probeBounds(bytes: ByteArray): ImageDimensions? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        return ImageDimensions(bounds.outWidth, bounds.outHeight)
    }

    override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream()
        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
            throw IOException("JPEG compress returned false")
        }
        return out.toByteArray()
    }
}
