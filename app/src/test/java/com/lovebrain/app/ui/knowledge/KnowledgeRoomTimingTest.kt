package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.data.media.PrivateMediaStore
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 用**真实 Room** 验证知识库路由里的异步时序。
 *
 * 同步的假仓库更新 `MutableStateFlow` 时不挂起，写库与界面回流在同一帧完成，永远暴露不了
 * 「写库已成功、快照还没回流」这段真实设备上必然存在的空窗。这里的 Room 查询执行器换成了手动放行的
 * [ManualExecutor]：写库立刻生效，但界面要等放行才看到新引用。误删就发生在放行之前。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class KnowledgeRoomTimingTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher
    private lateinit var room: RealRoom
    private lateinit var viewModel: KnowledgeViewModel

    /**
     * 测试自己掌握的活动结果注册表：系统选择器的回调由测试在这里派发。
     *
     * 不真的启动系统界面。`onLaunch` 记下每种合约最近一次发起时拿到的请求码，
     * 之后用公开的 [ActivityResultRegistry.dispatchResult] 把结果送回去——走的是与真机完全相同的回调路径。
     */
    private val registry = object : ActivityResultRegistry() {
        private val requestCodeByContract = mutableMapOf<String, Int>()
        /** 每种合约被发起的次数：夹具自检用。 */
        val launchCount = mutableMapOf<String, Int>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: ActivityResultContract<I, O>,
            input: I,
            options: androidx.core.app.ActivityOptionsCompat?
        ) {
            requestCodeByContract[contract::class.java.name] = requestCode
            launchCount.merge(contract::class.java.name, 1, Int::plus)
        }

        /** 让指定合约最近一次发起的请求以 [resultCode] + [data] 返回。 */
        fun deliver(contractName: String, resultCode: Int, data: Intent?) {
            val code = checkNotNull(requestCodeByContract[contractName]) {
                "没有待返回的 $contractName 请求；已发起：${launchCount.keys}"
            }
            assertTrue("请求码 $code 上没有注册的回调", dispatchResult(code, resultCode, data))
        }
    }

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        // 框架在 getType / openFile 之前都会校验来访 URI，校验要读 provider 的 Context；
        // attachInfo 是给它附上 Context 的正规入口，不走它 provider 就是个没有上下文的空壳
        media.attachInfo(
            app,
            android.content.pm.ProviderInfo().apply { authority = media.authority; exported = true }
        )
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(media.authority, media)
    }

    @After
    fun tearDown() {
        room.close()
        Dispatchers.resetMain()
    }

    /** 应用私有目录里本层前缀的文件，按名字排序。 */
    private fun ownedFiles(): Set<String> =
        File(app.filesDir, "media/avatars").list().orEmpty().filter(PrivateMediaKey::isAvatar).toSet()

    private fun mount(content: @androidx.compose.runtime.Composable () -> Unit = {
        LoveBrainTheme { KnowledgeRoute(viewModel = viewModel) }
    }) {
        viewModel = KnowledgeViewModel(
            repository = room.repository,
            savePerson = SavePersonUseCase(room.repository),
            personContext = mockk<PersonContextRepository> {
                every { selectedPerson } returns MutableStateFlow(null)
                coEvery { remember(any()) } returns CommitResult.Success
            },
            candidates = object : ReplyCandidateRepository {
                override fun observeForPerson(id: PersonId): Flow<List<ReplyCandidate>> = MutableStateFlow(emptyList())
                override suspend fun updateFeedback(id: com.lovebrain.app.model.CandidateId, feedback: com.lovebrain.app.model.CandidateFeedback) = CommitResult.Success
            },
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            archive = mockk<KnowledgeArchivePort>(),
            appScope = kotlinx.coroutines.MainScope()
        )
        val privateMedia = PrivateMediaStore(app, room.db)
        rule.setContent {
            CompositionLocalProvider(
                LocalActivityResultRegistryOwner provides registryOwner,
                LocalPrivateMediaStore provides privateMedia
            ) { content() }
        }
        // 首帧的查询也要放行，列表才出得来
        drain()
    }

    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry get() = this@KnowledgeRoomTimingTest.registry
    }

    /** 推进协程，并把 Room 排队的查询任务全部放行。 */
    private fun drain(releaseQueries: Boolean = true) {
        mainDispatcher.scheduler.advanceUntilIdle()
        if (releaseQueries) {
            room.queries.runAll()
            mainDispatcher.scheduler.advanceUntilIdle()
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
    }

    /**
     * 一个真实的内容提供器：只负责回答「这个 URI 是什么类型」。
     * `importPickedPhoto` 第一步走 `contentResolver.getType`，影子解析器只有查到已注册的 provider
     * 才会把问题转给它；没有 provider 就答 null，产品会判成不支持的类型。
     */
    private class MediaProvider : android.content.ContentProvider() {
        private val mimes = mutableMapOf<String, String>()
        var authority = "test.media"

        fun add(name: String, mime: String): Uri {
            mimes[name] = mime
            return Uri.parse("content://$authority/$name")
        }

        override fun getType(uri: Uri): String? = mimes[uri.lastPathSegment]

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): android.database.Cursor? = null
        override fun insert(uri: Uri, values: android.content.ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    }

    private val media = MediaProvider()

    /** 一张 4×4 的真实 PNG：选图回调要经 BitmapFactory 真解码，假字节过不了。 */
    private fun onePixelPng(): ByteArray {
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private val pickVisualMedia = "androidx.activity.result.contract.ActivityResultContracts\$PickVisualMedia"

    /** 让系统相册返回一张真实图片。字节经官方影子入口供给：`openInputStream` 先查已注册的流，查到就直接返回。 */
    private fun pickPhoto(bytes: ByteArray = onePixelPng()) {
        val uri = media.add("photo_${System.nanoTime()}", "image/png")
        val resolver = org.robolectric.Shadows.shadowOf(app.contentResolver)
        resolver.registerInputStreamSupplier(uri) { bytes.inputStream() }
        registry.deliver(pickVisualMedia, android.app.Activity.RESULT_OK, Intent().apply { data = uri })
    }

    /**
     * 等真实 IO 落盘。`importPickedPhoto` 跑在真实的 `Dispatchers.IO` 上，不受测试调度器控制，
     * 而「文件已写出来」是 IO 线程自己完成的事实，不需要主线程参与。
     *
     * Why 这里绝不碰 Compose（不 `waitForIdle`、不读语义树）：IO 协程写完要切回主线程才能收尾，
     * 而等待 Compose 空闲会独占主线程——两者互相等，直接挂死。只轮询文件系统，等到了再交给 [drain]。
     */
    private fun awaitOwnedFiles(count: Int, timeoutMillis: Long = 5_000): Set<String> {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val files = ownedFiles()
            if (files.size >= count) return files
            Thread.sleep(20)
        }
        throw AssertionError("等了 ${timeoutMillis}ms 私有目录里仍有 ${ownedFiles().size} 个文件，期望至少 $count 个")
    }

    private suspend fun seedPerson(id: String, name: String) {
        room.repository.savePerson(com.lovebrain.app.model.PersonDraft(id = PersonId(id), name = name), markManual = false)
    }

    /** 头像横轨唯一可辨：带水平滚动轴（竖向正文只有竖轴），且后代里有上传钮。 */
    private val avatarRail = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange) and
        hasAnyDescendant(hasContentDescription("上传照片"))

    /** 把头像横轨滚到底，末尾的上传钮才进屏；滚不到就是夹具失效，直接抛。 */
    private fun scrollRailToEnd() {
        val rail = rule.onNode(avatarRail, useUnmergedTree = true).fetchSemanticsNode()
        val max = rail.config[SemanticsProperties.HorizontalScrollAxisRange].maxValue()
        val accepted = rail.config[SemanticsActions.ScrollBy].action?.invoke(max, 0f)
        rule.mainClock.advanceTimeBy(3_000)
        rule.waitForIdle()
        val value = rule.onNode(avatarRail, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.HorizontalScrollAxisRange].value()
        check(accepted == true && value >= max) { "夹具失效：横轨没滚到底，accepted=$accepted value=$value max=$max" }
    }

    // ———————————————— 问题 1：快照回流空窗里的头像误删 ————————————————

    /**
     * 库里已有别人物（快照就绪闸门为真）→ 选图 → 保存。
     * 写库立刻成功、编辑器立刻关闭，但快照回流被闸住：这几帧里新头像还不在快照里。
     * 台账必须把它当「等确认」而不是孤儿。
     */
    @Test
    fun `a freshly saved avatar survives the window before the snapshot flows back`() {
        room = RealRoom()
        kotlinx.coroutines.runBlocking { seedPerson("p_seed", "占位") }
        mount()
        // 首屏：让初始查询回流，列表里能看到占位人物，快照就绪闸门为真
        rule.onNodeWithTag(KnowledgeTags.ADD_PERSON).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()

        // 发起选图。上传钮在头像横轨末尾（12 张立绘 + 上传钮 ≈ 712dp，可视约 312dp），平时在屏外。
        // performClick() 在 Android 上是**真实触摸**：节点被裁剪成零面积时，触摸落在 (0,0) 的遮罩上，
        // 抽屉因「没输入过」被直接关掉。所以先让横轨滚到底（无障碍的 ScrollBy 动作，与读屏软件
        // 替用户滚动是同一条路），再证明钮有可点的面积，最后用真实触摸点它。
        // （不用 performScrollTo：它按裁剪后的边界判断「已在视口内」，被完全裁掉的节点反而滚不动）
        val upload = rule.onNodeWithContentDescription("上传照片")
        scrollRailToEnd()
        drain()
        val area = upload.fetchSemanticsNode().boundsInRoot
        assertTrue("夹具前提：上传钮必须在屏内，实际边界 $area", area.width > 0 && area.height > 0)
        upload.assertIsDisplayed()
        upload.performClick()
        drain()
        assertEquals(
            "点上传钮后编辑器必须还开着；实际 ${viewModel.uiState.value.editor}",
            true,
            viewModel.uiState.value.editor is EditorState.New
        )
        assertEquals(
            "点上传钮必须真的向注册表发起 PickVisualMedia",
            1,
            registry.launchCount[pickVisualMedia]
        )
        // 系统选择器返回一张真实图片。导入跑在真实 IO 线程上，等它落盘
        pickPhoto()
        val staged = awaitOwnedFiles(1).single()
        assertTrue("选图后必须已落成私有文件：$staged", PrivateMediaKey.isAvatar(staged))
        // 文件是 IO 线程写的；登记台账、把照片回写草稿是它切回主线程之后才做的，先让这两步落地
        drain(releaseQueries = false)

        rule.onNodeWithContentDescription("给 TA 起个名字").performTextReplacement("阿澈")
        drain(releaseQueries = false)
        // 前提：保存钮没有被禁用，说明选图流程已收尾、名字已生效（选图中 / 名字为空时它都会被禁用）
        val saveButton = rule.onNodeWithTag(KnowledgeTags.EDITOR_SAVE)
        assertTrue(
            "夹具前提：保存钮必须可用（选图已收尾且名字已生效）",
            saveButton.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled).not()
        )
        saveButton.performClick()
        // 写库成功、编辑器关闭；查询仍未放行，快照里还没有新头像
        drain(releaseQueries = false)

        assertEquals(EditorState.Closed, viewModel.uiState.value.editor)
        assertTrue(
            "快照回流之前不得删除刚保存的头像，剩余文件：${ownedFiles()}",
            staged in ownedFiles()
        )

        // 放行回流：新头像进入快照，被确认为持久引用。新人物的 id 由仓库生成，从快照里读。
        // 这一行本身就是「照片确实落库」的证据：created 是 Room 查询回流出来的真实行
        drain()
        assertTrue(staged in ownedFiles())
        val created = viewModel.uiState.value.snapshot.people.single { it.name == "阿澈" }
        assertEquals(staged, created.photoPath)
    }
}
