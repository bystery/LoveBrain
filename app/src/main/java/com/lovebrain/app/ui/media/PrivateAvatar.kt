package com.lovebrain.app.ui.media

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

val LocalPrivateMediaStore = staticCompositionLocalOf<PrivateMediaStorePort> {
    error("PrivateMediaStorePort must be provided by the app shell")
}

/** 头像解码调度器：生产恒为 [Dispatchers.IO]，测试可按需注入测试调度器。 */
val LocalPrivateAvatarDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/** 头像进程级轻量 LRU 内存缓存（5 MiB 上限），按 (key, maxEdge) 索引并以 KiB 计重淘汰。 */
internal object PrivateAvatarCache {
    const val MAX_KIB = 5 * 1024

    private val lru = ChatImageLruCache<ImageBitmap>(MAX_KIB) { it.width * it.height * 4 / 1024 }
    private val inFlightLock = Any()
    private val inFlight = HashMap<String, CompletableDeferred<ImageBitmap?>>()

    private fun cacheKey(key: String, maxEdge: Int): String = "$maxEdge:$key"

    fun get(key: String, maxEdge: Int): ImageBitmap? = lru.get(cacheKey(key, maxEdge))

    fun put(key: String, maxEdge: Int, bitmap: ImageBitmap) {
        lru.put(cacheKey(key, maxEdge), bitmap)
    }

    /** 清除指定头像键的全部尺寸缓存（或传入 null 清除全部），应对同一 key 被覆盖更新的场景。 */
    fun evict(key: String? = null) {
        if (key == null) {
            lru.clear()
            return
        }
        lru.removeMatching { it.endsWith(":$key") }
    }

    internal fun clear() {
        lru.clear()
    }

    suspend fun loadOrDecode(
        key: String,
        maxEdge: Int,
        decode: suspend () -> ImageBitmap?
    ): ImageBitmap? {
        while (true) {
            currentCoroutineContext().ensureActive()
            get(key, maxEdge)?.let { return it }
            val entryKey = cacheKey(key, maxEdge)
            var ownsDecode = false
            val deferred = synchronized(inFlightLock) {
                get(key, maxEdge)?.let { return it }
                inFlight[entryKey]?.also {
                    ownsDecode = false
                } ?: CompletableDeferred<ImageBitmap?>().also { created ->
                    inFlight[entryKey] = created
                    ownsDecode = true
                }
            }
            if (!ownsDecode) {
                try {
                    return deferred.await()
                } catch (_: CancellationException) {
                    // 首调协程被取消时会传导给共享 deferred；若当前等待者仍活跃则重新接力解码，避免被连带毒化
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                currentCoroutineContext().ensureActive()
                val decoded = decode()
                currentCoroutineContext().ensureActive()
                if (decoded != null) {
                    lru.put(entryKey, decoded)
                }
                synchronized(inFlightLock) {
                    if (inFlight[entryKey] === deferred) {
                        inFlight.remove(entryKey)
                    }
                }
                deferred.complete(decoded)
                return decoded
            } catch (t: Throwable) {
                synchronized(inFlightLock) {
                    if (inFlight[entryKey] === deferred) {
                        inFlight.remove(entryKey)
                    }
                }
                deferred.completeExceptionally(t)
                throw t
            }
        }
    }
}

@Composable
fun rememberPrivateAvatar(key: String?, maxEdge: Int = 720): ImageBitmap? {
    val validKey = key?.takeIf { PrivateMediaKey.isAvatar(it) } ?: return null
    if (maxEdge <= 0) return null
    val store = LocalPrivateMediaStore.current
    val dispatcher = LocalPrivateAvatarDispatcher.current
    val cached = remember(store, validKey, maxEdge) {
        PrivateAvatarCache.get(validKey, maxEdge)
    }
    return key(store, validKey, maxEdge) {
        val avatar by produceState<ImageBitmap?>(
            initialValue = cached,
            key1 = store,
            key2 = validKey,
            key3 = maxEdge
        ) {
            if (cached != null) return@produceState
            value = withContext(dispatcher) {
                PrivateAvatarCache.loadOrDecode(validKey, maxEdge) {
                    decodePrivateAvatar(store, validKey, maxEdge)
                }
            }
        }
        avatar
    }
}

private suspend fun decodePrivateAvatar(
    store: PrivateMediaStorePort,
    key: String,
    maxEdge: Int
): ImageBitmap? {
    return try {
        currentCoroutineContext().ensureActive()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        store.openAvatar(key)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        currentCoroutineContext().ensureActive()
        val sample = computeChatInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = store.openAvatar(key)?.use {
            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
        }
        currentCoroutineContext().ensureActive()
        decoded
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w("PrivateAvatar", "Unable to read a private avatar")
        null
    }
}
