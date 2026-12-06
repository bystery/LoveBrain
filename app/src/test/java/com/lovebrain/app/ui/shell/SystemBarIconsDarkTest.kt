package com.lovebrain.app.ui.shell

import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.HomePage
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.ui.systemBarIconsDark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 状态栏图标明暗判定的纯函数契约：顶色偏亮为深图标，顶色偏暗为浅图标。 */
class SystemBarIconsDarkTest {

    private fun iconsDark(
        route: AppRoute = AppRoute.Home,
        homePage: HomePage = HomePage.OVERVIEW,
        homeModal: Boolean = false,
        knowledgeModal: Boolean = false,
        profileModal: Boolean = false
    ) = systemBarIconsDark(route, homePage, homeModal, knowledgeModal, profileModal)

    @Test
    fun `knowledge list and detail both use dark icons on the paper top bar`() {
        assertTrue(iconsDark(route = AppRoute.Knowledge()))
        assertTrue(iconsDark(route = AppRoute.Knowledge(PersonId("p1"))))
    }

    @Test
    fun `home overview cover uses light icons while secondary pages use dark icons`() {
        assertFalse(iconsDark(homePage = HomePage.OVERVIEW))
        assertTrue(iconsDark(homePage = HomePage.PROVIDERS))
        assertTrue(iconsDark(homePage = HomePage.THEME))
    }

    @Test
    fun `profile wallpaper uses light icons`() {
        assertFalse(iconsDark(route = AppRoute.Profile))
    }

    @Test
    fun `any open modal forces light icons regardless of the page underneath`() {
        assertFalse(iconsDark(homePage = HomePage.PROVIDERS, homeModal = true))
        assertFalse(iconsDark(route = AppRoute.Knowledge(), knowledgeModal = true))
        assertFalse(iconsDark(route = AppRoute.Profile, profileModal = true))
    }

    @Test
    fun `shell consumes the status bar until packages 1 and 3 hand it over`() {
        // Why: 包 0 阶段壳层统一让出状态栏，状态栏下方恒为浅色，图标必须固定深色。
        //      包 1/3 下放 statusBarsPadding() 时须在同一提交把此常量置为 false。
        assertTrue(SHELL_CONSUMES_STATUS_BAR)
    }
}
