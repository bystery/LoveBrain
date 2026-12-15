package com.lovebrain.app.ui.profile

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.MediaImportException
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.LocalKnowledgeImageDispatcher
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.ProfileViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class ProfileRouteTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var dispatcher: TestDispatcher
    private lateinit var repository: TestProfileRepository
    private lateinit var viewModel: ProfileViewModel
    private val theme = mutableStateOf(ThemeId.DEFAULT)
    private val registry = object : ActivityResultRegistry() {
        val requestCodeByContract = mutableMapOf<String, Int>()

        override fun <I, O> onLaunch(
            requestCode: Int,
            contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
            input: I,
            options: androidx.core.app.ActivityOptionsCompat?
        ) {
            requestCodeByContract[contract::class.java.name] = requestCode
        }

        fun deliver(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
            assertTrue("请求码 $requestCode 上没有注册的回调", dispatchResult(requestCode, resultCode, data))
        }
    }
    private val registryOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry: ActivityResultRegistry get() = this@ProfileRouteTest.registry
    }

    @Before
    fun setUp() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        repository = TestProfileRepository()
        viewModel = ProfileViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `empty profile renders under all five themes`() {
        mount()
        ThemeId.entries.forEach { themeId ->
            theme.value = themeId
            // 预设头像同样铺得满封面：没有照片的空资料，封面也必须能点开（与 VM 侧放开后的口径一致）
            rule.onNodeWithTag("profile_cover").assertIsDisplayed().assertHasClickAction()
            rule.onNodeWithTag("profile_category_tags").assertIsDisplayed()
            rule.onNodeWithText("我的资料").assertIsDisplayed()
            rule.onNodeWithTag("profile_picker_mbti").assertIsDisplayed()
        }
    }

    @Test
    fun `profile sheets drive the shell modal state until closed`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        assertModal("profile_base_sheet")
        close()

        rule.onNodeWithTag("profile_category_tags").performClick()
        assertModal("profile_category_sheet")
        close()

        rule.onNodeWithTag("profile_picker_mbti").performScrollTo().performClick()
        assertModal("profile_asset_sheet")
        close()
    }

    @Test
    fun `invalid age stays open and an intro preset fills and saves the draft`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("年龄").performScrollTo().performTextReplacement("999")
        rule.onNodeWithTag("profile_save").performClick()
        drain()
        rule.onNodeWithTag("profile_save_error").assertIsDisplayed()
        assertTrue(viewModel.uiState.value.hasOpenModal)

        rule.onNodeWithContentDescription("年龄").performScrollTo().performTextReplacement("28")
        rule.onNodeWithTag("profile_intro").performScrollTo()
        rule.onNodeWithTag("profile_intro_preset_0").assertIsDisplayed().performClick()
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor
        assertEquals(ProfileCatalog.introPresets.first(), editor.draft.intro)
        rule.onNodeWithTag("profile_save").performClick()
        drain()
        assertEquals("28", repository.state.value.ageText)
        assertEquals(ProfileCatalog.introPresets.first(), repository.state.value.intro)
        assertFalse(viewModel.uiState.value.hasOpenModal)
    }

    @Test
    fun `custom option is guarded and stays local until category save`() {
        mount()
        rule.onNodeWithTag("profile_category_interests").performScrollTo().performClick()
        rule.onNodeWithTag("profile_custom_culture").performClick()
        val input = rule.onNodeWithContentDescription("输入自定义选项")
        input.performTextReplacement("阅读")
        rule.onNodeWithText("添加").performClick()
        rule.onNodeWithText("这个选项已存在。").assertIsDisplayed()
        input.performTextReplacement("皮影戏")
        rule.onNodeWithText("添加").performClick()

        assertEquals(emptyMap<String, List<String>>(), repository.state.value.customOptions)
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.CategoryEditor
        assertEquals(listOf("皮影戏"), editor.choices["culture"])

        rule.onNodeWithTag("profile_save").performClick()
        drain()
        assertEquals(listOf("皮影戏"), repository.state.value.customOptions["interests:culture"])
        assertEquals(listOf("皮影戏"), repository.state.value.choices["interests"]?.get("culture"))
    }

    @Test
    fun `failed personality selection shows the view model effect and keeps the picker open`() {
        repository.failure = "资料暂时无法写入"
        mount()
        rule.onNodeWithTag("profile_picker_mbti").performClick()
        rule.onNodeWithTag("profile_asset_INTJ").performClick()
        drain()
        rule.onNodeWithText("资料暂时无法写入").assertIsDisplayed()
        assertTrue(viewModel.uiState.value.hasOpenModal)
    }

    @Test
    fun `downward drag on the personal cover expands it`() {
        mountWithPhoto()
        rule.onNodeWithTag("profile_cover").performTouchInput {
            swipeDown(startY = height * 0.1f, endY = height * 0.9f)
        }
        drain()
        assertTrue(viewModel.uiState.value.coverExpanded)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `upward drag returns the expanded personal cover to the identity`() {
        mountWithPhoto()
        val cover = rule.onNodeWithTag("profile_cover")
        cover.performClick()
        drain()
        assertTrue(viewModel.uiState.value.coverExpanded)
        rule.onNodeWithText("编辑资料").assertIsDisplayed()

        cover.performTouchInput { swipeUp(startY = height * 0.75f, endY = height * 0.35f) }
        drain()
        assertFalse(viewModel.uiState.value.coverExpanded)
        rule.onNodeWithText("我的资料").assertIsDisplayed()
    }

    @Test
    fun `selecting a preset avatar saves and keeps the profile cover expandable`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("默认头像 2").performClick()
        rule.onNodeWithTag("profile_save").performClick()
        drain()

        assertEquals(1, repository.state.value.avatarIndex)
        assertFalse(viewModel.uiState.value.hasOpenModal)
        drain()
        rule.onNodeWithTag("profile_cover").assertHasClickAction()
        viewModel.dispatch(ProfileIntent.SetCoverExpanded(true))
        assertTrue(viewModel.uiState.value.coverExpanded)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w390dp-h1100dp-normal-long-notround-any-xhdpi")
    fun `short profile fills the bottom of a tall viewport with paper`() {
        mount()

        val route = rule.onNodeWithTag("profile_route").fetchSemanticsNode().boundsInRoot
        val tail = rule.onNodeWithTag("profile_paper_tail").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue(tail.height > 0f)
        assertEquals(route.width, tail.width, 0f)
        assertEquals(route.bottom, tail.bottom, 0f)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h260dp-normal-notround-any-xhdpi")
    fun `scrolling into the panels requests dark status bar icons`() {
        val reports = mutableListOf<Boolean>()
        mount(onStatusBarDarkIconsChange = { reports.add(it) })
        assertEquals(false, reports.last())

        rule.onNodeWithTag("profile_category_habits").performScrollTo()
        rule.waitForIdle()
        assertEquals(true, reports.last())
    }

    @Test
    @Config(qualifiers = "zh-rCN-w900dp-h1000dp-large-notround-any-xhdpi")
    fun `tablet centers and caps both content and sheet widths`() {
        mount()
        val route = rule.onNodeWithTag("profile_route").fetchSemanticsNode().boundsInRoot
        val cover = rule.onNodeWithTag("profile_cover").fetchSemanticsNode().boundsInRoot
        assertTrue(cover.width < route.width)
        assertEquals(route.center.x, cover.center.x, 1f)

        rule.onNodeWithText("编辑资料").performClick()
        assertModal("profile_base_sheet")
        val sheet = rule.onNodeWithTag("profile_base_sheet").fetchSemanticsNode().boundsInRoot
        assertTrue(sheet.width < cover.width)
        assertEquals(route.center.x, sheet.center.x, 1f)
    }

    @Test
    fun `cover intent expands and collapses a profile with a preset avatar`() {
        mount()
        // 预设头像同样铺得满封面：没有照片也必须能展开
        viewModel.dispatch(ProfileIntent.SetCoverExpanded(true))
        assertTrue(viewModel.uiState.value.coverExpanded)
        viewModel.dispatch(ProfileIntent.SetCoverExpanded(false))
        assertFalse(viewModel.uiState.value.coverExpanded)
    }

    @Test
    fun `changing the avatar identity collapses an expanded cover`() {
        // 换成自定义照片那一步会让头像组件去取图：relaxed 桩按「照片读不到」返回 null，
        // 这是产品本就处理的路径；本用例只验证「头像标识变了 → 封面收回」
        mount(media = mockk(relaxed = true))
        viewModel.dispatch(ProfileIntent.SetCoverExpanded(true))
        assertTrue(viewModel.uiState.value.coverExpanded)

        // 同一头像的资料重发（改名字）不该把展开着的封面收回去
        repository.state.value = repository.state.value.copy(name = "新名字")
        drain()
        assertTrue("只改资料不动头像，封面保持展开", viewModel.uiState.value.coverExpanded)

        // 换预设头像：封面收回，让人看见新头像
        repository.state.value = repository.state.value.copy(avatarIndex = 3)
        drain()
        assertFalse("换了头像，展开着的封面必须收回", viewModel.uiState.value.coverExpanded)

        // 换成自定义照片同理
        viewModel.dispatch(ProfileIntent.SetCoverExpanded(true))
        assertTrue(viewModel.uiState.value.coverExpanded)
        repository.state.value = repository.state.value.copy(photoPath = "self_1.jpg")
        drain()
        assertFalse(viewModel.uiState.value.coverExpanded)
    }

    @Test
    fun `system photo pick failure displays prominent inline error in base editor`() {
        val media = mockk<PrivateMediaStorePort>()
        every { media.openAvatar(any()) } returns null
        coEvery { media.saveAvatar(any()) } throws MediaImportException("图片读取失败，请重试。")
        mount(media = media, registryOwner = registryOwner)

        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithTag("profile_avatar_rail").performScrollToNode(hasContentDescription("上传自定义照片"))
        rule.onNodeWithContentDescription("上传自定义照片").performClick()
        drain()

        val pickContract = "androidx.activity.result.contract.ActivityResultContracts\$PickVisualMedia"
        val code = checkNotNull(registry.requestCodeByContract[pickContract]) {
            "未触发系统选图请求"
        }
        registry.deliver(
            code,
            android.app.Activity.RESULT_OK,
            android.content.Intent().apply { data = android.net.Uri.parse("content://test.media/bad_photo") }
        )
        drain()

        rule.onNodeWithTag("profile_photo_error").assertIsDisplayed()
        rule.onNodeWithText("图片读取失败，请重试。").assertIsDisplayed()
    }

    // ═══════════ 关闭抽屉的脏检查确认 ═══════════

    /**
     * How it breaks red：把 `ProfileViewModel.requestClose` 改回直接关闭
     * ⇒ 第三步后抽屉已经没了，`profile_discard_confirm` 找不到。
     */
    @Test
    fun `closing the editor after an edit asks first and keeps the draft when the user stays`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("昵称").performScrollTo().performTextReplacement("阿明")
        assertEquals("阿明", (viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor).draft.name)

        // 误触关闭钮：不得直接丢
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertIsDisplayed()
        // 抽屉还开着（没被关掉），但在确认层之下必须对读屏让位：语义树里找不到它
        assertTrue(viewModel.uiState.value.hasOpenModal)
        assertTrue(viewModel.uiState.value.sheet is ProfileSheetMode.BaseEditor)
        rule.onNodeWithTag("profile_base_sheet").assertDoesNotExist()

        rule.onNodeWithTag("profile_discard_keep").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertDoesNotExist()
        val kept = viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor
        assertEquals("选择留下后草稿必须原样还在", "阿明", kept.draft.name)
        // 继续编辑：确认层一收，抽屉立刻恢复可触达
        rule.onNodeWithTag("profile_base_sheet").assertIsDisplayed()

        // 再关一次并明确放弃：这次才真的关
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_ok").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertDoesNotExist()
        rule.onNodeWithTag("profile_base_sheet").assertDoesNotExist()
        assertFalse(viewModel.uiState.value.hasOpenModal)
        assertEquals("", repository.state.value.name)
    }

    /**
     * 确认层弹出期间，被它盖住的两层（底页、抽屉）都必须对读屏让位。
     *
     * How it breaks red：去掉 `ProfileRoute` 里挂在抽屉 `AnimatedContent` 上的条件 `clearAndSetSemantics`
     * ⇒ 抽屉的「保存修改 / 关闭」回到语义树，`profile_base_sheet`、`profile_save` 重新找得到，
     * 「确认层之外无可点节点」也不再成立。底页那一侧由 `ProfileScreen` 的 `hasOpenModal` 分支负责，
     * 本用例一并钉住，免得两边各修各的又漏掉一层。
     */
    @Test
    fun `the discard confirmation is the only reachable layer for accessibility`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("昵称").performScrollTo().performTextReplacement("阿明")
        viewModel.dispatch(ProfileIntent.CloseSheet)
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertIsDisplayed()

        // 整棵树里所有可点节点都必须属于确认层：底页的编辑胶囊、抽屉的保存 / 关闭全都让位。
        // 钉「归属」而不是钉数量——确认层自身带点击动作的节点有 4 个（遮罩、卡片各一个吃点击的空 clickable + 两个按钮）。
        // 遮罩节点自己就挂着 tag，不是自己的祖先：归属判定把它并进来。
        val discardConfirmLayer = hasTestTag("profile_discard_confirm") or hasAnyAncestor(hasTestTag("profile_discard_confirm"))
        val outside = rule.onAllNodes(hasClickAction() and !discardConfirmLayer)
        assertTrue(
            "确认层之外仍有可触达的节点：\n" + outside.fetchSemanticsNodes().joinToString("\n") { it.config.toString() },
            outside.fetchSemanticsNodes().isEmpty()
        )
        // 自身带 tag 的那层容器不是自己的祖先，单独确认它也属于确认层
        rule.onAllNodes(hasClickAction() and hasTestTag("profile_discard_confirm")).assertCountEquals(1)
        rule.onNodeWithTag("profile_discard_keep").assertIsDisplayed()
        rule.onNodeWithTag("profile_discard_ok").assertIsDisplayed()
        rule.onNodeWithTag("profile_base_sheet").assertDoesNotExist()
        rule.onNodeWithTag("profile_save").assertDoesNotExist()
        // 继续编辑：确认层一收，抽屉立刻恢复可触达（清除是条件性的，不是常驻）
        rule.onNodeWithTag("profile_discard_keep").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertDoesNotExist()
        rule.onNodeWithTag("profile_base_sheet").assertIsDisplayed()
    }

    /** 返回键：确认层在最上层，按下等于「继续编辑」，而不是把抽屉连同修改一起关掉。 */
    @Test
    fun `the back key on the discard confirmation keeps the editor open`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("昵称").performScrollTo().performTextReplacement("阿明")
        viewModel.dispatch(ProfileIntent.CloseSheet)
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertIsDisplayed()

        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()

        rule.onNodeWithTag("profile_discard_confirm").assertDoesNotExist()
        rule.onNodeWithTag("profile_base_sheet").assertIsDisplayed()
        assertEquals("阿明", (viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor).draft.name)
    }

    /** 没改过：关闭直接关，不弹确认（否则每次关抽屉都要多点一下）。 */
    @Test
    fun `closing an untouched editor does not show the discard confirmation`() {
        mount()
        rule.onNodeWithText("编辑资料").performClick()
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertDoesNotExist()
        rule.onNodeWithTag("profile_base_sheet").assertDoesNotExist()
    }

    /** 分类编辑器同样受保护：勾了选项再关，先确认。 */
    @Test
    fun `closing a category editor with a selection asks first`() {
        mount()
        rule.onNodeWithTag("profile_category_interests").performScrollTo().performClick()
        // 「电影」在兴趣爱好三类里只出现一次（「阅读」同时在 culture 与 weekend，按文本定位会撞）
        rule.onNodeWithText("电影").performScrollTo().performClick()
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        rule.onNodeWithTag("profile_discard_confirm").assertIsDisplayed()

        rule.onNodeWithTag("profile_discard_ok").performClick()
        drain()
        rule.onNodeWithTag("profile_category_sheet").assertDoesNotExist()
        assertEquals(emptyMap<String, List<String>>(), repository.state.value.choices)
    }

    private fun mountWithPhoto() {
        val key = "lb_avatar_test.png"
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888)
        val output = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        bitmap.recycle()
        val media = mockk<PrivateMediaStorePort>()
        every { media.openAvatar(key) } answers { output.toByteArray().inputStream() }
        repository.state.value = UserProfile(photoPath = key)
        mount(media)
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodes(hasTestTag("profile_cover") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun mount(
        media: PrivateMediaStorePort = mockk(),
        registryOwner: ActivityResultRegistryOwner? = null,
        onStatusBarDarkIconsChange: (Boolean) -> Unit = {}
    ) {
        val providers = buildList<ProvidedValue<*>> {
            add(LocalPrivateMediaStore provides media)
            add(LocalKnowledgeImageDispatcher provides dispatcher)
            if (registryOwner != null) add(LocalActivityResultRegistryOwner provides registryOwner)
        }
        rule.setContent {
            CompositionLocalProvider(*providers.toTypedArray()) {
                LoveBrainTheme(theme.value) { ProfileRoute(viewModel, onStatusBarDarkIconsChange) }
            }
        }
        drain()
    }

    private fun close() {
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        assertFalse(viewModel.uiState.value.hasOpenModal)
    }

    private fun assertModal(tag: String) {
        drain()
        rule.onNodeWithTag(tag).assertIsDisplayed()
        assertTrue(viewModel.uiState.value.hasOpenModal)
    }

    private fun drain() {
        dispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }
}

internal class TestProfileRepository : ProfileRepository {
    val state = MutableStateFlow(UserProfile())
    var failure: String? = null
    /** 非 null 时 [saveProfile] 直接抛出该异常，模拟磁盘满 / 数据库锁等仓库级故障。 */
    var saveException: RuntimeException? = null

    override fun observeProfile() = state
    override suspend fun getProfile() = state.value
    override suspend fun saveProfile(profile: UserProfile): CommitResult {
        saveException?.let { throw it }
        failure?.let { return CommitResult.Failure(it) }
        state.value = profile
        return CommitResult.Success
    }
}
