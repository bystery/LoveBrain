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
import java.io.File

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

        // Debug 资产存在性自检：校验 6 套 Prompt + 5 份 Schema + 65 张图片全部就位
        if (BuildConfig.DEBUG) {
            AssetRegistry.ALL_REQUIRED.forEach { path ->
                runCatching { assets.open(path).use { /* 只验存在 */ } }
                    .onFailure { L.e("AssetRegistry 自检失败：$path 不存在", it) }
            }
        }

        // 后台一次性老库迁移（v1.4.2 -> v1.5 Room，不阻塞启动，保留 SecurePrefs 凭据）
        // 迁移完成后顺带清理孤儿头像、聊天截图文件及上次强杀残留的 cacheDir/lb_picker_*.jpg
        applicationScope.launch(Dispatchers.IO) {
            try {
                getKoin().get<LegacyV142Migrator>().migrateIfNeeded()
                val mediaStore = getKoin().get<PrivateMediaStorePort>()
                mediaStore.sweepOrphanAvatars()
                mediaStore.sweepOrphanChatMedia()
                val sweptPickers = sweepStalePickerCacheFiles(cacheDir)
                if (sweptPickers > 0) L.w("swept $sweptPickers stale picker cache file(s)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                L.e("Startup migration or orphan media sweep failed", e)
            }
        }
    }

    companion object {
        private const val PICKER_CACHE_PREFIX = "lb_picker_"
        private const val PICKER_CACHE_SUFFIX = ".jpg"

        internal fun sweepStalePickerCacheFiles(cacheDir: File): Int {
            if (!cacheDir.isDirectory) return 0
            var deleted = 0
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile &&
                    file.name.startsWith(PICKER_CACHE_PREFIX) &&
                    file.name.endsWith(PICKER_CACHE_SUFFIX) &&
                    file.delete()
                ) {
                    deleted++
                }
            }
            return deleted
        }
    }
}
