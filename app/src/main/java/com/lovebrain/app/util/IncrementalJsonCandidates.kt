package com.lovebrain.app.util

import kotlinx.serialization.json.Json

/** Reads the configured string fields from a root JSON object without rescanning earlier chunks. */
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

    fun append(chunk: String, onCandidate: (path: String, value: String) -> Unit) {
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
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> {
                        insideString = false
                        previous = char
                        val quoted = token
                        token = null
                        if (quoted != null) {
                            val value = Json.decodeFromString<String>(quoted.toString())
                            if (readingKey) container.key = value
                            candidatePath?.let { onCandidate(it, value) }
                        }
                    }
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
                    if (readingKey || candidatePath != null) token = StringBuilder().append(char)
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
}
