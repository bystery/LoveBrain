package com.lovebrain.app.ui.knowledge

import android.content.Context
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/**
 * 一次知识库路由会话里「本流程写进私有目录」的文件台账。
 *
 * 照片与音频都在用户操作那一刻就已落盘，但只有「保存成功」才让它们成为持久引用。
 * 中间窗口里的文件没有主人。台账只记两件事：
 *
 * - [written]：本次会话写过哪些文件（可保存，进程重建后仍认得出来）；
 * - [awaiting]：哪些文件已随保存请求派发、正在等数据快照确认引用落地（只在本次组合存续期间有效）。
 *
 * Why 不记「保存成功 / 失败」这类推断结论：那要靠一串副作用的先后顺序去猜，时序一错或进程一重建
 * 就会误删。结算只做一次集合差——「写过的」减去「仍被引用的」再减去「还在等确认的」，剩下的才是孤儿。
 * 引用关系以数据快照为准，不由界面层推断归属。
 */
data class SessionFileLedger(
    /** 本次会话写入的照片与音频，全部带本层前缀。 */
    val written: Set<String> = emptySet(),
    /** 已随保存请求派发、等快照确认引用的文件；确认前豁免删除。 */
    val awaiting: Set<String> = emptySet()
) {
    fun record(name: String): SessionFileLedger = copy(written = written + name)

    /**
     * 保存请求已派发：这些文件的去留等快照确认，期间不算孤儿。
     *
     * 同一时刻只有一个保存请求在飞，所以整体替换而不是累加：上一轮等待中的文件此时必有结论——
     * 要么引用已落地（上次对账已移出），要么保存没成，交给本次对账按引用关系处理。
     */
    fun await(names: Collection<String?>): SessionFileLedger =
        copy(written = written + names.filterNotNull(), awaiting = names.filterNotNull().toSet())

    /**
     * 按引用关系对账，返回「本次结算该删除的孤儿」与「对账后的台账」。
     *
     * [referenced] 是当前可见的全部持久引用：
     * - 在 [awaiting] 里且已被引用：引用已落地，移出等待；
     * - 在 [awaiting] 里且尚未被引用：保存可能还在写库，豁免；
     * - 写过、不在等待、且无人引用：孤儿，删除并移出台账。
     *
     * @param audioReferenced 音频引用当前是否可见（人物详情在屏）。为 false 时等确认的音频一个都不动：
     *                       「看不见引用」不等于「没有引用」。
     */
    fun settle(referenced: Set<String>, audioReferenced: Boolean): Settlement {
        val landed = awaiting intersect referenced
        val stillWaiting = if (audioReferenced) awaiting - landed else awaiting
        val orphans = written - stillWaiting - landed - referenced
        return Settlement(
            orphans = orphans,
            // 落地的文件只移出等待、留在 written：它仍是本会话写过的，之后若引用消失还要靠这里认领清理
            ledger = copy(written = written - orphans, awaiting = stillWaiting)
        )
    }

    companion object {
        private const val SEP = "\u0001"

        /**
         * 台账要挺过进程重建：否则被杀后恢复的暂存文件没人认领。
         * 只保存 [written]——[awaiting] 的豁免只在本次组合存续期间有意义：进程被杀时写库事务要么已提交
         * （恢复后引用可见，文件自然被保留），要么未提交（文件是真孤儿，正该清理）。
         */
        val Saver: Saver<SessionFileLedger, Any> = listSaver(
            save = { ledger -> listOf(ledger.written.joinToString(SEP)) },
            restore = { raw ->
                SessionFileLedger(written = raw.getOrNull(0)?.split(SEP)?.filter { it.isNotEmpty() }?.toSet().orEmpty())
            }
        )
    }
}

/** 一次对账的结果：[orphans] 交调用方删除，[ledger] 替换旧台账。 */
data class Settlement(val orphans: Set<String>, val ledger: SessionFileLedger)

/**
 * 本次路由可见的持久引用：全部人物的照片 + 当前详情里的全部音频。
 *
 * 音频引用只在「该人物的详情在屏」时可见（[com.lovebrain.app.model.KnowledgeSnapshot] 只含人物摘要，不带互动）。
 */
fun referencedMediaFiles(photoPaths: Collection<String?>, audioPaths: Collection<String?>): Set<String> =
    (photoPaths + audioPaths).filterNotNull().toSet()

/** 删除一批私有文件。只认本层写入的前缀——删除是不可逆动作，台账再可靠也不让任何路径误删别人的文件。 */
fun deleteOwnedFiles(context: Context, fileNames: Collection<String>) {
    fileNames.forEach { name ->
        if (name.startsWith(AVATAR_FILE_PREFIX) || name.startsWith(SupplementAudioFiles.PREFIX)) {
            context.deleteFile(name)
        }
    }
}
