package com.lovebrain.app.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.shell.AppEffect
import com.lovebrain.app.feature.shell.AppIntent
import com.lovebrain.app.feature.shell.AppRoute
import com.lovebrain.app.feature.shell.AppUiState
import com.lovebrain.app.model.CommitResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 主壳导航与全局主题 ViewModel（对应 AppShellContracts）。
 */
class AppShellViewModel(
    private val themeRepository: ThemeRepository,
    private val selectTheme: SelectThemeUseCase,
    private val personContext: PersonContextRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(AppUiState(theme = themeRepository.selectedTheme.value))
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    private val _effects = MutableSharedFlow<AppEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<AppEffect> = _effects.asSharedFlow()

    init {
        viewModelScope.launch {
            themeRepository.selectedTheme.collect { theme ->
                _uiState.update { it.copy(theme = theme) }
            }
        }
    }

    fun dispatch(intent: AppIntent) {
        when (intent) {
            is AppIntent.Navigate -> {
                if (!_uiState.value.navigationBlocked) {
                    _uiState.update { it.copy(route = intent.route) }
                }
            }
            is AppIntent.ChooseTheme -> {
                viewModelScope.launch {
                    val res = selectTheme(intent.theme)
                    if (res is CommitResult.Failure) {
                        _effects.tryEmit(AppEffect.ShowError(res.message))
                    }
                }
            }
            is AppIntent.RememberPerson -> {
                viewModelScope.launch {
                    val res = personContext.remember(intent.id)
                    if (res is CommitResult.Failure) {
                        _effects.tryEmit(AppEffect.ShowError(res.message))
                    }
                }
            }
            is AppIntent.SetNavigationBlocked -> {
                _uiState.update { it.copy(navigationBlocked = intent.blocked) }
            }
            AppIntent.Back -> {
                if (!_uiState.value.navigationBlocked && _uiState.value.route !is AppRoute.Knowledge) {
                    _uiState.update { it.copy(route = AppRoute.Knowledge()) }
                }
            }
        }
    }
}
