package com.lovebrain.app.ui.shell

import com.lovebrain.app.feature.shell.MainDestination
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主壳轻提示状态机、自动消失计时、覆盖更新与底栏触觉判定的纯 JVM 单测。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppShellNoticeLogicTest {

    @Test
    fun `blank messages are ignored and non-blank messages are trimmed`() {
        val state = LoveBrainNoticeState()
        val initial = state.next(null, "已保存")

        assertNull(normalizeNoticeMessage(""))
        assertNull(normalizeNoticeMessage("   \n\t  "))
        assertEquals("已保存", normalizeNoticeMessage("  已保存 \n "))

        val afterBlank = state.next(initial, "   \t ")
        assertEquals(initial, afterBlank)
    }

    @Test
    fun `new notice overwrites current notice and increments id even for identical text`() {
        val state = LoveBrainNoticeState()
        val first = state.next(null, "保存失败", LoveBrainNoticeTone.Error)
        val second = state.next(first, "  保存失败  ", LoveBrainNoticeTone.Error)

        assertNotNull(first)
        assertNotNull(second)
        assertNotEquals(first!!.id, second!!.id)
        assertTrue(second.id > first.id)
        assertEquals("保存失败", second.message)
        assertEquals(LoveBrainNoticeTone.Error, second.tone)

        val third = state.next(second, "已切换主题", LoveBrainNoticeTone.Success)!!
        assertTrue(third.id > second.id)
        assertEquals("已切换主题", third.message)
        assertEquals(LoveBrainNoticeTone.Success, third.tone)
    }

    @Test
    fun `stale dismiss does not clear newer notice while matching id clears active notice`() {
        val state = LoveBrainNoticeState()
        val first = state.next(null, "第一条")!!
        val second = state.next(first, "第二条")!!

        assertEquals(second, state.dismissIfMatches(second, first.id))
        assertNull(state.dismissIfMatches(second, second.id))
    }

    @Test
    fun `notice auto dismisses after 2400ms and resets timer when replaced`() = runTest {
        val state = LoveBrainNoticeState()
        val active = MutableStateFlow<LoveBrainNoticeItem?>(null)

        val timerJob = launch {
            active
                .map { it?.id }
                .distinctUntilChanged()
                .collectLatest { id ->
                    if (id != null) {
                        delay(LoveBrainNoticeDefaults.DURATION_MS)
                        active.value = state.dismissIfMatches(active.value, id)
                    }
                }
        }
        runCurrent()

        // t = 0: 第一条提示到达
        active.value = state.next(active.value, "第一条")
        val firstId = active.value!!.id
        runCurrent()

        // t = 2000ms: 仍未到 2.4s，应保持显示
        advanceTimeBy(2_000L)
        runCurrent()
        assertEquals(firstId, active.value?.id)

        // t = 2000ms: 第二条（同文案）覆盖，重置 2.4s 倒计时
        active.value = state.next(active.value, "第一条")
        val secondId = active.value!!.id
        assertNotEquals(firstId, secondId)
        runCurrent()

        // 再过 1000ms（距第一条已 3000ms，但距第二条仅 1000ms）：仍在显示
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(secondId, active.value?.id)

        // 再过 1399ms（距第二条 2399ms）：边界前仍未消失
        advanceTimeBy(1_399L)
        runCurrent()
        assertEquals(secondId, active.value?.id)

        // 再过 1ms（距第二条满 2400ms）：自动消失
        advanceTimeBy(1L)
        runCurrent()
        assertNull(active.value)
        timerJob.cancel()
    }

    @Test
    fun `bottom nav haptic follows plan B single discrete tick rule`() {
        assertTrue(
            shouldTriggerNavTabHaptic(
                enabled = true,
                clicked = MainDestination.KNOWLEDGE,
                active = MainDestination.HOME,
                reselectEnabled = false
            )
        )
        assertFalse(
            shouldTriggerNavTabHaptic(
                enabled = true,
                clicked = MainDestination.HOME,
                active = MainDestination.HOME,
                reselectEnabled = false
            )
        )
        assertTrue(
            shouldTriggerNavTabHaptic(
                enabled = true,
                clicked = MainDestination.KNOWLEDGE,
                active = MainDestination.KNOWLEDGE,
                reselectEnabled = true
            )
        )
        assertFalse(
            shouldTriggerNavTabHaptic(
                enabled = false,
                clicked = MainDestination.PROFILE,
                active = MainDestination.HOME,
                reselectEnabled = false
            )
        )
        assertFalse(
            shouldTriggerNavTabHaptic(
                enabled = false,
                clicked = MainDestination.KNOWLEDGE,
                active = MainDestination.KNOWLEDGE,
                reselectEnabled = true
            )
        )
    }
}
