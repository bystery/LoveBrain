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
        // 有未保存的勾选：关闭先要确认，不得把改动静默丢掉
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertTrue(viewModel.uiState.value.confirmDiscard)
        assertTrue("确认期间抽屉必须保持打开", viewModel.uiState.value.hasOpenModal)
        assertTrue("habits" !in repository.state.value.choices)
        viewModel.dispatch(ProfileIntent.DiscardEdits)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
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

    /** 挂上效果收集器：SharedFlow 没有订阅者时会丢弃发射，先订阅才能断言 VM 发出的提示。 */
    private fun TestScope.collectProfileEffects(viewModel: ProfileViewModel): MutableList<ProfileEffect> {
        val effects = mutableListOf<ProfileEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.effects.collect { effects += it } }
        return effects
    }

    /**
     * 「无未捕获异常」怎么证明：项目锁定的 kotlinx-coroutines-test 1.8.1 里 `TestScheduler` 没有公开
     * `uncaughtExceptions`（1.9.0 才公开），这里改用 `runTest` 的内置语义——`viewModelScope` 里漏出的异常
     * 会被测试作用域收走，在 `runTest` 结束时原样重抛、用例直接红。所以下面的用例能跑到最后一行，
     * 就已经证明未捕获异常为 0；`saving` 复位与错误态落地则在测试体里当场断言。
     *
     * How it breaks red：把 `saveSheet` 的 try/catch 删掉 ⇒ 仓库异常击穿 viewModelScope，被 `runTest` 收走并在结束时重抛，
     * 用例直接红；即便不重抛，`saving` 也永远卡在 true，`dispatch` 入口把它之后的每一发意图都吞掉。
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

        // 能走到这里 = runTest 没有因为未捕获异常而重抛（见 collectProfileEffects 上方说明）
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
        assertEquals(listOf("阅读"), repository.state.value.choices[ProfileCategory.INTERESTS.wireKey]?.get("culture"))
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
        // 未捕获异常为 0 由 runTest 自证：有漏出的异常它会在此重抛、用例直接红
    }

    // ═══════════ 关闭抽屉的脏检查确认（touched 过去只写不读） ═══════════

    /**
     * How it breaks red：把 `ProfileIntent.CloseSheet` 的分支改回直接 `openSheet(Closed)`
     * ⇒ 第二句断言红：改过的资料随一次关闭静默丢光。
     */
    @Test
    fun `closing the base editor with unsaved edits asks before discarding`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenBaseEditor)
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor
        viewModel.dispatch(ProfileIntent.UpdateBaseDraft(editor.draft.copy(name = "阿明", intro = "改了一半的简介")))

        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertTrue(viewModel.uiState.value.confirmDiscard)
        val kept = viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor
        assertEquals("确认期间草稿必须原样保留", "阿明", kept.draft.name)
        assertEquals("改了一半的简介", kept.draft.intro)
        // 模态锁不能松：确认层叠在抽屉上，底栏此时仍不可切
        assertTrue(viewModel.uiState.value.hasOpenModal)

        viewModel.dispatch(ProfileIntent.KeepEditing)
        assertFalse(viewModel.uiState.value.confirmDiscard)
        assertTrue(viewModel.uiState.value.hasOpenModal)
        assertEquals("继续编辑后草稿仍在", "阿明", (viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor).draft.name)

        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertTrue(viewModel.uiState.value.confirmDiscard)
        viewModel.dispatch(ProfileIntent.DiscardEdits)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.confirmDiscard)
        assertFalse(viewModel.uiState.value.hasOpenModal)
        assertEquals("", repository.state.value.name)
    }

    /** 没改过就直接关：不能每次关抽屉都弹确认。 */
    @Test
    fun `closing an untouched editor does not ask`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenBaseEditor)
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.confirmDiscard)

        viewModel.dispatch(ProfileIntent.OpenCategoryEditor(ProfileCategory.INTERESTS))
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.confirmDiscard)
    }

    /** 选择器（选了即落库）不是编辑器：关闭永不弹确认。 */
    @Test
    fun `closing a picker never asks for confirmation`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenMbtiPicker)
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.confirmDiscard)
    }

    /** 保存成功后抽屉关闭，不得留下确认层。 */
    @Test
    fun `a successful save closes the sheet without leaving a discard confirmation`() = runTest {
        val repository = TestProfileRepository()
        val viewModel = ProfileViewModel(repository)
        collectProfileEffects(viewModel)
        viewModel.dispatch(ProfileIntent.OpenBaseEditor)
        val editor = viewModel.uiState.value.sheet as ProfileSheetMode.BaseEditor
        viewModel.dispatch(ProfileIntent.UpdateBaseDraft(editor.draft.copy(name = "保存的名字")))
        viewModel.dispatch(ProfileIntent.CloseSheet)
        assertTrue(viewModel.uiState.value.confirmDiscard)

        // 确认层还开着时直接点保存（抽屉按钮在确认层下面，这里模拟任何到达 VM 的保存意图）
        viewModel.dispatch(ProfileIntent.SaveBaseDraft)
        advanceUntilIdle()
        assertEquals("保存的名字", repository.state.value.name)
        assertEquals(ProfileSheetMode.Closed, viewModel.uiState.value.sheet)
        assertFalse(viewModel.uiState.value.confirmDiscard)
    }
}
