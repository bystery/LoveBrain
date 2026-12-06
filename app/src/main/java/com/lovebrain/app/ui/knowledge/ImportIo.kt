package com.lovebrain.app.ui.knowledge

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** 流式读取超出上限时抛出；[limitBytes] 供调用方组文案。 */
class StreamTooLargeException(val limitBytes: Long) :
    IOException("内容超过 ${limitBytes / (1024 * 1024)} MB 上限")

/**
 * 把 [input] 完整读进内存，超过 [limitBytes] 立刻中止。
 *
 * Why 不信任 `OpenableColumns.SIZE`：云端文档提供方常返回 -1 或过期值，靠它会放过超大文件；
 * 也不能先 `available()` 再分配——那是无界读入。这里按块计数，一旦越界就抛，不会先把整文件吃进内存。
 * [input] 由调用方负责关闭。
 */
fun readBounded(input: InputStream, limitBytes: Long): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > limitBytes) throw StreamTooLargeException(limitBytes)
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** 把 [bytes] 写进 [output] 并冲刷，不关闭流（SAF 的 ParcelFileDescriptor 由系统持有）。 */
fun writeFully(output: OutputStream, bytes: ByteArray) {
    output.write(bytes)
    output.flush()
}
