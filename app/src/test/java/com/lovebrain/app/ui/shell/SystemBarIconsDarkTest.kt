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
        homeDarkIcons: Boolean = false,
        profileDarkIcons: Boolean = false,
        knowledgeModal: Boolean = false,
        profileModal: Boolean = false
    ) = systemBarIconsDark(route, homeDarkIcons, profileDarkIcons, knowledgeModal, profileModal)

    @Test
    fun `knowledge list and detail both use dark icons on the paper top bar`() {
        assertTrue(iconsDark(route = AppRoute.Knowledge()))
        assertTrue(iconsDark(route = AppRoute.Knowledge(PersonId("p1"))))
    }

    @Test
    fun `home changes icon tone as the cover scrolls away`() {
        assertFalse(iconsDark(route = AppRoute.Home))
        assertTrue(iconsDark(route = AppRoute.Home, homeDarkIcons = true))
    }

    @Test
    fun `profile changes icon tone as the wallpaper scrolls away`() {
        assertFalse(iconsDark(route = AppRoute.Profile))
        assertTrue(iconsDark(route = AppRoute.Profile, profileDarkIcons = true))
    }

    @Test
    fun `deep scrims show light icons on their own route`() {
        assertFalse(iconsDark(route = AppRoute.Knowledge(), knowledgeModal = true))
        assertFalse(iconsDark(route = AppRoute.Profile, profileDarkIcons = true, profileModal = true))
        assertTrue(iconsDark(route = AppRoute.Home, homeDarkIcons = true, profileModal = true))
    }
}
