package com.lovebrain.app

import android.app.Application
import com.lovebrain.app.data.LegacyV142Migrator
import com.lovebrain.app.di.appModule
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.android.getKoin
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class LoveBrainApp : Application() {

    private val appCrashHandler = CoroutineExceptionHandler { _, t ->
        L.e("applicationScope uncaught coroutine exception", t)
    }

    val applicationScope: CoroutineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + appCrashHandler
    )

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidLogger(Level.ERROR)
            androidContext(this@LoveBrainApp)
            modules(appModule)
        }

        // Debug 资产存在性自检：校验 5 套 Prompt + 5 份 Schema + 65 张图片全部就位
        if (BuildConfig.DEBUG) {
            AssetRegistry.ALL_REQUIRED.forEach { path ->
                runCatching { assets.open(path).use { /* 只验存在 */ } }
                    .onFailure { L.e("AssetRegistry 自检失败：$path 不存在", it) }
            }
        }

        // 后台一次性老库迁移（v1.4.2 -> v1.5 Room，不阻塞启动，保留 SecurePrefs 凭据）
        // 迁移完成后顺带清理孤儿头像与聊天截图文件（保留宽限期防止误删在途选图/截屏）
        applicationScope.launch(Dispatchers.IO) {
            try {
                getKoin().get<LegacyV142Migrator>().migrateIfNeeded()
                val mediaStore = getKoin().get<PrivateMediaStorePort>()
                mediaStore.sweepOrphanAvatars()
                mediaStore.sweepOrphanChatMedia()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.e("Startup migration or orphan media sweep failed", e)
            }
        }
    }
}
