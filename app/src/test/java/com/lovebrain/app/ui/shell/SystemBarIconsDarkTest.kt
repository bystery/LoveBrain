package com.lovebrain.app.ui.shell

import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.ui.systemBarIconsDark
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 状态栏图标明暗判定的纯函数契约：顶色偏亮为深图标，顶色偏暗为浅图标。 */
class SystemBarIconsDarkTest {

    private fun iconsDark(
        route: AppRoute = AppRoute.Home,
        homeModal: Boolean = false,
        knowledgeModal: Boolean = false,
        profileModal: Boolean = false
    ) = systemBarIconsDark(route, homeModal, knowledgeModal, profileModal)

    @Test
    fun `knowledge list and detail both use dark icons on the paper top bar`() {
        assertTrue(iconsDark(route = AppRoute.Knowledge()))
        assertTrue(iconsDark(route = AppRoute.Knowledge(PersonId("p1"))))
    }

    @Test
    fun `home uses light icons on the overview cover and on every sub page`() {
        // Why: 二级页的面板自「状态栏 + 14dp」才开始，状态栏下方正对着深色封面 + 19% 暗遮罩，
        //      深色图标会变成深底黑字；所以首页不分子页一律浅色图标。
        assertFalse(iconsDark(route = AppRoute.Home))
    }

    @Test
    fun `profile wallpaper uses light icons`() {
        assertFalse(iconsDark(route = AppRoute.Profile))
    }

    @Test
    fun `any open modal forces light icons regardless of the page underneath`() {
        assertFalse(iconsDark(route = AppRoute.Home, homeModal = true))
        assertFalse(iconsDark(route = AppRoute.Knowledge(), knowledgeModal = true))
        assertFalse(iconsDark(route = AppRoute.Profile, profileModal = true))
    }

    @Test
    fun `shell no longer consumes the status bar`() {
        // 包 1 / 2 / 3 交接完成后恒为 false：封面、壁纸与抽屉遮罩由各页面自己通顶。
        assertFalse(SHELL_CONSUMES_STATUS_BAR)
    }
}
