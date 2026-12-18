package com.lovebrain.app.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatDao
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonDao
import com.lovebrain.app.data.db.UserProfileDao
import com.lovebrain.app.data.media.ChatImageCodec
import com.lovebrain.app.data.media.ImageDimensions
import com.lovebrain.app.data.media.PrivateMediaStore
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaFormat.AVATAR_LIMIT
import com.lovebrain.app.domain.port.PrivateMediaFormat.CHAT_IMAGE_LIMIT
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.ui.media.ChatImageLruCache
import com.lovebrain.app.ui.media.PrivateAvatarCache
import com.lovebrain.app.ui.media.PrivateChatImageCache
import com.lovebrain.app.ui.media.computeChatInSampleSize
import com.lovebrain.app.ui.media.computeThumbnailAspectRatio
import com.lovebrain.app.ui.media.isValidPrivateMediaKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class PrivateChatMediaStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: LoveBrainDatabase
    private lateinit var personDao: PersonDao
    private lateinit var chatDao: ChatDao
    private lateinit var userProfileDao: UserProfileDao
    private lateinit var store: PrivateMediaStore

    private val validJpegHeader = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
    )
    private val validPngHeader = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    @Before
    fun setUp() {
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        mockkStatic("androidx.room.RoomDatabaseKt")

        val resolver = mockk<ContentResolver>(relaxed = true)
        context = mockk(relaxed = true) {
            every { contentResolver } returns resolver
            every { filesDir } returns tmp.root
        }
        personDao = mockk(relaxed = true) {
            coEvery { referencedPhotoKeys(any()) } returns emptyList()
        }
        chatDao = mockk(relaxed = true) {
            coEvery { referencedMediaKeys(any()) } returns emptyList()
        }
        userProfileDao = mockk(relaxed = true) {
            coEvery { getSelf() } returns null
        }
        db = mockk(relaxed = true) {
            every { personDao() } returns personDao
            every { chatDao() } returns chatDao
            every { userProfileDao() } returns userProfileDao
        }
        coEvery { any<LoveBrainDatabase>().withTransaction(any<suspend () -> Any?>()) } coAnswers {
            secondArg<suspend () -> Any?>().invoke()
        }
        store = PrivateMediaStore(context, db)
    }

    @After
    fun tearDown() {
        unmockkStatic("androidx.room.RoomDatabaseKt")
        unmockkStatic(Log::class)
    }

    private fun chatDir(): File = File(tmp.root, "media/chat").apply { mkdirs() }
    private fun avatarDir(): File = File(tmp.root, "media/avatars").apply { mkdirs() }

    private fun writeChatFile(key: String, content: ByteArray, lastModifiedMs: Long? = null): File {
        val file = File(chatDir(), key)
        file.writeBytes(content)
        if (lastModifiedMs != null) file.setLastModified(lastModifiedMs)
        return file
    }

    private fun writeAvatarFile(key: String, content: ByteArray, lastModifiedMs: Long? = null): File {
        val file = File(avatarDir(), key)
        file.writeBytes(content)
        if (lastModifiedMs != null) file.setLastModified(lastModifiedMs)
        return file
    }

    // ═══════════ saveChatImageBytes & compressChatImage ═══════════

    @Test
    fun `saveChatImageBytes rejects empty or over-limit input fail-fast`() = runTest {
        try {
            store.saveChatImageBytes(ByteArray(0))
            fail("空字节数组应抛出 MediaImportException")
        } catch (e: MediaImportException) {
            assertTrue(e.message!!.contains("空"))
        }

        try {
            store.saveChatImageBytes(ByteArray((CHAT_IMAGE_LIMIT + 1).toInt()))
            fail("超过 4MB 上限应抛出 MediaImportException")
        } catch (e: MediaImportException) {
            assertTrue(e.message!!.contains("4MB"))
        }
    }

    @Test
    fun `compressChatImage validates limits, downscales to 1280px, encodes 82 percent JPEG, and always recycles`() {
        try {
            PrivateMediaStore.compressChatImage(ByteArray(0))
            fail("空输入应抛 MediaImportException")
        } catch (_: MediaImportException) {
            // expected
        }
        try {
            PrivateMediaStore.compressChatImage(ByteArray((CHAT_IMAGE_LIMIT + 1).toInt()))
            fail("超 4MB 应抛 MediaImportException")
        } catch (_: MediaImportException) {
            // expected
        }

        val corruptCodec = object : ChatImageCodec {
            override fun probeBounds(bytes: ByteArray): ImageDimensions? = null
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap? = null
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray = ByteArray(0)
        }
        try {
            PrivateMediaStore.compressChatImage(validJpegHeader, corruptCodec)
            fail("无法解析的图片应抛 MediaImportException")
        } catch (_: MediaImportException) {
            // expected
        }

        // 3840x2160 高清图：下采样 inSampleSize=2 -> 1920x1080，再缩放至长边 1280 -> 1280x720，JPEG 质量 82
        var observedSample = -1
        var observedQuality = -1
        var compressedWidth = -1
        var compressedHeight = -1
        var hdRecycleCount = 0
        var scaledRecycleCount = 0
        val hdBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 1920
            every { height } returns 1080
            every { config } returns Bitmap.Config.ARGB_8888
            every { recycle() } answers { hdRecycleCount++; Unit }
        }
        val scaledBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 1280
            every { height } returns 720
            every { config } returns Bitmap.Config.ARGB_8888
            every { recycle() } answers { scaledRecycleCount++; Unit }
        }
        val hdCodec = object : ChatImageCodec {
            override fun probeBounds(bytes: ByteArray): ImageDimensions = ImageDimensions(3840, 2160)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap {
                observedSample = sampleSize
                return hdBitmap
            }
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                observedQuality = quality
                compressedWidth = bitmap.width
                compressedHeight = bitmap.height
                return validJpegHeader + byteArrayOf(1, 2, 3, 4)
            }
        }

        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createScaledBitmap(hdBitmap, 1280, 720, true) } returns scaledBitmap

            val out = PrivateMediaStore.compressChatImage(validJpegHeader, hdCodec)
            assertEquals(2, observedSample)
            assertEquals(PrivateMediaStore.CHAT_JPEG_QUALITY, observedQuality)
            assertEquals(82, observedQuality)
            assertEquals(1280, compressedWidth)
            assertEquals(720, compressedHeight)
            assertTrue(out.isNotEmpty())
            assertEquals(1, hdRecycleCount)
            assertEquals(1, scaledRecycleCount)
        } finally {
            unmockkStatic(Bitmap::class)
        }
    }

    @Test
    fun `saveChatImageBytes passes normalized 1280px 0-degree JPEG through without re-encoding`() = runTest {
        val normalizedJpeg = validJpegHeader + ByteArray(128) { (it + 7).toByte() }

        // 1) compressChatImage 命中快路径：只做 probeBounds，绝不触发 decodeSampled / compressJpeg
        var decodeCalls = 0
        var compressCalls = 0
        val passthroughCodec = object : ChatImageCodec {
            override fun probeBounds(bytes: ByteArray): ImageDimensions = ImageDimensions(1280, 960)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap {
                decodeCalls++
                return mockk(relaxed = true)
            }
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                compressCalls++
                return byteArrayOf(1, 2, 3)
            }
        }
        val compressed = PrivateMediaStore.compressChatImage(normalizedJpeg, passthroughCodec)
        assertArrayEquals(normalizedJpeg, compressed)
        assertEquals("已规范化的 1280px 0° JPEG 不得触发二次解码", 0, decodeCalls)
        assertEquals("已规范化的 1280px 0° JPEG 不得触发二次有损重编码", 0, compressCalls)

        // 2) 经真实 BitmapFactory + ExifInterface 走完整 saveChatImageBytes 落盘，落盘字节逐位一致
        mockkStatic(BitmapFactory::class)
        try {
            every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
                val opts = arg<BitmapFactory.Options>(3)
                opts.outWidth = 1280
                opts.outHeight = 960
                if (opts.inJustDecodeBounds) null else error("快路径不应调用全量 decodeByteArray")
            }
            val key = store.saveChatImageBytes(normalizedJpeg)
            assertTrue(PrivateMediaKey.isChatMedia(key))
            val savedBytes = File(chatDir(), key).readBytes()
            assertArrayEquals("已规范化 JPEG 应直接透传落盘", normalizedJpeg, savedBytes)
        } finally {
            unmockkStatic(BitmapFactory::class)
        }
    }

    @Test
    fun `saveChatImageBytes still downscales oversized JPEG and rotates EXIF-oriented JPEG`() = runTest {
        // 1) 超过 1280px 的 JPEG：不得命中快路径，必须走缩放与重编码
        val oversizedJpeg = validJpegHeader + ByteArray(64) { 1 }
        val reencodedOversized = validJpegHeader + byteArrayOf(9, 9)
        var oversizedDecodeCalls = 0
        var oversizedCompressCalls = 0
        val largeBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 2000
            every { height } returns 1000
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val scaledBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 1280
            every { height } returns 640
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val oversizedCodec = object : ChatImageCodec {
            override fun probeBounds(bytes: ByteArray): ImageDimensions = ImageDimensions(2000, 1000)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap {
                oversizedDecodeCalls++
                return largeBitmap
            }
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                oversizedCompressCalls++
                assertEquals(1280, bitmap.width)
                assertEquals(PrivateMediaStore.CHAT_JPEG_QUALITY, quality)
                return reencodedOversized
            }
        }

        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createScaledBitmap(largeBitmap, 1280, 640, true) } returns scaledBitmap
            val out = PrivateMediaStore.compressChatImage(oversizedJpeg, oversizedCodec)
            assertEquals(1, oversizedDecodeCalls)
            assertEquals(1, oversizedCompressCalls)
            assertArrayEquals(reencodedOversized, out)
        } finally {
            unmockkStatic(Bitmap::class)
        }

        // 2) 带真实 EXIF Orientation=6 (ROTATE_90) 的 800x600 JPEG：不得命中快路径，必须旋转为 600x800 并重编码
        val rotatedExifJpeg = buildJpegWithExifOrientation(orientation = 6)
        val reencodedRotated = validJpegHeader + byteArrayOf(6, 6)
        var rotatedCompressedWidth = -1
        var rotatedCompressedHeight = -1
        val rawBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 800
            every { height } returns 600
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val uprightBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 600
            every { height } returns 800
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val exifCodec = object : ChatImageCodec {
            override fun probeBounds(bytes: ByteArray): ImageDimensions = ImageDimensions(800, 600)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap = rawBitmap
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                rotatedCompressedWidth = bitmap.width
                rotatedCompressedHeight = bitmap.height
                return reencodedRotated
            }
        }

        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createBitmap(rawBitmap, 0, 0, 800, 600, any(), true) } returns uprightBitmap
            val rotatedOut = PrivateMediaStore.compressChatImage(rotatedExifJpeg, exifCodec)
            assertEquals("旋转后的宽应为 600", 600, rotatedCompressedWidth)
            assertEquals("旋转后的高应为 800", 800, rotatedCompressedHeight)
            assertArrayEquals(reencodedRotated, rotatedOut)
        } finally {
            unmockkStatic(Bitmap::class)
        }

        // 3) 经完整 saveChatImageBytes（含 AndroidChatImageCodec + 真实 ExifInterface）验证超尺寸与需旋转落盘均走重编码
        mockkStatic(BitmapFactory::class)
        mockkStatic(Bitmap::class)
        try {
            every { Bitmap.createScaledBitmap(largeBitmap, 1280, 640, true) } returns scaledBitmap
            every { scaledBitmap.compress(Bitmap.CompressFormat.JPEG, PrivateMediaStore.CHAT_JPEG_QUALITY, any()) } answers {
                arg<OutputStream>(2).write(reencodedOversized)
                true
            }
            every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
                val opts = arg<BitmapFactory.Options>(3)
                if (opts.inJustDecodeBounds) {
                    opts.outWidth = 2000
                    opts.outHeight = 1000
                    null
                } else {
                    largeBitmap
                }
            }
            val oversizedKey = store.saveChatImageBytes(oversizedJpeg)
            assertArrayEquals(reencodedOversized, File(chatDir(), oversizedKey).readBytes())

            every { Bitmap.createBitmap(rawBitmap, 0, 0, 800, 600, any(), true) } returns uprightBitmap
            every { uprightBitmap.compress(Bitmap.CompressFormat.JPEG, PrivateMediaStore.CHAT_JPEG_QUALITY, any()) } answers {
                arg<OutputStream>(2).write(reencodedRotated)
                true
            }
            every { BitmapFactory.decodeByteArray(any(), any(), any(), any()) } answers {
                val opts = arg<BitmapFactory.Options>(3)
                if (opts.inJustDecodeBounds) {
                    opts.outWidth = 800
                    opts.outHeight = 600
                    null
                } else {
                    rawBitmap
                }
            }
            val rotatedKey = store.saveChatImageBytes(rotatedExifJpeg)
            assertArrayEquals(reencodedRotated, File(chatDir(), rotatedKey).readBytes())
        } finally {
            unmockkStatic(Bitmap::class)
            unmockkStatic(BitmapFactory::class)
        }
    }

    /** 构造含真实 Little-Endian TIFF/EXIF Orientation 标签的最小合法 JPEG 字节流。 */
    private fun buildJpegWithExifOrientation(orientation: Int): ByteArray {
        val tiff = byteArrayOf(
            0x49, 0x49,             // Intel Little-Endian ("II")
            0x2A, 0x00,             // TIFF magic 42
            0x08, 0x00, 0x00, 0x00, // IFD0 offset = 8
            0x01, 0x00,             // 1 IFD entry
            0x12, 0x01,             // Tag 0x0112 (Orientation)
            0x03, 0x00,             // Type SHORT (3)
            0x01, 0x00, 0x00, 0x00, // Count = 1
            (orientation and 0xFF).toByte(), ((orientation ushr 8) and 0xFF).toByte(), 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00  // Next IFD = 0
        )
        val exifBody = byteArrayOf('E'.code.toByte(), 'x'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte(), 0x00, 0x00) + tiff
        val segLen = exifBody.size + 2
        return byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), // SOI
            0xFF.toByte(), 0xE1.toByte(), // APP1 (Exif)
            ((segLen ushr 8) and 0xFF).toByte(), (segLen and 0xFF).toByte()
        ) + exifBody + byteArrayOf(0xFF.toByte(), 0xD9.toByte()) // EOI
    }

    @Test
    fun `computeInSampleSize and computeChatInSampleSize match power-of-two downsampling contract`() {
        assertEquals(1, PrivateMediaStore.computeInSampleSize(0, 100, 1280))
        assertEquals(1, PrivateMediaStore.computeInSampleSize(1280, 960, 1280))
        assertEquals(1, PrivateMediaStore.computeInSampleSize(2560, 1440, 1280))
        assertEquals(2, PrivateMediaStore.computeInSampleSize(2561, 1440, 1280))
        assertEquals(2, PrivateMediaStore.computeInSampleSize(5121, 3840, 1280))
        assertEquals(4, PrivateMediaStore.computeInSampleSize(10241, 3840, 1280))

        assertEquals(1, computeChatInSampleSize(960, 720, PrivateChatImageCache.THUMBNAIL_MAX_EDGE))
        assertEquals(2, computeChatInSampleSize(1920, 1080, PrivateChatImageCache.THUMBNAIL_MAX_EDGE))
        assertEquals(4, computeChatInSampleSize(3840, 2160, PrivateChatImageCache.THUMBNAIL_MAX_EDGE))

        // 缩略图宽高比钳制：标准竖屏手机截图保持原比例，超长滚动截图钳至 0.45f
        assertEquals(1080f / 2400f, computeThumbnailAspectRatio(1080, 2400), 0.0001f)
        assertEquals(0.45f, computeThumbnailAspectRatio(1080, 6000), 0.0001f)
        assertEquals(2.2f, computeThumbnailAspectRatio(3000, 1000), 0.0001f)
        assertEquals(1f, computeThumbnailAspectRatio(0, 1000), 0.0001f)
    }

    // ═══════════ openChatMedia & readChatMediaBytes ═══════════

    @Test
    fun `openChatMedia and readChatMediaBytes round-trip valid chat media and enforce safety limits`() = runTest {
        val key = PrivateMediaKey.chatMedia("jpg")
        val payload = validJpegHeader + ByteArray(256) { it.toByte() }
        writeChatFile(key, payload)

        val opened = store.openChatMedia(key)?.use { it.readBytes() }
        assertArrayEquals(payload, opened)
        assertArrayEquals(payload, store.readChatMediaBytes(key))

        // 非法键名 / 路径穿越 / 头像键必须全部拒绝
        val avatarKey = PrivateMediaKey.avatar("jpg")
        writeAvatarFile(avatarKey, payload)
        assertNull(store.openChatMedia(avatarKey))
        assertNull(store.readChatMediaBytes(avatarKey))
        assertNull(store.openChatMedia("../secret.jpg"))
        assertNull(store.readChatMediaBytes("../secret.jpg"))
        assertNull(store.openChatMedia("lb_chat_missing.jpg"))
        assertNull(store.readChatMediaBytes("lb_chat_missing.jpg"))

        // 空文件返回 null
        val emptyKey = PrivateMediaKey.chatMedia("jpg")
        writeChatFile(emptyKey, ByteArray(0))
        assertNull(store.readChatMediaBytes(emptyKey))

        // 超 4MB 限制的磁盘文件拒读且不 OOM
        val oversizedKey = PrivateMediaKey.chatMedia("jpg")
        val oversizedFile = File(chatDir(), oversizedKey)
        oversizedFile.outputStream().use { out ->
            out.write(ByteArray((CHAT_IMAGE_LIMIT + 1024).toInt()))
        }
        assertNull(store.openChatMedia(oversizedKey))
        assertNull(store.readChatMediaBytes(oversizedKey))
    }

    @Test
    fun `readChatMediaBytes rethrows CancellationException when coroutine is cancelled`() = runTest {
        val key = PrivateMediaKey.chatMedia("jpg")
        writeChatFile(key, validJpegHeader)

        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            cancel("simulate cancellation")
            try {
                store.readChatMediaBytes(key)
                fail("取消态协程必须重抛 CancellationException")
            } catch (_: CancellationException) {
                // expected
            }
        }
        job.join()
    }

    // ═══════════ openAttachment & stageAttachment ═══════════

    @Test
    fun `openAttachment supports both avatar and chat media and rejects invalid or oversized keys`() {
        val avatarKey = PrivateMediaKey.avatar("png")
        val chatKey = PrivateMediaKey.chatMedia("jpg")
        val avatarBytes = validPngHeader + byteArrayOf(1, 2, 3)
        val chatBytes = validJpegHeader + byteArrayOf(4, 5, 6)
        writeAvatarFile(avatarKey, avatarBytes)
        writeChatFile(chatKey, chatBytes)

        assertArrayEquals(avatarBytes, store.openAttachment(avatarKey)?.use { it.readBytes() })
        assertArrayEquals(chatBytes, store.openAttachment(chatKey)?.use { it.readBytes() })
        assertNull(store.openAttachment(PrivateMediaKey.chatMedia("jpg")))

        // 超限附件拒读
        val bigAvatar = PrivateMediaKey.avatar("jpg")
        File(avatarDir(), bigAvatar).outputStream().use { it.write(ByteArray((AVATAR_LIMIT + 16).toInt())) }
        assertNull(store.openAttachment(bigAvatar))

        // 非法键名抛 IllegalArgumentException
        try {
            store.openAttachment("lb_unknown_123.jpg")
            fail("非法前缀必须拒绝")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `stageAttachment remaps chat and avatar keys, validates bounds, and cleans up corrupted staging`() {
        val oldChatKey = PrivateMediaKey.chatMedia("jpg")
        val oldAvatarKey = PrivateMediaKey.avatar("png")

        mockkStatic(BitmapFactory::class)
        try {
            every { BitmapFactory.decodeStream(any(), null, any()) } answers {
                val opts = thirdArg<BitmapFactory.Options>()
                opts.outWidth = 640
                opts.outHeight = 480
                mockk<Bitmap>(relaxed = true)
            }

            val remappedChat = store.stageAttachment(oldChatKey) { out ->
                out.write(validJpegHeader)
            }
            assertTrue(PrivateMediaKey.isChatMedia(remappedChat))
            assertNotEquals(oldChatKey, remappedChat)
            assertTrue(remappedChat.endsWith(".jpg"))
            assertTrue(File(chatDir(), remappedChat).isFile)

            val remappedAvatar = store.stageAttachment(oldAvatarKey) { out ->
                out.write(validPngHeader)
            }
            assertTrue(PrivateMediaKey.isAvatar(remappedAvatar))
            assertNotEquals(oldAvatarKey, remappedAvatar)
            assertTrue(remappedAvatar.endsWith(".png"))
            assertTrue(File(avatarDir(), remappedAvatar).isFile)

            // 校验失败（outWidth=0）必须删除已落盘的暂存文件并抛出 IOException
            every { BitmapFactory.decodeStream(any(), null, any()) } answers {
                val opts = thirdArg<BitmapFactory.Options>()
                opts.outWidth = 0
                opts.outHeight = 0
                null
            }
            val beforeFiles = chatDir().listFiles()?.map { it.name }?.toSet().orEmpty()
            try {
                store.stageAttachment(oldChatKey) { out -> out.write(byteArrayOf(1, 2, 3)) }
                fail("损坏图片必须抛出 IOException")
            } catch (_: IOException) {
                // expected
            }
            val afterFiles = chatDir().listFiles()?.map { it.name }?.toSet().orEmpty()
            assertEquals("校验失败后暂存文件必须被清理", beforeFiles, afterFiles)
        } finally {
            unmockkStatic(BitmapFactory::class)
        }

        try {
            store.stageAttachment("lb_audio_123.m4a") {}
            fail("非法附件前缀必须拒绝")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // ═══════════ discardUnreferenced & sweepOrphanChatMedia ═══════════

    @Test
    fun `discardUnreferenced separates avatars and chat media, keeps referenced keys, and deletes orphans`() = runTest {
        val keptAvatar = PrivateMediaKey.avatar("jpg")
        val orphanAvatar = PrivateMediaKey.avatar("jpg")
        val keptChat = PrivateMediaKey.chatMedia("jpg")
        val orphanChat = PrivateMediaKey.chatMedia("jpg")
        val invalidKey = "lb_audio_legacy.m4a"

        val keptAvatarFile = writeAvatarFile(keptAvatar, validPngHeader)
        val orphanAvatarFile = writeAvatarFile(orphanAvatar, validPngHeader)
        val keptChatFile = writeChatFile(keptChat, validJpegHeader)
        val orphanChatFile = writeChatFile(orphanChat, validJpegHeader)

        coEvery { personDao.referencedPhotoKeys(any()) } returns listOf(keptAvatar)
        coEvery { chatDao.referencedMediaKeys(any()) } returns listOf(keptChat)

        store.discardUnreferenced(listOf(keptAvatar, orphanAvatar, keptChat, orphanChat, invalidKey, orphanChat))

        assertTrue(keptAvatarFile.exists())
        assertFalse(orphanAvatarFile.exists())
        assertTrue(keptChatFile.exists())
        assertFalse(orphanChatFile.exists())

        coVerify(exactly = 1) { personDao.referencedPhotoKeys(match { it == listOf(keptAvatar, orphanAvatar) }) }
        coVerify(exactly = 1) { chatDao.referencedMediaKeys(match { it.toSet() == setOf(keptChat, orphanChat) }) }
    }

    @Test
    fun `discardUnreferenced chunks more than 500 keys when querying ChatDao`() = runTest {
        val keys = List(505) { PrivateMediaKey.chatMedia("jpg") }.distinct()
        val existing = keys.take(3)
        existing.forEach { writeChatFile(it, validJpegHeader) }
        coEvery { chatDao.referencedMediaKeys(any()) } answers {
            val batch = firstArg<List<String>>()
            existing.filter { it in batch }
        }

        store.discardUnreferenced(keys)

        coVerify(exactly = 2) { chatDao.referencedMediaKeys(any()) }
        existing.forEach { key ->
            assertTrue("被引用的文件必须保留：$key", File(chatDir(), key).exists())
        }
    }

    @Test
    fun `sweepOrphanChatMedia respects grace period, preserves referenced and non-chat files, and handles missing dir`() = runTest {
        assertEquals(0, store.sweepOrphanChatMedia(gracePeriodMs = 60_000L))

        val dir = chatDir()
        val now = System.currentTimeMillis()
        val oldTime = now - 10 * 60_000L

        val referencedOld = PrivateMediaKey.chatMedia("jpg")
        val orphanOld = PrivateMediaKey.chatMedia("jpg")
        val recentOrphan = PrivateMediaKey.chatMedia("jpg")
        val nonChatFile = "unrelated.tmp"

        val refFile = writeChatFile(referencedOld, validJpegHeader, oldTime)
        val orphanFile = writeChatFile(orphanOld, validJpegHeader, oldTime)
        val recentFile = writeChatFile(recentOrphan, validJpegHeader, now)
        val strayFile = File(dir, nonChatFile).apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(oldTime)
        }

        coEvery { chatDao.referencedMediaKeys(any()) } answers {
            val batch = firstArg<List<String>>()
            listOfNotNull(referencedOld.takeIf { it in batch })
        }

        val deleted = store.sweepOrphanChatMedia(gracePeriodMs = 5 * 60_000L)
        assertEquals(1, deleted)
        assertTrue("被数据库引用的旧图必须保留", refFile.exists())
        assertFalse("超过宽限期的未引用孤儿图必须清理", orphanFile.exists())
        assertTrue("宽限期内的新图不得误删", recentFile.exists())
        assertTrue("非 lb_chat_ 命名的文件不得误删", strayFile.exists())
    }

    // ═══════════ PrivateChatImage 缓存与键校验纯逻辑 ═══════════

    @Test
    fun `ChatImageLruCache enforces capacity in KiB, refreshes access order, and avoids infinite eviction`() {
        val cache = ChatImageLruCache<String>(PrivateChatImageCache.MAX_KIB) {
            if (it.startsWith("HD")) 1280 * 720 * 4 / 1024 else 480 * 360 * 4 / 1024
        }
        cache.put("k1", "HD1")
        cache.put("k2", "HD2")
        cache.put("k3", "HD3")
        cache.put("k4", "HD4")
        // 4 * 3600 = 14400 <= 16384
        assertSame("HD1", cache.get("k1"))

        // 触碰 k1 刷新访问序，再放第 5 张 HD5 -> 总计 18000 > 16384，应淘汰最久未用的 k2
        cache.put("k5", "HD5")
        assertSame("HD1", cache.get("k1"))
        assertNull("最久未用的 k2 应被淘汰", cache.get("k2"))
        assertSame("HD5", cache.get("k5"))

        // 单项体积超过 maxKib 时保留唯一项且不陷入死循环
        val hugeCache = ChatImageLruCache<String>(maxKib = 100) { 500 }
        hugeCache.put("huge", "HUGE")
        assertSame("HUGE", hugeCache.get("huge"))
        hugeCache.put("small", "SMALL")
        assertNull("超容旧项应被淘汰", hugeCache.get("huge"))
        assertSame("SMALL", hugeCache.get("small"))
    }

    @Test
    fun `PrivateChatImageCache loadOrDecode skips caching null results and key validator blocks traversal`() = runTest {
        PrivateChatImageCache.clear()
        val calls = AtomicInteger(0)
        val key = PrivateMediaKey.chatMedia("jpg")

        assertNull(PrivateChatImageCache.loadOrDecode(key, PrivateChatImageCache.THUMBNAIL_MAX_EDGE) {
            calls.incrementAndGet()
            null
        })
        assertNull(PrivateChatImageCache.loadOrDecode(key, PrivateChatImageCache.THUMBNAIL_MAX_EDGE) {
            calls.incrementAndGet()
            null
        })
        assertEquals("解码返回 null 不写入缓存，下次应重试", 2, calls.get())

        assertTrue(isValidPrivateMediaKey(PrivateMediaKey.chatMedia("jpg")))
        assertTrue(isValidPrivateMediaKey(PrivateMediaKey.avatar("png")))
        assertFalse(isValidPrivateMediaKey(""))
        assertFalse(isValidPrivateMediaKey("   "))
        assertFalse(isValidPrivateMediaKey("../lb_chat_1.jpg"))
        assertFalse(isValidPrivateMediaKey("media/chat/lb_chat_1.jpg"))
        assertFalse(isValidPrivateMediaKey("lb_chat_1.jpg\\..\\x"))
        assertFalse(isValidPrivateMediaKey("lb_audio_1.m4a"))
    }

    @Test
    fun `PrivateChatImageCache and PrivateAvatarCache recover when owner decode coroutine is cancelled`() = runTest {
        PrivateChatImageCache.clear()
        PrivateAvatarCache.clear()
        val fakeBitmap = mockk<ImageBitmap> {
            every { width } returns 64
            every { height } returns 64
        }

        val chatKey = PrivateMediaKey.chatMedia("jpg")
        val chatOwnerStarted = CompletableDeferred<Unit>()
        val chatOwnerGate = CompletableDeferred<Unit>()
        val chatCalls = AtomicInteger(0)
        val chatOwner = async(start = CoroutineStart.UNDISPATCHED) {
            PrivateChatImageCache.loadOrDecode(chatKey, PrivateChatImageCache.THUMBNAIL_MAX_EDGE) {
                chatCalls.incrementAndGet()
                chatOwnerStarted.complete(Unit)
                chatOwnerGate.await()
                fakeBitmap
            }
        }
        chatOwnerStarted.await()
        val chatWaiter = async(start = CoroutineStart.UNDISPATCHED) {
            PrivateChatImageCache.loadOrDecode(chatKey, PrivateChatImageCache.THUMBNAIL_MAX_EDGE) {
                chatCalls.incrementAndGet()
                fakeBitmap
            }
        }
        chatOwner.cancel()
        assertSame("首调取消后活跃等待者必须自动接力完成聊天图解码", fakeBitmap, chatWaiter.await())
        assertEquals(2, chatCalls.get())

        val avatarKey = PrivateMediaKey.avatar("jpg")
        val avatarOwnerStarted = CompletableDeferred<Unit>()
        val avatarOwnerGate = CompletableDeferred<Unit>()
        val avatarCalls = AtomicInteger(0)
        val avatarOwner = async(start = CoroutineStart.UNDISPATCHED) {
            PrivateAvatarCache.loadOrDecode(avatarKey, 720) {
                avatarCalls.incrementAndGet()
                avatarOwnerStarted.complete(Unit)
                avatarOwnerGate.await()
                fakeBitmap
            }
        }
        avatarOwnerStarted.await()
        val avatarWaiter = async(start = CoroutineStart.UNDISPATCHED) {
            PrivateAvatarCache.loadOrDecode(avatarKey, 720) {
                avatarCalls.incrementAndGet()
                fakeBitmap
            }
        }
        avatarOwner.cancel()
        assertSame("首调取消后活跃等待者必须自动接力完成头像解码", fakeBitmap, avatarWaiter.await())
        assertEquals(2, avatarCalls.get())
    }
}
