package com.lovebrain.app.ui.home

import android.content.Context
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.R
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.feature.home.HomeIntent
import com.lovebrain.app.feature.home.HomeUiState
import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.home.HomeSpec as Spec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 重制包 1 的结构守卫：封面字色、二级页几何、线框图标对占位方块的替换。
 * 这些是「照原型重画」的承重墙——退回旧写法时页面照样能跑，只有这里会红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    // 真实手机尺寸的视口：默认视口太矮，封面之下的宫格与二级页下半部分不在屏内
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class HomeVisualOverhaulTest {

    @get:Rule
    val rule = createComposeRule()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun text(id: Int): String = app.getString(id)

    private val stateHolder: MutableState<HomeUiState> = mutableStateOf(HomeUiState())
    private val intents: MutableList<HomeIntent> = mutableListOf()

    private fun mount(initial: HomeUiState = HomeUiState()) {
        stateHolder.value = initial
        rule.setContent {
            val state = stateHolder.value
            LoveBrainTheme(theme = state.themeId) {
                HomeOverviewScreen(state = state, onIntent = { intents += it })
            }
        }
        rule.waitForIdle()
    }

    private fun switchTheme(theme: ThemeId) {
        stateHolder.value = stateHolder.value.copy(themeId = theme)
        rule.waitForIdle()
    }

    // ───────────────────────── 封面 ─────────────────────────

    @Test
    fun `cover renders its brand lettering and person pill under all five themes`() {
        mount()
        // 语义树里没有字色（Text 的颜色不进 SemanticsProperties），取色的规则由下面的源码级守卫把守；
        // 这里守住的是「五套主题下封面都不崩、该有的字都在」
        ThemeId.entries.forEach { theme ->
            switchTheme(theme)
            rule.onNodeWithText(text(R.string.home7_brand_caption)).assertIsDisplayed()
            rule.onNodeWithText(text(R.string.home7_no_person)).assertIsDisplayed()
            rule.onNodeWithContentDescription(text(R.string.home7_change_theme)).assertIsDisplayed()
        }
    }

    @Test
    fun `cover art runs to the top edge and only the lettering avoids it`() {
        mount()
        // 通顶的是画报图；品牌栏作为封面最靠上的文字，必须让出品牌栏上距，而不是贴着屏幕顶
        val caption = rule.onNodeWithText(text(R.string.home7_brand_caption)).fetchSemanticsNode().boundsInRoot
        assertTrue("品牌小字应让出上距，实际 top=${caption.top}px", caption.top > 0f)
    }

    // ───────────────────────── 最近人物卡 ─────────────────────────

    @Test
    fun `recent person card stacks its tags below the avatar row instead of on top of it`() {
        val person = PersonSummary(
            id = PersonId("p_1"),
            name = "林小鹿",
            bio = "喜欢咖啡 · 插画师 · 养了一只猫",
            tags = listOf("温柔", "好奇心"),
            phase = RelationPhase.AMBIGUOUS,
            mbti = "INFJ",
            zodiac = "双鱼座"
        )
        // 最近人物卡取的是知识库里的当前人物
        mount(HomeUiState(knowledge = KnowledgeSnapshot(people = listOf(person)), personId = person.id))

        // 卡在封面与启动卡之下，先滚进视口再量几何
        val card = rule.onNodeWithTag(HomeTags.CARD_RECENT)
        card.performScrollTo()
        val cardBounds = card.fetchSemanticsNode().boundsInRoot
        fun inCard(label: String) = rule.onAllNodesWithText(label, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { it.boundsInRoot }
            .single { cardBounds.contains(it.center) }

        val name = inCard(person.name)
        val phase = inCard(RelationPhase.AMBIGUOUS.wireValue)
        val trait = inCard("温柔")

        // 回归守卫：有数据的人物卡曾把标签行直接叠在 (0,0)，盖住头像与姓名。
        // 正确的层次是：头像行（姓名所在行）在上，关系阶段与特质标签依次在它下方
        assertTrue(
            "关系阶段标签应在姓名行之下：姓名 bottom=${name.bottom}px，标签 top=${phase.top}px",
            phase.top >= name.bottom
        )
        assertTrue(
            "特质标签应在姓名行之下：姓名 bottom=${name.bottom}px，标签 top=${trait.top}px",
            trait.top >= name.bottom
        )
        // 三枚标签都要真的画出来，而不是因为缺数据被整体跳过
        rule.onAllNodesWithText("温柔", useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithText("好奇心", useUnmergedTree = true).assertCountEquals(1)
    }

    // ───────────────────────── 二级页 ─────────────────────────

    @Test
    fun `sub page reveals the cover above itself and its header button goes back`() {
        // 二级页由 HomeRoute 叠在概览之上；几何与返回是页自身的职责，所以直接挂页本身
        val pageIntents = mutableListOf<HomeIntent>()
        rule.setContent {
            LoveBrainTheme { HomePeoplePage(state = HomeUiState(), onIntent = { pageIntents += it }) }
        }
        rule.waitForIdle()
        val top = rule.onNodeWithTag(HomeTags.SUBPAGE).fetchSemanticsNode().boundsInRoot.top
        // 原型 `.dsurface{inset:40px 0 0}`：浮层上沿露出下层封面，不是从屏幕顶齐平盖下来
        assertTrue("二级页须露出下层封面，实际 top=${top}px", top > 0f)
        assertTrue("二级页上沿应在 57dp 标题栏高度之内，实际 top=${top}px", top < px(Spec.SUBPAGE_HEADER_HEIGHT.value))

        // 顶栏关闭钮只有无障碍名、没有可见文字（图标钮），按 contentDescription 定位
        rule.onNodeWithContentDescription(text(R.string.home7_page_close)).performClick()
        rule.waitForIdle()
        assertEquals(listOf<HomeIntent>(HomeIntent.Back), pageIntents.toList())
    }

    @Test
    fun `every sub page renders with empty data under all five themes`() {
        // K1 编译器不支持 @Composable 函数引用，逐页写成 lambda
        val pages: List<@androidx.compose.runtime.Composable (HomeUiState, (HomeIntent) -> Unit) -> Unit> = listOf(
            { state, onIntent -> HomePeoplePage(state, onIntent) },
            { state, onIntent -> HomeThemePage(state, onIntent) },
            { state, onIntent -> HomeInspirationPage(state, onIntent) },
            { state, onIntent -> HomeWeekPage(state, onIntent) },
            { state, onIntent -> HomeUsagePage(state, onIntent) },
            { state, onIntent -> HomeCapturePage(state, onIntent) },
            { state, onIntent -> HomeProvidersPage(state, onIntent) }
        )
        // 空数据是原型重画后最容易崩的边界：空人物、空供应商、未计费、无活动
        var theme by mutableStateOf(ThemeId.ROSE)
        var page by mutableStateOf(pages.first())
        rule.setContent {
            LoveBrainTheme(theme = theme) { page(HomeUiState(themeId = theme)) { } }
        }
        ThemeId.entries.forEach { nextTheme ->
            pages.forEach { composable ->
                theme = nextTheme
                page = composable
                rule.waitForIdle()
                rule.onNodeWithTag(HomeTags.SUBPAGE).assertIsDisplayed()
            }
        }
    }

    // ───────────────────────── 源码级守卫 ─────────────────────────

    @Test
    fun `ui home does not fall back to Material selection controls or hand-drawn placeholder glyphs`() {
        val violations = mutableListOf<String>()
        sourceFiles().forEach { file ->
            val masked = SourceScan.maskComments(file.readText(Charsets.UTF_8))
            masked.lineSequence().forEach { line ->
                val trimmed = line.trim()
                if (!trimmed.startsWith("import ")) return@forEach
                val imported = trimmed.removePrefix("import ").trim()
                if (imported in MATERIAL_SELECTION_CONTROLS) {
                    violations += "${file.name}: $imported（首页选择控件一律自绘）"
                }
            }
            listOf("CloseGlyph", "BackGlyph", "UtilityTitle", "ProviderGlyph").forEach { legacy ->
                if (Regex("\\b$legacy\\b").containsMatchIn(masked)) violations += "${file.name}: 仍引用已删除的占位字形 $legacy"
            }
        }
        assertTrue("发现回退：\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun `icon boxes only ever receive packaged line icons`() {
        val violations = mutableListOf<String>()
        // 只查「直接写出的实参」（形如 X.Y）：形参透传由它自己的调用点把关，这里不重复
        val call = Regex("""IconBox\(\s*([A-Za-z][A-Za-z0-9]*\.\w+)""")
        sourceFiles().forEach { file ->
            SourceScan.maskComments(file.readText(Charsets.UTF_8)).lineSequence().forEach { line ->
                call.findAll(line).forEach { match ->
                    val argument = match.groupValues[1]
                    if (!argument.startsWith("LbIcons.")) violations += "${file.name}: IconBox($argument) 不是 LbIcons 线框图标"
                }
            }
        }
        assertTrue("图标底座必须只装包 0 的线框图标：\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun `raw colour literals live only in the spec`() {
        // 封面上两种字色（品牌字随主题 dark、人物名/副标/期号用固定暖白）在语义树里观测不到，
        // 只能守住它的来源：颜色要么取色槽，要么是 HomeSpec 里的具名常量，页面代码不写死色值
        val literal = Regex("""Color\(0x[0-9A-Fa-f]+""")
        val violations = sourceFiles()
            .filter { it.name != "HomeSpec.kt" }
            .flatMap { file ->
                SourceScan.maskComments(file.readText(Charsets.UTF_8)).lineSequence()
                    .filter { literal.containsMatchIn(it) }
                    .map { "${file.name}: ${it.trim()}" }
            }
        assertTrue("页面代码不得散落色值字面量，收进 HomeSpec：\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    private fun sourceFiles(): List<File> {
        val dir = File("src/main/java/com/lovebrain/app/ui/home")
            .takeIf { it.isDirectory }
            ?: File("app/src/main/java/com/lovebrain/app/ui/home")
        assertTrue("找不到 ui/home 源码目录：$dir", dir.isDirectory)
        return dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun px(dp: Float): Float = with(app.resources.displayMetrics) { dp * density }

    private companion object {
        val MATERIAL_SELECTION_CONTROLS = setOf(
            "androidx.compose.material3.Switch",
            "androidx.compose.material3.RadioButton",
            "androidx.compose.material3.Checkbox"
        )
    }
}
