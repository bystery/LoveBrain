package com.lovebrain.app.ui.media

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * 并发去重 + 取消接力解码内核：由 [PrivateAvatarCache] 与 [PrivateChatImageCache] 共享同一份实现，
 * 外壳只负责缓存键组合、尺寸探测与 LRU 容量管理。
 *
 * 语义逐行保留自两处原 `loadOrDecode`（经过 4 轮打磨验证，绝不可简化回单次 await）：
 * - 循环入口与抢锁内双重复查缓存，解码完成瞬间到达的等待者直接命中缓存；
 * - 同键并发调用仅首个创建 deferred 者执行 [decode]，其余等待者 `await` 去重；
 * - 首调协程被取消时 `CancellationException` 会传导给共享 deferred，等待者若自身仍活跃则
 *   重新接力解码，不被连带毒化；
 * - 解码失败先清出 `inFlight` 再经 `completeExceptionally` 传播给等待者：不悬挂、不残留毒化条目；
 * - 解码成功但结果为 null 时同样经共享 deferred 交给等待者，只是不写入缓存。
 */
internal class ConcurrentDecodeCache<K : Any, V : Any>(
    private val toEntryKey: (K) -> String,
    private val cacheGet: (String) -> V?,
    private val cachePut: (String, V) -> Unit
) {
    private val inFlightLock = Any()
    private val inFlight = HashMap<String, CompletableDeferred<V?>>()

    suspend fun loadOrDecode(key: K, decode: suspend () -> V?): V? {
        val entryKey = toEntryKey(key)
        while (true) {
            currentCoroutineContext().ensureActive()
            cacheGet(entryKey)?.let { return it }
            var ownsDecode = false
            val deferred = synchronized(inFlightLock) {
                cacheGet(entryKey)?.let { return it }
                inFlight[entryKey]?.also {
                    ownsDecode = false
                } ?: CompletableDeferred<V?>().also { created ->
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
                    cachePut(entryKey, decoded)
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
