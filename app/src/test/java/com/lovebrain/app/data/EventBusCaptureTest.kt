package com.lovebrain.app.data

import com.lovebrain.app.AppConfig
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.CaptureSettings
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.ProviderTicket
import com.lovebrain.app.model.ThemeId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按需截屏采集配置持久化回归（旧长按 EventBus 与 App 白名单已彻底移除）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventBusCaptureTest {

    private class FakeCaptureSettingsStore(
        var enabled: Boolean = false,
        var disclosureVersion: Int = 0
    ) : SettingsStorePort {
        override val isEncryptedStorageReady: Boolean = true
        override var themeId: ThemeId = ThemeId.GREEN
        override var selectedPersonId: String? = null
        override var activeTicketId: String? = null
        override var panelWidth: Int = 0
        override var panelHeight: Int = 0
        override var panelBackdropOpacityPercent: Int = 100
        override var autoCollapseOutside: Boolean = false
        override var replyCardLayout: ReplyCardLayout = ReplyCardLayout.DEFAULT
        override var bubbleSizeDp: Int = 56
        override var persistentIntention: PersistentIntention = PersistentIntention()
        override var captureEnabled: Boolean
            get() = enabled
            set(value) { enabled = value }
        override var accessibilityDisclosureVersion: Int
            get() = disclosureVersion
            set(value) { disclosureVersion = value }
        override var captureAllowedPackages: Set<String> = emptySet()
        override var inspirationCurrentId: String? = null
        override var inspirationSavedIds: Set<String> = emptySet()
        override var v15MigrationCompleted: Boolean = false
        override var v15MigrationV2Completed: Boolean = false
        override fun saveApiStats(json: String) = Unit
        override fun loadApiStats(): String? = null
        override fun getWorkerTickets(): List<ProviderTicket> = emptyList()
        override fun setWorkerTickets(tickets: List<ProviderTicket>) = Unit
        override fun getWorkerApiKey(ticketId: String): String? = null
        override fun saveWorkerApiKey(ticketId: String, apiKey: String) = Unit
        override fun deleteWorkerApiKey(ticketId: String) = Unit
        override fun onAnyPreferenceChanged(listener: () -> Unit): () -> Unit = {}
    }

    @Test
    fun `SettingsCaptureRepository saves enabled state and consent version without allowlist`() = runTest {
        val store = FakeCaptureSettingsStore()
        val repo = SettingsCaptureRepository(store)

        val initial = repo.settings.first()
        assertTrue(!initial.requestedEnabled)
        assertNull(initial.consentVersion)

        val result = repo.save(
            CaptureSettings(
                consentVersion = AppConfig.CAPTURE_DISCLOSURE_VERSION,
                requestedEnabled = true
            )
        )
        assertEquals(CommitResult.Success, result)

        val updated = repo.settings.first()
        assertTrue(updated.requestedEnabled)
        assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, updated.consentVersion)
        assertEquals(true, store.enabled)
        assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, store.disclosureVersion)
    }

    @Test
    fun `SettingsCaptureRepository maps zero disclosure version to null`() = runTest {
        val store = FakeCaptureSettingsStore(enabled = false, disclosureVersion = 0)
        val repo = SettingsCaptureRepository(store)
        assertNull(repo.settings.first().consentVersion)
    }

    @Test
    fun `SecurePrefs disclosure version stays aligned with AppConfig single source of truth`() {
        assertEquals(AppConfig.CAPTURE_DISCLOSURE_VERSION, SecurePrefs.CURRENT_ACCESSIBILITY_DISCLOSURE_VERSION)
    }
}
