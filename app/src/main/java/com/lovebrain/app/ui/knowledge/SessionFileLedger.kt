package com.lovebrain.app.ui.knowledge

import android.content.Context
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/**
 * 一次知识库路由会话里「已写进私有目录、但还没被数据层确认收下的」草稿文件台账。
 *
 * 照片与音频在用户操作那一刻就已落盘，保存之后才成为持久引用。本台账**只管这段中间窗口**：
 *
 * - 草稿被放弃 → 文件无人引用 → 删除；
 * - 草稿随保存派发 → 等数据快照里出现它的引用（[awaiting]），期间绝不删除；
 * - 保存请求已结束而引用仍没出现 → 它就是没保存成，回到普通草稿，由引用关系决定去留；
 * - 引用一旦被快照确认 → 文件彻底退出本台账。
 *
 * Why 引用确认后必须整体退出而不是留在 [written] 里：界面层的引用集合是**局部的**——
 * 快照只带人物照片，音频引用只在「该人物的详情在屏」时才看得见。
 * 把已落库的文件留在台账里，用户一退回列表或切到别的人物，它的引用就从视野里消失，
 * 下一次对账会把刚保存的语音当孤儿删掉。落库之后的清理（删人物、删互动时的失联媒体）归任务 E。
 *
 * Why [awaiting] 必须有终点：保存失败或用户放弃后，引用永远不会出现。若一直豁免，
 * 无人引用的草稿文件就再也删不掉。终点由调用方用 [finishSave] 显式宣告——
 * 「保存请求结束了」是可观测的事实，「保存成功没有」不是。
 *
 * 状态可保存（[Saver]）：进程重建后仍认得自己写过哪些草稿文件。
 */
data class SessionFileLedger(
    /** 本次会话写过、尚未被确认收下的文件，全部带本层前缀。 */
    val written: Set<String> = emptySet(),
    /** 已随保存请求派发、等快照确认引用的文件；确认前豁免删除。 */
    val awaiting: Set<String> = emptySet()
) {
    fun record(name: String): SessionFileLedger = copy(written = written + name)

    /**
     * 保存请求已派发：这些文件的去留等快照确认，期间不算孤儿。
     *
     * 整体替换而不是累加：同一时刻只有一个保存在飞，被替换掉的上一轮等待项此时必有结论。
     */
    fun await(names: Collection<String?>): SessionFileLedger {
        val next = names.filterNotNull().toSet()
        return copy(written = written + next, awaiting = next)
    }

    /**
     * 保存请求已结束（成功、失败或用户放弃，调用方不必区分）：等待中的文件回到普通草稿。
     * 此后它们能否留下，只取决于快照里有没有引用——成功则引用可见而保留，失败则无引用而被清理。
     */
    fun finishSave(): SessionFileLedger = copy(awaiting = emptySet())

    /**
     * 按引用关系对账，返回「本次结算该删除的孤儿」与「对账后的台账」。
     *
     * @param referenced 当前**确实可见**的持久引用。调用方只把看得见的引用放进来：
     *                  头像引用来自快照，始终可见；音频引用只在详情在屏时可见。
     * @param audioReferenced 音频引用当前是否可见。为 false 时**任何**音频都不参与结算：
     *                       「看不见引用」不等于「没有引用」，拿局部的详情缺失去推断文件无主就是误删的根源。
     * @return 被引用确认的文件整体退出台账；等确认的豁免；其余无人引用的草稿即孤儿
     */
    fun settle(referenced: Set<String>, audioReferenced: Boolean): Settlement {
        // 列表态下任何音频都不参与结算：它们的引用只在人物详情在屏时才看得见
        val candidates = if (audioReferenced) written else written.filterNotTo(mutableSetOf()) { it.isAudio() }
        val orphans = candidates - awaiting - referenced
        // 引用已落地：确认收下，整体退出——此后它的去留与界面层无关
        val landed = written intersect referenced
        return Settlement(
            orphans = orphans,
            ledger = copy(written = written - orphans - landed, awaiting = awaiting - landed)
        )
    }

    companion object {
        private const val SEP = "\u0001"

        /**
         * 台账要挺过进程重建：否则被杀后恢复的草稿文件没人认领。
         * 只保存 [written]：进程被杀时写库事务要么已提交（恢复后引用可见，文件自然保留），
         * 要么未提交（文件是无人引用的草稿，正该清理），两种情况都不再需要 [awaiting] 的豁免。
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

/** 本次路由**确实可见**的持久引用；调用方负责只把看得见的放进来。 */
fun referencedMediaFiles(photoPaths: Collection<String?>, audioPaths: Collection<String?>): Set<String> =
    (photoPaths + audioPaths).filterNotNull().toSet()

private fun String.isAudio(): Boolean = startsWith(SupplementAudioFiles.PREFIX)

/** 删除一批私有文件。只认本层写入的前缀——删除是不可逆动作，台账再可靠也不让任何路径误删别人的文件。 */
fun deleteOwnedFiles(context: Context, fileNames: Collection<String>) {
    fileNames.forEach { name ->
        if (name.startsWith(AVATAR_FILE_PREFIX) || name.startsWith(SupplementAudioFiles.PREFIX)) {
            context.deleteFile(name)
        }
    }
}
