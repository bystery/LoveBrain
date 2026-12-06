package com.lovebrain.app.ui.knowledge

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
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
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.domain.port.PersonContextRepository
import com.lovebrain.app.domain.usecase.BackgroundKnowledgeCoordinator
import com.lovebrain.app.domain.usecase.SavePersonUseCase
import com.lovebrain.app.feature.knowledge.EditorState
import com.lovebrain.app.feature.knowledge.KnowledgeScreenState
import com.lovebrain.app.feature.knowledge.KnowledgeTab
import com.lovebrain.app.feature.knowledge.SaveStatus
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonDetail
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.RadarScores
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementItem
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.viewmodel.KnowledgeViewModel
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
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
            archive = mockk<KnowledgeArchivePort>()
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
        rule.onNodeWithText("$n 条消息 · 筛选结果").performScrollTo().assertIsDisplayed()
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
            SupplementItem("sup_$index", personId, "2026-11-${26 - index}", SupplementKind.NOTE, "互动 $index")
        }
        val memories = (1..20).map { index -> MemoryItem("m_$index", "2026-11-01", "共同记忆 $index", "") }
        val chatDay = "2026-11-26"
        val manyChats = listOf(ChatGroup(chatDay, (1..35).map { chat(chatDay, "message_$it", "记录 $it") }))
        mount(PersonDetail(summary = person(personId.value), memories = memories, supplements = supplements, chats = manyChats))
        openDetail()

        val target = rule.onNodeWithTag("kb_supplement_row_sup_3")
        target.performScrollTo().performTouchInput { click(Offset(width * 0.15f, centerY)) }
        drain()

        val screen = viewModel.uiState.value.screen as KnowledgeScreenState.Detail
        assertEquals(KnowledgeTab.RECORD, screen.tab)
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

        rule.onNodeWithText("3 条消息 · 全部记录").performScrollTo().assertIsDisplayed()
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
        rule.onNodeWithText("没有匹配的聊天记录。").assertIsDisplayed()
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
        rule.onNodeWithText("3 条消息 · 全部记录").performScrollTo().assertIsDisplayed()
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
    fun `cover shows placeholders instead of fake zeros when scores and ratio are missing`() {
        mount()
        openDetail()

        // 没有互动比例：封面必须显「—」「待积累」，绝不拿 0 假装有值。
        // 雷达（「待分析」）不在这个用例里：原型终态的封面没有雷达，它在列表卡片上——见下面一条。
        rule.onNodeWithTag(KnowledgeTags.RING).assertIsDisplayed()
        rule.onNodeWithText("—").assertIsDisplayed()
        rule.onNodeWithText("待积累").assertIsDisplayed()
        // 真值的写法是「我:对方」加一句结论：无值时这两样都不能出现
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
    fun `cover renders the real ring ratio when it exists`() {
        val scored = person("p1").copy(scores = RadarScores(70, 60, 50, 40, 30))
        mount(PersonDetail(summary = scored, ratio = 57))
        openDetail()

        // 有值就必须显示真值：对照组，证明「—」「待积累」不是永远显示的占位
        rule.onNodeWithText("57:43").assertIsDisplayed()
        rule.onNodeWithText("你更主动").assertIsDisplayed()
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
        rule.onNodeWithTag(KnowledgeTags.EDITOR_ERROR, useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("磁盘已满").assertIsDisplayed()
        assertEquals("阿澈", draft().name)
        assertTrue(viewModel.uiState.value.save is SaveStatus.Failed)
        assertTrue(viewModel.uiState.value.hasOpenModal)
        assertTrue("失败的保存不得落库", repository.people().isEmpty())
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

        // 真实用户路径：进详情，打开补充互动抽屉
        rule.onNodeWithTag(KnowledgeTags.PERSON_CARD).performClick()
        drain()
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
}
