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

data class AppUiState(
    val route: AppRoute = AppRoute.Home,
    val theme: ThemeId = ThemeId.DEFAULT,
    val navigationBlocked: Boolean = false
)

sealed interface AppIntent {
    data class Navigate(val route: AppRoute) : AppIntent
    data class OpenKnowledgeFromHome(val personId: PersonId?) : AppIntent
    /** 知识库内部屏态回流：仅当目的地已是知识库时同步路由里的 personId。 */
    data class SyncKnowledgePerson(val personId: PersonId?) : AppIntent
    data class ChooseTheme(val theme: ThemeId) : AppIntent
    data class RememberPerson(val id: PersonId?) : AppIntent
    data class SetNavigationBlocked(val route: AppRoute, val blocked: Boolean) : AppIntent
    data object Back : AppIntent
}

sealed interface AppEffect {
    data class ShowError(val message: String) : AppEffect
}
