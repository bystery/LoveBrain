package com.lovebrain.app.domain.backup

import com.lovebrain.app.data.media.stageArchiveMedia
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.ChatRecord
import com.lovebrain.app.model.ExportedPersonRecord
import com.lovebrain.app.model.ExportedUserProfile
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.RoundId
import com.lovebrain.app.model.SupplementKind
import com.lovebrain.app.model.UserProfile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 知识库 ZIP 备份与导入对聊天图片（`lb_chat_*`）及 `ChatRecord.mediaKey` / `mediaSummary` 的纯 JVM 单测。
 */
class PortableBackupMediaTest {

    private val archiveJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun chat(
        id: String,
        personId: String = "p1",
        text: String = "[图片]",
        mediaKey: String? = null,
        mediaSummary: String? = null
    ) = ChatRecord(
        id = id,
        personId = PersonId(personId),
        roundId = RoundId("r1"),
        role = MessageRole.OTHER,
        text = text,
        epochMillis = 1_700_000_000_000L,
        dayKey = "2026-12-17",
        mediaKey = mediaKey,
        mediaSummary = mediaSummary
    )

    private fun sampleV3Envelope(
        personAvatar: String? = "lb_avatar_p1.jpg",
        selfAvatar: String? = "lb_avatar_self.png",
        chats: List<ChatRecord> = listOf(
            chat("m1", text = "看看这张表情", mediaKey = "lb_chat_shared.jpg", mediaSummary = "发来一张小猫表情包"),
            chat("m2", text = "又发了一遍", mediaKey = "lb_chat_shared.jpg", mediaSummary = "重复引用的同张表情"),
            chat("m3", text = "聊天截屏", mediaKey = "lb_chat_screen.png", mediaSummary = "对方发来的聊天截屏"),
            chat("m4", text = "纯文字消息", mediaKey = null, mediaSummary = null)
        )
    ) = KnowledgeExportEnvelope(
        format = PORTABLE_FORMAT,
        version = ARCHIVE_VERSION,
        avatarLibrary = "roles12",
        records = listOf(
            ExportedPersonRecord(
                id = "p1",
                name = "林小鹿",
                photoPath = personAvatar,
                chatMessages = chats,
                archivedRoundCount = 1
            )
        ),
        pinned = "p1",
        exportedAt = "2026-12-17T10:00:00Z",
        userProfile = ExportedUserProfile(
            profile = UserProfile(name = "我", photoPath = selfAvatar),
            updatedAtMillis = 1_700_000_000_000L
        )
    )

    private fun buildZipBytes(manifestJson: String, extraEntries: List<Pair<String, ByteArray>> = emptyList()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifestJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            extraEntries.forEach { (name, payload) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(payload)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Java ZipOutputStream 禁止写入重名条目，这里替换等长占位条目名以构造真实重名 ZIP 攻击载荷。 */
    private fun buildZipWithRenamedDuplicateEntry(
        manifestJson: String,
        firstEntries: List<Pair<String, ByteArray>>,
        extraEntry: Pair<String, ByteArray>,
        renamedEntryName: String
    ): ByteArray {
        require(extraEntry.first.length == renamedEntryName.length)
        val raw = buildZipBytes(
            manifestJson = manifestJson,
            extraEntries = firstEntries + extraEntry
        )
        val patched = raw.copyOf()
        val target = extraEntry.first.toByteArray(Charsets.UTF_8)
        val replacement = renamedEntryName.toByteArray(Charsets.UTF_8)
        var replaced = 0
        for (i in 0..patched.size - target.size) {
            if (target.indices.all { j -> patched[i + j] == target[j] }) {
                replacement.copyInto(patched, i)
                replaced++
            }
        }
        check(replaced >= 2) { "未能同时替换 local header 与 central directory 中的重名条目" }
        return patched
    }

    private fun readZipManifest(zipBytes: ByteArray): String {
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            val entry = zip.nextEntry ?: throw AssertionError("缺少 manifest.json")
            assertEquals("manifest.json", entry.name)
            return zip.readBytes().toString(Charsets.UTF_8)
        }
    }

    @Test
    fun `archiveAttachmentKeys collects deduplicated avatar and chat media keys`() {
        val envelope = sampleV3Envelope()
        val keys = envelope.archiveAttachmentKeys()
        assertEquals(
            setOf(
                "lb_avatar_p1.jpg",
                "lb_avatar_self.png",
                "lb_chat_shared.jpg",
                "lb_chat_screen.png"
            ),
            keys
        )
    }

    @Test
    fun `archiveAttachmentKeys rejects invalid or cross-prefix avatar and chat media keys`() {
        val badAvatarInPerson = sampleV3Envelope(personAvatar = "lb_chat_wrong.jpg")
        val personErr = assertThrows(IOException::class.java) { badAvatarInPerson.archiveAttachmentKeys() }
        assertTrue(personErr.message!!.contains("头像"))

        val badAvatarTraversal = sampleV3Envelope(selfAvatar = "../lb_avatar_escape.png")
        val selfErr = assertThrows(IOException::class.java) { badAvatarTraversal.archiveAttachmentKeys() }
        assertTrue(selfErr.message!!.contains("头像"))

        listOf(
            "lb_avatar_wrong_prefix.jpg",
            "../lb_chat_traversal.jpg",
            "lb_chat_nested/path.jpg",
            "lb_audio_legacy.m4a",
            ""
        ).forEach { invalidKey ->
            val badChat = sampleV3Envelope(
                chats = listOf(chat("m_bad", mediaKey = invalidKey))
            )
            val err = assertThrows("非法聊天图片键必须拒收：$invalidKey", IOException::class.java) {
                badChat.archiveAttachmentKeys()
            }
            assertTrue(err.message!!.contains("聊天图片"))
        }
    }

    @Test
    fun `v3 ZIP manifest round-trip preserves ChatRecord mediaKey and mediaSummary`() {
        val original = sampleV3Envelope()
        val zipBytes = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_avatar_p1.jpg" to byteArrayOf(1, 2, 3),
                "media/lb_avatar_self.png" to byteArrayOf(4, 5, 6),
                "media/lb_chat_shared.jpg" to byteArrayOf(7, 8, 9),
                "media/lb_chat_screen.png" to byteArrayOf(10, 11, 12)
            )
        )
        val manifestText = readZipManifest(zipBytes)
        val decoded = PortableBackupParser.parseArchiveManifest(manifestText)

        assertEquals(original, decoded)
        val chats = decoded.records.single().chatMessages
        assertEquals("lb_chat_shared.jpg", chats[0].mediaKey)
        assertEquals("发来一张小猫表情包", chats[0].mediaSummary)
        assertEquals("lb_chat_screen.png", chats[2].mediaKey)
        assertEquals("对方发来的聊天截屏", chats[2].mediaSummary)
        assertNull(chats[3].mediaKey)
        assertNull(chats[3].mediaSummary)
    }

    @Test
    fun `legacy v2 ZIP without chat media and without new fields remains fully backward compatible`() {
        val legacyJson = """
            {
              "format": "$PORTABLE_FORMAT",
              "version": $LEGACY_ARCHIVE_VERSION,
              "avatarLibrary": "roles12",
              "records": [
                {
                  "id": "p_legacy",
                  "name": "旧版人物",
                  "photoPath": "lb_avatar_legacy.jpg",
                  "supplements": [
                    {"date": "2026-10-01", "kind": "MEET", "text": "喝咖啡"}
                  ],
                  "chatMessages": [
                    {
                      "id": "m_old_1",
                      "personId": "p_legacy",
                      "roundId": "r_old_1",
                      "role": "OTHER",
                      "text": "旧版纯文字聊天",
                      "epochMillis": 1700000000000,
                      "dayKey": "2026-10-01"
                    }
                  ]
                }
              ],
              "pinned": "p_legacy",
              "exportedAt": "2026-10-01T12:00:00Z"
            }
        """.trimIndent()
        val zipBytes = buildZipBytes(
            manifestJson = legacyJson,
            extraEntries = listOf("media/lb_avatar_legacy.jpg" to byteArrayOf(1, 2, 3))
        )
        val parsed = PortableBackupParser.parseArchiveManifest(readZipManifest(zipBytes))
        assertEquals(setOf("lb_avatar_legacy.jpg"), parsed.archiveAttachmentKeys())

        val remapped = parsed.remapArchiveMedia(mapOf("lb_avatar_legacy.jpg" to "lb_avatar_new.jpg"))
        val record = remapped.records.single()
        assertEquals("lb_avatar_new.jpg", record.photoPath)
        val message = record.chatMessages.single()
        assertNull(message.mediaKey)
        assertNull(message.mediaSummary)
    }

    @Test
    fun `legacy v2 ZIP rejects userProfile and non-chat mediaKey`() {
        val v2WithSelf = sampleV3Envelope().copy(version = LEGACY_ARCHIVE_VERSION, userProfile = ExportedUserProfile(UserProfile("我"), 1L))
        assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2WithSelf))
        }

        val v2WithUnknownMediaPrefix = sampleV3Envelope(
            personAvatar = null,
            selfAvatar = null,
            chats = listOf(chat("m1", personId = "p1", mediaKey = "lb_audio_not_chat.m4a"))
        ).copy(version = LEGACY_ARCHIVE_VERSION, userProfile = null)
        assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2WithUnknownMediaPrefix))
        }
    }

    @Test
    fun `remapArchiveMedia updates avatars and ChatRecord mediaKey while preserving mediaSummary`() {
        val original = sampleV3Envelope()
        val staged = linkedMapOf(
            "lb_avatar_p1.jpg" to "lb_avatar_restored_p1.jpg",
            "lb_avatar_self.png" to "lb_avatar_restored_self.png",
            "lb_chat_shared.jpg" to "lb_chat_restored_shared.jpg",
            "lb_chat_screen.png" to "lb_chat_restored_screen.png"
        )
        val remapped = original.remapArchiveMedia(staged)

        assertEquals("lb_avatar_restored_p1.jpg", remapped.records.single().photoPath)
        assertEquals("lb_avatar_restored_self.png", remapped.userProfile?.profile?.photoPath)
        val chats = remapped.records.single().chatMessages
        assertEquals("lb_chat_restored_shared.jpg", chats[0].mediaKey)
        assertEquals("发来一张小猫表情包", chats[0].mediaSummary)
        assertEquals("lb_chat_restored_shared.jpg", chats[1].mediaKey)
        assertEquals("重复引用的同张表情", chats[1].mediaSummary)
        assertEquals("lb_chat_restored_screen.png", chats[2].mediaKey)
        assertEquals("对方发来的聊天截屏", chats[2].mediaSummary)
        assertNull(chats[3].mediaKey)
        assertNull(chats[3].mediaSummary)
    }

    @Test
    fun `remapArchiveMedia fails fast when referenced chat media is missing from ZIP`() {
        val original = sampleV3Envelope()
        val incompleteStaged = mapOf(
            "lb_avatar_p1.jpg" to "lb_avatar_new_p1.jpg",
            "lb_chat_shared.jpg" to "lb_chat_new_shared.jpg"
            // 缺少 lb_chat_screen.png
        )
        val err = assertThrows(IOException::class.java) {
            original.remapArchiveMedia(incompleteStaged)
        }
        assertTrue(err.message!!.contains("聊天图片"))

        // 头像缺失仍保持回退默认头像的既有兼容语义
        val avatarMissing = sampleV3Envelope(
            personAvatar = "lb_avatar_absent.jpg",
            selfAvatar = null,
            chats = listOf(chat("m1", text = "纯文字"))
        )
        val remapped = avatarMissing.remapArchiveMedia(emptyMap())
        assertNull(remapped.records.single().photoPath)
    }

    @Test
    fun `PrivateMediaFormat limitFor distinguishes chat image and avatar limits and rejects unknown keys`() {
        assertEquals(PrivateMediaFormat.CHAT_IMAGE_LIMIT, PrivateMediaFormat.limitFor("lb_chat_a.jpg"))
        assertEquals(PrivateMediaFormat.AVATAR_LIMIT, PrivateMediaFormat.limitFor("lb_avatar_a.png"))
        assertTrue(PrivateMediaFormat.limitFor("lb_chat_a.jpg") < PrivateMediaFormat.limitFor("lb_avatar_a.jpg"))
        assertThrows(IOException::class.java) {
            PrivateMediaFormat.limitFor("lb_audio_a.m4a")
        }
    }

    @Test
    fun `ZIP media extraction accepts expected chat attachments and rejects oversize, unknown, or duplicate entries`() {
        val original = sampleV3Envelope(personAvatar = null, selfAvatar = null)
        val expected = original.archiveAttachmentKeys()
        val validZip = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_chat_shared.jpg" to byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01),
                "media/lb_chat_screen.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
            )
        )
        val extracted = stageZipMedia(validZip, expected)
        assertEquals(setOf("lb_chat_shared.jpg", "lb_chat_screen.png"), extracted.keys)
        assertTrue(extracted.getValue("lb_chat_shared.jpg").contentEquals(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x01)))

        // 超出 CHAT_IMAGE_LIMIT (4 MB) 的聊天图片条目必须被拒绝
        val oversizeZip = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_chat_shared.jpg" to ByteArray((PrivateMediaFormat.CHAT_IMAGE_LIMIT + 1).toInt()),
                "media/lb_chat_screen.png" to byteArrayOf(1)
            )
        )
        assertThrows(IOException::class.java) {
            stageZipMedia(oversizeZip, expected)
        }

        // 未在 manifest 中声明的多余 media 条目必须被拒绝
        val unknownEntryZip = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_chat_shared.jpg" to byteArrayOf(1),
                "media/lb_chat_screen.png" to byteArrayOf(2),
                "media/lb_chat_unexpected.jpg" to byteArrayOf(3)
            )
        )
        assertThrows(IOException::class.java) {
            stageZipMedia(unknownEntryZip, expected)
        }

        // 重复条目 ZIP（用名称不同的辅助条目改写 local header 名称制造真实畸形包）必须被拒绝
        val duplicateEntryZip = buildZipWithRenamedDuplicateEntry(
            manifestJson = archiveJson.encodeToString(original),
            firstEntries = listOf(
                "media/lb_chat_shared.jpg" to byteArrayOf(1),
                "media/lb_chat_screen.png" to byteArrayOf(3)
            ),
            extraEntry = "media/lb_chat_dup001.jpg" to byteArrayOf(2),
            renamedEntryName = "media/lb_chat_shared.jpg"
        )
        val duplicateErr = assertThrows(IOException::class.java) {
            stageZipMedia(duplicateEntryZip, expected)
        }
        assertTrue(duplicateErr.message!!.contains("重复"))
    }

    @Test
    fun `ZIP media extraction skips declared legacy audio without staging it and rejects undeclared audio`() {
        val original = sampleV3Envelope(personAvatar = null, selfAvatar = null, chats = emptyList())
        val zipBytes = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf("media/lb_audio_1.m4a" to ByteArray(100) { it.toByte() })
        )
        // 旧版 v2 备份里的语音附件：清单已剥离，导入时只消费字节、不落盘
        val extracted = stageZipMedia(zipBytes, expected = emptySet(), legacyAudioKeys = setOf("lb_audio_1.m4a"))
        assertTrue(extracted.isEmpty())

        // 不在 legacyAudioKeys 也不在 expected 里的音频条目同样是未知附件
        val err = assertThrows(IOException::class.java) {
            stageZipMedia(zipBytes, expected = emptySet(), legacyAudioKeys = emptySet())
        }
        assertTrue(err.message!!.contains("未知或重复"))
    }

    @Test
    fun `ZIP media extraction enforces the whole-archive byte budget across entries`() {
        val original = sampleV3Envelope(personAvatar = null, selfAvatar = null)
        val expected = original.archiveAttachmentKeys()
        // 两个条目各自都远低于 CHAT_IMAGE_LIMIT，但总和超出整包预算：必须被拒绝
        val zipBytes = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_chat_shared.jpg" to ByteArray(3000),
                "media/lb_chat_screen.png" to ByteArray(3000)
            )
        )
        assertThrows(IOException::class.java) {
            stageZipMedia(zipBytes, expected, remainingBytes = 5000L)
        }
        // 预算刚好够时放行，证明上一条拒绝确实来自整包预算而不是别的检查
        val ok = stageZipMedia(zipBytes, expected, remainingBytes = 6000L + manifestBytes(zipBytes))
        assertEquals(setOf("lb_chat_shared.jpg", "lb_chat_screen.png"), ok.keys)
    }

    private fun manifestBytes(zipBytes: ByteArray): Int =
        readZipManifest(zipBytes).toByteArray(Charsets.UTF_8).size

    @Test
    fun `post-preview mutation on ChatRecord mediaKey or mediaSummary breaks verifiedAgainst equality`() {
        val previewed = sampleV3Envelope()
        val reencodedSame = PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(previewed))
        assertEquals(previewed, reencodedSame)

        val mutatedKey = PortableBackupParser.parseArchiveManifest(
            archiveJson.encodeToString(
                sampleV3Envelope(
                    chats = previewed.records.single().chatMessages.mapIndexed { idx, msg ->
                        if (idx == 0) msg.copy(mediaKey = "lb_chat_swapped.jpg") else msg
                    }
                )
            )
        )
        assertNotEquals(previewed, mutatedKey)

        val mutatedSummary = PortableBackupParser.parseArchiveManifest(
            archiveJson.encodeToString(
                sampleV3Envelope(
                    chats = previewed.records.single().chatMessages.mapIndexed { idx, msg ->
                        if (idx == 0) msg.copy(mediaSummary = "篡改后的摘要") else msg
                    }
                )
            )
        )
        assertNotEquals(previewed, mutatedSummary)
    }

    @Test
    fun `portable v1 single-file JSON stays backward compatible and rejects chatMessages`() {
        val legacyV1 = """{"format":"$PORTABLE_FORMAT","version":$PORTABLE_VERSION,"avatarLibrary":"roles12","records":[{"id":"p1","name":"林小鹿"}]}"""
        val ready = PortableBackupParser.parse(legacyV1)
        assertTrue(ready is ImportParseResult.Ready)

        val v1WithChatMedia = """
            {
              "format": "$PORTABLE_FORMAT",
              "version": $PORTABLE_VERSION,
              "avatarLibrary": "roles12",
              "records": [
                {
                  "id": "p1",
                  "name": "林小鹿",
                  "chatMessages": [
                    {
                      "id": "m1",
                      "personId": "p1",
                      "roundId": "r1",
                      "role": "OTHER",
                      "text": "带图",
                      "epochMillis": 1,
                      "dayKey": "2026-12-17",
                      "mediaKey": "lb_chat_1.jpg"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            ImportParseResult.Rejected(ImportRejection.UnsupportedFormat),
            PortableBackupParser.parse(v1WithChatMedia)
        )
    }

    @Test
    fun `parseArchiveManifest fails with IOException on malformed or unsupported manifests`() {
        listOf(
            "{not json",
            "[]",
            """{"format":"wrong","version":$ARCHIVE_VERSION,"records":[{"id":"p1","name":"林小鹿"}]}""",
            """{"format":"$PORTABLE_FORMAT","version":$PORTABLE_VERSION,"records":[{"id":"p1","name":"林小鹿"}]}""",
            """{"format":"$PORTABLE_FORMAT","version":99,"records":[{"id":"p1","name":"林小鹿"}]}""",
            """{"format":"$PORTABLE_FORMAT","version":$ARCHIVE_VERSION,"records":[],"userProfile":null}""",
            """{"format":"$PORTABLE_FORMAT","version":$ARCHIVE_VERSION,"records":[{"id":"p1","name":"   "}]}"""
        ).forEach { raw ->
            assertThrows("畸形或不支持清单必须抛 IOException：$raw", IOException::class.java) {
                PortableBackupParser.parseArchiveManifest(raw)
            }
        }
    }

    @Test
    fun `legacy v2 supplement with audioPath and legacy kind still parses cleanly via JSON`() {
        val supplementWithUnknownKeys = """
            {
              "format": "$PORTABLE_FORMAT",
              "version": $LEGACY_ARCHIVE_VERSION,
              "avatarLibrary": "roles12",
              "records": [
                {
                  "id": "p_old",
                  "name": "老友",
                  "supplements": [
                    {"date": "2026-09-01", "kind": "OTHER", "text": "旧语音转写", "audioPath": "lb_audio_1.m4a", "audioMime": "audio/mp4"}
                  ],
                  "chatMessages": [
                    {
                      "id": "m1",
                      "personId": "p_old",
                      "roundId": "r1",
                      "role": "SELF",
                      "text": "旧对话",
                      "epochMillis": 1000,
                      "dayKey": "2026-09-01"
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val parsed = PortableBackupParser.parseArchiveManifest(supplementWithUnknownKeys)
        val record = parsed.records.single()
        assertEquals(SupplementKind.OTHER, record.supplements.single().kind)
        assertEquals("旧语音转写", record.supplements.single().text)
        assertFalse(PrivateMediaKey.isChatMedia("lb_audio_1.m4a"))
        assertEquals(emptySet<String>(), parsed.archiveAttachmentKeys())
    }

    @Test
    fun `v3 ZIP round-trip and remap preserve 2000-char multiline dialogue mediaSummary`() {
        assertEquals(2000, CHAT_MEDIA_SUMMARY_LIMIT)
        val prefix = "对方：刚下班路上看到晚霞\n" +
            "我：[图片：刚煮好的番茄牛腩面]\n" +
            "对方：[表情：委屈撇嘴] 我今晚还在加班改方案\n" +
            "对方：周末补顿火锅吧\n"
        val exact2000Summary = prefix + "我：" + "好".repeat(CHAT_MEDIA_SUMMARY_LIMIT - prefix.length - 2)
        assertEquals(CHAT_MEDIA_SUMMARY_LIMIT, exact2000Summary.length)

        val original = sampleV3Envelope(
            personAvatar = "lb_avatar_p1.jpg",
            selfAvatar = null,
            chats = listOf(
                chat(
                    id = "m_screen_1",
                    text = "[图片]",
                    mediaKey = "lb_chat_dialogue.png",
                    mediaSummary = exact2000Summary
                )
            )
        )
        val zipBytes = buildZipBytes(
            manifestJson = archiveJson.encodeToString(original),
            extraEntries = listOf(
                "media/lb_avatar_p1.jpg" to byteArrayOf(1, 2, 3),
                "media/lb_chat_dialogue.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
            )
        )
        val parsed = PortableBackupParser.parseArchiveManifest(readZipManifest(zipBytes))
        val remapped = parsed.remapArchiveMedia(
            mapOf(
                "lb_avatar_p1.jpg" to "lb_avatar_restored.jpg",
                "lb_chat_dialogue.png" to "lb_chat_restored_dialogue.png"
            )
        )

        val restored = remapped.records.single().chatMessages.single()
        assertEquals("lb_chat_restored_dialogue.png", restored.mediaKey)
        assertEquals(exact2000Summary, restored.mediaSummary)
        assertTrue(restored.mediaSummary!!.contains("\n对方：[表情：委屈撇嘴]"))
        assertTrue(restored.mediaSummary!!.contains("\n我：[图片：刚煮好的番茄牛腩面]"))
    }

    @Test
    fun `parseArchiveManifest rejects mediaSummary exceeding 2000 chars and keeps v2 compatible`() {
        val oversizeSummary = "对方：" + "字".repeat(CHAT_MEDIA_SUMMARY_LIMIT - 2)
        assertEquals(CHAT_MEDIA_SUMMARY_LIMIT + 1, oversizeSummary.length)

        val v3Oversize = sampleV3Envelope(
            chats = listOf(
                chat("m_over", mediaKey = "lb_chat_over.png", mediaSummary = oversizeSummary)
            )
        )
        val v3Err = assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v3Oversize))
        }
        assertTrue(v3Err.message!!.contains("摘要"))

        // 即使未携带 mediaKey，超长摘要同样在解析阶段立即拒收
        val v3OversizeWithoutKey = sampleV3Envelope(
            chats = listOf(
                chat("m_over_text", mediaKey = null, mediaSummary = oversizeSummary)
            )
        )
        assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v3OversizeWithoutKey))
        }

        // 旧版 v2：无摘要与 <=2000 字单行摘要均保持兼容，超长同样拒收
        val v2Valid = sampleV3Envelope(
            personAvatar = null,
            selfAvatar = null,
            chats = listOf(
                chat("m_v2_plain", text = "纯文字", mediaKey = null, mediaSummary = null),
                chat("m_v2_summary", text = "[图片]", mediaKey = null, mediaSummary = "对方发来一张小猫照片")
            )
        ).copy(version = LEGACY_ARCHIVE_VERSION, userProfile = null)
        val parsedV2 = PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2Valid))
        assertEquals("对方发来一张小猫照片", parsedV2.records.single().chatMessages[1].mediaSummary)

        val v2Oversize = v2Valid.copy(
            records = listOf(
                v2Valid.records.single().copy(
                    chatMessages = listOf(chat("m_v2_over", mediaKey = null, mediaSummary = oversizeSummary))
                )
            )
        )
        assertThrows(IOException::class.java) {
            PortableBackupParser.parseArchiveManifest(archiveJson.encodeToString(v2Oversize))
        }
    }

    /** 跳过 manifest.json 后调真实的 [stageArchiveMedia]；落盘动作替换为内存收集。返回 原key → 落盘字节。 */
    private fun stageZipMedia(
        zipBytes: ByteArray,
        expected: Set<String>,
        legacyAudioKeys: Set<String> = emptySet(),
        remainingBytes: Long = IMPORT_MAX_BYTES
    ): Map<String, ByteArray> {
        val persisted = linkedMapOf<String, ByteArray>()
        val staged = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            val first = zip.nextEntry ?: throw IOException("备份缺少人物清单")
            assertEquals("manifest.json", first.name)
            val manifestBytes = zip.readBytes().size
            zip.closeEntry()
            zip.stageArchiveMedia(
                expected = expected,
                legacyAudioKeys = legacyAudioKeys,
                remainingBytes = remainingBytes - manifestBytes,
                staged = staged,
                ensureActive = {},
                stage = { key, persist ->
                    val out = ByteArrayOutputStream()
                    persist(out)
                    persisted[key] = out.toByteArray()
                    key
                }
            )
        }
        assertEquals(persisted.keys, staged.keys)
        return persisted
    }
}
