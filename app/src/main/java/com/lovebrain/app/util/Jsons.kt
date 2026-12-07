package com.lovebrain.app.util

/**
 * 统一 JSON 提取工具，从模型输出文本中提取首个完整 JSON 对象。
 *
 * extractJsonObject 使用括号深度扫描，正确处理：
 * - 字符串内的括号（`"key": "val}ue"` 不误匹配）
 * - 转义字符（`\"` `\\` 等）
 * - 外围说明文字（`这是建议：{...}` 可提取）
 * - 代码围栏包装（```json ... ```）
 * - 截断 JSON（括号不配对时返回 null）
 *
 * 不处理多个对象歧义：只返回第一个完整对象。
 */
object Jsons {

    /**
     * 从模型原文中提取第一个完整的 JSON 对象字符串。
     *
     * 流程：
     * 1. 去除代码围栏包装（```json ... ``` 或 ``` ... ```）
     * 2. 从第一个 `{` 开始，逐字符扫描，跟踪字符串上下文和括号深度
     * 3. 深度归零时截取完整对象
     * 4. 截断（未配对）返回 null
     *
     * @return 完整 JSON 对象字符串，或 null
     */
    fun extractJsonObject(raw: String): String? {
        var s = raw.trim()

        // 去除代码围栏
        if (s.startsWith("```")) {
            s = s.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trim()
            val fenceEnd = s.indexOf("```")
            if (fenceEnd >= 0) {
                s = s.substring(0, fenceEnd).trim()
            }
        }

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
}
