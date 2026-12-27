package com.lovebrain.app.service

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory

@OptIn(ExperimentalCoroutinesApi::class)
class FloatingImagePickerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val validJpegHeader = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkStatic(Log::class)
        every { Log.w(any(), any<String>()) } returns 0
        every { Log.e(any(), any<String>()) } returns 0
        FloatingImagePickerActivity.callbackRegistry.clearForTest()
    }

    @After
    fun tearDown() {
        FloatingImagePickerActivity.callbackRegistry.clearForTest()
        Dispatchers.resetMain()
        unmockkStatic(Log::class)
    }

    private fun mainDir(): File =
        File("src/main").takeIf { it.isDirectory } ?: File("app/src/main")

    /** 读取 manifest 里指定 `<activity>` 节点，找不到即测试失败。 */
    private fun manifestActivity(root: Element, activityName: String): Element {
        val activities = root.getElementsByTagName("activity")
        var found: Element? = null
        for (i in 0 until activities.length) {
            val el = activities.item(i) as Element
            if (el.getAttribute("android:name") == activityName) {
                found = el
                break
            }
        }
        assertNotNull("AndroidManifest.xml 必须注册 $activityName", found)
        return checkNotNull(found)
    }

    /**
     * 悬浮窗透明跳板的共同零侵入约束：`exported=false`、`taskAffinity=""`（独立空任务，不顶掉宿主主任务栈）、
     * `excludeFromRecents=true`、透明无标题主题、无 intent-filter。
     * `taskAffinity` 用 [Element.hasAttribute] 显式要求属性存在：`getAttribute` 对缺失属性同样返回空串，
     * 单靠等于空串无法区分「声明为空串」与「整行漏写」。
     */
    private fun assertZeroIntrusionTrampoline(root: Element, activityName: String, expectedConfigChanges: String) {
        val activity = manifestActivity(root, activityName)
        assertEquals("$activityName exported 必须为 false", "false", activity.getAttribute("android:exported"))
        assertTrue("$activityName 必须显式声明 taskAffinity", activity.hasAttribute("android:taskAffinity"))
        assertEquals("$activityName taskAffinity 必须为空串以避免压入主任务栈", "", activity.getAttribute("android:taskAffinity"))
        assertEquals("$activityName excludeFromRecents 必须为 true", "true", activity.getAttribute("android:excludeFromRecents"))
        assertEquals(
            "$activityName 必须声明 configChanges 防止跳板期间配置变化触发重建自毁",
            expectedConfigChanges,
            activity.getAttribute("android:configChanges")
        )
        assertEquals(
            "$activityName 必须使用透明无标题主题",
            "@android:style/Theme.Translucent.NoTitleBar",
            activity.getAttribute("android:theme")
        )
        assertEquals("$activityName 不得声明 intent-filter", 0, activity.getElementsByTagName("intent-filter").length)
    }

    private fun parsedManifest(): Element {
        val manifestFile = File(mainDir(), "AndroidManifest.xml")
        assertTrue("找不到 AndroidManifest.xml：$manifestFile", manifestFile.isFile)
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(manifestFile).documentElement
    }

    @Test
    fun `manifest registers FloatingImagePickerActivity with strict zero-intrusion attributes`() {
        assertZeroIntrusionTrampoline(
            parsedManifest(),
            ".service.FloatingImagePickerActivity",
            "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"
        )
    }

    @Test
    fun `manifest registers ScreenCaptureConsentActivity with the same zero-intrusion attributes`() {
        // 两个透明跳板共用同一套零侵入检查；MediaProjection 跳板的 configChanges 额外覆盖深色/语言/字体缩放等，
        // 防止授权框期间配置变化把一次授权误判为 Cancelled
        assertZeroIntrusionTrampoline(
            parsedManifest(),
            ".service.ScreenCaptureConsentActivity",
            "orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden" +
                "|uiMode|locale|layoutDirection|fontScale|density|colorMode"
        )
    }

    @Test
    fun `buildLaunchIntent enforces NEW_TASK and MULTIPLE_TASK flags and rejects blank token`() {
        val expectedFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
        assertEquals(expectedFlags, FloatingImagePickerActivity.LAUNCH_FLAGS)
        assertTrue(
            "LAUNCH_FLAGS 必须包含 FLAG_ACTIVITY_NEW_TASK",
            FloatingImagePickerActivity.LAUNCH_FLAGS and Intent.FLAG_ACTIVITY_NEW_TASK != 0
        )
        assertTrue(
            "LAUNCH_FLAGS 必须包含 FLAG_ACTIVITY_MULTIPLE_TASK",
            FloatingImagePickerActivity.LAUNCH_FLAGS and Intent.FLAG_ACTIVITY_MULTIPLE_TASK != 0
        )

        val spec = FloatingImagePickerActivity.createLaunchIntentSpec("picker-token-1")
        assertEquals(expectedFlags, spec.flags)
        assertEquals("picker-token-1", spec.requestToken)
        assertEquals(FloatingImagePickerActivity::class.java.name, spec.componentClassName)
        assertEquals(FloatingImagePickerActivity.ACTION_PICK_IMAGE, spec.action)

        try {
            FloatingImagePickerActivity.createLaunchIntentSpec("   ")
            fail("空白 requestToken 必须抛出 IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }

        val srcFile = File(
            mainDir(),
            "java/com/lovebrain/app/service/FloatingImagePickerActivity.kt"
        )
        assertTrue("找不到 FloatingImagePickerActivity.kt", srcFile.isFile)
        val src = srcFile.readText(Charsets.UTF_8)
        assertTrue(src.contains("Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK"))
        assertTrue(src.contains("fun buildLaunchIntent(context: Context, requestToken: String): Intent"))
        assertTrue(src.contains(".addFlags(spec.flags)"))
        assertTrue(src.contains(".putExtra(EXTRA_REQUEST_TOKEN, spec.requestToken)"))
        assertTrue(src.contains("ActivityResultContracts.PickVisualMedia()"))
        assertTrue(src.contains("ActivityResultContracts.PickVisualMedia.ImageOnly"))
        assertTrue(src.contains("AtomicBoolean(false)"))
        assertFalse("FloatingImagePickerActivity 不得在 onStop() 中误杀正常选图", src.contains("override fun onStop()"))
        assertFalse("EXIF 读取不得使用 catch (_: Throwable) 吞掉 OOM/Error", src.contains("catch (_: Throwable)"))
        assertFalse("FloatingImagePickerActivity 不应残留未使用的 ConcurrentHashMap 导入", src.contains("ConcurrentHashMap"))
    }

    @Test
    fun `PickerCallbackRegistry delivers exactly once across duplicate success, cancel, and unknown tokens`() {
        var now = 10_000L
        val registry = PickerCallbackRegistry(clockMs = { now })
        val received = mutableListOf<ImagePickerResult>()

        registry.register("tok-1") { received.add(it) }
        assertTrue(registry.hasPending("tok-1"))
        assertEquals(1, registry.pendingCount())

        val tempPath = File(tmp.root, "lb_picker_1.jpg").absolutePath
        assertTrue(registry.deliver("tok-1", ImagePickerResult.Selected(tempPath)))
        assertFalse(registry.hasPending("tok-1"))
        assertEquals(0, registry.pendingCount())
        assertEquals(listOf<ImagePickerResult>(ImagePickerResult.Selected(tempPath)), received)

        // 重复投递、取消与旧进程冷启动孤儿 token 均不得二次触发回调
        assertFalse(registry.deliver("tok-1", ImagePickerResult.Cancelled))
        assertFalse(registry.cancel("tok-1"))
        assertFalse(registry.deliver("unknown-cold-start-token", ImagePickerResult.Cancelled))
        assertEquals(1, received.size)

        // 超时过期条目自动清理防泄漏
        registry.register("tok-stale") { received.add(it) }
        assertTrue(registry.hasPending("tok-stale"))
        now += 31L * 60_000L
        assertFalse(registry.hasPending("tok-stale"))
        assertEquals(0, registry.pendingCount())
    }

    @Test
    fun `PickerCallbackRegistry single-shot handle guarantees single callback on cancel, destroy, and concurrency`() {
        val registry = PickerCallbackRegistry(clockMs = { 50_000L })
        val cancelEvents = mutableListOf<ImagePickerResult>()
        val deliverCancel = registry.register("tok-destroy") { cancelEvents.add(it) }

        // 模拟 Activity 异常销毁走 AtomicBoolean 单次句柄
        assertTrue(deliverCancel(ImagePickerResult.Cancelled))
        assertFalse(deliverCancel(ImagePickerResult.Failed("late error", "late")))
        assertFalse(registry.deliver("tok-destroy", ImagePickerResult.Cancelled))
        assertEquals(listOf<ImagePickerResult>(ImagePickerResult.Cancelled), cancelEvents)

        // 模拟主动 cancel 路径恰好回调一次 Cancelled
        val cancelByRegistry = mutableListOf<ImagePickerResult>()
        registry.register("tok-cancel") { cancelByRegistry.add(it) }
        assertTrue(registry.cancel("tok-cancel"))
        assertFalse(registry.cancel("tok-cancel"))
        assertEquals(listOf<ImagePickerResult>(ImagePickerResult.Cancelled), cancelByRegistry)

        // 并发竞态：多线程同时投递成功 / 取消 / 失败，总回调次数必须严格为 1
        val raceCount = AtomicInteger(0)
        val raceResults = java.util.Collections.synchronizedList(mutableListOf<ImagePickerResult>())
        registry.register("tok-race") { result ->
            raceCount.incrementAndGet()
            raceResults.add(result)
        }
        val pool = Executors.newFixedThreadPool(4)
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(4)
        val tasks = listOf<() -> Unit>(
            { registry.deliver("tok-race", ImagePickerResult.Selected("/tmp/a.jpg")) },
            { registry.deliver("tok-race", ImagePickerResult.Cancelled) },
            { registry.deliver("tok-race", ImagePickerResult.Failed("err", "r")) },
            { registry.cancel("tok-race") }
        )
        try {
            tasks.forEach { action ->
                pool.execute {
                    startGate.await(5, TimeUnit.SECONDS)
                    action()
                    doneGate.countDown()
                }
            }
            startGate.countDown()
            assertTrue(doneGate.await(5, TimeUnit.SECONDS))
        } finally {
            pool.shutdownNow()
        }
        assertEquals("并发竞态下回调总次数必须严格等于 1", 1, raceCount.get())
        assertEquals(1, raceResults.size)
        assertFalse(registry.hasPending("tok-race"))
    }

    @Test
    fun `computeInSampleSize and computeScaledSize enforce 1280px max long edge without upscaling`() {
        assertEquals(1, FloatingImagePickerActivity.computeInSampleSize(0, 100, 1280))
        assertEquals(1, FloatingImagePickerActivity.computeInSampleSize(1280, 960, 1280))
        assertEquals(1, FloatingImagePickerActivity.computeInSampleSize(2560, 1440, 1280))
        assertEquals(2, FloatingImagePickerActivity.computeInSampleSize(2561, 1440, 1280))
        assertEquals(2, FloatingImagePickerActivity.computeInSampleSize(5120, 3840, 1280))
        assertEquals(4, FloatingImagePickerActivity.computeInSampleSize(10241, 3840, 1280))

        assertEquals(800 to 600, FloatingImagePickerActivity.computeScaledSize(800, 600, 1280))
        assertEquals(1280 to 960, FloatingImagePickerActivity.computeScaledSize(1280, 960, 1280))
        assertEquals(1280 to 720, FloatingImagePickerActivity.computeScaledSize(3840, 2160, 1280))
        assertEquals(576 to 1280, FloatingImagePickerActivity.computeScaledSize(1080, 2400, 1280))
        assertEquals(1280 to 1, FloatingImagePickerActivity.computeScaledSize(10000, 10, 1280))
    }

    @Test
    fun `stageStreamToCompressedJpeg downscales to 1280px, encodes with quality fallback, recycles bitmaps, and writes cache file`() = runTest {
        var observedSample = -1
        val triedQualities = mutableListOf<Int>()
        var hdRecycled = 0
        var scaledRecycled = 0

        val hdBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 1920
            every { height } returns 1080
            every { config } returns Bitmap.Config.ARGB_8888
            every { recycle() } answers { hdRecycled++; Unit }
        }
        val scaledBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 1280
            every { height } returns 720
            every { config } returns Bitmap.Config.ARGB_8888
            every { recycle() } answers { scaledRecycled++; Unit }
        }
        val codec = object : PickerImageCodec {
            override fun probeBounds(bytes: ByteArray): PickerImageDimensions =
                PickerImageDimensions(3840, 2160)

            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap {
                observedSample = sampleSize
                return hdBitmap
            }

            override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
                assertEquals(hdBitmap, source)
                assertEquals(1280, targetWidth)
                assertEquals(720, targetHeight)
                return scaledBitmap
            }

            override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap = source

            override fun copyToSoftware(source: Bitmap): Bitmap? = null

            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                assertEquals(scaledBitmap, bitmap)
                triedQualities.add(quality)
                // 首次质量 82 模拟超过自定义上限 1024 字节，触发降档到 72
                return if (quality >= 82) ByteArray(2048) { 0x55 } else validJpegHeader + byteArrayOf(1, 2, 3, 4)
            }
        }

        val result = FloatingImagePickerActivity.stageStreamToCompressedJpeg(
            inputStream = ByteArrayInputStream(validJpegHeader + byteArrayOf(9, 8, 7)),
            cacheDir = tmp.root,
            codec = codec,
            maxLongEdge = 1280,
            maxOutputBytes = 1024L
        )

        assertTrue("应成功落盘，实际：$result", result is PickerStagingResult.Success)
        val success = result as PickerStagingResult.Success
        assertEquals(2, observedSample)
        assertEquals(listOf(82, 72), triedQualities)
        assertEquals(1280, success.width)
        assertEquals(720, success.height)
        assertTrue(success.file.isFile)
        assertEquals(success.file.canonicalFile.parentFile, tmp.root.canonicalFile)
        assertTrue(success.file.name.startsWith("lb_picker_"))
        assertTrue(success.file.name.endsWith(".jpg"))
        assertArrayEquals(validJpegHeader + byteArrayOf(1, 2, 3, 4), success.file.readBytes())
        assertEquals(1, hdRecycled)
        assertEquals(1, scaledRecycled)
    }

    @Test
    fun `stageStreamToCompressedJpeg fails fast and cleans up temp file on empty, oversized, corrupt, or cancelled inputs`() = runTest {
        val noopCodec = object : PickerImageCodec {
            override fun probeBounds(bytes: ByteArray): PickerImageDimensions? = null
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap? = null
            override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap = source
            override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap = source
            override fun copyToSoftware(source: Bitmap): Bitmap? = null
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray = ByteArray(0)
        }

        // 1. 空输入
        val emptyRes = FloatingImagePickerActivity.stageStreamToCompressedJpeg(
            inputStream = ByteArrayInputStream(ByteArray(0)),
            cacheDir = tmp.root,
            codec = noopCodec
        )
        assertEquals("empty_source", (emptyRes as PickerStagingResult.Failure).reason)

        // 2. 超出源文件上限
        val hugeRes = FloatingImagePickerActivity.stageStreamToCompressedJpeg(
            inputStream = ByteArrayInputStream(ByteArray(128)),
            cacheDir = tmp.root,
            codec = noopCodec,
            maxSourceBytes = 64L
        )
        assertEquals("source_too_large", (hugeRes as PickerStagingResult.Failure).reason)

        // 3. 损坏图片（probeBounds 返回 null）
        val corruptRes = FloatingImagePickerActivity.stageStreamToCompressedJpeg(
            inputStream = ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)),
            cacheDir = tmp.root,
            codec = noopCodec
        )
        assertEquals("invalid_image", (corruptRes as PickerStagingResult.Failure).reason)

        // 4. cacheDir 创建失败（指向普通文件）
        val notADir = File(tmp.root, "not_a_dir").apply { writeText("x") }
        val dirFailBitmap = mockk<Bitmap>(relaxed = true) {
            every { width } returns 640
            every { height } returns 480
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val validCodec = object : PickerImageCodec {
            override fun probeBounds(bytes: ByteArray): PickerImageDimensions = PickerImageDimensions(640, 480)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap = dirFailBitmap
            override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap = source
            override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap = source
            override fun copyToSoftware(source: Bitmap): Bitmap? = null
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray = validJpegHeader
        }
        val dirFailRes = FloatingImagePickerActivity.stageStreamToCompressedJpeg(
            inputStream = ByteArrayInputStream(validJpegHeader),
            cacheDir = notADir,
            codec = validCodec
        )
        assertEquals("cache_dir_failed", (dirFailRes as PickerStagingResult.Failure).reason)

        // 5. 压缩阶段被取消：必须重抛 CancellationException、回收位图且不留临时文件
        val cacheSubDir = File(tmp.root, "cancel_cache").apply { mkdirs() }
        var recycled = 0
        val bmp = mockk<Bitmap>(relaxed = true) {
            every { width } returns 640
            every { height } returns 480
            every { config } returns Bitmap.Config.ARGB_8888
            every { recycle() } answers { recycled++; Unit }
        }
        val cancelCodec = object : PickerImageCodec {
            override fun probeBounds(bytes: ByteArray): PickerImageDimensions = PickerImageDimensions(640, 480)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap = bmp
            override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap = source
            override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap = source
            override fun copyToSoftware(source: Bitmap): Bitmap? = null
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray {
                throw CancellationException("cancelled during encode")
            }
        }
        try {
            FloatingImagePickerActivity.stageStreamToCompressedJpeg(
                inputStream = ByteArrayInputStream(validJpegHeader),
                cacheDir = cacheSubDir,
                codec = cancelCodec
            )
            fail("取消态必须重抛 CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        assertEquals(1, recycled)
        assertTrue("取消后缓存目录不得残留临时文件", cacheSubDir.listFiles().orEmpty().isEmpty())

        // 6. copyUriToCompressedCacheJpeg 拒绝非图片 MIME 且透传 SecurityException
        val context = mockk<Context>(relaxed = true)
        val resolver = mockk<android.content.ContentResolver>(relaxed = true)
        val uri = mockk<Uri>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.contentResolver } returns resolver
        every { context.cacheDir } returns cacheSubDir
        every { resolver.getType(uri) } returns "application/pdf"

        val mimeRes = FloatingImagePickerActivity.copyUriToCompressedCacheJpeg(
            context = context,
            uri = uri,
            cacheDir = cacheSubDir,
            codec = noopCodec
        )
        assertEquals("unsupported_mime", (mimeRes as PickerStagingResult.Failure).reason)

        every { resolver.getType(uri) } returns "image/jpeg"
        every { resolver.openInputStream(uri) } throws SecurityException("revoked")
        try {
            FloatingImagePickerActivity.copyUriToCompressedCacheJpeg(
                context = context,
                uri = uri,
                cacheDir = cacheSubDir,
                codec = noopCodec
            )
            fail("SecurityException 不得被静默吞掉")
        } catch (_: SecurityException) {
            // expected
        }
    }

    @Test
    fun `importStagedPickerFile saves bytes to PrivateMediaStorePort and always deletes cache temp file`() = runTest {
        val cacheDir = File(tmp.root, "picker_cache").apply { mkdirs() }
        val mediaStore = mockk<PrivateMediaStorePort>()
        val payload = validJpegHeader + byteArrayOf(10, 20, 30)
        val expectedKey = PrivateMediaKey.chatMedia("jpg")

        // 1. 成功落库并删除临时文件
        val tempOk = File(cacheDir, "lb_picker_ok.jpg").apply { writeBytes(payload) }
        coEvery { mediaStore.saveChatImageBytes(payload) } returns expectedKey
        val okOutcome = importStagedPickerFile(tempOk.absolutePath, cacheDir, mediaStore)
        assertEquals(PickerImportOutcome.Saved(expectedKey), okOutcome)
        assertFalse("导入成功后必须删除临时缓存文件", tempOk.exists())
        coVerify(exactly = 1) { mediaStore.saveChatImageBytes(payload) }

        // 2. 私有存储拒绝或 IO 异常时，仍必须删除临时文件并返回明确失败
        val tempFail = File(cacheDir, "lb_picker_fail.jpg").apply { writeBytes(payload) }
        coEvery { mediaStore.saveChatImageBytes(payload) } throws MediaImportException("图片损坏")
        val failOutcome = importStagedPickerFile(tempFail.absolutePath, cacheDir, mediaStore)
        assertTrue(failOutcome is PickerImportOutcome.Failed)
        assertEquals("store_rejected", (failOutcome as PickerImportOutcome.Failed).reason)
        assertEquals("图片损坏", failOutcome.userMessage)
        assertFalse("导入失败后仍必须删除临时缓存文件", tempFail.exists())

        // 3. 取消态重抛 CancellationException、不写入媒体库且删除临时文件
        val tempCancel = File(cacheDir, "lb_picker_cancel.jpg").apply { writeBytes(payload) }
        try {
            importStagedPickerFile(
                tempFilePath = tempCancel.absolutePath,
                cacheDir = cacheDir,
                mediaStore = mediaStore,
                isCancelled = { true }
            )
            fail("取消态必须重抛 CancellationException")
        } catch (_: CancellationException) {
            // expected
        }
        assertFalse("取消后必须删除临时缓存文件", tempCancel.exists())

        // 4. 超过 maxBytes 或空文件直接失败并清理临时文件
        val tempOversized = File(cacheDir, "lb_picker_big.jpg").apply { writeBytes(ByteArray(128)) }
        val bigOutcome = importStagedPickerFile(
            tempFilePath = tempOversized.absolutePath,
            cacheDir = cacheDir,
            mediaStore = mediaStore,
            maxBytes = 64L
        )
        assertEquals("temp_too_large", (bigOutcome as PickerImportOutcome.Failed).reason)
        assertFalse("超限临时文件必须被清理", tempOversized.exists())

        // 5. 非 cacheDir 路径拒绝导入且绝不误删外部文件
        val outsideFile = File(tmp.root, "outside.jpg").apply { writeBytes(payload) }
        val outsideOutcome = importStagedPickerFile(outsideFile.absolutePath, cacheDir, mediaStore)
        assertEquals("temp_missing", (outsideOutcome as PickerImportOutcome.Failed).reason)
        assertTrue("非 cacheDir 路径不得被误删", outsideFile.exists())
    }

    @Test
    fun `FloatingService, OverlayRendererContract, and FloatingPanel wire onUploadImage and mutual exclusion`() {
        val javaRoot = File(mainDir(), "java/com/lovebrain/app")

        val contractSrc = File(javaRoot, "service/OverlayRendererContract.kt").readText(Charsets.UTF_8)
        assertTrue(contractSrc.contains("val onUploadImage: () -> Unit = {}"))
        assertTrue(contractSrc.contains("fun onUploadedImage(mediaKey: String): Boolean"))
        assertTrue(contractSrc.contains("fun onImagePickerStateChanged(picking: Boolean)"))
        assertTrue(contractSrc.contains("fun onImagePickerFailed(message: String)"))

        val serviceSrc = File(javaRoot, "service/FloatingService.kt").readText(Charsets.UTF_8)
        assertTrue(serviceSrc.contains("onUploadImage ="))
        assertTrue(serviceSrc.contains("pickImageFromGallery()"))
        assertTrue(serviceSrc.contains("private var imagePickerJob: Job? = null"))
        assertTrue(serviceSrc.contains("screenshotJob?.isActive == true || imagePickerJob?.isActive == true"))
        assertTrue(serviceSrc.contains("canStartMediaCapture(\"screenshot\")"))
        assertTrue(serviceSrc.contains("canStartMediaCapture(\"image_picker\")"))
        assertTrue(serviceSrc.contains("renderer.onImagePickerStateChanged(true)"))
        assertTrue(serviceSrc.contains("renderer.onUploadedImage(outcome.mediaKey)"))
        assertTrue(serviceSrc.contains("renderer.onImagePickerFailed("))
        assertTrue(serviceSrc.contains("FloatingImagePickerActivity.buildLaunchIntent("))
        assertTrue(serviceSrc.contains("importStagedPickerFile("))
        assertTrue(serviceSrc.contains("imagePickerJob?.cancel()"))

        val panelSrc = File(javaRoot, "ui/floating/FloatingPanel.kt").readText(Charsets.UTF_8)
        assertTrue(panelSrc.contains("onUploadImage: () -> Unit = {}"))
        assertTrue(panelSrc.contains("onUploadImage = onUploadImage"))
    }

    @Test
    fun `onStop is removed so compression is never prematurely cancelled and configChanges protects trampoline`() = runBlocking {
        // 1. 源码与清单契约：不再复写 onStop() 提前取消，并声明 configChanges 防止旋转/分屏自毁
        val activitySrc = File(mainDir(), "java/com/lovebrain/app/service/FloatingImagePickerActivity.kt")
            .readText(Charsets.UTF_8)
        assertFalse("严禁在 onStop() 中误判取消在途选图或压图", activitySrc.contains("override fun onStop"))
        assertTrue("异常销毁兜底仍保留在 onDestroy()", activitySrc.contains("override fun onDestroy"))

        val manifestSrc = File(mainDir(), "AndroidManifest.xml").readText(Charsets.UTF_8)
        assertTrue(
            "FloatingImagePickerActivity 必须配置 configChanges 防止相册期间旋转重建",
            manifestSrc.contains("orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden")
        )

        // 2. 真实压图与单次投递流程验证
        val cacheDir = File(tmp.root, "on_stop_cache").apply { mkdirs() }
        val context = mockk<Context>(relaxed = true)
        val resolver = mockk<android.content.ContentResolver>(relaxed = true)
        val uri = mockk<Uri>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.contentResolver } returns resolver
        every { context.cacheDir } returns cacheDir
        every { resolver.getType(uri) } returns "image/jpeg"
        every { resolver.openInputStream(uri) } returns ByteArrayInputStream(validJpegHeader + byteArrayOf(1, 2, 3))

        val bmp = mockk<Bitmap>(relaxed = true) {
            every { width } returns 640
            every { height } returns 480
            every { config } returns Bitmap.Config.ARGB_8888
        }
        val slowCodec = object : PickerImageCodec {
            override fun probeBounds(bytes: ByteArray): PickerImageDimensions = PickerImageDimensions(640, 480)
            override fun decodeSampled(bytes: ByteArray, sampleSize: Int): Bitmap = bmp
            override fun scaleBitmap(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap = source
            override fun rotateBitmap(source: Bitmap, rotationDegrees: Int): Bitmap = source
            override fun copyToSoftware(source: Bitmap): Bitmap? = null
            override fun compressJpeg(bitmap: Bitmap, quality: Int): ByteArray = validJpegHeader
        }

        val tokenOk = "tok-onstop-race"
        val received = mutableListOf<ImagePickerResult>()
        FloatingImagePickerActivity.callbackRegistry.register(tokenOk) { result ->
            received.add(result)
        }
        val staged = FloatingImagePickerActivity.stagePickedUri(context, uri, cacheDir, slowCodec)
        val deliveredOk = FloatingImagePickerActivity.deliverStagedResult(
            result = staged,
            tryDeliver = { pending -> FloatingImagePickerActivity.callbackRegistry.deliver(tokenOk, pending) }
        )
        assertTrue("正常选图必须交付成功", deliveredOk)
        assertTrue("正常选图必须交付 Selected，实际：$staged", staged is ImagePickerResult.Selected)
        val stagedFile = File((staged as ImagePickerResult.Selected).tempFilePath)
        assertTrue("交付成功后临时 JPEG 必须存在供 Service 消费", stagedFile.isFile)
        assertArrayEquals(validJpegHeader, stagedFile.readBytes())
        assertEquals(listOf<ImagePickerResult>(staged), received)
    }

    @Test
    fun `deliverStagedResult deletes temp file whenever callbackRegistry deliver returns false`() {
        val registry = PickerCallbackRegistry(clockMs = { 100_000L })
        val cacheDir = File(tmp.root, "undelivered_cache").apply { mkdirs() }

        // 1. Service 已销毁或 token 已撤销：deliver 返回 false，必须立即删除临时文件
        val orphanTemp = File(cacheDir, "lb_picker_orphan.jpg").apply { writeBytes(validJpegHeader) }
        assertTrue(orphanTemp.isFile)
        val deliveredOrphan = FloatingImagePickerActivity.deliverStagedResult(
            result = ImagePickerResult.Selected(orphanTemp.absolutePath),
            tryDeliver = { pending -> registry.deliver("dead-service-token", pending) },
            deleteTempFile = { path ->
                val deleted = File(path).delete()
                assertTrue("未交付的临时文件必须成功删除", deleted)
            }
        )
        assertFalse(deliveredOrphan)
        assertFalse("callbackRegistry.deliver 返回 false 后不得残留 lb_picker_*.jpg", orphanTemp.exists())

        // 2. 竞态下 AtomicBoolean 已被提前消费：tryDeliver 返回 false，同样必须立即删除临时文件
        val raceTemp = File(cacheDir, "lb_picker_race.jpg").apply { writeBytes(validJpegHeader) }
        var callbackCount = 0
        val tryDeliverOnce = registry.register("race-deliver-token") { callbackCount++ }
        assertTrue(tryDeliverOnce(ImagePickerResult.Cancelled))
        val deliveredAfterRace = FloatingImagePickerActivity.deliverStagedResult(
            result = ImagePickerResult.Selected(raceTemp.absolutePath),
            tryDeliver = { pending ->
                tryDeliverOnce(pending) && registry.deliver("race-deliver-token", pending)
            },
            deleteTempFile = { path -> File(path).delete() }
        )
        assertFalse(deliveredAfterRace)
        assertEquals(1, callbackCount)
        assertFalse("竞态未交付时同样不得残留临时文件", raceTemp.exists())

        // 3. Service 存活且 deliver 返回 true：保留临时文件交由 Service 消费并删除
        val liveTemp = File(cacheDir, "lb_picker_live.jpg").apply { writeBytes(validJpegHeader) }
        val liveResults = mutableListOf<ImagePickerResult>()
        registry.register("live-service-token") { liveResults.add(it) }
        val deliveredLive = FloatingImagePickerActivity.deliverStagedResult(
            result = ImagePickerResult.Selected(liveTemp.absolutePath),
            tryDeliver = { pending -> registry.deliver("live-service-token", pending) },
            deleteTempFile = { path -> File(path).delete() }
        )
        assertTrue(deliveredLive)
        assertEquals(listOf<ImagePickerResult>(ImagePickerResult.Selected(liveTemp.absolutePath)), liveResults)
        assertTrue("成功交付给存活 Service 时不得在跳板侧提前删除临时文件", liveTemp.isFile)
    }

    @Test
    fun `markLaunched fires onLaunched once without consuming pending picker token`() {
        val registry = PickerCallbackRegistry(clockMs = { 100_000L })
        var launchedCount = 0
        val results = mutableListOf<ImagePickerResult>()

        registry.register(
            requestToken = "launch-guard-token",
            onLaunched = { launchedCount++ }
        ) { results.add(it) }

        assertTrue(registry.markLaunched("launch-guard-token"))
        assertFalse("重复 markLaunched 必须幂等忽略", registry.markLaunched("launch-guard-token"))
        assertEquals(1, launchedCount)
        assertTrue("markLaunched 后 token 必须保持 pending 等待用户完成选图", registry.hasPending("launch-guard-token"))
        assertTrue(results.isEmpty())

        assertTrue(registry.deliver("launch-guard-token", ImagePickerResult.Selected("/tmp/late.jpg")))
        assertEquals(listOf<ImagePickerResult>(ImagePickerResult.Selected("/tmp/late.jpg")), results)
        assertFalse(registry.markLaunched("launch-guard-token"))
    }

    @Test
    fun `pickImageFromGallery keeps overlay visible until trampoline launches and falls back to GetContent`() {
        val serviceSrc = File(mainDir(), "java/com/lovebrain/app/service/FloatingService.kt")
            .readText(Charsets.UTF_8)
        val pickerMethodStart = serviceSrc.indexOf("private fun pickImageFromGallery()")
        assertTrue("找不到 pickImageFromGallery()", pickerMethodStart >= 0)
        val pickerMethod = serviceSrc.substring(pickerMethodStart, serviceSrc.indexOf("private fun tempHide()", pickerMethodStart))

        val releaseIdx = pickerMethod.indexOf("releasePanelInputs(reason = \"image_picker\")")
        val onLaunchedIdx = pickerMethod.indexOf("onLaunched =")
        val hideIdx = pickerMethod.indexOf("prepareTransientHide(\"image_picker\")")
        val startActivityIdx = pickerMethod.indexOf("startActivity(launchIntent)")

        assertTrue("拉起相册前必须先释放输入焦点与工具栏", releaseIdx in 0 until startActivityIdx)
        assertTrue("瞬隐悬浮窗必须延后到跳板 onLaunched 回调内执行，避免 startActivity 前丢失可见悬浮窗豁免", hideIdx > onLaunchedIdx)
        assertFalse(
            "相册选图不得在 startActivity 前等待截屏隐藏帧",
            pickerMethod.contains("awaitScreenshotHideFrames")
        )
        assertTrue(
            "未进入瞬隐态时退出不得误走 restoreAfterScreenshot 降级为悬浮球",
            pickerMethod.contains("val needsRestore = panel.isHiddenForScreenshotState || bubble.isHiddenForScreenshotState")
        )

        val activitySrc = File(mainDir(), "java/com/lovebrain/app/service/FloatingImagePickerActivity.kt")
            .readText(Charsets.UTF_8)
        assertTrue("缺少系统 PhotoPicker 时需回退 GetContent", activitySrc.contains("ActivityResultContracts.GetContent()"))
        assertTrue("需捕获 ActivityNotFoundException 触发回退", activitySrc.contains("catch (e: ActivityNotFoundException)"))
    }
}
