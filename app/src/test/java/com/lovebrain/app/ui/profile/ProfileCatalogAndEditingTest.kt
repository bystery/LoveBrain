package com.lovebrain.app.ui.profile

import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.feature.profile.ProfileEffect
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.viewmodel.ProfileViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileCatalogAndEditingTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `personality artwork resolves only from the registered sixteen types and twelve signs`() {
        val mbti = ProfilePicker.MBTI
        val zodiac = ProfilePicker.ZODIAC
        assertEquals(16, mbti.options.size)
        assertEquals(12, zodiac.options.size)
        assertEquals(AssetRegistry.MBTI_IMAGE_PATHS.toSet(), mbti.options.map { it.assetPath }.toSet())
        assertEquals(AssetRegistry.ZODIAC_IMAGE_PATHS.toSet(), zodiac.options.map { it.assetPath }.toSet())
        assertEquals("建筑师", mbti.find("INTJ")?.title)
        assertEquals("images/zodiac-aries.webp", zodiac.find("白羊座")?.assetPath)
        assertNull(mbti.find("../../images/roles-01.webp"))
        assertNull(zodiac.find("aries"))
    }

    @Test
    fun `family and schedule groups enforce single choice while family atmosphere remains multi choice`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        val family = ProfileCategory.FAMILY
        val habits = ProfileCategory.HABITS
        assertEquals(setOf("raised", "siblings", "contact"), ProfileCatalog.groups(family).filter { it.single }.map { it.id }.toSet())
        assertEquals(listOf("schedule"), ProfileCatalog.groups(habits).filter { it.single }.map { it.id })

        viewModel.dispatch(ProfileIntent.OpenCategoryEditor(family))
        viewModel.dispatch(ProfileIntent.ToggleChoice(family, "raised", "与父母一起生活"))
        viewModel.dispatch(ProfileIntent.ToggleChoice(family, "raised", "与祖辈生活"))
        viewModel.dispatch(ProfileIntent.ToggleChoice(family, "atmosphere", "经常交流"))
        viewModel.dispatch(ProfileIntent.ToggleChoice(family, "atmosphere", "注重个人空间"))
        viewModel.dispatch(ProfileIntent.SaveCategoryDraft)
        advanceUntilIdle()

        val saved = repository.state.value.choices.getValue("family")
        assertEquals(listOf("与祖辈生活"), saved["raised"])
        assertEquals(listOf("经常交流", "注重个人空间"), saved["atmosphere"])

        viewModel.dispatch(ProfileIntent.OpenCategoryEditor(habits))
        viewModel.dispatch(ProfileIntent.ToggleChoice(habits, "schedule", "早起型"))
        viewModel.dispatch(ProfileIntent.AddCustomOption(habits, "schedule", "随班次变化"))
        val sheet = viewModel.uiState.value.sheet as ProfileSheetMode.CategoryEditor
        assertEquals(listOf("随班次变化"), sheet.choices["schedule"])
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertTrue("habits" !in repository.state.value.choices)
    }

    @Test
    fun `invalid choice emits a user message without changing the saved profile`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        val effects = mutableListOf<ProfileEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.effects.collect { effects += it } }
        viewModel.dispatch(ProfileIntent.OpenCategoryEditor(ProfileCategory.INTERESTS))
        viewModel.dispatch(ProfileIntent.AddCustomOption(ProfileCategory.INTERESTS, "culture", " 阅读 "))

        assertEquals(listOf<ProfileEffect>(ProfileEffect.ShowMessage("这个选项已存在。")), effects)
        assertTrue(repository.state.value.choices.isEmpty())
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.CategoryEditor
        assertTrue(editor.choices.isEmpty())
    }

    // ═══════════ 保存抛异常：不得崩溃、不得把整页锁死 ═══════════

    /** 挂上效果收集器，并返回调度器供断言「无未捕获异常」。 */
    private fun TestScope.collectProfileEffects(viewModel: ProfileViewModel): MutableList<ProfileEffect> {
        val effects = mutableListOf<ProfileEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.effects.collect { effects += it } }
        return effects
    }

    /**
     * How it breaks red：把 `saveSheet` 的 try/catch 删掉 ⇒ 仓库异常击穿 viewModelScope，
     * `scheduler.uncaughtExceptions` 非空；且 `saving` 永远卡在 true，`dispatch` 入口把它之后的每一发意图都吞掉。
     */
    @Test
    fun `a repository exception while saving is surfaced and never leaves the page stuck`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        val effects = collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenCategoryEditor(ProfileCategory.INTERESTS))
        viewModel.dispatch(ProfileIntent.ToggleChoice(ProfileCategory.INTERESTS, "culture", "阅读"))
        repository.saveException = IllegalStateException("disk I/O error")

        viewModel.dispatch(ProfileIntent.SaveCategoryDraft)
        advanceUntilIdle()

        assertTrue("保存异常不得击穿进程：${testScheduler.uncaughtExceptions}", testScheduler.uncaughtExceptions.isEmpty())
        assertFalse("saving 必须复位，否则整页点击被静默吞掉", viewModel.uiState.value.saving)
        assertNotNull(viewModel.uiState.value.error)
        assertEquals(1, effects.count { it is ProfileEffect.ShowMessage && it.message.contains("保存失败") })
        // 抽屉保持打开：用户的勾选还在，修好故障后可以原样再保存
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.CategoryEditor
        assertEquals(listOf("阅读"), editor.choices["culture"])

        // 故障排除后重试：必须能正常落库并关抽屉，证明门闩确实放开了
        repository.saveException = null
        viewModel.dispatch(ProfileIntent.SaveCategoryDraft)
        advanceUntilIdle()
        assertEquals(listOf("阅读"), repository.state.value.choices["culture"]?.get("culture"))
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.saving)
    }

    @Test
    fun `a failed commit still clears the saving flag so the sheet stays operable`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenBaseEditor)
        repository.failure = "资料暂时无法写入"

        viewModel.dispatch(ProfileIntent.SaveBaseDraft)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.saving)
        assertEquals("资料暂时无法写入", viewModel.uiState.value.error)
        assertTrue(viewModel.uiState.value.hasOpenModal)
        assertTrue(testScheduler.uncaughtExceptions.isEmpty())
    }
}
