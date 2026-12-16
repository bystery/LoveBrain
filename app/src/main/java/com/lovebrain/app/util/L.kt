package com.lovebrain.app.util

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 统一日志工具：仅 Debug 模式落盘，Release 不写入本地文件。
 * 调用方须遵守隐私红线：聊天内容、API Key、人物画像禁止入日志，仅允许记录长度或类型。
 */
object L {
    private const val TAG = "LoveBrain"
    private var logFile: File? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** 在 Service/Application 创建时调用一次，指定日志文件位置 */
    fun init(context: Context) {
        runCatching {
            logFile = File(context.filesDir, "lb_log.txt")
        }
    }

    fun w(msg: String) {
        Log.w(TAG, msg)
        append(msg)
    }

    fun e(msg: String, t: Throwable? = null) {
        Log.e(TAG, msg, t)
        append("ERROR: $msg" + (t?.let { " | ${it.javaClass.simpleName}: ${it.message}" } ?: ""))
    }

    @Synchronized
    private fun append(msg: String) {
        if (!com.lovebrain.app.BuildConfig.DEBUG) return
        runCatching {
            val f = logFile ?: return
            // 控制文件大小：超过 512KB 滚动保留一份上一代日志，避免事故现场被整份抹掉
            if (f.exists() && f.length() > 512 * 1024) {
                val backup = File(f.parentFile, "lb_log.prev.txt")
                backup.delete()
                if (!f.renameTo(backup)) {
                    f.writeText("")
                }
            }
            f.appendText("${timeFmt.format(Date())} $msg\n")
        }
    }
}
