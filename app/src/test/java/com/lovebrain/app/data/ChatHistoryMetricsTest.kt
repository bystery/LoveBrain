package com.lovebrain.app.data

import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.domain.dailyChatWeight
import com.lovebrain.app.feature.knowledge.calibrateTrend
import com.lovebrain.app.model.ChatGroup
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.TrendPoint
import org.junit.Assert.assertEquals
import org.junit.Test

/** 每日聊天权重公式单源后，data 侧本地趋势与 feature 侧导入校准必须对同一份消息给出同一组权重。 */
class ChatHistoryMetricsTest {

    @Test
    fun `dailyChatWeight is base plus text length capped at 80`() {
        assertEquals(10L, dailyChatWeight(""))
        assertEquals(11L, dailyChatWeight("嗨"))
        assertEquals(90L, dailyChatWeight("a".repeat(80)))
        assertEquals(90L, dailyChatWeight("a".repeat(81)))
        assertEquals(90L, dailyChatWeight("a".repeat(5000)))
    }

    @Test
    fun `computeLocalTrend sums per day, sorts ascending and clamps the floor at 5`() {
        val trend = computeLocalTrend(
            listOf(
                row("1", "2026-11-21", "b".repeat(30)),
                row("2", "2026-11-20", "a".repeat(80)),
                row("3", "2026-11-21", "c".repeat(10)),
                row("4", "2026-11-20", "d".repeat(2000))
            )
        )
        // 11-20: (10+80) + (10+80) = 180；11-21: (10+30) + (10+10) = 60 → 60*100/180 = 33
        assertEquals(listOf(TrendPoint("2026-11-20", 100), TrendPoint("2026-11-21", 33)), trend)
    }

    @Test
    fun `computeLocalTrend keeps undated rows under their dayKey`() {
        // data 侧的既有语义：不剔除「日期未记录」，只是照常按 dayKey 分组
        val trend = computeLocalTrend(listOf(row("1", "日期未记录", "x"), row("2", "2026-11-20", "y")))
        assertEquals(listOf("2026-11-20", "日期未记录"), trend.map { it.date })
    }

    @Test
    fun `computeLocalTrend on empty input is empty`() {
        assertEquals(emptyList<TrendPoint>(), computeLocalTrend(emptyList()))
    }

    @Test
    fun `calibrateTrend and computeLocalTrend share one weight formula for the same messages`() {
        val rows = listOf(
            row("1", "2026-11-20", "a".repeat(80)),
            row("2", "2026-11-20", "b".repeat(10)),
            row("3", "2026-11-21", "c".repeat(500))
        )
        val groups = rows.groupBy { it.dayKey }.map { (day, ms) ->
            ChatGroup(day, ms.map { record(it) })
        }
        // 基准 600 高于任一日权重（11-20: 90+20=110；11-21: 90），校准后分值 = 权重*100/600 → 18 / 15
        val calibrated = calibrateTrend(emptyList(), groups)
        assertEquals(listOf(TrendPoint("2026-11-20", 18), TrendPoint("2026-11-21", 15)), calibrated)
    }

    @Test
    fun `calibrateTrend still drops undated and empty groups - the one intentional divergence from computeLocalTrend`() {
        val groups = listOf(
            ChatGroup("日期未记录", listOf(record(row("1", "日期未记录", "x")))),
            ChatGroup("2026-11-20", listOf(record(row("2", "2026-11-20", "y")))),
            ChatGroup("2026-11-21", emptyList())
        )
        assertEquals(listOf("2026-11-20"), calibrateTrend(emptyList(), groups).map { it.date })
    }

    private fun row(id: String, day: String, text: String) = ChatMessageEntity(
        id = id, personId = "p", roundId = "r", role = MessageRole.OTHER.name,
        text = text, epochMillis = 0L, dayKey = day
    )

    private fun record(row: ChatMessageEntity) = ChatRecord(
        id = row.id, personId = PersonId("p"), roundId = RoundId("r"), role = MessageRole.OTHER,
        text = row.text, epochMillis = row.epochMillis, dayKey = row.dayKey
    )
}
