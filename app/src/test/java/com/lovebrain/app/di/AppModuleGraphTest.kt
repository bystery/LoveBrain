package com.lovebrain.app.di

import android.content.Context
import android.content.SharedPreferences
import com.lovebrain.app.LoveBrainApp
import com.lovebrain.app.data.DeepSeekRepository
import com.lovebrain.app.data.LegacyV142Migrator
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.data.SecurePrefs
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.ScreenshotCapturePort
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.RefreshGuideUseCase
import com.lovebrain.app.service.OverlayContentRenderer
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.error.InstanceCreationException
import org.koin.mp.KoinPlatformTools

@OptIn(ExperimentalCoroutinesApi::class)
class AppModuleGraphTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val appScope = CoroutineScope(SupervisorJob())

    private fun fakeApp(): Context {
        val prefs = mockk<SharedPreferences>(relaxed = true)
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { prefs.edit() } returns editor
        every { editor.commit() } returns true
        every { prefs.getString(any(), any()) } returns null
        every { prefs.getStringSet(any(), any()) } returns null
        every { prefs.getBoolean(any(), any()) } returns false
        every { prefs.getInt(any(), any()) } returns 0
        every { prefs.getLong(any(), any()) } returns 0L
        every { prefs.contains(any()) } returns false

        val app = mockk<LoveBrainApp>(relaxed = true)
        every { app.filesDir } returns tmp.root
        every { app.cacheDir } returns tmp.root
        every { app.packageName } returns "com.lovebrain.app"
        every { app.applicationContext } returns app
        every { app.getSharedPreferences(any(), any()) } returns prefs
        every { app.applicationScope } returns appScope
        return app
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        runCatching { stopKoin() }
        startKoin {
            androidContext(fakeApp())
            modules(appModule)
        }
    }

    @After
    fun tearDown() {
        runCatching { stopKoin() }
        Dispatchers.resetMain()
    }

    private inline fun <reified T : Any> resolve(): T =
        try {
            KoinPlatformTools.defaultContext().get().get()
        } catch (e: InstanceCreationException) {
            throw AssertionError("Koin 无法构造 ${T::class.simpleName}: ${e.cause}", e)
        }

    @Test
    fun `every singleton and port alias in v15 production graph resolves cleanly`() {
        assertSame(resolve<SecurePrefs>(), resolve<SettingsStorePort>())
        assertSame(resolve<DeepSeekRepository>(), resolve<AiGateway>())
        assertSame(resolve<RoomKnowledgeRepository>(), resolve<KnowledgeRepository>())
        resolve<ProfileRepository>()
        resolve<UsageRepository>()
        resolve<ThemeRepository>()
        resolve<AssistantServicePort>()
        resolve<CaptureRuntimePort>()
        // 一键截屏端口与私密媒体库：截屏图经媒体库落盘，带图回复经它读回 base64
        resolve<ScreenshotCapturePort>()
        resolve<PrivateMediaStorePort>()
        resolve<PromptComposer>()
        resolve<ForegroundOperationCoordinator>()
        resolve<GenerateReplyUseCase>()
        resolve<GenerateShareUseCase>()
        resolve<RefreshGuideUseCase>()
        resolve<BackgroundKnowledgeCoordinator>()
        resolve<LegacyV142Migrator>()
        resolve<OverlayContentRenderer>()
    }

    @Test
    fun `all five domain view models resolve with factory semantics`() {
        assertNotSame(resolve<AppShellViewModel>(), resolve<AppShellViewModel>())
        assertNotSame(resolve<HomeViewModel>(), resolve<HomeViewModel>())
        assertNotSame(resolve<KnowledgeViewModel>(), resolve<KnowledgeViewModel>())
        assertNotSame(resolve<ProfileViewModel>(), resolve<ProfileViewModel>())
        assertNotSame(resolve<FloatingWindowViewModel>(), resolve<FloatingWindowViewModel>())
    }
}
