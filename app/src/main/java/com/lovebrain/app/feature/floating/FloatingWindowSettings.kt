package com.lovebrain.app.feature.floating

import com.lovebrain.app.AppConfig
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class FloatingWindowSettings(
    private val scope: CoroutineScope,
    private val _uiState: MutableStateFlow<FloatingUiState>,
    private val _effects: MutableSharedFlow<FloatingEffect>,
    private val settingsStore: SettingsStorePort,
    private val personContext: PersonContextRepository,
    private val assistantService: AssistantServicePort,
    private val captureRepository: CaptureRepository,
    private val captureRuntime: CaptureRuntimePort
) {
    init {
        scope.launch {
            captureRepository.settings.collect { settings ->
                _uiState.update { it.copy(captureSettings = settings) }
            }
        }
    }

    fun refresh() {
        val fresh = settingsStore.readFloatingWindowSettings()
        _uiState.update { state ->
            val dirty = state.intentionDraft != state.settings.persistentIntention.text
            state.copy(
                settings = fresh,
                intentionDraft = if (dirty) state.intentionDraft else fresh.persistentIntention.text
            )
        }
    }

    fun dispatch(intent: FloatingIntent.Settings) {
        when (intent) {
            is FloatingIntent.SelectPerson -> selectPerson(intent.personId)
            is FloatingIntent.UpdateBackdropOpacity -> persistSetting {
                val snapped = PanelBackdropOpacity.snapPercent(intent.percent)
                settingsStore.panelBackdropOpacityPercent = snapped
                _uiState.update { it.copy(settings = it.settings.copy(backdropOpacityPercent = snapped)) }
                assistantService.refreshOverlayDisplaySettings()
            }
            is FloatingIntent.UpdateAutoCollapseOutside -> persistSetting {
                settingsStore.autoCollapseOutside = intent.enabled
                _uiState.update { it.copy(settings = it.settings.copy(autoCollapseOutside = intent.enabled)) }
            }
            is FloatingIntent.UpdateAutoCapture -> updateAutoCapture(intent.enabled)
            is FloatingIntent.UpdateReplyCardLayout -> persistSetting {
                settingsStore.replyCardLayout = intent.layout
                _uiState.update { it.copy(settings = it.settings.copy(replyCardLayout = intent.layout)) }
            }
            is FloatingIntent.UpdateBubbleSize -> persistSetting {
                val snapped = BubbleSizeTier.snapDp(intent.sizeDp)
                settingsStore.bubbleSizeDp = snapped
                _uiState.update { it.copy(settings = it.settings.copy(bubbleSizeDp = snapped)) }
                assistantService.refreshOverlayDisplaySettings()
            }
            is FloatingIntent.UpdatePersistentIntentionDraft -> _uiState.update {
                it.copy(intentionDraft = intent.text)
            }
            is FloatingIntent.TogglePersistentIntention -> persistPersistentIntention(
                text = _uiState.value.intentionDraft,
                enabled = intent.enabled,
                receiptOnUnchangedToggle = false
            )
            FloatingIntent.SavePersistentIntention -> persistPersistentIntention(
                text = _uiState.value.intentionDraft,
                enabled = _uiState.value.settings.persistentIntention.enabled,
                receiptOnUnchangedToggle = true
            )
            FloatingIntent.ClearPersistentIntention -> persistPersistentIntention(
                text = "",
                enabled = _uiState.value.settings.persistentIntention.enabled,
                receiptOnUnchangedToggle = true
            )
            // 关浮窗等场景的静默落盘：草稿确实改过才写盘，不发「已保存」也不动回执
            FloatingIntent.AutoSavePersistentIntention -> {
                val state = _uiState.value
                if (state.intentionDraft != state.settings.persistentIntention.text) {
                    persistPersistentIntention(
                        text = state.intentionDraft,
                        enabled = state.settings.persistentIntention.enabled,
                        receiptOnUnchangedToggle = false,
                        silent = true
                    )
                }
            }
            // 清空草稿并静默落盘：不弹提示
            FloatingIntent.ClearPersistentIntentionSilent -> persistPersistentIntention(
                text = "",
                enabled = _uiState.value.settings.persistentIntention.enabled,
                receiptOnUnchangedToggle = false,
                silent = true
            )
        }
    }

    private fun updateAutoCapture(enabled: Boolean) {
        scope.launch {
            val settings = _uiState.value.captureSettings ?: return@launch
            if (enabled && (settings.consentVersion ?: 0) < AppConfig.CAPTURE_DISCLOSURE_VERSION) {
                _effects.tryEmit(FloatingEffect.ShowMessage("请先在主应用确认自动捕获的隐私说明"))
                return@launch
            }
            if (enabled == settings.requestedEnabled) return@launch
            if (!enabled) captureRuntime.discardPendingCapture()
            val result = captureRepository.save(settings.copy(requestedEnabled = enabled))
            if (result is CommitResult.Failure) _effects.tryEmit(FloatingEffect.ShowMessage(result.message))
        }
    }

    private fun selectPerson(personId: PersonId) {
        scope.launch {
            try {
                val res = personContext.remember(personId)
                if (res is CommitResult.Failure) {
                    _effects.tryEmit(FloatingEffect.ShowMessage(res.message))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.tryEmit(FloatingEffect.ShowMessage(e.message ?: SAVE_FAILED_NOTICE))
            }
        }
    }

    private inline fun persistSetting(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _effects.tryEmit(FloatingEffect.ShowMessage(SAVE_FAILED_NOTICE))
        }
    }

    private fun persistPersistentIntention(
        text: String,
        enabled: Boolean,
        receiptOnUnchangedToggle: Boolean,
        silent: Boolean = false
    ) {
        val state = _uiState.value
        if (state.intentionSaving) return
        val prevEnabled = state.settings.persistentIntention.enabled
        val updated = PersistentIntention(text = text, enabled = enabled)
        _uiState.update { it.copy(intentionSaving = true) }
        try {
            settingsStore.persistentIntention = updated
            val toggled = updated.enabled != prevEnabled
            _uiState.update { cur ->
                cur.copy(
                    settings = cur.settings.copy(persistentIntention = updated),
                    intentionDraft = updated.text,
                    intentionSaving = false,
                    intentionSaveReceipt = if (!silent && (!toggled || receiptOnUnchangedToggle)) {
                        cur.intentionSaveReceipt + 1
                    } else {
                        cur.intentionSaveReceipt
                    }
                )
            }
            if (!silent) {
                val notice = when {
                    toggled -> if (updated.enabled) INTENTION_ENABLED_NOTICE else INTENTION_DISABLED_NOTICE
                    else -> INTENTION_SAVED_NOTICE
                }
                _effects.tryEmit(FloatingEffect.ShowMessage(notice))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _uiState.update { it.copy(intentionSaving = false) }
            _effects.tryEmit(FloatingEffect.ShowMessage(SAVE_FAILED_NOTICE))
        }
    }

    companion object {
        const val INTENTION_SAVED_NOTICE = "已保存"
        const val INTENTION_ENABLED_NOTICE = "持续意图已开启"
        const val INTENTION_DISABLED_NOTICE = "持续意图已关闭"
        const val SAVE_FAILED_NOTICE = "保存失败，请重试"
    }
}

internal fun SettingsStorePort.readFloatingWindowSettings(): FloatingSettings = FloatingSettings(
    backdropOpacityPercent = panelBackdropOpacityPercent,
    autoCollapseOutside = autoCollapseOutside,
    replyCardLayout = replyCardLayout,
    bubbleSizeDp = bubbleSizeDp,
    persistentIntention = persistentIntention
)
