package com.lovebrain.app.util

/**
 * 统一 JSON 提取工具，从模型输出文本中提取首个完整 JSON 对象。
 *
 * extractJsonObject 仅剥离外层 markdown 代码块围栏，并使用括号深度 + 字符串/转义状态机扫描，
 * 正确处理：
 * - 字符串内的括号与代码围栏（`"key": "val}ue ```code```"` 不误截断）
 * - 转义字符（`\"` `\\` `\n` 等）
 * - 外围说明文字（`这是建议：{...}` 可提取）
 * - 外层代码围栏包装（```json ... ```、```JSON ... ```、``` ... ```，允许前导说明文字）
 * - 截断 JSON（括号不配对时返回 null）
 *
 * 不处理多个对象歧义：只返回第一个完整对象。
 */
object Jsons {

    private val LEADING_JSON_FENCE_REGEX = Regex("""```(?:json)?[ \t]*\r?\n?""", RegexOption.IGNORE_CASE)

    /**
     * 从模型原文中提取第一个完整的 JSON 对象字符串。
     *
     * 流程：
     * 1. 仅剥离外层 markdown 代码块开围栏（不按字符串内部的 ``` 截断正文）
     * 2. 从第一个 `{` 开始，逐字符扫描，跟踪字符串上下文、反斜杠转义和括号深度
     * 3. 深度归零时截取完整对象，自然忽略外层闭合围栏与尾部说明
     * 4. 截断（未配对）返回 null
     *
     * @return 完整 JSON 对象字符串，或 null
     */
    fun extractJsonObject(raw: String): String? {
        val s = stripOuterMarkdownFence(raw)

        // 扫描第一个完整 { ... }
        val start = s.indexOf('{')
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escape = false
        var end = -1

        for (i in start until s.length) {
            val c = s[i]

            if (inString) {
                if (escape) {
                    escape = false
                } else when (c) {
                    '\\' -> escape = true
                    '"' -> inString = false
                    // 其他字符在字符串内，不影响括号计数
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                        if (depth < 0) return null // 结构错误
                    }
                }
            }
        }

        return if (end >= 0) s.substring(start, end + 1) else null
    }

    /**
     * 仅剥离外层 markdown 代码块开围栏（不按内部 ``` 截断正文）。
     * 外层闭合围栏位于完整 JSON 对象之外，会在后续括号状态机归零截取时自然排除。
     */
    private fun stripOuterMarkdownFence(raw: String): String {
        val lines = raw.trim().lines()
        var startIdx = 0
        while (startIdx < lines.size && lines[startIdx].isBlank()) {
            startIdx++
        }
        if (startIdx >= lines.size) return ""

        val firstLine = lines[startIdx].trim()
        val isStandaloneFence =
            firstLine.startsWith("```") && firstLine.removePrefix("```").none { it == '{' }
        val isInlineJsonFence =
            firstLine.startsWith("```json", ignoreCase = true) &&
                firstLine.removePrefix("```json").none { it == '{' }

        if (isStandaloneFence || isInlineJsonFence) {
            val afterFence = LEADING_JSON_FENCE_REGEX.replaceFirst(lines[startIdx], "")
            return buildString {
                if (afterFence.isNotEmpty()) append(afterFence)
                for (i in (startIdx + 1) until lines.size) {
                    if (isNotEmpty()) append('\n')
                    append(lines[i])
                }
            }.trim()
        }

        // 兼容紧凑单行围栏：```{"a":1}``` 或 ```json{"a":1}```
        val trimmed = raw.trim()
        if (trimmed.startsWith("```")) {
            val afterFence = LEADING_JSON_FENCE_REGEX.replaceFirst(trimmed, "")
            if (afterFence.trimStart().startsWith('{')) {
                return afterFence.trim()
            }
        }

        return trimmed
    }
}
