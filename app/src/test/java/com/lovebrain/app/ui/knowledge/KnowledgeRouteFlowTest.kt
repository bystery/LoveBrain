package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.domain.port.ProfileRepository
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.FormSaveState
import com.lovebrain.app.feature.knowledge.KnowledgeIntent
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RadarScores
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UserProfile
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 知识库路由内部的流程：经真实 `KnowledgeViewModel` + 有状态假仓库验证。
 *
 * 这里关心的是「界面操作 → 意图 → 写库 → 状态回流 → 界面」这条链路本身对不对，
 * 底栏锁由 [KnowledgeShellLockTest] 经真实主壳单独验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class KnowledgeRouteFlowTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app: Context get() = ApplicationProvider.getApplicationContext()

    private lateinit var mainDispatcher: TestDispatcher
    private lateinit var repository: FakeKnowledgeRepository
    private val media = mockk<PrivateMediaStorePort>(relaxed = true)
    private lateinit var viewModel: KnowledgeViewModel

    @Before
    fun setUp() {
        mainDispatcher = StandardTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun person(id: String, name: String = "小鹿") = PersonSummary(id = PersonId(id), name = name, bio = "安静")

    /** [detail] 为 null 且 [withPeople] 为假时是空库：编辑器闭环用例需要在空库上跑。 */
    private fun mount(detail: PersonDetail? = null, withPeople: Boolean = true) {
        buildViewModels(detail, withPeople)
        rule.setContent {
            CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                LoveBrainTheme { KnowledgeRoute(viewModel = viewModel) }
            }
        }
        drain()
    }

    private fun buildViewModels(detail: PersonDetail?, withPeople: Boolean) {
        repository = FakeKnowledgeRepository(if (withPeople) listOf(detail?.summary ?: person("p1")) else emptyList())
        if (detail != null) repository.seedDetail(detail)
        viewModel = KnowledgeViewModel(
            repository = repository,
            savePerson = SavePersonUseCase(repository),
            personContext = mockk<PersonContextRepository> {
                every { selectedPerson } returns MutableStateFlow(null)
                coEvery { remember(any()) } returns CommitResult.Success
            },
            candidates = FakeReplyCandidateRepository(),
            backgroundCoordinator = mockk<BackgroundKnowledgeCoordinator>(relaxed = true),
            archive = mockk<KnowledgeArchivePort>(),
            profile = mockk<ProfileRepository> {
                every { observeProfile() } returns MutableStateFlow(UserProfile())
            },
            appScope = kotlinx.coroutines.MainScope()
        )
    }

    /** viewModelScope 跑在 Main 上；StandardTestDispatcher 不自己出队，操作后必须手动推进。 */
    private fun drain() {
        mainDispatcher.scheduler.advanceUntilIdle()
        rule.waitForIdle()
    }

    private fun openDetail() {
        rule.onNodeWithTag(KnowledgeTags.PERSON_CARD).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
    }

    private fun selectTab(tab: String) {
        rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}$tab").performClick()
        drain()
    }

    private fun openEditorFromList() {
        rule.onNodeWithTag(KnowledgeTags.ADD_PERSON).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()
    }

    /** 点保存。页脚在抽屉底部，先滚到屏内再点。 */
    private fun tapSave() {
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SAVE).performScrollTo().performClick()
        drain()
    }

    /** 往昵称框输入。`LbFieldInput` 把 `contentDescription` 挂在内部可编辑节点上（值即 placeholder），这是设计系统的定位约定。 */
    private fun typeName(name: String) {
        rule.onNodeWithContentDescription("给 TA 起个名字").performTextReplacement(name)
        drain()
    }

    /** 往纪事搜索框输入，同样按设计系统的 placeholder 约定定位。 */
    private fun searchChats(query: String) {
        rule.onNodeWithContentDescription("搜索聊天记录").performScrollTo().performTextReplacement(query)
        drain()
    }

    private fun chat(day: String, id: String, text: String, mine: Boolean = false) = ChatRecord(
        id = id, personId = PersonId("p1"), roundId = RoundId("r"), role = if (mine) MessageRole.SELF else MessageRole.OTHER,
        text = text, epochMillis = 0L, dayKey = day
    )

    private val chats = listOf(
        ChatGroup("2026-11-26", listOf(chat("2026-11-26", "1", "今天想吃寿喜烧"), chat("2026-11-26", "2", "你上次提那家吗", mine = true))),
        ChatGroup("2026-11-20", listOf(chat("2026-11-20", "3", "刚看完一部剧")))
    )

    private fun assertMessageCount(n: Int) {
        rule.onNodeWithText("$n 条记录 · 筛选结果").performScrollTo().assertIsDisplayed()
    }

    /**
     * 点某个日期胶囊。日期文本在页面出现两次——胶囊和列表里的日期分隔标题——
     * 所以必须限定在日期轨里找，不能按文本全树匹配。
     */
    private fun tapDayChip(day: String) {
        rule.onNode(hasText(day) and hasAnyAncestor(hasTestTag(KnowledgeTags.CHAT_DAY_RAIL))).performScrollTo().performClick()
        drain()
    }

    private fun tapAllDates() {
        rule.onNode(hasText("全部日期") and hasAnyAncestor(hasTestTag(KnowledgeTags.CHAT_DAY_RAIL))).performScrollTo().performClick()
        drain()
    }

    // ———————————————— 纪事：搜索与按天筛选 ————————————————

    @Test
    fun `person tab opens and scrolls to the exact supplement in the record tab`() {
        val personId = PersonId("p1")
        val supplements = (1..5).map { index ->
            SupplementItem("sup_$index", personId, "2026-11-${26 - index}", SupplementKind.OTHER, "互动 $index")
        }
        val memories = (1..20).map { index -> MemoryItem("m_$index", "2026-11-01", "共同记忆 $index", "") }
        val chatDay = "2026-11-26"
        val manyChats = listOf(ChatGroup(chatDay, (1..35).map { chat(chatDay, "message_$it", "记录 $it") }))
        mount(PersonDetail(summary = person(personId.value), memories = memories, supplements = supplements, chats = manyChats))
        openDetail()

        // 融合时间线里补充互动是居中小字条：点它从「人物」Tab 跳纪事并定位
        val previewRow = rule.onNodeWithTag("kb_supplement_row_sup_3")
        previewRow.performScrollTo().performTouchInput { click(Offset(width * 0.15f, centerY)) }
        drain()

        val screen = viewModel.uiState.value.screen as KnowledgeScreenState.Detail
        assertEquals(KnowledgeTab.RECORD, screen.tab)
        val target = rule.onNodeWithTag("kb_supplement_row_sup_3")
        target.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "已定位"))
        rule.onNodeWithTag("kb_supplement_row_sup_1").assert(
            SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription)
        )
    }

    @Test
    fun `record tab shows every chat before any filter`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")

        rule.onNodeWithText("3 条记录 · 全部记录").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("今天想吃寿喜烧").assertIsDisplayed()
    }

    @Test
    fun `search keeps only the matching message and updates the count`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")

        searchChats("寿喜烧")
        // 组内只留命中的那一条，不是整组保留
        assertMessageCount(1)
        rule.onNodeWithText("你上次提那家吗").assertDoesNotExist()
        rule.onNodeWithText("刚看完一部剧").assertDoesNotExist()
    }

    @Test
    fun `search is case insensitive and shows the empty hint when nothing matches`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")

        searchChats("不存在的词")
        rule.onNodeWithTag(KnowledgeTags.CHAT_EMPTY).assertIsDisplayed()
        rule.onNodeWithText("没有匹配的记录。").assertIsDisplayed()
    }

    @Test
    fun `day chips narrow to one day and the all-dates chip restores everything`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")

        tapDayChip("2026-11-20")
        assertMessageCount(1)
        rule.onNodeWithText("刚看完一部剧").assertIsDisplayed()
        rule.onNodeWithText("今天想吃寿喜烧").assertDoesNotExist()

        tapAllDates()
        rule.onNodeWithText("3 条记录 · 全部记录").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `day filter narrows before the keyword filter`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")

        // 先选 11-20 再搜「寿喜烧」：寿喜烧在 11-26，必须筛空
        tapDayChip("2026-11-20")
        searchChats("寿喜烧")
        rule.onNodeWithTag(KnowledgeTags.CHAT_EMPTY).assertIsDisplayed()
    }

    /** 当前编辑器里的草稿；新建与编辑两种状态都能取。 */
    private fun draft() = when (val state = viewModel.uiState.value.editor) {
        is EditorState.New -> state.draft
        is EditorState.Editing -> state.draft
        EditorState.Closed -> throw IllegalStateException("编辑器未打开")
    }

    // ———————————————— 空态与占位 ————————————————

    @Test
    fun `cover moves energy ring to relate tab and shows placeholders instead of fake zeros`() {
        mount()
        openDetail()

        // 封面已移走能量环，只展示左侧资料与精简胶囊
        rule.onNodeWithTag(KnowledgeTags.RING).assertDoesNotExist()

        selectTab("RELATE")
        rule.onNodeWithTag(KnowledgeTags.RING).assertIsDisplayed()
        rule.onNodeWithText("—").assertIsDisplayed()
        rule.onNodeWithText("待积累").assertIsDisplayed()
        rule.onNodeWithText("0:100").assertDoesNotExist()
        rule.onNodeWithText("彼此呼应").assertDoesNotExist()
        rule.onNodeWithText("你更主动").assertDoesNotExist()
    }

    @Test
    fun `list cards show a pending radar when scores are missing`() {
        // 无分数：雷达位显「待分析」，绝不把缺失画成 0
        mount()
        rule.onAllNodesWithTag(KnowledgeTags.RADAR).onFirst().assertIsDisplayed()
        rule.onNodeWithText("待分析").assertIsDisplayed()
    }

    @Test
    fun `list cards draw the real radar when scores exist`() {
        // 有分数：对照组，证明「待分析」不是永远显示的占位
        val scored = person("p1").copy(scores = RadarScores(70, 60, 50, 40, 30))
        mount(PersonDetail(summary = scored))
        rule.onAllNodesWithTag(KnowledgeTags.RADAR).onFirst().assertIsDisplayed()
        rule.onNodeWithText("待分析").assertDoesNotExist()
    }

    @Test
    fun `relate tab renders the real ring ratio and radar scores when they exist`() {
        val scored = person("p1").copy(scores = RadarScores(70, 60, 50, 40, 30))
        mount(PersonDetail(summary = scored, ratio = 57))
        openDetail()
        selectTab("RELATE")

        rule.onNodeWithText("57:43").assertIsDisplayed()
        rule.onNodeWithText("你更主动").assertIsDisplayed()
        rule.onNodeWithText("70").assertIsDisplayed()
        rule.onNodeWithText("待积累").assertDoesNotExist()
    }

    @Test
    fun `relate tab shows the trend empty state below two points`() {
        mount(PersonDetail(summary = person("p1")))
        openDetail()
        selectTab("RELATE")

        rule.onNodeWithTag(KnowledgeTags.TREND_EMPTY).assertIsDisplayed()
        rule.onNodeWithText("继续积累对话后生成趋势").assertIsDisplayed()
    }

    // ———————————————— 审查修复回归：Tab 轨吸顶 ————————————————

    @Test
    fun `tab rail sticks to the top of the scroller once the cover has scrolled away and stays clickable`() {
        val chatDay = "2026-11-26"
        val manyChats = listOf(ChatGroup(chatDay, (1..35).map { chat(chatDay, "message_$it", "记录 $it") }))
        mount(PersonDetail(summary = person("p1"), chats = manyChats))
        openDetail()
        selectTab("RECORD")

        val scroller = rule.onNodeWithTag(KnowledgeTags.DETAIL)
        val viewport = scroller.fetchSemanticsNode().boundsInRoot
        val coverBottomBefore = rule.onNodeWithTag(KnowledgeTags.TAB_RAIL).fetchSemanticsNode().boundsInRoot.top
        // 多滑几次把封面整个送出视口：吸顶后轨道顶沿必须贴住滚动区顶沿
        repeat(6) { scroller.performTouchInput { swipeUp() } }
        drain()

        val rail = rule.onNodeWithTag(KnowledgeTags.TAB_RAIL).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "吸顶前轨道顶沿 $coverBottomBefore 应在滚动区顶沿 ${viewport.top} 之下（夹具前提：封面确实高于一屏的一部分）",
            coverBottomBefore > viewport.top
        )
        assertTrue(
            "吸顶后轨道顶沿 ${rail.top} 必须贴住滚动区顶沿 ${viewport.top}（不得飞出，也不得被推走）",
            abs(rail.top - viewport.top) <= 1f
        )
        assertTrue("轨道必须整个留在视口内：$rail", rail.bottom <= viewport.bottom + 1f && rail.top >= 0f)
        // 吸住之后仍是一枚能点的 Tab：切换必须真的生效
        rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}PERSON").assertIsDisplayed().performClick()
        drain()
        assertEquals(KnowledgeTab.PERSON, (viewModel.uiState.value.screen as KnowledgeScreenState.Detail).tab)
    }

    @Test
    fun `a tap on the sticky rail gap never falls through to the card scrolling underneath`() {
        val personId = PersonId("p1")
        val supplements = (1..12).map { index ->
            SupplementItem("sup_$index", personId, "2026-11-${26 - index}", SupplementKind.OTHER, "互动 $index")
        }
        val chatDay = "2026-11-20"
        mount(
            PersonDetail(
                summary = person(personId.value),
                supplements = supplements,
                chats = listOf(ChatGroup(chatDay, (1..35).map { chat(chatDay, "message_$it", "记录 $it") }))
            )
        )
        openDetail()
        selectTab("RECORD")

        val scroller = rule.onNodeWithTag(KnowledgeTags.DETAIL)
        val viewport = scroller.fetchSemanticsNode().boundsInRoot

        // 把一颗整块可点的日期胶囊精确定位到缝隙正下方：点穿过去它就会被选中，按天筛选随即生效。
        // 这一步同时是前提——没有它在底下垫着，「没被选中」什么也证明不了。
        // 不能只用 performScrollTo：它按裁剪后的边界判断「已在视口内」，停在吸顶轨道正后方的节点会被误判成已就位；
        // 轨道盖住的节点 boundsInRoot 也会被裁成零矩形，所以位置只能读不受裁剪影响的 positionInRoot
        val victim = rule.onNode(hasText(chatDay) and hasAnyAncestor(hasTestTag(KnowledgeTags.CHAT_DAY_RAIL)))
        victim.performScrollTo()
        drain()
        val scrollBy = rule.onNodeWithTag(KnowledgeTags.DETAIL).fetchSemanticsNode().config[SemanticsActions.ScrollBy].action
            ?: error("滚动区必须暴露 ScrollBy 动作")
        fun victimSpan(): ClosedFloatingPointRange<Float> {
            val node = victim.fetchSemanticsNode()
            val top = node.positionInRoot.y
            return top..(top + node.size.height)
        }

        /** 轨道顶沿之下、胶囊之上那条没有胶囊的纸色带的中线（原型 `.tabrail` 的上内边距）——正是会点穿的缝隙。随滚动实时取。 */
        fun gapCenter(): Float {
            val railTop = rule.onNodeWithTag(KnowledgeTags.TAB_RAIL).fetchSemanticsNode().boundsInRoot.top
            val pillTop = rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}PERSON").fetchSemanticsNode().boundsInRoot.top
            return railTop + (pillTop - railTop) / 2f
        }

        // 胶囊随滚动上移；滚到它包住缝隙点为止。一次 6px，实测位置驱动，不靠一次算准
        var span = victimSpan()
        var steps = 0
        while (span.start >= gapCenter() && steps < 600) {
            check(scrollBy(0f, 6f)) { "夹具失效：滚动区拒绝了第 $steps 步滚动" }
            drain()
            span = victimSpan()
            steps++
        }
        val rail = rule.onNodeWithTag(KnowledgeTags.TAB_RAIL).fetchSemanticsNode().boundsInRoot
        val firstPillTop = rule.onNodeWithTag("${KnowledgeTags.TAB_CHIP}PERSON").fetchSemanticsNode().boundsInRoot.top
        val gapY = gapCenter()
        assertTrue("夹具前提：轨道必须已吸在滚动区顶沿 ${viewport.top}，实际顶沿 ${rail.top}", abs(rail.top - viewport.top) <= 1f)
        assertTrue("夹具前提：$gapY 必须落在轨道自身内（胶囊之上），轨道 $rail 首个胶囊顶沿 $firstPillTop", gapY > rail.top && gapY < firstPillTop)
        assertTrue(
            "夹具前提：牺牲胶囊必须整个压在轨道下方（$steps 步后），缝隙点 $gapY 实际落在 $span 之外",
            span.start < gapY && span.endInclusive > gapY
        )
        val victimNode = victim.fetchSemanticsNode()
        val victimX = victimNode.positionInRoot.x + victimNode.size.width / 2f
        assertTrue("夹具前提：$victimX 必须落在轨道横向范围内 $rail", victimX > rail.left && victimX < rail.right)

        rule.onNodeWithTag(KnowledgeTags.TAB_RAIL).performTouchInput { click(Offset(victimX - rail.left, gapY - rail.top)) }
        drain()
        assertTrue(
            "点在轨道缝隙上不得穿透到下方胶囊；实际选中日期 ${viewModel.uiState.value.selectedChatDay}",
            viewModel.uiState.value.selectedChatDay == null
        )
        assertTrue("Tab 不得被误切，仍应是纪事", (viewModel.uiState.value.screen as KnowledgeScreenState.Detail).tab == KnowledgeTab.RECORD)
    }

    // ———————————————— 审查修复回归：图鉴瓦片 ————————————————

    @Test
    fun `zodiac tiles show the sign name and its element instead of the same name twice`() {
        mount(PersonDetail(summary = person("p1")))
        openDetail()
        rule.onNodeWithTag(KnowledgeTags.ZODIAC_BADGE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.ASSET_PICKER).assertIsDisplayed()

        // 原型 `<b>白羊座</b><small>火象星座</small>`：主文与副文是两行不同的文字
        val aries = "${KnowledgeTags.ASSET_OPTION}白羊座"
        // 瓦片自身可点，合并树里两行文字都并进瓦片：文字只能在未合并树里找
        rule.onNode(hasText("白羊座") and hasAnyAncestor(hasTestTag(aries)), useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText("火象星座") and hasAnyAncestor(hasTestTag(aries)), useUnmergedTree = true).assertIsDisplayed()
        // 读屏标签把两行连起来念；修复前它是「白羊座 白羊座」
        rule.onNodeWithTag(aries).assertContentDescriptionEquals("白羊座 火象星座")
        rule.onNodeWithTag("${KnowledgeTags.ASSET_OPTION}金牛座").assertContentDescriptionEquals("金牛座 土象星座")
    }

    @Test
    fun `mbti tiles show the stored code and its chinese name`() {
        mount(PersonDetail(summary = person("p1")))
        openDetail()
        rule.onNodeWithTag(KnowledgeTags.MBTI_BADGE).performClick()
        drain()

        val intj = "${KnowledgeTags.ASSET_OPTION}INTJ"
        // 封面上也有一枚「INTJ」徽章，必须以瓦片为祖先限定，否则会匹配到遮罩底下的那一枚
        rule.onNode(hasText("INTJ") and hasAnyAncestor(hasTestTag(intj)), useUnmergedTree = true).assertIsDisplayed()
        rule.onNode(hasText("建筑师") and hasAnyAncestor(hasTestTag(intj)), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithTag(intj).assertContentDescriptionEquals("INTJ 建筑师")
    }

    // ———————————————— 审查修复回归：编辑器两栏 ————————————————

    @Test
    fun `city and job labels sit above their own fields and never overlap them`() {
        mount(withPeople = false)
        openEditorFromList()

        // 抽屉自身可点，合并树里全部内容并成一个节点：滚动容器与边界只能在未合并树里找
        val editor = hasTestTag(KnowledgeTags.EDITOR_SHEET)
        // 默认草稿的 MBTI / 星座把两栏排在视口外，先按输入框滚进屏内。
        // 抽屉里带滚动动作的有 4 个（正文、头像栏、色板、图鉴条），只有正文是竖向滚动
        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasAnyAncestor(editor), useUnmergedTree = true)
            .performScrollToNode(hasContentDescription("城市，例如 杭州"))

        // 修复前字段名与输入框叠在同一个 Box 的左上角；现在字段名必须整个落在输入框上方
        val cityField = rule.onNodeWithContentDescription("城市，例如 杭州", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val cityLabel = rule.onNodeWithText("城市", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("字段名必须在输入框上方：label.bottom=${cityLabel.bottom} field.top=${cityField.top}", cityLabel.bottom <= cityField.top)

        val jobField = rule.onNodeWithContentDescription("职业，例如 设计师", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val jobLabel = rule.onNodeWithText("职业", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("字段名必须在输入框上方：label.bottom=${jobLabel.bottom} field.top=${jobField.top}", jobLabel.bottom <= jobField.top)

        // 两栏并排、互不重叠
        assertTrue("城市栏必须在职业栏左侧", cityField.right <= jobField.left)
    }

    // ———————————————— 编辑器闭环 ————————————————

    @Test
    fun `a failed save keeps the draft open with the error and unlocks nothing`() {
        mount(withPeople = false)
        repository.nextSaveResult = CommitResult.Failure("磁盘已满")
        openEditorFromList()
        typeName("阿澈")

        tapSave()

        // 保存失败：抽屉还在、草稿一字不丢、错误可见
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()
        // 错误在固定页脚（不随正文滚动）：不滚动就必须直接可见，所以这里不再 performScrollTo
        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("磁盘已满").assertIsDisplayed()
        assertEquals("阿澈", draft().name)
        assertTrue(viewModel.uiState.value.save is SaveStatus.Failed)
        assertTrue(viewModel.uiState.value.hasOpenModal)
        assertTrue("失败的保存不得落库", repository.people().isEmpty())
    }

    /**
     * 保存失败后一改稿，页脚那条「上一次」的红字必须消失。
     *
     * 原缺陷：年龄 130 保存被拒后把年龄改成 25，年龄框的红描边立刻没了（它是从草稿派生的），
     * 页脚却仍写着「请输入 1–120 之间的年龄，或留空。」——`UpdateDraft` 不清 `save`，
     * 两条反馈自相矛盾，直到再点一次保存。
     *
     * How it breaks red：把 `KnowledgeViewModel` 里 `UpdateDraft` 对 `SaveStatus.Failed` 的复位拿掉
     * ⇒ 改稿后 `save` 仍是 `Failed`，页脚红字还在。
     */
    @Test
    fun `editing the draft after a failed save clears the stale footer error`() {
        mount(withPeople = false)
        openEditorFromList()
        typeName("阿澈")
        val age = rule.onNodeWithContentDescription("年龄，例如 24", useUnmergedTree = true)
        age.performScrollTo().performTextReplacement("130")

        tapSave()
        val ageMessage = "请输入 1–120 之间的年龄，或留空。"
        assertTrue(viewModel.uiState.value.save == SaveStatus.Failed(ageMessage))
        // 错误行的 tag 与红字文字落在同一个节点上：文案必须精确等于年龄校验错误
        rule.onNode(hasText(ageMessage) and hasTestTag(KnowledgeTags.EDITOR_ERROR), useUnmergedTree = true).assertIsDisplayed()

        // 改稿：年龄改回合法值，页脚红字必须跟着消失，状态回到 Idle
        age.performScrollTo().performTextReplacement("25")
        drain()

        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).assertDoesNotExist()
        assertEquals(SaveStatus.Idle, viewModel.uiState.value.save)
        assertEquals("25", draft().ageText)
        assertTrue("改稿不得顺带把草稿丢掉", draft().name == "阿澈")
    }

    @Test
    fun `retrying after a failed save succeeds and closes the editor`() {
        mount(withPeople = false)
        repository.nextSaveResult = CommitResult.Failure("磁盘已满")
        openEditorFromList()
        typeName("阿澈")
        tapSave()
        assertTrue(viewModel.uiState.value.save is SaveStatus.Failed)

        repository.nextSaveResult = CommitResult.Success
        tapSave()

        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertEquals(EditorState.Closed, viewModel.uiState.value.editor)
        assertFalse(viewModel.uiState.value.hasOpenModal)
        assertEquals("阿澈", repository.people().single().name)
    }

    @Test
    fun `closing a dirty editor asks first and keeping editing loses nothing`() {
        mount(withPeople = false)
        openEditorFromList()
        typeName("阿澈")

        rule.onNodeWithContentDescription("关闭编辑").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DISCARD_CONFIRM).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertIsDisplayed()

        rule.onNodeWithText("继续编辑").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DISCARD_CONFIRM).assertDoesNotExist()
        assertEquals("阿澈", draft().name)
    }

    @Test
    fun `discarding closes the editor and saves nothing`() {
        mount(withPeople = false)
        openEditorFromList()
        typeName("阿澈")

        rule.onNodeWithContentDescription("关闭编辑").performClick()
        drain()
        rule.onNodeWithText("放弃修改").performClick()
        drain()

        rule.onNodeWithTag(KnowledgeTags.EDITOR_SHEET).assertDoesNotExist()
        assertEquals(EditorState.Closed, viewModel.uiState.value.editor)
        assertFalse(viewModel.uiState.value.hasOpenModal)
        assertTrue(repository.people().isEmpty())
    }

    @Test
    fun `save is disabled while the name is blank and enabled once typed`() {
        mount(withPeople = false)
        openEditorFromList()

        // 昵称必填：没填时保存钮是禁用的，用户点了不会有反应
        assertTrue("没填昵称时保存钮必须禁用", isDisabled(KnowledgeTags.EDITOR_SAVE))

        typeName("阿澈")
        assertFalse("填了昵称后保存钮必须可用", isDisabled(KnowledgeTags.EDITOR_SAVE))
    }

    /**
     * 节点当前是否禁用。禁用的 `clickable` 仍然挂着 OnClick 动作，只靠 `Disabled` 属性表达，
     * 所以判据必须是这个属性，而不是「有没有点击动作」。
     */
    private fun isDisabled(tag: String): Boolean {
        val matcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled)
        return rule.onNodeWithTag(tag).fetchSemanticsNode().let { matcher.matches(it) }
    }

    // ———————————————— 进程重建 ————————————————

    /**
     * 进程被杀后恢复：`rememberSaveable` 会把抽屉开关一起带回来，但新 ViewModel 的详情与编辑器是空的。
     * 被恢复的抽屉渲染不出来，却仍把底栏锁住——路由必须自己把它关掉。
     */
    @Test
    fun `a drawer restored without its detail is closed instead of locking the bar forever`() {
        buildViewModels(detail = null, withPeople = true)
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                LoveBrainTheme { KnowledgeRoute(viewModel = viewModel) }
            }
        }
        drain()

        // 真实用户路径：进详情切纪事 Tab，打开补充互动抽屉
        rule.onNodeWithTag(KnowledgeTags.PERSON_CARD).performClick()
        drain()
        selectTab("RECORD")
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_OPEN).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()
        assertTrue(viewModel.uiState.value.hasOpenModal)

        // 模拟进程被杀后重建：界面状态从保存的 Bundle 恢复，ViewModel 是全新的
        buildViewModels(detail = null, withPeople = true)
        restoration.emulateSavedInstanceStateRestore()
        drain()

        // 悬空抽屉必须被关掉，底栏锁必须解除——否则用户回到页面后哪里都点不了
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertDoesNotExist()
        assertFalse("重建后不得留下锁死的底栏", viewModel.uiState.value.hasOpenModal)
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
    }

    @Test
    fun `supplement saved while detached closes its restored drawer exactly once`() {
        assertReceiptSurvivesRestore(KnowledgeTags.SUPPLEMENT_SHEET, KnowledgeTags.SUPPLEMENT_SAVE, "saveSupplement:散步") {
            selectTab("RECORD")
            rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_OPEN).performClick()
            drain()
            rule.onNodeWithContentDescription("比如：昨天一起吃了晚饭，聊了旅行计划……").performTextReplacement("散步")
        }
        assertEquals("散步", repository.currentDetail(PersonId("p1"))?.supplements?.single()?.text)
    }

    @Test
    fun `content saved while detached closes its restored drawer exactly once`() {
        assertReceiptSurvivesRestore(KnowledgeTags.CONTENT_EDITOR, KnowledgeTags.CONTENT_EDITOR_SAVE, "updateObservation") {
            rule.onNodeWithTag("${KnowledgeTags.CARD_EDIT}人格观察").performClick()
            drain()
        }
    }

    private fun assertReceiptSurvivesRestore(
        sheetTag: String,
        saveTag: String,
        write: String,
        openForm: () -> Unit
    ) {
        buildViewModels(detail = null, withPeople = true)
        val attached = mutableStateOf(true)
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            val savedState = rememberSaveableStateHolder()
            if (attached.value) savedState.SaveableStateProvider("knowledge") {
                CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                    LoveBrainTheme { KnowledgeRoute(viewModel) }
                }
            }
        }
        drain()
        openDetail()
        openForm()
        rule.onNodeWithTag(sheetTag).assertIsDisplayed()
        rule.onNodeWithTag(saveTag).performClick()
        assertTrue(viewModel.uiState.value.formSave is FormSaveState.Saving)
        assertFalse(write in repository.writes)

        rule.runOnIdle { attached.value = false }
        rule.onNodeWithTag(KnowledgeTags.ROOT).assertDoesNotExist()
        mainDispatcher.scheduler.advanceUntilIdle()
        assertTrue(viewModel.uiState.value.formSave is FormSaveState.Saved)
        assertEquals(1, repository.writes.count { it == write })

        restoration.emulateSavedInstanceStateRestore()
        rule.runOnIdle { attached.value = true }
        drain()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
        rule.onNodeWithTag(sheetTag).assertDoesNotExist()
        assertNull(viewModel.uiState.value.formSave)
        assertFalse(viewModel.uiState.value.hasOpenModal)
        assertEquals(1, repository.writes.count { it == write })
    }

    // ———————————————— 4A N15 / 7A N13 N14 N16 增量回归 ————————————————

    @Test
    fun `cover displays age city job and ai tags without big question mark`() {
        val summary = person("p1").copy(tags = listOf("慢热", "细腻"))
        mount(PersonDetail(summary = summary, ageText = "24", city = "杭州", job = "设计师"))
        openDetail()

        rule.onNodeWithText("24岁 · 杭州 · 设计师").assertIsDisplayed()
        rule.onNodeWithText("慢热").assertIsDisplayed()
        rule.onNodeWithText("细腻").assertIsDisplayed()
        rule.onNodeWithText("MBTI").assertIsDisplayed()
        rule.onNodeWithText("星座").assertIsDisplayed()
    }

    @Test
    fun `record tab hides search and day rail when there are no chats`() {
        mount(PersonDetail(summary = person("p1"), chats = emptyList()))
        openDetail()
        selectTab("RECORD")

        rule.onNodeWithTag(KnowledgeTags.CHAT_SEARCH).assertDoesNotExist()
        rule.onNodeWithTag(KnowledgeTags.CHAT_DAY_RAIL).assertDoesNotExist()
        rule.onNodeWithTag(KnowledgeTags.CHAT_EMPTY).assertIsDisplayed()
    }

    @Test
    fun `opening another person clears previous chat search and day filter`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        repository.seedDetail(PersonDetail(summary = person("p2", "小鱼"), chats = chats))
        openDetail()
        selectTab("RECORD")
        tapDayChip("2026-11-20")
        searchChats("剧")
        assertEquals("剧", viewModel.uiState.value.chatSearchQuery)
        assertEquals("2026-11-20", viewModel.uiState.value.selectedChatDay)

        viewModel.dispatch(KnowledgeIntent.OpenPerson(PersonId("p2")))
        drain()

        assertEquals("", viewModel.uiState.value.chatSearchQuery)
        assertNull(viewModel.uiState.value.selectedChatDay)
    }

    // ———————————————— 配置重建与重复派发 ————————————————

    @Test
    fun `redispatching the same person keeps the record tab search and day`() {
        mount(PersonDetail(summary = person("p1"), chats = chats))
        openDetail()
        selectTab("RECORD")
        tapDayChip("2026-11-26")
        searchChats("寿喜烧")

        // 配置重建后的壳层 effect 会重复派发同一人物：必须原地保留详情进度。
        viewModel.dispatch(KnowledgeIntent.OpenPerson(PersonId("p1")))
        drain()

        val screen = viewModel.uiState.value.screen as KnowledgeScreenState.Detail
        assertEquals(PersonId("p1"), screen.id)
        assertEquals(KnowledgeTab.RECORD, screen.tab)
        assertEquals("寿喜烧", viewModel.uiState.value.chatSearchQuery)
        assertEquals("2026-11-26", viewModel.uiState.value.selectedChatDay)
    }

    @Test
    fun `rebuilding with the same viewmodel keeps the record tab and never reopens a closed detail`() {
        buildViewModels(PersonDetail(summary = person("p1"), chats = chats), withPeople = true)
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                LoveBrainTheme { KnowledgeRoute(viewModel = viewModel) }
            }
        }
        drain()

        openDetail()
        selectTab("RECORD")
        tapDayChip("2026-11-26")
        searchChats("寿喜烧")

        // 配置重建：同一个 ViewModel，组合被整体丢弃后重建
        restoration.emulateSavedInstanceStateRestore()
        drain()

        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertIsDisplayed()
        assertEquals(KnowledgeTab.RECORD, (viewModel.uiState.value.screen as KnowledgeScreenState.Detail).tab)
        assertEquals("寿喜烧", viewModel.uiState.value.chatSearchQuery)
        assertEquals("2026-11-26", viewModel.uiState.value.selectedChatDay)

        // 返回列表后再次重建：旧详情已被消费，重新挂载不得重开
        rule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        drain()
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        drain()
        rule.onNodeWithTag(KnowledgeTags.LIST).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.DETAIL).assertDoesNotExist()
    }

    @Test
    fun `explicit manage button on list card opens manage sheet and single person transfer hides import`() {
        mount()
        rule.onNodeWithContentDescription("管理 小鹿").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.MANAGE_SHEET).assertIsDisplayed()

        rule.onNodeWithText("导出人物").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.TRANSFER_SHEET).assertIsDisplayed()
        rule.onNodeWithTag(KnowledgeTags.IMPORT_ACTION).assertDoesNotExist()
        rule.onNodeWithTag(KnowledgeTags.EXPORT_PERSON).assertIsDisplayed()
    }

    @Test
    fun `supplement sheet guards dirty draft and requires delete confirmation`() {
        val existing = SupplementItem("sup_1", PersonId("p1"), "2026-11-20", SupplementKind.MEET, "喝咖啡", createdAtMillis = 100L)
        mount(PersonDetail(summary = person("p1"), supplements = listOf(existing)))
        openDetail()
        selectTab("RECORD")

        // 时间线里的补充互动是整条可点的小字条：直接点它弹出编辑抽屉
        rule.onNodeWithContentDescription("编辑补充互动：见面").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()

        // 1) 删除需要确认，不能一点即删（删除按钮在 footer 中直接可见）
        rule.onNodeWithText("删除这条互动").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DELETE_CONFIRM).assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()
        drain()
        assertEquals(1, repository.currentDetail(PersonId("p1"))?.supplements?.size)

        // 2) 修改正文后关闭需提示防草稿误丢
        rule.onNodeWithContentDescription("比如：昨天一起吃了晚饭，聊了旅行计划……").performTextReplacement("喝咖啡并散步")
        drain()
        rule.onNodeWithContentDescription("关闭补充互动").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.DISCARD_CONFIRM).assertIsDisplayed()
        rule.onNodeWithText("继续编辑").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()

        repository.nextSupplementResult = CommitResult.Failure("磁盘已满")
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SAVE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertIsDisplayed()
        assertEquals("喝咖啡", repository.currentDetail(PersonId("p1"))?.supplements?.single()?.text)

        repository.nextSupplementResult = CommitResult.Success
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SAVE).performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.SUPPLEMENT_SHEET).assertDoesNotExist()
        assertEquals("喝咖啡并散步", repository.currentDetail(PersonId("p1"))?.supplements?.single()?.text)
    }

    @Test
    fun `structured memory editor preserves planned status and adds new memory without dropping rows`() {
        val planned = MemoryItem("M1", "2026-12-01", "去看展", "", MemoryStatus.PLANNED)
        mount(PersonDetail(summary = person("p1"), memories = listOf(planned)))
        openDetail()

        rule.onNodeWithTag("${KnowledgeTags.CARD_EDIT}共同记忆").performClick()
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR).assertIsDisplayed()

        rule.onNodeWithText("+ 添加共同记忆").performScrollTo().performClick()
        drain()
        rule.onAllNodes(hasContentDescription("事件标题"))[1].performScrollTo().performTextReplacement("喝奶茶")
        drain()
        rule.onNodeWithTag(KnowledgeTags.CONTENT_EDITOR_SAVE).performClick()
        drain()

        val saved = repository.currentDetail(PersonId("p1"))?.memories.orEmpty()
        assertEquals(2, saved.size)
        assertEquals(MemoryStatus.PLANNED, saved[0].status)
        assertEquals("去看展", saved[0].title)
        assertEquals("喝奶茶", saved[1].title)
    }

    // ———————————————— 阶段 3：抽屉退场动画回归 ————————————————

    /**
     * 直接搭 KnowledgeDrawerLayer + KnowledgeSheet，不依赖具体业务抽屉。
     * 关闭后 target 立刻变 null：退场动画期间旧抽屉仍在组合内但语义已被清掉、返回被禁；动画走完才被移出组合。
     */
    @Test
    fun `drawer exit keeps the sheet composed but inert until the animation ends`() {
        val open = mutableStateOf(true)
        val composed = mutableStateOf(false)
        var dismissals = 0
        rule.setContent {
            LoveBrainTheme {
                val transition = updateTransition(if (open.value) "drawer" else null, label = "probe")
                KnowledgeDrawerLayer(transition, contentKey = { it }) { _, _ ->
                    DisposableEffect(Unit) {
                        composed.value = true
                        onDispose { composed.value = false }
                    }
                    KnowledgeSheet(
                        title = "抽屉",
                        subtitle = null,
                        closeLabel = "关闭",
                        onDismiss = { dismissals++ },
                        tag = "probe-sheet"
                    ) {}
                }
            }
        }
        rule.mainClock.autoAdvance = false

        rule.mainClock.advanceTimeBy(LoveBrainMotion.COMPONENT_MS.toLong() + 50)
        rule.mainClock.advanceTimeByFrame()
        assertTrue("打开后抽屉应已合成", composed.value)
        rule.onNodeWithTag("probe-sheet").assertIsDisplayed()

        // 关闭：清语义 / 吞指针 / 禁返回立刻生效，但旧抽屉要留到退场动画结束。
        rule.runOnIdle { open.value = false }
        rule.waitForIdle()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(LoveBrainMotion.EXIT_MS.toLong() / 2)
        rule.waitForIdle()
        assertTrue("退场动画时长内节点仍存在", composed.value)
        // 退场中清语义：语义树上已找不到抽屉，无法再次点击；关闭回调也不再被触发。
        rule.onNodeWithTag("probe-sheet").assertDoesNotExist()
        assertEquals("退场中不得再次触发关闭", 0, dismissals)

        // 动画走完，节点被移出组合。
        rule.mainClock.advanceTimeBy(LoveBrainMotion.EXIT_MS.toLong() + 50)
        rule.mainClock.advanceTimeByFrame()
        assertFalse("动画结束后节点应消失", composed.value)
        assertEquals(0, dismissals)
        rule.mainClock.autoAdvance = true
    }

    /** 减少动态效果时 durationScale 为 0：关闭当帧节点即消失，不留退场时间。 */
    @Test
    fun `drawer closes immediately when motion is reduced`() {
        val resolver = app.contentResolver
        val previous = Settings.Global.getFloat(
            resolver, Settings.Global.ANIMATOR_DURATION_SCALE, LoveBrainMotion.DEFAULT_DURATION_SCALE
        )
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val open = mutableStateOf(true)
            val composed = mutableStateOf(false)
            rule.setContent {
                LoveBrainTheme {
                    val transition = updateTransition(if (open.value) "drawer" else null, label = "probe")
                    KnowledgeDrawerLayer(transition, contentKey = { it }) { _, _ ->
                        DisposableEffect(Unit) {
                            composed.value = true
                            onDispose { composed.value = false }
                        }
                        KnowledgeSheet(
                            title = "抽屉",
                            subtitle = null,
                            closeLabel = "关闭",
                            onDismiss = {},
                            tag = "probe-sheet"
                        ) {}
                    }
                }
            }
            rule.mainClock.autoAdvance = false
            rule.mainClock.advanceTimeByFrame()
            assertTrue("打开后抽屉应已合成", composed.value)

            rule.runOnIdle { open.value = false }
            rule.waitForIdle()
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
            assertFalse("减少动态效果时关闭应直接消失", composed.value)
            rule.onNodeWithTag("probe-sheet").assertDoesNotExist()
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previous)
            rule.mainClock.autoAdvance = true
        }
    }

    // ———————————————— 阶段 4：退场期间模态 / 底栏锁 ————————————————

    /**
     * 真实 KnowledgeRoute + hasOpenModal 探针：记录每次解锁的测试时钟时刻。
     * 关闭点击内部会 waitForIdle 把动画跑完，无法在点击后直接读中段状态，
     * 故用「关闭点击 → 解锁」的测试时钟差判定退场是否被尊重。
     */
    private fun mountWithModalProbe(): MutableList<Long> {
        buildViewModels(null, true)
        val unlocks = mutableListOf<Long>()
        val clock = rule.mainClock
        rule.setContent {
            CompositionLocalProvider(LocalPrivateMediaStore provides media) {
                LoveBrainTheme {
                    KnowledgeRoute(viewModel = viewModel)
                    val uiState by viewModel.uiState.collectAsState()
                    LaunchedEffect(Unit) {
                        snapshotFlow { uiState.hasOpenModal }
                            .collect { open -> if (!open) unlocks += clock.currentTime }
                    }
                }
            }
        }
        drain()
        return unlocks
    }

    /** 打开传输抽屉再关闭，返回从关闭点击到 hasOpenModal 变 false 的测试时钟时长。 */
    private fun closeTransferAndMeasureUnlock(unlocks: MutableList<Long>): Long {
        rule.onNodeWithTag(KnowledgeTags.OPEN_TRANSFER).performClick()
        drain()
        assertTrue("打开抽屉后应有模态", viewModel.uiState.value.hasOpenModal)

        val closeAt = rule.mainClock.currentTime
        rule.onNodeWithContentDescription("关闭").performClick()
        drain()
        assertFalse("退场结束后模态必须解除", viewModel.uiState.value.hasOpenModal)

        val unlockAt = unlocks.lastOrNull { it >= closeAt } ?: -1L
        assertTrue("关闭后应观察到 hasOpenModal 变 false", unlockAt >= 0)
        return unlockAt - closeAt
    }

    /**
     * target 关闭后立即变 null，但旧抽屉仍要退场 EXIT_MS。期间 hasOpenModal 必须保持 true，
     * 退场真正结束才解锁；否则底层详情会提前拿到返回、底栏提前可用、暂存媒体提前结算。
     */
    @Test
    fun `closing a drawer keeps hasOpenModal locked until the exit animation ends`() {
        val elapsed = closeTransferAndMeasureUnlock(mountWithModalProbe())
        assertTrue("退场中段不得解锁：elapsed=$elapsed", elapsed >= LoveBrainMotion.EXIT_MS / 2)
    }

    /** 减少动态效果时 durationScale 为 0：退场当帧结束，hasOpenModal 立即恢复。 */
    @Test
    fun `closing a drawer unlocks immediately when motion is reduced`() {
        val resolver = app.contentResolver
        val previous = Settings.Global.getFloat(
            resolver, Settings.Global.ANIMATOR_DURATION_SCALE, LoveBrainMotion.DEFAULT_DURATION_SCALE
        )
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        try {
            val elapsed = closeTransferAndMeasureUnlock(mountWithModalProbe())
            assertTrue("减少动态效果时应立即解锁：elapsed=$elapsed", elapsed < LoveBrainMotion.EXIT_MS / 2)
        } finally {
            Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, previous)
        }
    }
}
