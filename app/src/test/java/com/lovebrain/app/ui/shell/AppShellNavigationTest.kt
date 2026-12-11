package com.lovebrain.app.ui.shell

import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.viewmodel.AppShellViewModel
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppShellNavigationTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `home is the startup and back destination`() {
        val viewModel = viewModel()
        assertEquals(AppRoute.Home, viewModel.uiState.value.route)

        viewModel.dispatch(AppIntent.Navigate(AppRoute.Knowledge()))
        assertEquals(AppRoute.Knowledge(), viewModel.uiState.value.route)
        viewModel.dispatch(AppIntent.Back)
        assertEquals(AppRoute.Home, viewModel.uiState.value.route)
    }

    @Test
    fun `a child page blocks tab selection and can open a person from home`() {
        val viewModel = viewModel()
        val personId = PersonId("test-person")
        viewModel.dispatch(AppIntent.SetNavigationBlocked(AppRoute.Home, true))
        viewModel.dispatch(AppIntent.Navigate(AppRoute.Profile))
        assertEquals(AppRoute.Home, viewModel.uiState.value.route)

        viewModel.dispatch(AppIntent.OpenKnowledgeFromHome(personId))
        assertEquals(AppRoute.Knowledge(personId), viewModel.uiState.value.route)
        viewModel.dispatch(AppIntent.SetNavigationBlocked(AppRoute.Home, true))
        assertFalse(viewModel.uiState.value.navigationBlocked)
        viewModel.dispatch(AppIntent.OpenKnowledgeFromHome(null))
        assertEquals(AppRoute.Knowledge(personId), viewModel.uiState.value.route)
    }

    @Test
    fun `returning to the list clears the routed person for a rebuilt shell`() {
        val viewModel = viewModel()
        val personId = PersonId("test-person")

        // 首页 → 详情：路由携带一次性打开请求
        viewModel.dispatch(AppIntent.OpenKnowledgeFromHome(personId))
        assertEquals(AppRoute.Knowledge(personId), viewModel.uiState.value.route)

        // 详情内锁着底栏时返回列表：清空必须照常生效
        viewModel.dispatch(AppIntent.SetNavigationBlocked(AppRoute.Knowledge(personId), true))
        viewModel.dispatch(AppIntent.SyncKnowledgePerson(null))
        assertEquals(AppRoute.Knowledge(null), viewModel.uiState.value.route)

        // 模拟重建：壳层只读取这份路由，personId 已为空，effect 不会再派发 OpenPerson
        val rebuiltRoute = viewModel.uiState.value.route as AppRoute.Knowledge
        assertNull(rebuiltRoute.personId)

        // 重建后重新解锁走的是清空后的新路由
        viewModel.dispatch(AppIntent.SetNavigationBlocked(AppRoute.Knowledge(null), false))
        assertFalse(viewModel.uiState.value.navigationBlocked)
    }

    @Test
    fun `knowledge person sync never moves another destination into the knowledge tab`() {
        val viewModel = viewModel()
        val personId = PersonId("test-person")

        viewModel.dispatch(AppIntent.Navigate(AppRoute.Knowledge()))
        viewModel.dispatch(AppIntent.SyncKnowledgePerson(personId))
        assertEquals(AppRoute.Knowledge(personId), viewModel.uiState.value.route)
        viewModel.dispatch(AppIntent.SyncKnowledgePerson(null))
        assertEquals(AppRoute.Knowledge(null), viewModel.uiState.value.route)

        // 其它目的地：同步必须被忽略，不得把用户拽回知识库
        viewModel.dispatch(AppIntent.Navigate(AppRoute.Profile))
        viewModel.dispatch(AppIntent.SyncKnowledgePerson(personId))
        assertEquals(AppRoute.Profile, viewModel.uiState.value.route)
        viewModel.dispatch(AppIntent.Back)
        viewModel.dispatch(AppIntent.SyncKnowledgePerson(personId))
        assertEquals(AppRoute.Home, viewModel.uiState.value.route)
    }

    private fun viewModel() = AppShellViewModel(
        themeRepository = mockk<ThemeRepository> {
            every { selectedTheme } returns MutableStateFlow(ThemeId.DEFAULT)
        },
        selectTheme = mockk(),
        personContext = mockk()
    )
}
