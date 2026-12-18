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
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

        val messagesWithRound = streamingResults.copy(screen = PanelScreen.MESSAGES, round = editingRound)
        assertEquals(FloatingIntent.GenerateReply, resolveErrorRetryIntent(messagesWithRound))

        val settingsScreen = streamingResults.copy(screen = PanelScreen.SETTINGS)
        assertNull(resolveErrorRetryIntent(settingsScreen))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(generating = true)))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(committingRound = true)))
        assertNull(resolveErrorRetryIntent(streamingResults.copy(providerReady = false)))
    }
}
