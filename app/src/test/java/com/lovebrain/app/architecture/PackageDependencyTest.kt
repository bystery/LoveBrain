package com.lovebrain.app.architecture

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * LoveBrain v1.5 四层单向依赖硬门禁（0 存量债基线，任何越界 import 立即失败）：
 *
 * ui (只渲染+发 Intent) -> viewmodel / feature -> domain(model/port/prompt/usecase) <- data / service
 * core -> 独立设计系统（仅依赖 Compose 与 model）
 * di -> 唯一装配根
 */
class PackageDependencyTest {

    private val forbidden: Map<String, List<String>> = mapOf(
        "model" to listOf(
            "android.", "androidx.",
            "com.lovebrain.app.data.", "com.lovebrain.app.domain.",
            "com.lovebrain.app.service.", "com.lovebrain.app.ui.",
            "com.lovebrain.app.viewmodel.", "com.lovebrain.app.feature."
        ),
        "core" to listOf(
            "android.", "java.io.File", "org.koin.",
            "com.lovebrain.app.data.", "com.lovebrain.app.domain.",
            "com.lovebrain.app.service.", "com.lovebrain.app.ui.",
            "com.lovebrain.app.viewmodel.", "com.lovebrain.app.feature."
        ),
        "domain" to listOf(
            "android.", "androidx.",
            "com.lovebrain.app.data.", "com.lovebrain.app.service.",
            "com.lovebrain.app.ui.", "com.lovebrain.app.viewmodel.",
            "com.lovebrain.app.feature."
        ),
        "feature" to listOf(
            "android.", "androidx.",
            "com.lovebrain.app.data.", "com.lovebrain.app.service.",
            "com.lovebrain.app.ui.", "com.lovebrain.app.viewmodel."
        ),
        "viewmodel" to listOf(
            "android.content.", "android.provider.", "java.io.File",
            "com.lovebrain.app.data.", "com.lovebrain.app.service.",
            "com.lovebrain.app.ui."
        ),
        "ui" to listOf(
            "java.io.File",
            "com.lovebrain.app.data.",
            "com.lovebrain.app.service."
        ),
        "service" to listOf(
            "com.lovebrain.app.data.",
            "com.lovebrain.app.ui.",
            "com.lovebrain.app.viewmodel.",
            "com.lovebrain.app.feature."
        ),
        "data" to listOf(
            "com.lovebrain.app.service.",
            "com.lovebrain.app.ui.",
            "com.lovebrain.app.viewmodel.",
            "com.lovebrain.app.feature."
        )
    )

    private fun mainRoot(): File {
        val root = File("src/main/java/com/lovebrain/app")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app")
        assertTrue("找不到主源码目录：$root", root.isDirectory)
        return root
    }

    @Test
    fun `four-layer unidirectional package dependencies have zero violations`() {
        val root = mainRoot()
        val violations = mutableListOf<String>()

        for ((pkg, prefixes) in forbidden) {
            val dir = File(root, pkg)
            if (!dir.isDirectory) continue
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                val rel = "$pkg/" + file.relativeTo(dir).path.replace(File.separatorChar, '/')
                val masked = stripComments(file.readText(Charsets.UTF_8))
                masked.lineSequence().forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.startsWith("import ")) {
                        val imported = trimmed.removePrefix("import ").trim().substringBefore(' ')
                        val hit = prefixes.firstOrNull { imported.startsWith(it) }
                        if (hit != null) {
                            violations.add("$rel -> import $imported (禁止前缀 $hit)")
                        }
                    }
                    // 防全限定名绕过 import 检查（如 com.lovebrain.app.service.FloatingService）
                    prefixes.filter { it.startsWith("com.lovebrain.app.") }.forEach { forbiddenPrefix ->
                        if (!trimmed.startsWith("import ") && !trimmed.startsWith("package ") &&
                            trimmed.contains(forbiddenPrefix)
                        ) {
                            violations.add("$rel -> FQN 引用 $forbiddenPrefix: $trimmed")
                        }
                    }
                }
            }
        }

        assertTrue(
            "发现 ${violations.size} 条跨层依赖违规：\n" + violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    private fun stripComments(src: String): String {
        val out = StringBuilder(src.length)
        var i = 0
        while (i < src.length) {
            when {
                src[i] == '"' -> {
                    val triple = src.startsWith("\"\"\"", i)
                    val start = i
                    i += if (triple) 3 else 1
                    while (i < src.length) {
                        if (triple && src.startsWith("\"\"\"", i)) { i += 3; break }
                        if (!triple && src[i] == '\\') { i += 2; continue }
                        if (!triple && src[i] == '"') { i++; break }
                        i++
                    }
                    out.append(src, start, minOf(i, src.length))
                }
                src.startsWith("//", i) -> {
                    while (i < src.length && src[i] != '\n') { out.append(' '); i++ }
                }
                src.startsWith("/*", i) -> {
                    var depth = 0
                    while (i < src.length) {
                        when {
                            src.startsWith("/*", i) -> { depth++; out.append("  "); i += 2 }
                            src.startsWith("*/", i) -> { depth--; out.append("  "); i += 2 }
                            else -> { out.append(if (src[i] == '\n') '\n' else ' '); i++ }
                        }
                        if (depth == 0) break
                    }
                }
                else -> { out.append(src[i]); i++ }
            }
        }
        return out.toString()
    }
}
