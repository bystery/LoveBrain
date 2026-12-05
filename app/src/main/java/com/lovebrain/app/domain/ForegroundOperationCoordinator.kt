package com.lovebrain.app.domain

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * 前台与后台任务协调器（单一 owner + ReentrantLock + requestId 租约绑定）。
 * v1.5 覆盖五类操作：REPLY / SHARE（前台互斥）与 GUIDE_REFRESH / BG_FACTS / BG_PROFILE（后台按类单飞）。
 */
class ForegroundOperationCoordinator(
    private val scope: CoroutineScope
) {
    enum class OperationType {
        REPLY,
        SHARE,
        GUIDE_REFRESH,
        BG_FACTS,
        BG_PROFILE
    }

    data class Lease(
        val operationId: String,
        val type: OperationType,
        val requestId: String
    )

    data class ActiveOperation(
        val type: OperationType,
        val operationId: String,
        val requestId: String
    )

    private inner class Record(val lease: Lease, val job: Job)

    private val lock = ReentrantLock()
    private val records = LinkedHashMap<String, Record>()
    private val leaseByRequestId = HashMap<String, Lease>()

    private val _activeOperations = MutableStateFlow<List<ActiveOperation>>(emptyList())
    val activeOperations: StateFlow<List<ActiveOperation>> = _activeOperations.asStateFlow()

    private val mutuallyExclusiveWith = mapOf(
        OperationType.REPLY to setOf(OperationType.REPLY, OperationType.SHARE),
        OperationType.SHARE to setOf(OperationType.REPLY, OperationType.SHARE),
        OperationType.GUIDE_REFRESH to setOf(OperationType.GUIDE_REFRESH),
        OperationType.BG_FACTS to setOf(OperationType.BG_FACTS),
        OperationType.BG_PROFILE to setOf(OperationType.BG_PROFILE)
    )

    private fun canAcceptLocked(type: OperationType): Boolean {
        val blocked = mutuallyExclusiveWith.getValue(type)
        return records.values.none { it.lease.type in blocked }
    }

    private fun publishLocked() {
        _activeOperations.value = records.values.map {
            ActiveOperation(it.lease.type, it.lease.operationId, it.lease.requestId)
        }
    }

    fun start(
        type: OperationType,
        requestId: String = "",
        body: suspend (Lease) -> Unit
    ): Lease? {
        val lease = Lease(UUID.randomUUID().toString(), type, requestId)
        val job = scope.launch(start = CoroutineStart.LAZY) { body(lease) }

        val accepted = lock.withLock {
            if (!canAcceptLocked(type)) {
                null
            } else {
                records[lease.operationId] = Record(lease, job)
                if (requestId.isNotBlank()) leaseByRequestId.putIfAbsent(requestId, lease)
                publishLocked()
                lease
            }
        }

        if (accepted == null) {
            job.cancel()
            return null
        }

        job.invokeOnCompletion {
            lock.withLock {
                if (records.remove(lease.operationId) != null) {
                    if (lease.requestId.isNotBlank() && leaseByRequestId[lease.requestId] == lease) {
                        leaseByRequestId.remove(lease.requestId)
                    }
                    publishLocked()
                }
            }
        }
        job.start()
        return accepted
    }

    fun stop(lease: Lease): Boolean {
        val record = lock.withLock {
            val found = records.remove(lease.operationId)
            if (found != null) {
                if (found.lease.requestId.isNotBlank() && leaseByRequestId[found.lease.requestId] == found.lease) {
                    leaseByRequestId.remove(found.lease.requestId)
                }
                publishLocked()
            }
            found
        } ?: return false
        record.job.cancel()
        return true
    }

    fun stopCurrent(type: OperationType): Boolean {
        val record = lock.withLock {
            val found = records.values.lastOrNull { it.lease.type == type }
            if (found != null) {
                records.remove(found.lease.operationId)
                if (found.lease.requestId.isNotBlank() && leaseByRequestId[found.lease.requestId] == found.lease) {
                    leaseByRequestId.remove(found.lease.requestId)
                }
                publishLocked()
            }
            found
        } ?: return false
        record.job.cancel()
        return true
    }

    fun isCurrent(lease: Lease): Boolean = lock.withLock {
        records[lease.operationId]?.let { it.lease.requestId == lease.requestId } == true
    }

    fun current(type: OperationType): ActiveOperation? = lock.withLock {
        records.values.lastOrNull { it.lease.type == type }?.lease?.let {
            ActiveOperation(it.type, it.operationId, it.requestId)
        }
    }

    fun isBusy(type: OperationType): Boolean = lock.withLock {
        records.values.any { it.lease.type == type }
    }

    val isAnyBusy: Boolean get() = lock.withLock { records.isNotEmpty() }

    val isForegroundBusy: Boolean
        get() = lock.withLock {
            records.values.any { it.lease.type == OperationType.REPLY || it.lease.type == OperationType.SHARE }
        }

    fun shutdownAll() {
        val toCancel = lock.withLock {
            val all = records.values.toList()
            records.clear()
            leaseByRequestId.clear()
            publishLocked()
            all
        }
        toCancel.forEach { it.job.cancel() }
    }

    fun ownsRequest(requestId: String): Boolean = lock.withLock {
        val lease = leaseByRequestId[requestId] ?: return@withLock false
        records[lease.operationId]?.lease == lease
    }
}
