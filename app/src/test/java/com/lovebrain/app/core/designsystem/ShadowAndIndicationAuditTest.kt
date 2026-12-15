package com.lovebrain.app.core.designsystem

import com.lovebrain.app.core.testing.SourceScan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 结构守卫：全仓去硬件阴影与暗黑按压波纹的三道闸。
 *
 * 1. **整个 `ui/` 目录**不得再出现 `Modifier.shadow(...)`（含其专属常量）——不限于当初包 3 的文件清单，
 *    后来并入的知识库人物卡 / 详情卡 / 确认层同样在内；
 * 2. [LoveBrainTheme] 必须在 MaterialTheme 的 content 内层 provide [androidx.compose.foundation.LocalIndication]
 *    （MaterialTheme 1.2.1 自身会重新 provide 默认 ripple，外层包会被盖掉）；
 * 3. 悬浮球必须先裁圆再挂点击（debug 默认 indication 的方形 ripple 盖过 90° 圆角就炸黑方块）。
 *
 * 按形状认、掩掉注释后断言，不依赖文案。
 */
class ShadowAndIndicationAuditTest {

    private fun moduleRoot(): File =
        listOf(File("src/main/java/com/lovebrain/app"), File("app/src/main/java/com/lovebrain/app"))
            .first { it.isDirectory }

    /** `ui/` 下全部 Kotlin 源码（递归），路径以 `ui/` 开头、与平台无关。 */
    private fun uiSources(): List<String> {
        val root = moduleRoot()
        return File(root, "ui").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { root.toPath().relativize(it.toPath()).toString().replace(File.separatorChar, '/') }
            .sorted()
            .toList()
    }

    private fun src(path: String): String {
        val file = File("src/main/java/com/lovebrain/app/$path").takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/$path")
        assertTrue("找不到源码：$path", file.isFile)
        return SourceScan.maskComments(file.readText(Charsets.UTF_8))
    }

    // ———————————————— 闸 1：全 ui/ 零硬件阴影 ————————————————

    @Test
    fun `no ui source draws a hardware shadow`() {
        val sources = uiSources()
        assertTrue("找不到 ui/ 源码目录，扫描器失效", sources.size > 50)
        val offenders = sources.filter { Regex("""\.shadow\(""").containsMatchIn(src(it)) }
        assertTrue(
            "ui/ 下不得再画 Modifier.shadow（层次用 1dp 主题色描边），违例：$offenders",
            offenders.isEmpty()
        )
    }

    @Test
    fun `shadow-only spec constants are gone`() {
        // 每个常量都曾专属服务某处 .shadow(...)；shadow 死了常量也必须死，不许留死档
        listOf(
            "ui/home/HomeSpec.kt" to listOf("COVER_BUTTON_ELEVATION", "LAUNCH_HALO", "LAUNCH_HALO_ALPHA", "UTILITY_SHADOW_ALPHA", "SHEET_ELEVATION"),
            "ui/knowledge/KnowledgeSpec.kt" to listOf(
                "SHEET_SHADOW_ELEVATION", "SHEET_SHADOW",
                "CARD_ELEVATION", "CARD_SHADOW", "CARD_ELEVATION_DETAIL", "CARD_LINE_SHADOW",
                "CONFIRM_ELEVATION", "CONFIRM_SHADOW"
            ),
            "core/designsystem/DesignTokens.kt" to listOf("BAR_SHADOW_ELEVATION", "BAR_SHADOW_COLOR")
        ).forEach { (path, names) ->
            val source = src(path)
            names.forEach { name ->
                assertFalse("$path 不得保留死档常量 $name", Regex("""\b$name\b""").containsMatchIn(source))
            }
        }
    }

    @Test
    fun `shadow replacement borders are theme-coloured hairlines`() {
        // 去影后需要边界层次的地方统一换成 palette.line 细描边：抽屉、弹窗、面板三处
        assertTrue("KnowledgeSheet 必须用主题色细描边承接层次", Regex("""border\(1\.dp, palette\.line\.copy\(alpha = 0\.7f\), shape\)""").containsMatchIn(src("ui/knowledge/KnowledgeSheet.kt")))
        assertTrue("ProfileSheet 必须用主题色细描边承接层次", Regex("""border\(1\.dp, palette\.line\.copy\(alpha = 0\.7f\), shape\)""").containsMatchIn(src("ui/profile/ProfileSheet.kt")))
        assertTrue("ProfileDiscardConfirm 必须用主题色细描边承接层次", Regex("""border\(1\.dp, palette\.line\.copy\(alpha = 0\.7f\), shape\)""").containsMatchIn(src("ui/profile/ProfileDiscardConfirm.kt")))
        assertTrue("知识库确认层必须用主题色细描边承接层次", Regex("""border\(1\.dp, palette\.line\.copy\(alpha = 0\.7f\), shape\)""").containsMatchIn(src("ui/knowledge/KnowledgeConfirmLayer.kt")))
        assertTrue("知识库详情卡必须保留 line 细描边", Regex("""\.border\(KnowledgeSpec\.CARD_BORDER_WIDTH, outline, shape\)""").containsMatchIn(src("ui/knowledge/KnowledgeDetailCards.kt")))
        assertTrue("人物海报卡必须用主题色细描边承接层次", Regex("""border\(1\.dp, LoveBrainTheme\.colors\.line\.copy\(alpha = 0\.7f\), RoundedCornerShape\(size\.radius\)\)""").containsMatchIn(src("ui/knowledge/PersonCard.kt")))
    }

    // ———————————————— 闸 2：全局关波纹 ————————————————

    @Test
    fun `theme kills the default ripple inside MaterialTheme`() {
        val source = src("core/designsystem/DesignTokens.kt")
        assertTrue("必须定义空绘制的 NoIndication", Regex("""object NoIndication : Indication""").containsMatchIn(source))
        assertTrue(
            "NoIndication 实例必须只跑 drawContent（不画任何按压效果）",
            Regex("""drawIndication\(\)[\s\S]*?drawContent\(\)""").containsMatchIn(source)
        )
        assertTrue(
            "必须经 LocalIndication provides NoIndication 全局关闭默认波纹",
            Regex("""LocalIndication provides NoIndication""").containsMatchIn(source)
        )
        // MaterialTheme 1.2.1 自身重新 provide 默认 ripple：NoIndication 包在它外层会被盖掉
        val themeAt = source.indexOf("MaterialTheme(")
        val provideAt = source.indexOf("LocalIndication provides NoIndication")
        assertTrue("LoveBrainTheme 里必须包 MaterialTheme", themeAt >= 0)
        assertTrue("必须在 MaterialTheme 之后再 provide", provideAt > themeAt)
        // provide 必须在 MaterialTheme 的 content lambda 里：下一个 CompositionLocalProvider 开括号在 provide 之后、content 调用之内
        val contentOpen = source.indexOf("content = {", themeAt)
        assertTrue("LocalIndication provide 必须写在 MaterialTheme 的 content lambda 里", contentOpen in 0 until provideAt)
    }

    // ———————————————— 闸 3：悬浮球 ————————————————

    @Test
    fun `bubble clips to a circle before attaching the click`() {
        val source = src("ui/floating/FloatingBubble.kt")
        // 顺序必须是 clip(CircleShape) 在前、clickable(indication = null) 在后：先裁圆才能保证任何 indication 都出不了圆界
        val clipAt = source.indexOf(".clip(CircleShape)")
        val clickAt = source.indexOf(".clickable(")
        assertTrue("悬浮球必须裁圆", clipAt >= 0)
        assertTrue("悬浮球必须挂点击", clickAt >= 0)
        assertTrue("必须先裁圆再挂点击（clip 在 clickable 之前）", clipAt < clickAt)
        assertTrue("悬浮球点击必须显式 indication = null（独立 Compose root，拿不到主题 NoIndication）", Regex("""indication = null""").containsMatchIn(source))
    }

    @Test
    fun `badge stays outside the clipped bubble body`() {
        val source = src("ui/floating/FloatingBubble.kt")
        // 角标 absoluteOffset 越出球界：clickable/clip 只包球本体，角标必须挂外层免被裁切
        val badgeAt = source.indexOf("FloatingTags.BADGE")
        val bodyClickAt = source.indexOf(".clickable(")
        val bodyClose = source.indexOf("}", bodyClickAt)
        assertTrue("角标必须还在悬浮球里", badgeAt >= 0)
        assertTrue("角标必须挂在裁剪层之外", badgeAt > bodyClose)
    }

    // ———————————————— 主题色描边与波纹无回归 ————————————————

    @Test
    fun `no Color Black drop shadows survive anywhere under ui`() {
        // Color.Black 在 ui/ 下只剩封面羽化蒙版（BlendMode.DstIn 的渐变端点）与立绘上的压暗层，
        // 不得再作投影色
        val shadowish = listOf("ambientColor", "spotColor")
        uiSources().forEach { path ->
            val source = src(path)
            shadowish.forEach { param ->
                assertFalse("$path 不得再给 shadow 传 $param", Regex("""$param\s*=""").containsMatchIn(source))
            }
        }
    }
}
