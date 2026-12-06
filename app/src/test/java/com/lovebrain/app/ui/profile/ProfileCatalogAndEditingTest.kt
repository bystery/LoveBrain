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
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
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
}
