package com.lovebrain.app.data

import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.util.L
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * 一次性幂等老库迁移器（v1.4.2 filesDir/knowledge/<kbName>/ -> v1.5 Room）。
 *
 * 硬性迁移规则：
 * 1. 旧五维（亲密/信任/承诺/激情/安全）与新五维（亲密/情绪/信任/安全/主动）语义不对等，
 *    禁止硬塞，一律置 `scoresJson = null`（UI 显示「待分析」，等满 20 轮由 05_bg_profile 重算）；
 * 2. 旧 8 阶段通过 [RelationPhase.fromWireOrLegacy] 降级映射为新 7 阶段（危机期/修复期 -> 磨合期，待确定 -> 待了解）；
 * 3. `understand/me.md` 提取入 `user_profile`；`moment/recent.md` + `memory/raw_chat.md` 清洗入 `chat_messages`；
 * 4. 绝不清空或改写 `SecurePrefs` 中的加密 API Key 与工单；旧目录只读不删作为安全备份。
 */
class LegacyV142Migrator(
    private val legacyKnowledgeRoot: File,
    private val db: LoveBrainDatabase,
    private val settings: SettingsStorePort,
    private val clock: Clock
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class LegacyKbMeta(
        val name: String = "",
        val displayName: String = "",
        val stage: String = "",
        val turnCount: Int = 0,
        val active: Boolean = false
    )

    suspend fun migrateIfNeeded(): Int {
        if (settings.v15MigrationCompleted) return 0
        if (!legacyKnowledgeRoot.isDirectory) {
            settings.v15MigrationCompleted = true
            return 0
        }

        val kbDirs = legacyKnowledgeRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            .orEmpty()

        if (kbDirs.isEmpty()) {
            settings.v15MigrationCompleted = true
            return 0
        }

        var migratedCount = 0
        val now = clock.epochMs()
        val today = clock.today()

        try {
            db.withTransaction {
                var migratedProfile = db.userProfileDao().getSelf() != null
                var activePersonId: String? = null

                kbDirs.forEachIndexed { idx, dir ->
                    val metaFile = File(dir, "kb.json")
                    if (!metaFile.isFile) return@forEachIndexed
                    val meta = runCatching {
                        json.decodeFromString<LegacyKbMeta>(metaFile.readText())
                    }.getOrNull() ?: return@forEachIndexed
                    if (meta.name != dir.name) return@forEachIndexed

                    val personId = "legacy_${dir.name.take(32)}"
                    if (db.personDao().getById(personId) != null) return@forEachIndexed

                    val herFile = File(dir, "understand/her.md").takeIf { it.isFile }
                        ?: File(dir, "understand/you.md").takeIf { it.isFile }
                    val herText = herFile?.readText().orEmpty()
                    val displayName = meta.displayName.ifBlank { meta.name }.trim().take(20)
                    val mappedPhase = RelationPhase.fromWireOrLegacy(meta.stage)

                    db.personDao().upsert(
                        PersonEntity(
                            id = personId,
                            name = displayName,
                            bio = extractField(herText, "职业", "城市").take(40),
                            tagsJson = "[]",
                            phase = mappedPhase.wireValue,
                            mbti = null,
                            zodiac = null,
                            // 禁止旧五维错位硬塞，置 null 等待满 20 轮由 05_bg_profile 重算
                            scoresJson = null,
                            paletteIndex = idx % 6,
                            avatarIndex = idx % 12,
                            photoPath = null,
                            pinned = meta.active,
                            ageText = "",
                            city = "",
                            job = "",
                            trait = "",
                            ratio = null,
                            observationJson = null,
                            lifeJson = "[]",
                            memoriesJson = "[]",
                            recentJson = null,
                            insightJson = null,
                            trendJson = "[]",
                            manuallyEditedFieldsJson = "[]",
                            factsCursorRoundId = null,
                            profileCursorRoundId = null,
                            archivedRoundCount = 0,
                            updatedAtMillis = now
                        )
                    )

                    if (meta.active) activePersonId = personId

                    // 迁移聊天记录（recent.md + raw_chat.md）
                    val chatRows = mutableListOf<ChatMessageEntity>()
                    val rawChat = File(dir, "memory/raw_chat.md").takeIf { it.isFile }?.readText().orEmpty()
                    val recentChat = File(dir, "moment/recent.md").takeIf { it.isFile }?.readText().orEmpty()
                    var seq = 0L
                    parseLegacyChatLines(rawChat + "\n" + recentChat).forEach { (role, text) ->
                        chatRows.add(
                            ChatMessageEntity(
                                id = "${personId}_legacy_${seq++}",
                                personId = personId,
                                roundId = "legacy_round_${seq / 4}",
                                role = role.name,
                                text = text,
                                epochMillis = now - 60_000L + seq,
                                dayKey = today
                            )
                        )
                    }
                    if (chatRows.isNotEmpty()) {
                        db.chatDao().insertAll(chatRows)
                    }

                    // 迁移本人资料（understand/me.md -> UserProfile，只迁首次非空）
                    if (!migratedProfile) {
                        val meText = File(dir, "understand/me.md").takeIf { it.isFile }?.readText()?.trim().orEmpty()
                        if (meText.isNotEmpty()) {
                            db.userProfileDao().upsert(
                                UserProfileEntity(
                                    id = UserProfileEntity.SELF_ID,
                                    name = "",
                                    ageText = "",
                                    city = "",
                                    job = "",
                                    mbti = null,
                                    zodiac = null,
                                    intro = meText.take(300),
                                    photoPath = null,
                                    avatarIndex = 0,
                                    customOptionsJson = "{}",
                                    choicesJson = "{}",
                                    updatedAtMillis = now
                                )
                            )
                            migratedProfile = true
                        }
                    }

                    migratedCount++
                }

                if (activePersonId != null && settings.selectedPersonId == null) {
                    settings.selectedPersonId = activePersonId
                }
            }
            settings.v15MigrationCompleted = true
            L.w("LegacyV142Migrator completed: migrated=$migratedCount")
            return migratedCount
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            L.e("LegacyV142Migrator failed", e)
            throw e
        }
    }

    private fun extractField(markdown: String, vararg keys: String): String {
        val lines = markdown.lines()
        val found = keys.mapNotNull { key ->
            lines.firstOrNull { it.contains("$key：") || it.contains("$key:") }
                ?.substringAfter("：")
                ?.substringAfter(":")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "未知" && it != "待补充" }
        }
        return found.joinToString(" · ")
    }

    private fun parseLegacyChatLines(raw: String): List<Pair<MessageRole, String>> {
        val out = mutableListOf<Pair<MessageRole, String>>()
        raw.lines().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("ME:") || trimmed.startsWith("我:") || trimmed.startsWith("我：") -> {
                    val text = trimmed.substringAfter(":").substringAfter("：").trim()
                    if (text.isNotEmpty()) out.add(MessageRole.SELF to text)
                }
                trimmed.startsWith("HER:") || trimmed.startsWith("她:") || trimmed.startsWith("她：") -> {
                    val text = trimmed.substringAfter(":").substringAfter("：").trim()
                    if (text.isNotEmpty()) out.add(MessageRole.OTHER to text)
                }
            }
        }
        return out
    }
}
