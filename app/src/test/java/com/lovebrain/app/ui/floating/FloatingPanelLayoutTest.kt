package com.lovebrain.app.ui.floating

import com.lovebrain.app.feature.floating.FloatingIntent
import com.lovebrain.app.feature.floating.FloatingUiState
import com.lovebrain.app.feature.floating.PanelScreen
import com.lovebrain.app.feature.floating.RoundState
import com.lovebrain.app.feature.floating.SharePhase
import com.lovebrain.app.feature.floating.StreamingCandidate
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ReplyFailureKind
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingPanelLayoutTest {

    @Test
    fun `resolvePanelResizeStartHeight prefers positive effectiveCapPx over measured height`() {
        assertEquals(900, resolvePanelResizeStartHeight(panelHeightPx = 1200, effectiveCapPx = 900))
        assertEquals(900, resolvePanelResizeStartHeight(panelHeightPx = 0, effectiveCapPx = 900))
        assertEquals(900, resolvePanelResizeStartHeight(panelHeightPx = 600, effectiveCapPx = 900))
    }

    @Test
    fun `resolvePanelResizeStartHeight falls back to measured panel height when height cap is absent`() {
        assertEquals(640, resolvePanelResizeStartHeight(panelHeightPx = 640, effectiveCapPx = 0))
        assertEquals(0, resolvePanelResizeStartHeight(panelHeightPx = 0, effectiveCapPx = 0))
        assertEquals(500, resolvePanelResizeStartHeight(panelHeightPx = -10, effectiveCapPx = 500))
        assertEquals(0, resolvePanelResizeStartHeight(panelHeightPx = -1, effectiveCapPx = -1))
    }

    @Test
    fun `resolveActiveFloatingMediaPreview selects latest matching message and preserves multiline summary`() {
        val older = CapturedMessage(
            id = "m1",
            role = MessageRole.OTHER,
            text = "[图片]",
            mediaKey = "shot_1.jpg",
            mediaSummary = "旧摘要"
        )
        val latest = CapturedMessage(
            id = "m2",
            role = MessageRole.OTHER,
            text = "[图片]",
            mediaKey = "shot_1.jpg",
            mediaSummary = "对方：刚拍的夕阳\r\n我：好好看"
        )
        val preview = resolveActiveFloatingMediaPreview(" shot_1.jpg ", listOf(older, latest))
        assertEquals("shot_1.jpg", preview?.mediaKey)
        assertEquals("对方：刚拍的夕阳\n我：好好看", preview?.summary)
        assertNull(resolveActiveFloatingMediaPreview("   ", listOf(latest)))
        assertNull(resolveActiveFloatingMediaPreview("missing.jpg", listOf(latest)))
    }

    @Test
    fun `resolveErrorRetryIntent stays deterministic across screens during crossfade transitions`() {
        val message = CapturedMessage(id = "m1", role = MessageRole.OTHER, text = "今晚吃啥")
        val candidate = ReplyCandidate(
            id = CandidateId("c1"),
            generationId = GenerationId("g1"),
            personId = PersonId("p1"),
            key = "recommended",
            tone = "推荐",
            text = "去吃寿喜烧吧"
        )
        val editingRound = RoundState.Editing(
            context = RoundContext(RoundId("r1"), PersonId("p1")),
            messages = listOf(message)
        )
        val resultsRound = RoundState.Results(
            context = RoundContext(RoundId("r1"), PersonId("p1")),
            capturedMessages = listOf(message),
            candidates = listOf(candidate)
        )

        val streamingResults = FloatingUiState(
            theme = ThemeId.ROSE,
            screen = PanelScreen.RESULTS,
            sharePhase = SharePhase.RESULTS,
            round = resultsRound,
            generating = false,
            streamingCandidate = StreamingCandidate(index = 1, key = "idea_1", tone = "顺接", text = "先吃点热乎的"),
            providerReady = true
        )
        assertEquals(FloatingIntent.RegenerateReply, resolveErrorRetryIntent(streamingResults))

        val initialWithShareResults = streamingResults.copy(screen = PanelScreen.INITIAL)
        assertEquals(FloatingIntent.GenerateShare, resolveErrorRetryIntent(initialWithShareResults))

        // 分享生成失败后 sharePhase 回退到 TAGS 并挂上错误条：INITIAL 屏必须给出「重试」
        val initialWithShareTags = initialWithShareResults.copy(
            sharePhase = SharePhase.TAGS,
            round = RoundState.Empty,
            lastError = "生成失败",
            lastErrorKind = ReplyFailureKind.Network
        )
        assertEquals(FloatingIntent.GenerateShare, resolveErrorRetryIntent(initialWithShareTags))
        assertNull("INITIAL 屏分享未开始时没有可重试的动作", resolveErrorRetryIntent(initialWithShareResults.copy(sharePhase = SharePhase.IDLE)))

        val messagesWithRound = streamingResults.copy(screen = PanelScreen.MESSAGES, round = editingRound)
        assertEquals(FloatingIntent.GenerateReply, resolveErrorRetryIntent(messagesWithRound))

        val settingsScreen = streamingResults.copy(screen = PanelScreen.SETTINGS)
        assertNull(resolveErrorRetryIntent(settingsScreen))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(generating = true)))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(committingRound = true)))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(providerReady = false)))
    }

    @Test
    fun `resize handle is wired into every screen footer including messages`() {
        // Bug 1 根因：FloatingPanel 只把 resizeHandleSlot 传给 SETTINGS/INITIAL/RESULTS，
        // MESSAGES 分支漏传，消息页三键（1:2:1 + fillWidth）占满整行把右下角 `//` 挤没。
        // 修复后四屏必须全部接入同一颗手柄槽；消息页在底栏三键行行尾同行收纳，不与按钮重叠。
        fun floatingSource(name: String): String = listOf(
            "app/src/main/java/com/lovebrain/app/ui/floating/",
            "src/main/java/com/lovebrain/app/ui/floating/"
        ).first { java.io.File(it + name).isFile }.let { java.io.File(it + name).readText() }

        val panel = floatingSource("FloatingPanel.kt")
        assertEquals(
            "FloatingPanel 四个 PanelScreen 分支都必须传入 resizeHandle = resizeHandleSlot",
            4,
            Regex("resizeHandle = resizeHandleSlot").findAll(panel).count()
        )

        listOf(
            "FloatingInitialScreen.kt",
            "FloatingMessagesScreen.kt",
            "FloatingResultsScreen.kt",
            "FloatingSettingsScreen.kt"
        ).forEach { name ->
            val source = floatingSource(name)
            assertTrue(
                "$name 必须声明 resizeHandle 参数",
                source.contains("resizeHandle: (@Composable () -> Unit)?")
            )
        }

        val messages = floatingSource("FloatingMessagesScreen.kt")
        assertTrue(
            "消息页底栏必须同行收纳缩放手柄（resizeHandle?.invoke()），右下角恒可见可拖",
            messages.contains("resizeHandle?.invoke()")
        )
        assertEquals(
            "消息页手柄只允许在 MessageActionBar 行尾出现一次，禁止另起浮层与按钮重叠",
            1,
            Regex("resizeHandle\\?\\.invoke\\(\\)").findAll(messages).count()
        )
        // 三键 1:2:1 权重保持不变：手柄按固有 22dp 占位，按钮按权重瓜分剩余宽度
        assertEquals(1f, resolveMessageActionBarSpec(hasMessages = true, hasNote = false, editingAdvisorNote = false, generating = false, capturingScreenshot = false, providerReady = true).supplementWeight)
        assertEquals(2f, resolveMessageActionBarSpec(hasMessages = true, hasNote = false, editingAdvisorNote = false, generating = false, capturingScreenshot = false, providerReady = true).primaryWeight)
        assertEquals(1f, resolveMessageActionBarSpec(hasMessages = true, hasNote = false, editingAdvisorNote = false, generating = false, capturingScreenshot = false, providerReady = true).rightWeight)
    }

    @Test
    fun `screen footers yield by capped scroll block instead of a stray weight inside a non-weight column`() {
        // 三屏底段整体是非 weight 固定段：其内部的可让位块若再带 weight(1f, fill = false)，
        // 父 Column 没有剩余高度可分，等于空操作却误导读者；统一靠 heightIn 封顶 + 内部滚动让路。
        // 面板外壳 FloatingPanel.kt 的主内容容器是真正的 weight 子项，不在清理之列。
        fun floatingSource(name: String): String = listOf(
            "app/src/main/java/com/lovebrain/app/ui/floating/",
            "src/main/java/com/lovebrain/app/ui/floating/"
        ).first { java.io.File(it + name).isFile }.let { java.io.File(it + name).readText() }

        listOf("FloatingInitialScreen.kt", "FloatingMessagesScreen.kt", "FloatingResultsScreen.kt").forEach { name ->
            assertFalse("$name 底段不应残留 weight(1f, fill = false)", floatingSource(name).contains("weight(1f, fill = false)"))
        }
        val messages = floatingSource("FloatingMessagesScreen.kt")
        assertFalse(
            "AdvisorNote 的 animateContentSize 会随备注文本逐帧改高，必须保持移除",
            messages.contains(".animateContentSize(")
        )
        assertTrue(
            "看图解析中必须提供取消入口，派发 CancelVisionParse",
            messages.contains("FloatingIntent.CancelVisionParse(message.id)")
        )
    }
}
