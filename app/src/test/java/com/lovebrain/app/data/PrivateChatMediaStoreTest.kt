package com.lovebrain.app.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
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
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
}
