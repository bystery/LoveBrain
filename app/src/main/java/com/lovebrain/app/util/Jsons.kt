package com.lovebrain.app.util

import kotlinx.serialization.json.Json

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

    private val INLINE_JSON_FENCE_REGEX = Regex("""```(?:json)?""", RegexOption.IGNORE_CASE)
    private val strictJson = Json { isLenient = false }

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
        val afterFence = when {
            firstLine.startsWith("```json", ignoreCase = true) -> firstLine.substring(7)
            firstLine.startsWith("```") -> firstLine.substring(3)
            else -> null
        }
        val trimmedAfterFence = afterFence?.trim().orEmpty()
        val isProseBraceOnFenceLine =
            trimmedAfterFence.startsWith('{') &&
                runCatching { strictJson.parseToJsonElement(trimmedAfterFence) }.isFailure
        val isStandaloneFence =
            afterFence != null &&
                startIdx < lines.lastIndex &&
                (trimmedAfterFence.isEmpty() ||
                    trimmedAfterFence.first() != '{' ||
                    isProseBraceOnFenceLine)

        if (isStandaloneFence) {
            return lines.subList(startIdx + 1, lines.size).joinToString("\n").trim()
        }

        // 兼容紧凑单行围栏：```{"a":1}``` 或 ```json{"a":1}```
        val trimmed = raw.trim()
        if (!trimmed.contains('\n') && trimmed.startsWith("```")) {
            val afterCompactFence = INLINE_JSON_FENCE_REGEX.replaceFirst(trimmed, "")
            if (afterCompactFence.trimStart().startsWith('{')) {
                return afterCompactFence.trim()
            }
        }

        return trimmed
    }
}
