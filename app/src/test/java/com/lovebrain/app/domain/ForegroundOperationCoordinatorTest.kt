package com.lovebrain.app.domain

import com.lovebrain.app.domain.ForegroundOperationCoordinator.OperationType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ForegroundOperationCoordinatorTest {

    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private class Hanging {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
    }

    private fun startHanging(c: ForegroundOperationCoordinator, type: OperationType): Hanging? {
        val h = Hanging()
        val lease = c.start(type) {
            h.started.complete(Unit)
            try {
                h.release.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                h.cancelled.complete(Unit)
                throw e
            }
        }
        return if (lease == null) null else h
    }

    @Test
    fun `reply and share are mutually exclusive and stopping one frees the foreground slot`() = runTest {
        val s = scope()
        val c = ForegroundOperationCoordinator(s)
        try {
            val reply = startHanging(c, OperationType.REPLY)
            assertNotNull(reply)
            reply!!.started.await()

            val rejectedShare = AtomicInteger(0)
            assertNull(c.start(OperationType.SHARE) { rejectedShare.incrementAndGet() })
            assertEquals(0, rejectedShare.get())
            assertTrue(c.isForegroundBusy)

            assertTrue(c.stopCurrent(OperationType.REPLY))
            assertFalse(c.isBusy(OperationType.REPLY))
            assertFalse(c.isForegroundBusy)

            val share = startHanging(c, OperationType.SHARE)
            assertNotNull("SHARE should start once REPLY stopped", share)
            share!!.started.await()
            assertTrue(c.isForegroundBusy)
        } finally {
            c.shutdownAll()
            s.cancel()
        }
    }

    @Test
    fun `shutdownAll cancels every active operation and clears request ownership`() = runTest {
        val s = scope()
        val c = ForegroundOperationCoordinator(s)
        try {
            val h = Hanging()
            val lease = c.start(OperationType.REPLY, "req-1") {
                h.started.complete(Unit)
                try {
                    h.release.await()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    h.cancelled.complete(Unit)
                    throw e
                }
            }
            assertNotNull(lease)
            h.started.await()
            assertTrue(c.ownsRequest("req-1"))

            c.shutdownAll()
            assertFalse(c.isAnyBusy)
            assertFalse(c.ownsRequest("req-1"))
            h.cancelled.await()
        } finally {
            s.cancel()
        }
    }

    @Test
    fun `stopCurrent immediately frees slot for re-entrant start and old completion never clears new lease`() = runTest {
        val s = scope()
        val c = ForegroundOperationCoordinator(s)
        try {
            val oldStarted = CompletableDeferred<Unit>()
            val allowOldExit = CompletableDeferred<Unit>()
            val oldFinished = CompletableDeferred<Unit>()

            val oldLease = c.start(OperationType.REPLY, "req-shared") {
                oldStarted.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    withContext(NonCancellable) {
                        allowOldExit.await()
                    }
                    oldFinished.complete(Unit)
                }
            }
            assertNotNull(oldLease)
            oldStarted.await()
            assertTrue(c.isCurrent(oldLease!!))
            assertTrue(c.ownsRequest("req-shared"))

            // 停止旧任务后，在旧协程尚未退出前立刻启动新任务，必须直接拿到新租约且不被吞
            assertTrue(c.stopCurrent(OperationType.REPLY))
            assertFalse(c.isBusy(OperationType.REPLY))
            assertFalse(c.isForegroundBusy)
            assertFalse(c.ownsRequest("req-shared"))

            val newStarted = CompletableDeferred<Unit>()
            val newRelease = CompletableDeferred<Unit>()
            val newLease = c.start(OperationType.SHARE, "req-shared") {
                newStarted.complete(Unit)
                newRelease.await()
            }
            assertNotNull("SHARE must acquire slot immediately after stopCurrent", newLease)
            newStarted.await()
            assertTrue(c.isCurrent(newLease!!))
            assertTrue(c.ownsRequest("req-shared"))
            assertEquals(newLease.operationId, c.current(OperationType.SHARE)?.operationId)

            // 放行旧协程收尾：其 invokeOnCompletion 绝不能误删新租约
            allowOldExit.complete(Unit)
            oldFinished.await()
            assertTrue(c.isCurrent(newLease))
            assertTrue(c.isBusy(OperationType.SHARE))
            assertTrue(c.ownsRequest("req-shared"))
            assertEquals(newLease.operationId, c.current(OperationType.SHARE)?.operationId)

            newRelease.complete(Unit)
        } finally {
            c.shutdownAll()
            s.cancel()
        }
    }

    @Test
    fun `stop by lease allows immediate replacement and preserves new lease when old job completes`() = runTest {
        val s = scope()
        val c = ForegroundOperationCoordinator(s)
        try {
            val oldStarted = CompletableDeferred<Unit>()
            val allowOldExit = CompletableDeferred<Unit>()
            val oldFinished = CompletableDeferred<Unit>()

            val oldLease = c.start(OperationType.REPLY, "req-same") {
                oldStarted.complete(Unit)
                try {
                    CompletableDeferred<Unit>().await()
                } finally {
                    withContext(NonCancellable) {
                        allowOldExit.await()
                    }
                    oldFinished.complete(Unit)
                }
            }
            assertNotNull(oldLease)
            oldStarted.await()

            assertTrue(c.stop(oldLease!!))
            val replacementStarted = CompletableDeferred<Unit>()
            val replacementRelease = CompletableDeferred<Unit>()
            val replacementLease = c.start(OperationType.REPLY, "req-same") {
                replacementStarted.complete(Unit)
                replacementRelease.await()
            }
            assertNotNull(replacementLease)
            replacementStarted.await()
            assertFalse(c.isCurrent(oldLease))
            assertTrue(c.isCurrent(replacementLease!!))

            allowOldExit.complete(Unit)
            oldFinished.await()
            assertTrue(c.isCurrent(replacementLease))
            assertTrue(c.ownsRequest("req-same"))

            replacementRelease.complete(Unit)
        } finally {
            c.shutdownAll()
            s.cancel()
        }
    }
}
