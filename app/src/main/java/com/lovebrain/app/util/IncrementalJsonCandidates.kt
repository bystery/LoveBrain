package com.lovebrain.app.util

import kotlinx.serialization.json.Json

/**
 * 流式增量读取配置的字符串字段：
 * - [append] 的 [onCandidate] 在某条已知 key 的字符串**闭合**时触发一次（完整文本）；
 * - [onPartial] 在已知 key 的字符串值内部**每解码出一个字符**时实时触发（当前已解码文本），
 *   供 UI 逐字打字机边收边显。
 * 两个回调都是 `suspend`：消费方要切回主线程并让取消原样穿透（不吞 CancellationException），
 * 解析器同步跑在流的 collect 里，挂起回调在这里天然成立。
 *
 * 转义安全：`\n` `\t` `\r` `\b` `\f` `\"` `\\` `/` 即时解码；`\uXXXX` 攒满 4 位十六进制
 * 才解码——半截转义序列绝不吐给 UI。非法十六进制按原样跳过（宽容透传，终态严格解析
 * 仍是唯一权威，解析失败由调用方按 Parse 收口）。
 */
internal class IncrementalJsonCandidates(private val paths: Set<String>) {
    private class Container(val closing: Char, val section: String?) {
        var key: String? = null
    }

    private val sections = paths.mapNotNull { path ->
        path.substringBefore('.', missingDelimiterValue = "").takeIf { it.isNotEmpty() }
    }.toSet()
    private val nesting = ArrayDeque<Container>()
    private var previous = ' '
    private var finished = false
    private var insideString = false
    private var escaped = false
    private var readingKey = false
    private var candidatePath: String? = null
    private var token: StringBuilder? = null

    /** 当前字符串值的已解码文本（与 [token] 同生命周期，只对被追踪的 value 字符串累积） */
    private var decoded: StringBuilder? = null

    /** `\uXXXX` 攒位缓冲；null 表示当前不在攒 unicode 转义 */
    private var pendingUnicode: StringBuilder? = null

    suspend fun append(
        chunk: String,
        onCandidate: suspend (path: String, value: String) -> Unit,
        onPartial: suspend (path: String, partial: String) -> Unit = { _, _ -> }
    ) {
        for (char in chunk) {
            if (finished) return
            if (nesting.isEmpty()) {
                if (char == '{') {
                    nesting.addLast(Container('}', section = ""))
                    previous = char
                }
                continue
            }
            val container = nesting.last()
            if (insideString) {
                token?.append(char)
                when {
                    // \uXXXX 攒位中：后续字符全部进攒位缓冲，绝不走普通字符分支
                    pendingUnicode != null -> {
                        val pending = pendingUnicode!!
                        pending.append(char)
                        if (pending.length == 4) {
                            pendingUnicode = null
                            // 非法十六进制不中断 partial 流，终态严格解析负责报 Parse
                            pending.toString().toIntOrNull(16)?.let { appendDecoded(it.toChar(), onPartial) }
                        }
                    }
                    escaped -> {
                        escaped = false
                        appendEscaped(char, onPartial)
                    }
                    char == '\\' -> escaped = true
                    char == '"' -> {
                        insideString = false
                        previous = char
                        val quoted = token
                        token = null
                        decoded = null
                        pendingUnicode = null
                        if (quoted != null) {
                            val value = Json.decodeFromString<String>(quoted.toString())
                            if (readingKey) container.key = value
                            candidatePath?.let { onCandidate(it, value) }
                        }
                    }
                    // 普通字符即时解码进 partial 流（未追踪的字符串 decoded 为 null，自动跳过）
                    else -> appendDecoded(char, onPartial)
                }
                continue
            }
            if (char.isWhitespace()) continue

            when (char) {
                '"' -> {
                    insideString = true
                    readingKey = container.section != null && previous in "{,"
                    candidatePath = if (previous == ':') {
                        val section = container.section
                        val key = container.key
                        if (section != null && key != null) {
                            (if (section.isEmpty()) key else "$section.$key").takeIf { it in paths }
                        } else null
                    } else null
                    if (readingKey || candidatePath != null) {
                        token = StringBuilder().append(char)
                        decoded = StringBuilder()
                    }
                }
                '{' -> {
                    val section = container.key?.takeIf { previous == ':' && container.section == "" && it in sections }
                    nesting.addLast(Container('}', section))
                }
                '[' -> nesting.addLast(Container(']', section = null))
                '}', ']' -> {
                    nesting.removeLast()
                    finished = nesting.isEmpty() || char != container.closing
                }
            }
            previous = char
        }
    }

    /** 处理转义符后跟着的那个字符；`u` 开启 4 位十六进制攒位（攒位由 append 的主循环拦截）。 */
    private suspend fun appendEscaped(char: Char, onPartial: suspend (String, String) -> Unit) {
        if (char == 'u') {
            pendingUnicode = StringBuilder()
            return
        }
        val decodedChar = when (char) {
            'n' -> '\n'
            't' -> '\t'
            'r' -> '\r'
            'b' -> '\b'
            // JSON 的 \f 是换页符 U+000C；Kotlin 没有 \f 转义，只能走 \uXXXX
            'f' -> '\u000C'
            '"', '\\', '/' -> char
            // 未知转义按字面透传；终态严格解析失败即 Parse，partial 侧不吞不猜
            else -> char
        }
        appendDecoded(decodedChar, onPartial)
    }

    private suspend fun appendDecoded(c: Char, onPartial: suspend (String, String) -> Unit) {
        val buffer = decoded ?: return
        buffer.append(c)
        candidatePath?.let { onPartial(it, buffer.toString()) }
    }
}
