package com.lovebrain.app.domain.backup

import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.ExportedPersonRecord
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundId
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 便携备份解析边界：v1 单文件必须在 [PortableBackupParser.parse] 阶段就拒收「到 importPortable 才抛错」的文件，
 * v2 归档里的聊天图片键必须给出准确文案。
 */
class PortableBackupParserTest {

    private val archiveJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun v1RecordJson(id: String = "p1", extra: String = ""): String =
        """{"id":"$id","name":"林小鹿"$extra}"""

    private fun v1EnvelopeJson(vararg records: String): String =
        """{"format":"$PORTABLE_FORMAT","version":$PORTABLE_VERSION,"avatarLibrary":"roles12","records":[${records.joinToString(",")}],"pinned":null,"exportedAt":""}"""

    private fun v2Envelope(record: ExportedPersonRecord): KnowledgeExportEnvelope = KnowledgeExportEnvelope(
        format = PORTABLE_FORMAT,
        version = LEGACY_ARCHIVE_VERSION,
        avatarLibrary = "roles12",
        records = listOf(record)
    )

    private fun chatMessage(mediaKey: String? = null): ChatRecord = ChatRecord(
        id = "m1",
        personId = PersonId("p1"),
        roundId = RoundId("r1"),
        role = MessageRole.OTHER,
        text = "旧版纯文字",
        epochMillis = 1_700_000_000_000L,
        dayKey = "2026-12-17",
        mediaKey = mediaKey
    )

    @Test
    fun `valid v1 backup with only legacy fields stays ready`() {
        val json = v1EnvelopeJson(
            v1RecordJson(
                extra = ""","bio":"很温柔","tags":["温柔"],"age":"26","city":"杭州","life":[["日常","一起吃火锅"]],"memories":[["2026-01-01","标题","内容"]],"trend":[{"date":"2026-12-01","score":80}]"""
            )
        )
        val ready = PortableBackupParser.parse(json)
        assertTrue(ready is ImportParseResult.Ready)
        assertEquals("林小鹿", (ready as ImportParseResult.Ready).envelope.records.single().name)
    }

    @Test
    fun `v1 backup carrying new archive fields is rejected at parse time like importPortable does`() {
        // 每一项都对应 RoomKnowledgeRepository.validated() 的「旧版备份包含新版字段」；
        // 任何一项命中都会让 importPortable 抛错，parse 必须提前拒收
        val newFieldCases = listOf(
            "archivedRoundCount" to ""","archivedRoundCount":1""",
            "manuallyEditedFields" to ""","manuallyEditedFields":["bio"]""",
            "memoryItems" to ""","memoryItems":[]""",
            "lifeItems" to ""","lifeItems":[]""",
            "observationPatch" to ""","observationPatch":{"title":"t"}""",
            "factsCursorRoundId" to ",\"factsCursorRoundId\":\"r1\"",
            "profileCursorRoundId" to ",\"profileCursorRoundId\":\"r1\"",
            "updatedAtMillis" to ""","updatedAtMillis":1700000000000"""
        )
        newFieldCases.forEach { (field, extra) ->
            assertEquals(
                "含新版字段 $field 的 v1 备份必须在解析阶段拒收",
                ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
                PortableBackupParser.parse(v1EnvelopeJson(v1RecordJson(extra = extra)))
            )
        }

        // 附件类字段同样拒收（photoPath / supplements / chatMessages），对应「旧版备份不支持附件」
        val attachmentCases = listOf(
            ""","photoPath":"lb_avatar_p1.jpg"""",
            ""","supplements":[{"date":"2026-01-01","kind":"MEET","text":"喝咖啡"}]""",
            ""","supplements":[{"date":"2026-01-01","kind":"MEET","text":"喝咖啡","factsPending":true}]""",
            ""","chatMessages":[{"id":"m1","personId":"p1","roundId":"r1","role":"OTHER","text":"你好","epochMillis":1,"dayKey":"2026-12-17"}]"""
        )
        attachmentCases.forEach { extra ->
            assertEquals(
                "含附件的 v1 备份必须在解析阶段拒收：$extra",
                ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
                PortableBackupParser.parse(v1EnvelopeJson(v1RecordJson(extra = extra)))
            )
        }

        // 一条人物命中即整批拒收
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(
                v1EnvelopeJson(v1RecordJson(id = "ok"), v1RecordJson(id = "bad", extra = ""","archivedRoundCount":1"""))
            )
        )
    }

    @Test
    fun `v2 archive with chat mediaKey is rejected with the chat image wording instead of avatar wording`() {
        val v2WithChatMedia = v2Envelope(
            ExportedPersonRecord(id = "p1", name = "旧版人物", chatMessages = listOf(chatMessage("lb_chat_old.jpg")))
        )
        val err = assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2WithChatMedia))
        }
        assertTrue("实际文案：${err.message}", err.message!!.contains("聊天图片"))
        assertTrue("实际文案：${err.message}", err.message!!.contains("不支持"))
        assertFalse("不得再误报为头像问题：${err.message}", err.message!!.contains("头像"))

        // 任意非空 mediaKey（即使长得像头像键）同样报「不支持聊天图片」，拒绝行为不变
        val v2WithAvatarLookingKey = v2Envelope(
            ExportedPersonRecord(id = "p1", name = "旧版人物", chatMessages = listOf(chatMessage("lb_avatar_fake.jpg")))
        )
        val avatarLookingErr = assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2WithAvatarLookingKey))
        }
        assertTrue(avatarLookingErr.message!!.contains("聊天图片"))
    }

    @Test
    fun `v2 archive without chat mediaKey still passes and collects only avatar keys`() {
        val envelope = v2Envelope(
            ExportedPersonRecord(
                id = "p1",
                name = "旧版人物",
                photoPath = "lb_avatar_legacy.jpg",
                chatMessages = listOf(chatMessage(mediaKey = null))
            )
        )
        val parsed = PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(envelope))
        assertEquals(setOf("lb_avatar_legacy.jpg"), parsed.archiveAttachmentKeys())
    }
}
