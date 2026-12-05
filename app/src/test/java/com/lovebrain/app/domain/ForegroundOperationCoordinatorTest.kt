package com.lovebrain.app.domain

import com.lovebrain.app.domain.ForegroundOperationCoordinator.OperationType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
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
    fun `reply and share are mutually exclusive while background tasks can run alongside`() = runTest {
        val s = scope()
        val c = ForegroundOperationCoordinator(s)
        try {
            val reply = startHanging(c, OperationType.REPLY)
            assertNotNull(reply)
            reply!!.started.await()

            val rejectedShare = AtomicInteger(0)
            assertNull(c.start(OperationType.SHARE) { rejectedShare.incrementAndGet() })
            assertEquals(0, rejectedShare.get())

            val bgFacts = startHanging(c, OperationType.BG_FACTS)
            assertNotNull("BG_FACTS should run alongside REPLY", bgFacts)
            bgFacts!!.started.await()

            assertNull("duplicate BG_FACTS must be rejected", c.start(OperationType.BG_FACTS) {})
            assertTrue(c.isForegroundBusy)

            assertTrue(c.stopCurrent(OperationType.REPLY))
            assertFalse(c.isBusy(OperationType.REPLY))
            assertTrue("BG_FACTS must survive stopping REPLY", c.isBusy(OperationType.BG_FACTS))
            assertFalse(bgFacts.cancelled.isCompleted)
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
}
