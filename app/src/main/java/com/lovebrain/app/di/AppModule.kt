package com.lovebrain.app.di

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.lovebrain.app.LoveBrainApp
import com.lovebrain.app.data.AssetPromptSource
import com.lovebrain.app.data.DeepSeekRepository
import com.lovebrain.app.data.LegacyV142Migrator
import com.lovebrain.app.data.LocalInspirationRepository
import com.lovebrain.app.data.RoomGenerationAndUsageRepository
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.data.SecurePrefs
import com.lovebrain.app.data.SettingsCaptureRepository
import com.lovebrain.app.data.SettingsChatStyleRepository
import com.lovebrain.app.data.SettingsPersonContextRepository
import com.lovebrain.app.data.SettingsProviderRepository
import com.lovebrain.app.data.SettingsThemeRepository
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.media.PrivateMediaStore
import com.lovebrain.app.data.media.PortableKnowledgeArchive
import com.lovebrain.app.domain.ForegroundOperationCoordinator
import com.lovebrain.app.domain.port.AiGateway
import com.lovebrain.app.domain.port.AssistantServicePort
import com.lovebrain.app.domain.port.CaptureRepository
import com.lovebrain.app.domain.port.CaptureRuntimePort
import com.lovebrain.app.domain.port.ChatStyleRepository
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.GenerationCommitRepository
import com.lovebrain.app.domain.port.GuideCacheRepository
import com.lovebrain.app.domain.port.InspirationRepository
import com.lovebrain.app.domain.port.KnowledgeRepository
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.domain.port.ProviderRepository
import com.lovebrain.app.domain.port.ReplyCandidateRepository
import com.lovebrain.app.domain.port.ScreenshotCapturePort
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.domain.port.SystemClock
import com.lovebrain.app.domain.port.ThemeRepository
import com.lovebrain.app.domain.port.UsageRepository
import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.GenerateReplyUseCase
import com.lovebrain.app.domain.usecase.GenerateShareUseCase
import com.lovebrain.app.domain.usecase.ParseVisionUseCase
import com.lovebrain.app.domain.usecase.RefreshGuideUseCase
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.domain.usecase.SelectChatStyleUseCase
import com.lovebrain.app.domain.usecase.SelectThemeUseCase
import com.lovebrain.app.feature.profile.ProfileCatalog
import com.lovebrain.app.model.BubbleUiState
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.service.AndroidAssistantServicePort
import com.lovebrain.app.service.AndroidCaptureRuntimePort
import com.lovebrain.app.service.AndroidScreenshotCapturePort
import com.lovebrain.app.service.OverlayContentRenderer
import com.lovebrain.app.service.OverlayPanelCallbacks
import com.lovebrain.app.ui.MainActivity
import com.lovebrain.app.ui.floating.FloatingBubbleView
import com.lovebrain.app.ui.floating.FloatingPanelRoot
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.viewmodel.AppShellViewModel
import com.lovebrain.app.viewmodel.FloatingWindowViewModel
import com.lovebrain.app.viewmodel.HomeViewModel
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import com.lovebrain.app.viewmodel.ProfileViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.viewmodel.dsl.viewModel
import org.koin.dsl.module
import java.io.File

/**
 * LoveBrain 唯一装配根（Koin）。
 * 所有端口均解析到同一底层实例，确保唯一事务 owner 与唯一写边界；
 * 并在此桥接 [OverlayContentRenderer]，避免 ui 与 service 双向依赖。
 */
val appModule = module {

    // ═══ 应用级协程与时钟 ═══
    single<CoroutineScope> {
        val app = androidApplication() as? LoveBrainApp
        app?.applicationScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
    single<Clock> { SystemClock }

    // ═══ 加密偏好与 Prompt 资产源 ═══
    single { SecurePrefs(androidContext()) }
    single<SettingsStorePort> { get<SecurePrefs>() }
    single<PromptSourcePort> { AssetPromptSource { path -> androidContext().assets.open(path) } }

    // ═══ 网络 AI 网关 ═══
    single { DeepSeekRepository(get()) }
    single<AiGateway> { get<DeepSeekRepository>() }

    // ═══ Room 单库真相源与一次性老库迁移 ═══
    single { LoveBrainDatabase.create(androidContext()) }
    single { PrivateMediaStore(androidContext(), get()) }
    single<PrivateMediaStorePort> { get<PrivateMediaStore>() }
    single { RoomKnowledgeRepository(get(), get(), media = get()) }
    single<KnowledgeRepository> { get<RoomKnowledgeRepository>() }
    single<KnowledgeArchivePort> { PortableKnowledgeArchive(androidContext().contentResolver, get(), get()) }

    single { RoomGenerationAndUsageRepository(get(), get(), media = get()) }
    single<GenerationCommitRepository> { get<RoomGenerationAndUsageRepository>() }
    single<ReplyCandidateRepository> { get<RoomGenerationAndUsageRepository>() }
    single<GuideCacheRepository> { get<RoomGenerationAndUsageRepository>() }
    single<UsageRepository> { get<RoomGenerationAndUsageRepository>() }
    single<ProfileRepository> { get<RoomGenerationAndUsageRepository>() }

    single {
        LegacyV142Migrator(
            legacyKnowledgeRoot = File(androidContext().filesDir, "knowledge"),
            db = get(),
            settings = get(),
            clock = get(),
            personContext = get(),
            profileOptions = ProfileCategory.entries.associateWith { category ->
                ProfileCatalog.groups(category).associate { it.id to it.options }
            }
        )
    }

    // ═══ 偏好类领域仓库 ═══
    single<ThemeRepository> { SettingsThemeRepository(get()) }
    single<ChatStyleRepository> { SettingsChatStyleRepository(get()) }
    single { SettingsPersonContextRepository(get()) }
    single<PersonContextRepository> { get<SettingsPersonContextRepository>() }
    single<ProviderRepository> { SettingsProviderRepository(get(), get()) }
    single<CaptureRepository> { SettingsCaptureRepository(get()) }
    single<InspirationRepository> { LocalInspirationRepository(get()) }

    // ═══ Android 系统服务端口适配器 ═══
    single<AssistantServicePort> { AndroidAssistantServicePort(androidContext(), get()) }
    single<CaptureRuntimePort> { AndroidCaptureRuntimePort() }
    single<ScreenshotCapturePort> { AndroidScreenshotCapturePort(privateMediaStore = get(), settings = get()) }

    // ═══ 领域层 Prompt 组装、协调器与用例 ═══
    single { PromptComposer(get()) }
    single { ForegroundOperationCoordinator(get()) }
    single { SelectThemeUseCase(get()) }
    single { SelectChatStyleUseCase(get()) }
    single { SavePersonUseCase(get()) }
    single { GenerateReplyUseCase(get(), get(), get(), get(), get()) }
    single { ParseVisionUseCase(get(), get(), get(), get(), get()) }
    single { GenerateShareUseCase(get(), get(), get(), get(), get()) }
    single { RefreshGuideUseCase(get(), get(), get(), get(), get(), get(), get()) }
    single { BackgroundKnowledgeCoordinator(get(), get(), get(), get(), get(), get()) }

    // ═══ 按业务域拆分的 5 个独立 ViewModel ═══
    viewModel { AppShellViewModel(get(), get(), get()) }
    viewModel { HomeViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { KnowledgeViewModel(get(), get(), get(), get(), get(), get(), get(), get()) }
    viewModel { ProfileViewModel(get()) }

    factory {
        FloatingWindowViewModel(
            themeRepository = get(),
            knowledge = get(),
            personContext = get(),
            profileRepository = get(),
            providerRepository = get(),
            guideCacheRepository = get(),
            candidateRepository = get(),
            usageRepository = get(),
            settingsStore = get(),
            captureRepository = get(),
            captureRuntime = get(),
            assistantService = get(),
            promptComposer = get(),
            generateReply = get(),
            parseVision = get(),
            generateShare = get(),
            backgroundCoordinator = get(),
            coordinator = get(),
            media = get(),
            appScope = get()
        )
    }

    // ═══ 悬浮窗内容渲染桥（每次 Service 创建时独立持有 FloatingWindowViewModel 生命周期） ═══
    factory<OverlayContentRenderer> {
        val vm: FloatingWindowViewModel = get()
        val privateMedia: PrivateMediaStorePort = get()
        object : OverlayContentRenderer {
            @Composable
            override fun BubbleContent(
                state: BubbleUiState,
                onBubbleClick: () -> Unit,
                onDragDelta: (Float, Float) -> Unit,
                onDragEnd: () -> Unit
            ) {
                FloatingBubbleView(state, onBubbleClick, onDragDelta, onDragEnd)
            }

            @Composable
            override fun PanelContent(callbacks: OverlayPanelCallbacks) {
                CompositionLocalProvider(LocalPrivateMediaStore provides privateMedia) {
                    FloatingPanelRoot(
                        viewModel = vm,
                        onInputFocusChange = callbacks.onInputFocusChange,
                        onInputIntent = callbacks.onInputIntent,
                        onClearComposeFocus = callbacks.onClearComposeFocus,
                        onMove = callbacks.onMove,
                        onGeometryGestureStart = callbacks.onGeometryGestureStart,
                        onGeometryGestureEnd = callbacks.onGeometryGestureEnd,
                        onResize = callbacks.onResize,
                        onResizeEnd = callbacks.onResizeEnd,
                        onReleaseInput = callbacks.onReleaseInput,
                        onCopy = callbacks.onCopy,
                        onOpenAppPage = callbacks.onOpenAppPage,
                        onCollapse = callbacks.onCollapse,
                        onTemporarilyHide = callbacks.onTemporarilyHide,
                        onCloseWindow = callbacks.onCloseWindow,
                        onCaptureScreenshot = callbacks.onCaptureScreenshot,
                        onUploadImage = callbacks.onUploadImage,
                        maxHeightCapPx = callbacks.maxHeightCapPx,
                        onPreviewMediaChange = callbacks.onPreviewMediaChange
                    )
                }
            }

            override fun onCapturedScreenshot(mediaKey: String): Boolean = vm.onCapturedScreenshot(mediaKey)

            override fun onScreenshotCaptureStateChanged(capturing: Boolean) =
                vm.onScreenshotCaptureStateChanged(capturing)

            override fun onScreenshotCaptureFailed(message: String) = vm.onScreenshotCaptureFailed(message)

            override fun onUploadedImage(mediaKey: String): Boolean = vm.onUploadedImage(mediaKey)

            override fun onImagePickerStateChanged(picking: Boolean) = vm.onImagePickerStateChanged(picking)

            override fun onImagePickerFailed(message: String) = vm.onImagePickerFailed(message)

            override fun onPanelOpened() = vm.onPanelOpened()

            override fun onServiceDestroyed() = vm.dispose()

            override fun mainActivityIntent(context: Context): Intent =
                Intent(context, MainActivity::class.java)

            override fun providerSettingsIntent(context: Context): Intent =
                mainActivityIntent(context).setAction(MainActivity.ACTION_OPEN_PROVIDERS)
        }
    }
}
