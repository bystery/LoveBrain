package com.lovebrain.app.feature.shell

import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ThemeId

enum class MainDestination { HOME, KNOWLEDGE, PROFILE }

sealed interface AppRoute {
    data object Home : AppRoute
    data class Knowledge(val personId: PersonId? = null) : AppRoute
    data object Profile : AppRoute

    val destination: MainDestination
        get() = when (this) {
            Home -> MainDestination.HOME
            is Knowledge -> MainDestination.KNOWLEDGE
            Profile -> MainDestination.PROFILE
        }
}

/** 默认首屏为 KNOWLEDGE（对齐 Phase 7.8 LoveBrain.html），默认主题 GREEN */
data class AppUiState(
    val route: AppRoute = AppRoute.Knowledge(),
    val theme: ThemeId = ThemeId.DEFAULT,
    val navigationBlocked: Boolean = false
)

sealed interface AppIntent {
    data class Navigate(val route: AppRoute) : AppIntent
    data class ChooseTheme(val theme: ThemeId) : AppIntent
    data class RememberPerson(val id: PersonId?) : AppIntent
    data class SetNavigationBlocked(val blocked: Boolean) : AppIntent
    data object Back : AppIntent
}

sealed interface AppEffect {
    data class ShowError(val message: String) : AppEffect
}
