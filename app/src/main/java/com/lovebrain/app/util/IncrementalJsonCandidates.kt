package com.lovebrain.app.util

import kotlinx.serialization.json.Json

/**
 * 流式增量读取配置的字符串字段：
 * - [append] 的 [onCandidate] 在某条已知 key 的字符串**闭合**时触发一次（完整文本）；
 * - [onPartial] 在已知 key 的字符串值内部**每解码出一个字符**时实时触发（当前已解码文本），
 *   供 UI 逐字打字机边收边显；
 * - 顶层 `image_summaries` 数组字段（含多行转义 `\n`、中文冒号/引号、方括号及嵌套结构）在对象层
 *   整体安全跳过，不进入字符串解码与 `Json.decodeFromString`，不触发 [onCandidate]/[onPartial]，
 *   绝不打断前 15 条流式候选且不抛 `SerializationException`。
 * 两个回调都是 `suspend`：消费方要切回主线程并让取消原样穿透（不吞 CancellationException），
 * 解析器同步跑在流的 collect 里，挂起回调在这里天然成立。
 *
 * 转义安全：`\n` `\t` `\r` `\b` `\f` `\"` `\\` `/` 即时解码；`\uXXXX` 攒满 4 位十六进制
 * 才解码——半截转义序列绝不吐给 UI。非法十六进制按原样跳过（宽容透传，终态严格解析
 * 仍是唯一权威，解析失败由调用方按 Parse 收口）。
 */
internal class IncrementalJsonCandidates(private val paths: Set<String>) {
    private class Container(
        val closing: Char,
        val section: String?,
        val skipping: Boolean = false,
        val skipDelimited: Boolean = false
    ) {
        var key: String? = null
        var arrayIndex: Int = -1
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
    private var skippingValue = false
    private var skipScalarString = false
    private var expectingValue = false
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
            if (insideString) {
                if (skipScalarString) {
                    when {
                        escaped -> escaped = false
                        char == '\\' -> escaped = true
                        char == '"' -> {
                            insideString = false
                            skipScalarString = false
                            previous = '"'
                        }
                    }
                    continue
                }
                if (readingKey || candidatePath != null) {
                    token?.append(char)
                }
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
                        val wasReadingKey = readingKey
                        val completedPath = candidatePath
                        val quoted = token
                        readingKey = false
                        candidatePath = null
                        skippingValue = false
                        expectingValue = false
                        token = null
                        decoded = null
                        pendingUnicode = null
                        if (quoted != null) {
                            val value = Json.decodeFromString<String>(quoted.toString())
                            if (wasReadingKey) {
                                nesting.last().key = value
                            } else if (completedPath != null) {
                                onCandidate(completedPath, value)
                            }
                        }
                    }
                    // 普通字符即时解码进 partial 流（未追踪的字符串 decoded 为 null，自动跳过）
                    else -> appendDecoded(char, onPartial)
                }
                continue
            }
            if (char.isWhitespace()) continue

            if (skippingValue) {
                when (char) {
                    '"' -> {
                        insideString = true
                        skipScalarString = true
                        escaped = false
                    }
                    ':' -> {
                        expectingValue = false
                        if (!nesting.last().skipping) {
                            nesting.last().key = null
                        }
                    }
                    '{' -> {
                        if (nesting.last().skipping || expectingValue) {
                            nesting.addLast(
                                Container(
                                    closing = '}',
                                    section = null,
                                    skipping = true,
                                    skipDelimited = !nesting.last().skipping
                                )
                            )
                        }
                    }
                    '[' -> {
                        if (nesting.last().skipping || expectingValue) {
                            nesting.addLast(
                                Container(
                                    closing = ']',
                                    section = null,
                                    skipping = true,
                                    skipDelimited = !nesting.last().skipping
                                )
                            )
                        }
                    }
                    '}', ']' -> {
                        val popped = nesting.removeLast()
                        if (nesting.isEmpty() || char != popped.closing) {
                            finished = true
                        } else if (!nesting.last().skipping) {
                            skippingValue = false
                            expectingValue = false
                        }
                    }
                    ',' -> {
                        skippingValue = false
                        expectingValue = false
                        if (!nesting.last().skipping) {
                            nesting.last().key = null
                        }
                    }
                }
                previous = char
                continue
            }

            val container = nesting.last()
            when (char) {
                '"' -> {
                    insideString = true
                    readingKey = !container.skipping && container.section != null && previous in "{,"
                    candidatePath = if (!container.skipping && previous == ':') enterValuePath() else null
                    if (readingKey || candidatePath != null) {
                        token = StringBuilder().append(char)
                        decoded = StringBuilder()
                    }
                }
                ':' -> {
                    expectingValue = true
                    val inActiveObject = !container.skipping && container.section != null
                    if (inActiveObject && container.key in SKIPPED_FIELDS) {
                        skippingValue = true
                    } else {
                        candidatePath = if (inActiveObject) enterValuePath() else null
                    }
                }
                '{' -> {
                    expectingValue = false
                    val section = container.key?.takeIf {
                        !container.skipping && previous == ':' && container.section == "" &&
                            it !in SKIPPED_FIELDS && it in sections
                    }
                    val skip = container.skipping || (previous in ":,[{" && section == null)
                    nesting.addLast(Container('}', section, skipping = skip))
                    candidatePath = null
                }
                '[' -> {
                    expectingValue = false
                    val isValuedArray = container.skipping || previous in ":,[{"
                    val isTrackedArray = isValuedArray &&
                        !container.skipping &&
                        container.closing == '}' &&
                        container.section == "" &&
                        container.key != SKIPPED_ARRAY_FIELD
                    nesting.addLast(Container(']', section = null, skipping = !isTrackedArray))
                    candidatePath = null
                }
                '}', ']' -> {
                    expectingValue = false
                    val popped = nesting.removeLast()
                    candidatePath = null
                    if (nesting.isEmpty() || char != popped.closing) {
                        finished = true
                    } else if (popped.skipping && !nesting.last().skipping) {
                        skippingValue = false
                    }
                }
                ',' -> {
                    expectingValue = false
                    candidatePath = null
                    val top = nesting.last()
                    if (top.closing == ']' && !top.skipping) {
                        top.arrayIndex++
                    } else if (top.closing == '{' && top.section != null && top.key in SKIPPED_FIELDS) {
                        skippingValue = true
                        top.key = null
                    }
                }
            }
            previous = char
        }
    }

    private fun enterValuePath(): String? {
        val container = nesting.lastOrNull() ?: return null
        val section = container.section
        if (section != null) {
            val key = container.key
            if (section.isEmpty()) {
                return key?.takeIf { it != SKIPPED_ARRAY_FIELD && it in paths }
            }
            return key?.let { "$section.$it" }?.takeIf { it in paths }
        }
        if (nesting.size >= 2) {
            val parent = nesting[nesting.size - 2]
            if (parent.closing == '{' && parent.section == "") {
                val key = parent.key
                if (key != null && key != SKIPPED_ARRAY_FIELD && key in paths) {
                    return "$key[${container.arrayIndex}]"
                }
            }
        }
        return null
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

    companion object {
        const val SKIPPED_ARRAY_FIELD = "image_summaries"
        private val SKIPPED_FIELDS = setOf(SKIPPED_ARRAY_FIELD)
    }
}
