package com.lovebrain.app.ui.profile

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.ui.knowledge.LocalKnowledgeImageDispatcher
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.ProfileViewModel
import io.mockk.mockk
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class, sdk = [35], qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi")
class ProfileRouteTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var dispatcher: TestDispatcher
    private lateinit var repository: TestProfileRepository
    private lateinit var viewModel: ProfileViewModel
    private val theme = mutableStateOf(ThemeId.DEFAULT)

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
            rule.onNodeWithTag("profile_cover").assertIsDisplayed()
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

        rule.onNodeWithTag("profile_category_interests").performScrollTo().performClick()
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
        rule.onNodeWithTag("profile_intro_preset_0").performClick()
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
    fun `downward drag on the cover expands it`() {
        mount()
        rule.onNodeWithTag("profile_cover").performTouchInput {
            swipeDown(startY = height * 0.1f, endY = height * 0.9f)
        }
        drain()
        assertTrue(viewModel.uiState.value.coverExpanded)
    }

    @Test
    fun `upward drag returns the expanded cover to the identity`() {
        mount()
        val cover = rule.onNodeWithTag("profile_cover")
        cover.performClick()
        drain()
        assertTrue(viewModel.uiState.value.coverExpanded)
        rule.onNodeWithText("编辑资料").assertIsDisplayed()

        cover.performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.54f) }
        drain()
        assertFalse(viewModel.uiState.value.coverExpanded)
        rule.onNodeWithText("我的资料").assertIsDisplayed()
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

    private fun mount() {
        val media = mockk<PrivateMediaStorePort>()
        rule.setContent {
            CompositionLocalProvider(
                LocalPrivateMediaStore provides media,
                LocalKnowledgeImageDispatcher provides dispatcher
            ) {
                LoveBrainTheme(theme.value) { ProfileRoute(viewModel) }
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

    override fun observeProfile() = state
    override suspend fun getProfile() = state.value
    override suspend fun saveProfile(profile: UserProfile): CommitResult {
        failure?.let { return CommitResult.Failure(it) }
        state.value = profile
        return CommitResult.Success
    }
}
