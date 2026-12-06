package com.lovebrain.app.ui.knowledge

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.domain.port.Clock
import java.util.ArrayDeque
import java.util.concurrent.Executor

/**
 * 手动放行的执行器：提交进来的任务排进队列，直到调用 [runAll] 才执行。
 *
 * 把它交给 Room 的查询执行器，就能确定性地制造「写库已成功、快照还没回流」的空窗：
 * 写库后 InvalidationTracker 触发的重查会排进这里，不放行它界面就看不到新引用。
 * 这正是真实设备上每一次异步回流都要经过的窗口，而同步的假仓库永远不会暴露它。
 */
class ManualExecutor : Executor {
    private val queue = ArrayDeque<Runnable>()

    /** 排队但未执行的任务数。 */
    val pending: Int get() = queue.size

    override fun execute(command: Runnable) {
        queue.addLast(command)
    }

    /** 执行当前排队的全部任务；执行中新排进来的留到下一次。 */
    fun runAll() {
        while (queue.isNotEmpty()) queue.removeFirst().run()
    }
}

/** 固定时钟：让落库时间可断言。 */
private val fixedClock = object : Clock {
    override fun wallClock() = "12:00"
    override fun today() = "2026-12-06"
    override fun epochMs() = 1_765_000_000_000L
}

/** 一座真实 Room 内存库，配上真实 [RoomKnowledgeRepository]；查询回流由 [queries] 把关。 */
class RealRoom {
    val queries = ManualExecutor()
    val db: LoveBrainDatabase
    val repository: RoomKnowledgeRepository

    init {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LoveBrainDatabase::class.java)
            // 写库走真实事务，立即执行；只有查询回流被闸住
            .setQueryExecutor(queries)
            .setTransactionExecutor { it.run() }
            .allowMainThreadQueries()
            .build()
        repository = RoomKnowledgeRepository(db, fixedClock)
    }

    fun close() = db.close()
}
