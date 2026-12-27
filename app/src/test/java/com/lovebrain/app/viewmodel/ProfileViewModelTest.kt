package com.lovebrain.app.viewmodel

import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.feature.profile.ProfileIntent
import com.lovebrain.app.feature.profile.ProfileSheetMode
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.ProfileDraft
import com.lovebrain.app.model.UserProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 「我的」页基础资料保存前的年龄校验：非空时必须全是 ASCII 数字且值在 1..120，空仍合法。
 * 走真实的 [ProfileViewModel.dispatch] 链路（打开编辑器 → 改草稿 → 保存），仓库用 mock。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val mainDispatcher = StandardTestDispatcher()
    private val profile = MutableStateFlow(UserProfile(name = "小夏", ageText = "25"))

    private lateinit var repository: ProfileRepository
    private lateinit var vm: ProfileViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
        repository = mockk {
            every { observeProfile() } returns profile
            coEvery { getProfile() } answers { profile.value }
            coEvery { saveProfile(any()) } returns CommitResult.Success
        }
        vm = ProfileViewModel(repository)
        mainDispatcher.scheduler.advanceUntilIdle()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** 打开基础资料编辑器并把年龄草稿改成 [age]，停在待保存状态。 */
    private fun editAgeTo(age: String) {
        vm.dispatch(ProfileIntent.OpenBaseEditor)
        vm.dispatch(ProfileIntent.UpdateBaseDraft(ProfileDraft(ageText = age)))
        assertTrue(vm.uiState.value.sheet is ProfileSheetMode.BaseEditor)
    }

    private fun assertRejected(age: String) {
        editAgeTo(age)
        vm.dispatch(ProfileIntent.SaveBaseDraft)
        mainDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue("「$age」应被判为非法年龄", state.ageInvalid)
        assertEquals("请输入 1–120 之间的年龄，或留空。", state.error)
        assertTrue("非法年龄不得关闭抽屉", state.sheet is ProfileSheetMode.BaseEditor)
        coVerify(exactly = 0) { repository.saveProfile(any()) }
    }

    private fun assertAccepted(age: String) {
        editAgeTo(age)
        vm.dispatch(ProfileIntent.SaveBaseDraft)
        mainDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse("「$age」应被判为合法年龄", state.ageInvalid)
        assertNull(state.error)
        assertEquals(ProfileSheetMode.Closed, state.sheet)
        coVerify(exactly = 1) { repository.saveProfile(match { it.ageText == age }) }
    }

    @Test
    fun `full-width digits are rejected`() {
        assertRejected("２５")
    }

    @Test
    fun `leading plus sign is rejected`() {
        assertRejected("+5")
    }

    @Test
    fun `negative sign is rejected`() {
        assertRejected("-5")
    }

    @Test
    fun `full-width digits with leading zeros are rejected`() {
        assertRejected("００７")
    }

    @Test
    fun `age above 120 is rejected`() {
        assertRejected("121")
    }

    @Test
    fun `zero is rejected`() {
        assertRejected("0")
    }

    @Test
    fun `blank age stays valid and saves as empty`() {
        editAgeTo("   ")
        vm.dispatch(ProfileIntent.SaveBaseDraft)
        mainDispatcher.scheduler.advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.ageInvalid)
        assertEquals(ProfileSheetMode.Closed, state.sheet)
        coVerify(exactly = 1) { repository.saveProfile(match { it.ageText.isEmpty() }) }
    }
    @Test
    fun `lower boundary age 1 is accepted`() {
        assertAccepted("1")
    }

    @Test
    fun `upper boundary age 120 is accepted`() {
        assertAccepted("120")
    }

    @Test
    fun `ascii leading zeros are rejected`() {
        assertRejected("007")
    }

    @Test
    fun `overflowing digits are rejected without throwing`() {
        assertRejected("99999999999")
    }

    @Test
    fun `fixing an invalid age clears the error on next edit`() {
        editAgeTo("２５")
        vm.dispatch(ProfileIntent.SaveBaseDraft)
        mainDispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.uiState.value.ageInvalid)

        vm.dispatch(ProfileIntent.UpdateBaseDraft(ProfileDraft(ageText = "25")))
        val state = vm.uiState.value
        assertFalse("改稿后应清掉 ageInvalid", state.ageInvalid)
        assertEquals(null, state.error)
    }
}
