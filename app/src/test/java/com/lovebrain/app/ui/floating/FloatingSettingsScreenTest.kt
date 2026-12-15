package com.lovebrain.app.ui.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.PanelBackdropOpacity
import com.lovebrain.app.ReplyCardLayout
import com.lovebrain.app.core.designsystem.LoveBrainDesignTokens
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.LoveBrainType
import com.lovebrain.app.core.testing.SourceScan
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.FloatingUsageStat
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.knowledge.LocalKnowledgeImageDispatcher
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * 悬浮窗设置页单测：
 * · 根治「纯黑底配深灰字」P0 守门（透明底色解析 + 源码级禁止对 Color.Transparent 调用 .copy）；
 * · 当前人物单行横向头像胶囊列直接切换与空态占位；
 * · 持续意图开关联动显隐（关态保草稿）、通栏多行输入框、内嵌 `×` 静默清空、
 *   400ms 防抖自动保存、失焦与 onDispose 仅在脏草稿时立即补发；
 * · 费用统计 5 项静态卡片展示（TABULAR_NUMS 等宽数字、今日高亮、不轮播、null 占位）；
 * · 自适应高度右下角 resizeHandle、三组骨架、精简项反例、36×20 开关、
 *   图标大小 / 回复卡片分段与透明度滑杆实时 5% 吸附预览。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class FloatingSettingsScreenTest {
    @get:Rule
    val rule = createComposeRule()

    private val first = PersonSummary(PersonId("p1"), "安安", "")
    private val second = PersonSummary(PersonId("p2"), "小鹿", "")
    private val third = PersonSummary(PersonId("p3"), "阿青", "")
    private val intents = mutableListOf<FloatingIntent>()
    private val focusEvents = mutableListOf<Boolean>()
    private var composeFocusManager: FocusManager? = null

    private fun mount(
        state: FloatingUiState,
        resizeHandle: (@Composable () -> Unit)? = null
    ) {
        mountState(initialState = state, resizeHandle = resizeHandle)
    }

    private fun mountState(
        initialState: FloatingUiState,
        onStateIntent: (FloatingUiState, FloatingIntent) -> FloatingUiState = { s, _ -> s },
        resizeHandle: (@Composable () -> Unit)? = null
    ) {
        intents.clear()
        focusEvents.clear()
        rule.setContent {
            composeFocusManager = LocalFocusManager.current
            var state by mutableStateOf(initialState)
            Box(Modifier.size(300.dp, 520.dp)) {
                CompositionLocalProvider(LocalKnowledgeImageDispatcher provides Dispatchers.Unconfined) {
                    LoveBrainTheme(theme = state.theme) {
                        FloatingSettingsScreen(
                            state = state,
                            inputEvents = PanelInputEvents(
                                request = {},
                                focusChanged = { _, focused -> focusEvents += focused }
                            ),
                            onIntent = { intent ->
                                intents += intent
                                state = onStateIntent(state, intent)
                            },
                            onOpenAppPage = {},
                            onTemporarilyHide = {},
                            onCloseWindow = {},
                            resizeHandle = resizeHandle
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    // ═══ P0 无纯黑底守门 ═══

    @Test
    fun `unselected segments and cards stay transparent without black opaque fill under translucent surface`() {
        ThemeId.entries.forEach { theme ->
            val palette = LoveBrainDesignTokens.palette(theme)
            val unselected = settingsSegmentColors(isSelected = false, palette = palette, surfaceAlpha = 0.5f)
            assertEquals("未选中分段格底色必须直接是纯透明", Color.Transparent, unselected.background)
            assertFalse("未选中分段格严禁变成不透明纯黑底", unselected.background.alpha > 0f)
            assertEquals("透明底不得被覆写 alpha", 0f, unselected.background.alpha, 0.0001f)
            assertEquals("未选中文字必须使用清晰可读的 textSecondary", palette.textSecondary, unselected.text)

            val selected = settingsSegmentColors(isSelected = true, palette = palette, surfaceAlpha = 0.5f)
            assertEquals("选中分段格底色必须跟随主题实底与面板透明度", palette.action.copy(alpha = 0.5f), selected.background)
            assertEquals(Color.White, selected.text)
        }

        val sourceFile = File("src/main/java/com/lovebrain/app/ui/floating/FloatingSettingsScreen.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/lovebrain/app/ui/floating/FloatingSettingsScreen.kt")
        assertTrue("找不到 FloatingSettingsScreen.kt：${sourceFile.absolutePath}", sourceFile.isFile)
        val masked = SourceScan.maskComments(sourceFile.readText(Charsets.UTF_8))
        assertTrue("源码必须通过 settingsSegmentColors 统一解析分段底色", masked.contains("settingsSegmentColors("))
        assertFalse(
            "绝对禁止对 Color.Transparent 调用 .copy(alpha = ...) 导致纯黑底",
            Regex("""Color\.Transparent\s*\.copy\s*\(""").containsMatchIn(masked)
        )
        assertFalse(
            "绝对禁止对透明分支再套 .copy(alpha = ...) 导致纯黑底",
            Regex("""else\s+Color\.Transparent\s*\)?\s*\.copy\s*\(""").containsMatchIn(masked)
        )
        assertFalse(
            "绝对禁止对 Color.Transparent 做任何链式颜色覆写",
            Regex("""Color\.Transparent\s*\.\s*[A-Za-z]""").containsMatchIn(masked)
        )
    }

    // ═══ 当前人物：单行横向头像胶囊列 ═══

    @Test
    fun `horizontal person capsules align on one row and switch directly on tap`() {
        mount(FloatingUiState(activePerson = first, people = listOf(first, second, third)))

        rule.onNodeWithTag(ROW_PERSON).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("当前人物").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("›").assertDoesNotExist()
        rule.onNodeWithText("⌄").assertDoesNotExist()

        val activeCapsule = rule.onNode(hasText(first.name) and hasClickAction())
        val secondCapsule = rule.onNode(hasText(second.name) and hasClickAction())
        activeCapsule.performScrollTo().assertIsDisplayed().assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        secondCapsule.performScrollTo().assertIsDisplayed().assertIsNotSelected()

        val firstTopBefore = activeCapsule.fetchSemanticsNode().boundsInRoot.top
        val secondTopBefore = secondCapsule.fetchSemanticsNode().boundsInRoot.top
        assertTrue("人物胶囊必须单行横向排列", abs(firstTopBefore - secondTopBefore) <= 2f)

        secondCapsule.performClick()
        rule.runOnIdle {
            assertEquals(listOf<FloatingIntent>(FloatingIntent.SelectPerson(second.id)), intents)
        }
        val firstTopAfter = activeCapsule.fetchSemanticsNode().boundsInRoot.top
        val secondTopAfter = secondCapsule.fetchSemanticsNode().boundsInRoot.top
        assertTrue("点击人物胶囊后不应向下撑开列表", abs(firstTopAfter - secondTopAfter) <= 2f)

        rule.onNodeWithTag(ROW_PERSON).performTouchInput { swipeLeft() }
        rule.waitForIdle()
        rule.onNode(hasText(third.name) and hasClickAction()).performClick()
        rule.runOnIdle {
            assertEquals(FloatingIntent.SelectPerson(third.id), intents.last())
        }
    }

    @Test
    fun `empty people list shows a readable placeholder instead of empty capsules`() {
        mount(FloatingUiState())
        rule.onNodeWithTag(ROW_PERSON).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("还没有人物档案").performScrollTo().assertIsDisplayed()
        rule.onAllNodes(hasText(first.name)).assertCountEquals(0)
    }

    // ═══ 持续意图：开关联动显隐 + 通栏多行 + × 静默清空 + 自动保存 ═══

    @Test
    fun `intention toggle collapses input without clearing draft and reveals full width multiline input with silent clear`() {
        mountState(
            initialState = FloatingUiState(
                people = listOf(first),
                intentionDraft = "周末见面",
                settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", false))
            ),
            onStateIntent = { current, intent ->
            when (intent) {
                is FloatingIntent.TogglePersistentIntention ->
                    current.copy(
                        settings = current.settings.copy(
                            persistentIntention = PersistentIntention(current.intentionDraft, intent.enabled)
                        )
                    )
                FloatingIntent.ClearPersistentIntentionSilent ->
                    current.copy(
                        intentionDraft = "",
                        settings = current.settings.copy(
                            persistentIntention = PersistentIntention("", current.settings.persistentIntention.enabled)
                        )
                    )
                is FloatingIntent.UpdatePersistentIntentionDraft -> current.copy(intentionDraft = intent.text)
                else -> current
            }
            }
        )

        // 开关关闭：输入区收起，不画旧「保存」「清空意图」按钮
        rule.onNodeWithContentDescription("启用持续意图").performScrollTo().assertIsOff()
        rule.onNodeWithTag(INTENTION_INPUT).assertDoesNotExist()
        rule.onNodeWithText("保存").assertDoesNotExist()
        rule.onNodeWithText("清空意图").assertDoesNotExist()

        // 打开开关：展开通栏多行输入框，原草稿保留未丢失
        rule.onNodeWithContentDescription("启用持续意图").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("启用持续意图").assertIsOn()
        rule.onNodeWithTag(INTENTION_INPUT).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("周末见面").assertIsDisplayed()

        val cardWidth = rule.onNodeWithTag(CARD_CONTENT).fetchSemanticsNode().boundsInRoot.width
        val inputBounds = rule.onNodeWithTag(INTENTION_INPUT).fetchSemanticsNode().boundsInRoot
        assertTrue("持续意图输入框必须通栏宽度", inputBounds.width >= cardWidth * 0.78f)
        assertTrue(
            "持续意图输入框必须为多行高度",
            inputBounds.height >= with(rule.density) { 48.dp.toPx() }
        )

        // 右侧内嵌 ×：点击立即派发 ClearPersistentIntentionSilent
        rule.onNodeWithTag(INTENTION_CLEAR).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue(intents.contains(FloatingIntent.ClearPersistentIntentionSilent))
            assertFalse(intents.contains(FloatingIntent.ClearPersistentIntention))
        }
        // 草稿清空后 × 隐藏，输入框仍在
        rule.onNodeWithTag(INTENTION_CLEAR).assertDoesNotExist()
        rule.onNodeWithTag(INTENTION_INPUT).assertIsDisplayed()

        // 再次输入后关闭开关：输入区收起，但不派发清空、草稿完整保留
        rule.onNode(hasSetTextAction()).performTextReplacement("保留草稿")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("启用持续意图").performClick()
        rule.mainClock.advanceTimeBy(600)
        rule.waitForIdle()
        rule.onNodeWithTag(INTENTION_INPUT).assertDoesNotExist()
        rule.runOnIdle {
            assertFalse(
                "关闭开关不得再次派发清空",
                intents.count { it == FloatingIntent.ClearPersistentIntentionSilent } > 1
            )
        }

        // 重新开启开关：草稿原样回来
        rule.onNodeWithContentDescription("启用持续意图").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("保留草稿").assertIsDisplayed()
    }

    @Test
    fun `enabled persistent intention debounces auto save by 400ms after draft changes`() {
        mountState(
            initialState = FloatingUiState(
                people = listOf(first),
                intentionDraft = "旧意图",
                settings = FloatingSettings(persistentIntention = PersistentIntention("旧意图", true))
            ),
            onStateIntent = { current, intent ->
                when (intent) {
                    is FloatingIntent.UpdatePersistentIntentionDraft -> current.copy(intentionDraft = intent.text)
                    FloatingIntent.AutoSavePersistentIntention -> current.copy(
                        settings = current.settings.copy(
                            persistentIntention = current.settings.persistentIntention.copy(text = current.intentionDraft)
                        )
                    )
                    else -> current
                }
            }
        )

        rule.onNodeWithTag(INTENTION_INPUT).performScrollTo().assertIsDisplayed()
        rule.runOnIdle { assertTrue("初始无变更不应派发自动保存", intents.isEmpty()) }

        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("新的意图")
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertEquals(
                    listOf<FloatingIntent>(FloatingIntent.UpdatePersistentIntentionDraft("新的意图")),
                    intents
                )
            }

            // 300ms 尚未到达 400ms 防抖阈值
            rule.mainClock.advanceTimeBy(300L)
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertEquals(
                    "400ms 防抖未到期不应触发自动保存",
                    listOf<FloatingIntent>(FloatingIntent.UpdatePersistentIntentionDraft("新的意图")),
                    intents
                )
            }

            // 越过 400ms 自动静默落盘
            rule.mainClock.advanceTimeBy(150L)
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertEquals(
                    listOf<FloatingIntent>(
                        FloatingIntent.UpdatePersistentIntentionDraft("新的意图"),
                        FloatingIntent.AutoSavePersistentIntention
                    ),
                    intents
                )
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `persistent intention flushes immediately on focus loss and on dispose only when draft differs from saved text`() {
        // 1. 干净草稿失焦不重复保存
        mountState(
            initialState = FloatingUiState(
                people = listOf(first),
                intentionDraft = "周末见面",
                settings = FloatingSettings(persistentIntention = PersistentIntention("周末见面", true))
            )
        )
        rule.onNode(hasSetTextAction()).performScrollTo().performClick()
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue("输入框点击后应获得焦点", focusEvents.contains(true))
            composeFocusManager?.clearFocus(force = true)
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(false, focusEvents.last())
            assertTrue("草稿与已存内容一致时失焦不得触发保存", intents.isEmpty())
        }
    }

    @Test
    fun `dirty persistent intention flushes immediately on focus loss before debounce expires`() {
        mountState(
            initialState = FloatingUiState(
                people = listOf(first),
                intentionDraft = "旧意图",
                settings = FloatingSettings(persistentIntention = PersistentIntention("旧意图", true))
            ),
            onStateIntent = { current, intent ->
                when (intent) {
                    is FloatingIntent.UpdatePersistentIntentionDraft -> current.copy(intentionDraft = intent.text)
                    FloatingIntent.AutoSavePersistentIntention -> current.copy(
                        settings = current.settings.copy(
                            persistentIntention = current.settings.persistentIntention.copy(text = current.intentionDraft)
                        )
                    )
                    else -> current
                }
            }
        )

        rule.onNode(hasSetTextAction()).performScrollTo().performClick()
        rule.waitForIdle()

        rule.mainClock.autoAdvance = false
        try {
            rule.onNode(hasSetTextAction()).performTextReplacement("失焦立即存")
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertEquals(
                    listOf<FloatingIntent>(FloatingIntent.UpdatePersistentIntentionDraft("失焦立即存")),
                    intents
                )
                composeFocusManager?.clearFocus(force = true)
            }
            // 仅推进 1 帧（远小于 400ms 防抖）即应触发失焦补发
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                assertTrue(
                    "脏草稿失焦必须不等 400ms 立即补发自动保存",
                    intents.contains(FloatingIntent.AutoSavePersistentIntention)
                )
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun `dirty persistent intention flushes immediately on dispose while clean draft stays silent on dispose`() {
        val disposeIntents = mutableListOf<FloatingIntent>()
        var mounted by mutableStateOf(true)
        var draft by mutableStateOf("离页前保存")
        var saved by mutableStateOf("旧意图")

        rule.setContent {
            Box(Modifier.size(300.dp, 520.dp)) {
                CompositionLocalProvider(LocalKnowledgeImageDispatcher provides Dispatchers.Unconfined) {
                    LoveBrainTheme {
                        if (mounted) {
                            FloatingSettingsScreen(
                                state = FloatingUiState(
                                    people = listOf(first),
                                    intentionDraft = draft,
                                    settings = FloatingSettings(persistentIntention = PersistentIntention(saved, true))
                                ),
                                inputEvents = PanelInputEvents({ }, { _, _ -> }),
                                onIntent = { disposeIntents += it },
                                onOpenAppPage = {},
                                onTemporarilyHide = {},
                                onCloseWindow = {}
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // 脏草稿卸载：onDispose 立即补发一次 AutoSavePersistentIntention
        rule.runOnIdle { mounted = false }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(
                "脏草稿离页 onDispose 必须立即补发一次 AutoSavePersistentIntention",
                listOf<FloatingIntent>(FloatingIntent.AutoSavePersistentIntention),
                disposeIntents
            )
        }
    }

    @Test
    fun `clean persistent intention does not emit auto save on dispose`() {
        val disposeIntents = mutableListOf<FloatingIntent>()
        var mounted by mutableStateOf(true)

        rule.setContent {
            Box(Modifier.size(300.dp, 520.dp)) {
                CompositionLocalProvider(LocalKnowledgeImageDispatcher provides Dispatchers.Unconfined) {
                    LoveBrainTheme {
                        if (mounted) {
                            FloatingSettingsScreen(
                                state = FloatingUiState(
                                    people = listOf(first),
                                    intentionDraft = "已同步意图",
                                    settings = FloatingSettings(persistentIntention = PersistentIntention("已同步意图", true))
                                ),
                                inputEvents = PanelInputEvents({ }, { _, _ -> }),
                                onIntent = { disposeIntents += it },
                                onOpenAppPage = {},
                                onTemporarilyHide = {},
                                onCloseWindow = {}
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle { mounted = false }
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue("草稿与已存内容一致时离页 onDispose 不应重复派发自动保存", disposeIntents.isEmpty())
        }
    }

    // ═══ 费用统计：全部 5 项静态卡片 ═══

    @Test
    fun `usage stat card displays all five items statically with tabular numbers and highlights today`() {
        val stat = FloatingUsageStat(
            todayCost = "¥1.235",
            lastCost = "¥0.420",
            firstTokenSeconds = "1.3s",
            generateCount = 15,
            totalCost = "¥12.680"
        )
        mount(FloatingUiState(people = listOf(first), usageStat = stat))

        rule.onNodeWithTag(GROUP_USAGE).performScrollTo().assertTextEquals("费用统计").assertIsDisplayed()
        rule.onNodeWithTag(CARD_USAGE).performScrollTo().assertIsDisplayed()
        // 不使用顶部轮播组件
        rule.onNodeWithTag(UsageStatTags.BAR).assertDoesNotExist()

        val expectedPalette = LoveBrainDesignTokens.palette(ThemeId.DEFAULT)
        val expectedCells = listOf(
            Triple(USAGE_TODAY, "今日", "¥1.235"),
            Triple(USAGE_LAST, "本次", "¥0.420"),
            Triple(USAGE_FIRST_TOKEN, "首字", "1.3s"),
            Triple(USAGE_COUNT, "累计", "15次"),
            Triple(USAGE_TOTAL, "已统计", "¥12.680")
        )
        val textLayouts = mutableListOf<TextLayoutResult>()
        expectedCells.forEach { (tag, label, value) ->
            rule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            rule.onNodeWithText(label).assertIsDisplayed()
            rule.onNodeWithText(value).assertIsDisplayed()
            textLayouts.clear()
            rule.onNodeWithText(value).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                it(textLayouts)
            }
            val layout = textLayouts.single()
            // Compose 将文字样式放进 spanStyle；段落 style 本身不承载 fontFeatureSettings。
            val valueStyle = layout.layoutInput.style.spanStyle
            assertEquals(
                "费用数值必须启用 TABULAR_NUMS 等宽数字",
                LoveBrainType.TABULAR_NUMS,
                valueStyle?.fontFeatureSettings
            )
            if (tag == USAGE_TODAY) {
                assertEquals("今日费用必须高亮显示", expectedPalette.accentDeep, layout.layoutInput.style.color)
            }
        }

        // 静态展示不轮播：时钟前进 5 秒后全部 5 项仍在树上可见
        rule.mainClock.advanceTimeBy(5_000L)
        rule.waitForIdle()
        expectedCells.forEach { (_, _, value) ->
            rule.onNodeWithText(value).assertIsDisplayed()
        }
    }

    @Test
    fun `usage stat card shows dash for missing first token and concise placeholder when stat is null`() {
        var state by mutableStateOf(
            FloatingUiState(
                people = listOf(first),
                usageStat = FloatingUsageStat("—", "—", firstTokenSeconds = null, generateCount = 0, totalCost = "—")
            )
        )
        rule.setContent {
            Box(Modifier.size(300.dp, 520.dp)) {
                CompositionLocalProvider(LocalKnowledgeImageDispatcher provides Dispatchers.Unconfined) {
                    LoveBrainTheme(theme = state.theme) {
                        FloatingSettingsScreen(
                            state = state,
                            inputEvents = PanelInputEvents({ }, { _, _ -> }),
                            onIntent = { intents += it },
                            onOpenAppPage = {},
                            onTemporarilyHide = {},
                            onCloseWindow = {}
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag(USAGE_FIRST_TOKEN).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription("首字 —").assertIsDisplayed()
        rule.onAllNodesWithText("¥0.00").assertCountEquals(0)

        // 账本尚未加载（usageStat == null）显示简洁占位，不伪造 ¥0.00
        rule.runOnIdle { state = state.copy(usageStat = null) }
        rule.waitForIdle()
        rule.onNodeWithTag(USAGE_EMPTY).performScrollTo().assertTextEquals("暂无费用统计").assertIsDisplayed()
        rule.onAllNodesWithText("¥0.00").assertCountEquals(0)
    }

    // ═══ 自适应高度与右下角 resizeHandle ═══

    @Test
    fun `resize handle renders at bottom end without blocking settings content`() {
        mount(
            state = FloatingUiState(people = listOf(first)),
            resizeHandle = {
                Box(Modifier.size(width = 30.dp, height = 20.dp).testTag("settings-resize-handle"))
            }
        )

        val handle = rule.onNodeWithTag("settings-resize-handle").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val usageCard = rule.onNodeWithTag(CARD_USAGE).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val rootRight = with(rule.density) { 300.dp.toPx() }
        assertTrue("resizeHandle 必须贴在右侧", abs(handle.right - rootRight) <= 2f)
        assertTrue("resizeHandle 必须贴在底部", handle.bottom >= usageCard.bottom)
    }

    // ═══ 分组骨架与精简项反例 ═══

    @Test
    fun `page has display content and usage groups with titles drawn outside their cards`() {
        mount(
            FloatingUiState(
                people = listOf(first),
                settings = FloatingSettings(persistentIntention = PersistentIntention("提示", true))
            )
        )

        val groups = listOf(
            Triple("显示", GROUP_DISPLAY, CARD_DISPLAY),
            Triple("内容", GROUP_CONTENT, CARD_CONTENT),
            Triple("费用统计", GROUP_USAGE, CARD_USAGE)
        )
        groups.forEach { (text, titleTag, cardTag) ->
            rule.onNodeWithTag(titleTag).performScrollTo().assertTextEquals(text).assertIsDisplayed()
            rule.onNodeWithTag(cardTag).assertExists()
            val titleNode = rule.onNodeWithTag(titleTag).fetchSemanticsNode()
            val card = rule.onNodeWithTag(cardTag).fetchSemanticsNode()
            val titleBottom = titleNode.positionInRoot.y + titleNode.size.height
            val cardTop = card.positionInRoot.y
            assertTrue("组名必须完整画在卡片上方：$titleBottom > $cardTop", titleBottom <= cardTop)
        }
        listOf(GROUP_DISPLAY, GROUP_CONTENT, GROUP_USAGE, CARD_DISPLAY, CARD_CONTENT, CARD_USAGE)
            .forEach { rule.onAllNodesWithTag(it).assertCountEquals(1) }
        rule.onNodeWithText("当前人物").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("当前知识库").assertDoesNotExist()
        listOf(ROW_OPACITY, ROW_SIZE, ROW_REPLY, ROW_PERSON, ROW_INTENTION).forEach {
            rule.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        listOf("透明度", "图标大小", "回复卡片", "持续意图").forEach {
            rule.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `pruned entries and the whole assistant group never come back`() {
        mount(FloatingUiState(people = listOf(first), archivedRoundCount = 12))

        listOf(
            "主题 · 跟随主应用", "点击窗外自动收起", "自动捕获消息",
            "悬浮助手", "已归档对话", "打开主应用的供应商设置", "临时隐藏", "关闭窗口", "运行中", "12 轮"
        ).forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        listOf(GROUP_ASSISTANT, CARD_ASSISTANT, ROW_ASSISTANT)
            .forEach { tag -> rule.onAllNodesWithTag(tag).assertCountEquals(0) }
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true).assertCountEquals(1)
    }

    // ═══ 开关几何 ═══

    @Test
    fun `the only switch keeps its role and exact 36 by 20 track with 16dp thumb`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithContentDescription("启用持续意图").performScrollTo()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true).assertCountEquals(1)
        rule.onAllNodesWithTag(SWITCH_TRACK, useUnmergedTree = true)[0]
            .assertWidthIsEqualTo(36.dp).assertHeightIsEqualTo(20.dp)
        rule.onAllNodesWithTag(SWITCH_THUMB, useUnmergedTree = true)[0]
            .assertWidthIsEqualTo(16.dp).assertHeightIsEqualTo(16.dp)
    }

    // ═══ 图标大小 & 回复卡片分段 ═══

    @Test
    fun `reply card and bubble size segments are single select and emit their layout intents`() {
        mount(FloatingUiState(people = listOf(first)))

        rule.onNodeWithText("上下").performScrollTo().assertIsSelected()
        rule.onNodeWithText("左右").performScrollTo().assertIsNotSelected()
        rule.onNodeWithText("标准").performScrollTo().assertIsSelected()
        rule.onNodeWithText("大").performScrollTo().assertIsNotSelected()

        rule.onNodeWithText("左右").performClick()
        rule.onNodeWithText("大").performClick()
        rule.runOnIdle {
            assertEquals(
                listOf<FloatingIntent>(
                    FloatingIntent.UpdateReplyCardLayout(ReplyCardLayout.HORIZONTAL),
                    FloatingIntent.UpdateBubbleSize(BubbleSizeTier.LARGE_DP)
                ),
                intents
            )
        }
        rule.onNodeWithText("大").assertIsSelected()
        rule.onNodeWithText("标准").assertIsNotSelected()
    }

    // ═══ 透明度滑杆 ═══

    @Test
    fun `the opacity slider commits live while dragging and snaps to the five percent grid`() {
        mount(FloatingUiState(people = listOf(first), settings = FloatingSettings(backdropOpacityPercent = 100)))
        rule.onNodeWithText("0%").performScrollTo().assertIsDisplayed()
        val slider = rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
        val sliderBounds = slider.fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(Offset(sliderBounds.width * 0.1f, centerY))
            moveTo(Offset(sliderBounds.width * 0.55f, centerY))
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertTrue("拖动必须实时提交透明度", intents.isNotEmpty())
            intents.forEach {
                assertEquals("每次提交都按 5% 吸附", 0, (it as FloatingIntent.UpdateBackdropOpacity).percent % 5)
            }
        }
        val commitsBeforeRelease = intents.size
        slider.performTouchInput { up() }
        rule.runOnIdle {
            assertEquals("松手不发新 Intent", commitsBeforeRelease, intents.size)
            val committed = intents.last() as FloatingIntent.UpdateBackdropOpacity
            assertTrue(
                "提交不透明度必须落在合法区间",
                committed.percent in PanelBackdropOpacity.MIN_PERCENT..PanelBackdropOpacity.MAX_PERCENT
            )
        }
    }

    @Test
    fun `the slider keeps committing once while repeated events land in the same step`() {
        mount(FloatingUiState(people = listOf(first), settings = FloatingSettings(backdropOpacityPercent = 100)))
        val slider = rule.onNodeWithTag(FloatingTags.OPACITY).performScrollTo()
        val sliderBounds = slider.fetchSemanticsNode().boundsInRoot
        slider.performTouchInput {
            down(Offset(sliderBounds.width * 0.10f, centerY))
            moveTo(Offset(sliderBounds.width * 0.101f, centerY))
            moveTo(Offset(sliderBounds.width * 0.102f, centerY))
            up()
        }
        rule.runOnIdle {
            val steps = intents.map { (it as FloatingIntent.UpdateBackdropOpacity).percent }.distinct()
            assertEquals("同一格不许重复提交", 1, steps.size)
        }
    }

    private companion object {
        const val GROUP_DISPLAY = "settings-group-display"
        const val GROUP_CONTENT = "settings-group-content"
        const val GROUP_USAGE = "settings-group-usage"
        const val GROUP_ASSISTANT = "settings-group-assistant"
        const val CARD_DISPLAY = "settings-card-display"
        const val CARD_CONTENT = "settings-card-content"
        const val CARD_USAGE = "settings-card-usage"
        const val CARD_ASSISTANT = "settings-card-assistant"
        const val SWITCH_TRACK = "settings-switch-track"
        const val SWITCH_THUMB = "settings-switch-thumb"
        const val ROW_OPACITY = "settings-row-opacity"
        const val ROW_SIZE = "settings-row-size"
        const val ROW_REPLY = "settings-row-reply"
        const val ROW_PERSON = "settings-row-person"
        const val ROW_INTENTION = "settings-row-intention"
        const val ROW_ASSISTANT = "settings-row-assistant"
        const val INTENTION_INPUT = "settings-intention-input"
        const val INTENTION_CLEAR = "settings-intention-clear"
        const val USAGE_EMPTY = "settings-usage-empty"
        const val USAGE_TODAY = "settings-usage-today"
        const val USAGE_LAST = "settings-usage-last"
        const val USAGE_FIRST_TOKEN = "settings-usage-first-token"
        const val USAGE_COUNT = "settings-usage-count"
        const val USAGE_TOTAL = "settings-usage-total"
    }
}
