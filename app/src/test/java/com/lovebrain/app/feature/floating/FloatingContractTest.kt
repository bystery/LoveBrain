package com.lovebrain.app.feature.floating

import com.lovebrain.app.domain.prompt.PromptComposer
import com.lovebrain.app.model.CandidateId
import com.lovebrain.app.model.CapturedMessage
import com.lovebrain.app.model.FloatingSettings
import com.lovebrain.app.model.GenerationId
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersistentIntention
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ReplyCandidate
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.RoundId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingContractTest {

    @Test
    fun `ui state defaults align with phase 2 contract`() {
        val settings = FloatingSettings(persistentIntention = PersistentIntention(text = "周末见面", enabled = true))
        val state = FloatingUiState(settings = settings)

        assertEquals("周末见面", state.intentionDraft)
        assertFalse(state.intentionSaving)
        assertEquals(0, state.intentionSaveReceipt)
        assertNull(state.selfProfile)
        assertNull(state.replyProgress)
        assertFalse(state.committingRound)
        assertTrue(state.people.isEmpty())
    }

    @Test
    fun `results round holds flat candidates and nullable single selectedId`() {
        val context = RoundContext(RoundId("r1"), PersonId("p1"))
        val candidates = (0 until PromptComposer.REPLY_CANDIDATE_COUNT).map { idx ->
            ReplyCandidate(
                id = CandidateId("g1:$idx"),
                generationId = GenerationId("g1"),
                personId = PersonId("p1"),
                key = "k$idx",
                tone = "推荐",
                text = "候选 $idx"
            )
        }
        val results = RoundState.Results(
            context = context,
            capturedMessages = listOf(CapturedMessage("m1", MessageRole.OTHER, "在忙吗")),
            candidates = candidates
        )

        assertEquals(15, results.candidates.size)
        assertNull(results.selectedId)
        assertTrue(results.isStale)
        assertFalse(results.copy(generatedMessageIds = setOf("m1")).isStale)
        val selected = results.copy(selectedId = candidates[2].id)
        assertEquals(candidates[2].id, selected.selectedId)
    }

    @Test
    fun `reply progress defaults to 15 expected candidates`() {
        val progress = ReplyGenerationProgress()
        assertEquals(0, progress.receivedCount)
        assertEquals(PromptComposer.REPLY_CANDIDATE_COUNT, progress.totalCount)
    }

    @Test
    fun `deprecated feedback and local batching intents are absent from sealed FloatingIntent`() {
        val intentNames = (FloatingIntent::class.sealedSubclasses + FloatingIntent.Settings::class.sealedSubclasses)
            .mapNotNull { it.simpleName }.toSet()
        assertFalse("NextLocalBatch" in intentNames)
        assertFalse("ToggleCandidateFeedback" in intentNames)
        assertTrue("BackToMessages" in intentNames)
        assertTrue("MoveMessage" in intentNames)
        assertTrue("CopyCandidate" in intentNames)
        assertTrue("UpdatePersistentIntentionDraft" in intentNames)
        assertTrue("TogglePersistentIntention" in intentNames)
        assertTrue("SavePersistentIntention" in intentNames)
        assertTrue("ClearPersistentIntention" in intentNames)
    }
}
