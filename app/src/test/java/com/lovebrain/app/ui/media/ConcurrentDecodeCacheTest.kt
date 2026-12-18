package com.lovebrain.app.ui.media

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ConcurrentDecodeCache] 并发去重 + 取消接力语义的纯 JVM 单测：
 * 不依赖 Robolectric 与 Android 运行时类，缓存外壳用 `ConcurrentHashMap` 代身，
 * 逐条覆盖生产内核的三类关键契约（并发去重 / 首调取消接力 / 失败不悬挂），
 * 外加「等待者取消不毒化首调者」的反向接力契约。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConcurrentDecodeCacheTest {

    private lateinit var cache: ConcurrentHashMap<String, String>
    private lateinit var subject: ConcurrentDecodeCache<String, String>
    private lateinit var decodeCount: AtomicInteger

    private fun newSubject() {
        cache = ConcurrentHashMap()
        decodeCount = AtomicInteger(0)
        subject = ConcurrentDecodeCache(
            toEntryKey = { it },
            cacheGet = { cache[it] },
            cachePut = { k, v -> cache[k] = v }
        )
    }

    @Test
    fun `concurrent callers on the same key share one decode`() = runTest {
        newSubject()
        val gate = CompletableDeferred<String>()
        val owner = launch {
            assertEquals("decoded", subject.loadOrDecode("k") {
                decodeCount.incrementAndGet()
                gate.await()
            })
        }
        val waiter = launch {
            assertEquals("decoded", subject.loadOrDecode("k") {
                decodeCount.incrementAndGet()
                "should-not-run"
            })
        }
        runCurrent() // 首调者已创建 deferred 并挂起解码；等待者已注册 await
        assertEquals("等待期间仅首个调用者执行解码", 1, decodeCount.get())

        gate.complete("decoded")
        owner.join()
        waiter.join()

        assertEquals("同键并发只解码一次", 1, decodeCount.get())
        assertEquals("decoded", cache["k"])
    }

    @Test
    fun `owner cancellation hands the decode over to the waiter instead of poisoning it`() = runTest {
        newSubject()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<String>()
        var waiterResult: String? = null
        val sharedDecode: suspend () -> String = {
            when (decodeCount.incrementAndGet()) {
                1 -> {
                    started.complete(Unit)
                    gate.await() // 首调者在此被取消
                }
                else -> "relayed" // 等待者接力后走第二次解码
            }
        }
        val owner = launch { subject.loadOrDecode("k", sharedDecode) }
        runCurrent() // 首调解码挂起
        val waiter = launch { waiterResult = subject.loadOrDecode("k", sharedDecode) }
        runCurrent() // 等待者已 await 共享 deferred

        owner.cancel()
        advanceUntilIdle()

        assertEquals("取消后由等待者重新接力解码", 2, decodeCount.get())
        assertEquals("等待者拿到接力解码结果而非被毒化", "relayed", waiterResult)
        assertEquals("relayed", cache["k"])
    }

    @Test
    fun `waiter cancellation does not poison the owner`() = runTest {
        newSubject()
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<String>()
        var ownerResult: String? = null
        val owner = launch {
            ownerResult = subject.loadOrDecode("k") {
                decodeCount.incrementAndGet()
                started.complete(Unit)
                gate.await()
            }
        }
        runCurrent()
        val waiter = launch { subject.loadOrDecode("k") { decodeCount.incrementAndGet(); "never" } }
        runCurrent() // 等待者已注册 await

        waiter.cancel()
        runCurrent() // 等待者自身取消退出，不得影响首调者的解码
        assertEquals("首调者仍在正常解码", 1, decodeCount.get())

        gate.complete("done")
        advanceUntilIdle()

        assertEquals("首调者结果不受等待者取消影响", "done", ownerResult)
        assertEquals(1, decodeCount.get())
        assertEquals("done", cache["k"])
    }

    @Test
    fun `decode failure propagates and does not leave a poisoned inFlight entry`() = runTest {
        newSubject()
        val gate = CompletableDeferred<Unit>()
        var ownerError: Throwable? = null
        var waiterError: Throwable? = null
        val owner = launch {
            try {
                subject.loadOrDecode("k") {
                    decodeCount.incrementAndGet()
                    gate.await()
                    error("boom")
                }
            } catch (t: Throwable) {
                ownerError = t
            }
        }
        runCurrent()
        val waiter = launch {
            try {
                subject.loadOrDecode("k") { decodeCount.incrementAndGet(); "never" }
            } catch (t: Throwable) {
                waiterError = t
            }
        }
        runCurrent() // 等待者已 await 同一 deferred

        gate.complete(Unit)
        advanceUntilIdle()

        assertTrue("首调者收到解码异常", ownerError is IllegalStateException)
        assertTrue("等待者同样收到解码异常而非悬挂", waiterError is IllegalStateException)
        assertEquals("失败仅解码一次", 1, decodeCount.get())
        assertNull("失败结果不得写入缓存", cache["k"])

        // inFlight 条目已被清出：下一次调用重新解码而非立即复用旧异常
        assertEquals("ok", subject.loadOrDecode("k") { decodeCount.incrementAndGet(); "ok" })
        assertEquals(2, decodeCount.get())
    }
}
