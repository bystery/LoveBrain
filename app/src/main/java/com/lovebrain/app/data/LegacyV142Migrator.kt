package com.lovebrain.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.lovebrain.app.data.db.ChatMessageEntity
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.MessageRole
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.ObservationTrait
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.util.L
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LegacyV142Migrator(
    private val legacyKnowledgeRoot: File,
    private val db: LoveBrainDatabase,
    private val settings: SettingsStorePort,
    private val clock: Clock
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    @Serializable
    private data class LegacyKbMeta(
        val name: String,
        val displayName: String = "",
        val stage: String = "",
        val active: Boolean = false
    )

    suspend fun migrateIfNeeded(): Int = lock.withLock {
        if (settings.v15MigrationCompleted) return 0
        if (!legacyKnowledgeRoot.exists()) {
            settings.v15MigrationCompleted = true
            return 0
        }
        check(legacyKnowledgeRoot.isDirectory) { "旧知识库路径不是目录" }
        val dirs = checkNotNull(legacyKnowledgeRoot.listFiles()) { "无法列出旧知识库目录" }
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .sortedBy { it.name }

        var migrated = 0
        var failed = 0
        for ((index, dir) in dirs.withIndex()) {
            val failure = try {
                if (migratePerson(dir, index)) migrated++
                null
            } catch (e: IOException) {
                e
            } catch (e: IllegalArgumentException) {
                e
            } catch (e: DateTimeParseException) {
                e
            } catch (e: SQLiteConstraintException) {
                e
            }
            if (failure != null) {
                failed++
                L.w("旧知识库第 " + (index + 1) + " 个目录迁移失败，原因类型为 " + failure.javaClass.simpleName)
            }
        }
        // 已迁人物靠稳定 ID 跳过。坏目录原样保留，下次启动可重试。
        if (failed == 0) settings.v15MigrationCompleted = true
        L.w("旧知识库迁移结果为成功 $migrated，失败 $failed")
        migrated
    }

    private suspend fun migratePerson(dir: File, index: Int): Boolean {
        val meta = json.decodeFromString<LegacyKbMeta>(File(dir, "kb.json").readUtf8())
        require(meta.name == dir.name) { "旧知识库元数据与目录不匹配" }
        val id = "legacy_" + dir.name
        if (db.personDao().getById(id) != null) {
            selectIfActive(meta, id)
            return false
        }

        val oldHer = File(dir, "understand/her.md").takeIf { it.isFile } ?: File(dir, "understand/you.md")
        val partner = LegacyProfile(oldHer.readUtf8())
        val self = LegacyProfile(File(dir, "understand/me.md").readUtf8())
        val warmth = LegacyWarmth(File(dir, "understand/warmth.md").readUtf8())
        val chats = parseLegacyChats(id, listOf(File(dir, "memory/raw_chat.md"), File(dir, "moment/recent.md")))
        val now = clock.epochMs()
        val person = toPerson(id, meta, partner, warmth, chats.distinctBy { it.roundId }.size, index, now)

        db.withTransaction {
            val canPin = meta.active && db.personDao().getAll().none { it.pinned }
            db.personDao().upsert(person.copy(pinned = canPin))
            if (chats.isNotEmpty()) db.chatDao().insertAll(chats)
            if (db.userProfileDao().getSelf() == null) {
                self.toUserEntity(now)?.let { db.userProfileDao().upsert(it) }
            }
        }
        selectIfActive(meta, id)
        return true
    }

    private fun selectIfActive(meta: LegacyKbMeta, id: String) {
        if (meta.active && settings.selectedPersonId == null) settings.selectedPersonId = id
    }

    private fun toPerson(
        id: String,
        meta: LegacyKbMeta,
        profile: LegacyProfile,
        warmth: LegacyWarmth,
        rounds: Int,
        index: Int,
        now: Long
    ): PersonEntity {
        val name = profile.name.orEmpty().ifBlank { meta.displayName.ifBlank { meta.name }.trim() }.take(20)
        val bio = listOfNotNull(profile.age?.let { "$it" + "岁" }, profile.city, profile.job).joinToString(" · ")
        return PersonEntity(
            id = id,
            name = name,
            bio = bio,
            tagsJson = "[]",
            phase = legacyPhase(warmth.fields["阶段标签"] ?: warmth.fields["阶段"] ?: meta.stage).wireValue,
            mbti = profile.fields["MBTI"],
            zodiac = profile.fields["星座"],
            // 旧向量有承诺和激情。原字段存入观察文本，新雷达等待新模型计算。
            scoresJson = null,
            paletteIndex = index % 6,
            avatarIndex = index % 12,
            photoPath = null,
            pinned = false,
            ageText = profile.age.orEmpty(),
            city = profile.city.orEmpty(),
            job = profile.job.orEmpty(),
            trait = profile.fields["核心特质"].orEmpty(),
            ratio = null,
            observationJson = profile.observation(warmth.fields["下一步动作建议"])?.let { json.encodeToString(it) },
            lifeJson = json.encodeToString(profile.life()),
            memoriesJson = json.encodeToString(warmth.memories()),
            recentJson = null,
            insightJson = warmth.insight()?.let { json.encodeToString(it) },
            trendJson = "[]",
            manuallyEditedFieldsJson = "[]",
            factsCursorRoundId = null,
            profileCursorRoundId = null,
            archivedRoundCount = rounds,
            updatedAtMillis = now
        )
    }

    private fun legacyPhase(raw: String): RelationPhase {
        val label = raw.substringBefore('；').substringBefore(';').trim()
        return RelationPhase.fromWireOrLegacy(label).takeUnless { it == RelationPhase.UNKNOWN }
            ?: RelationPhase.fromWireOrLegacy(label + "期")
    }

    private fun LegacyProfile.toUserEntity(now: Long): UserProfileEntity? {
        val groups = mapOf(
            "family:raised" to fields["家庭背景"]?.let(::listOf),
            "interests:life" to fields["兴趣库"]?.split(listSeparator),
            "values:bounds" to fields["雷区"]?.split(listSeparator),
            "tags:traits" to fields["核心特质"]?.split(listSeparator)
        ).mapNotNull { (key, values) ->
            values?.map(String::trim)?.filter(String::isNotEmpty)?.distinct()?.takeIf { it.isNotEmpty() }?.let { key to it }
        }.toMap()
        val choices = groups.entries.groupBy({ it.key.substringBefore(':') }) { it.key.substringAfter(':') to it.value }
            .mapValues { (_, rows) -> rows.toMap() }
        val notes = markdown.lineSequence().mapNotNull { line ->
            val field = fieldPattern.matchEntire(line.trim())
            when {
                line.trim().startsWith('#') -> null
                field == null -> meaningful(line.trim())
                field.groupValues[1].trim('*', ' ').replace('／', '/') in movedSelfKeys -> null
                meaningful(field.groupValues[2].trim()) != null -> line.trim().removePrefix("- ")
                else -> null
            }
        }.toList()
        val intro = (listOfNotNull(ageDescription?.let { "年龄：$it" }) + notes).joinToString("\n").trim()
        val hasContent = name != null || age != null || city != null || job != null ||
            intro.isNotEmpty() || choices.isNotEmpty() || fields["MBTI"] != null || fields["星座"] != null
        if (!hasContent) return null
        return UserProfileEntity(
            name = name.orEmpty(),
            ageText = age.orEmpty(),
            city = city.orEmpty(),
            job = job.orEmpty(),
            mbti = fields["MBTI"],
            zodiac = fields["星座"],
            intro = intro,
            photoPath = null,
            avatarIndex = 0,
            customOptionsJson = json.encodeToString(groups),
            choicesJson = json.encodeToString(choices),
            updatedAtMillis = now
        )
    }

    private class LegacyProfile(val markdown: String) {
        val fields = fieldsOf(markdown)
        private val basics = fields["称呼/年龄/职业/城市"]?.split(Regex("[/／|｜]"), limit = 4).orEmpty()
        val name = fields["称呼"] ?: fields["姓名"] ?: fields["昵称"] ?: meaningful(basics.getOrNull(0))
        private val rawAge = fields["年龄"] ?: meaningful(basics.getOrNull(1))
        val age = rawAge?.removeSuffix("岁")?.trim()?.toIntOrNull()?.takeIf { it in 1..120 }?.toString()
        val ageDescription = rawAge.takeIf { age == null }
        val job = fields["职业"] ?: meaningful(basics.getOrNull(2))
        val city = fields["城市"] ?: meaningful(basics.getOrNull(3))

        fun life(): List<LifeItem> {
            val categories = listOf("家庭背景", "兴趣库", "雷区").mapNotNull { key -> fields[key]?.let { key to it } }
            val entries = categories + listOfNotNull(ageDescription?.let { "年龄描述" to it })
            return entries.mapIndexed { index, (category, content) -> LifeItem("L" + (index + 1), category, content) }
        }

        fun observation(advice: String?): Observation? {
            val traits = listOf("依恋类型", "安抚方式", "她吃哪套", "她不吃哪套").mapNotNull { key ->
                fields[key]?.let { ObservationTrait(key, it) }
            }
            val description = fields["核心特质"].orEmpty()
            if (traits.isEmpty() && description.isBlank() && advice == null) return null
            return Observation("旧版画像", "性格画像", description, traits, advice.orEmpty())
        }
    }

    private class LegacyWarmth(private val markdown: String) {
        val fields = fieldsOf(markdown)

        fun insight(): RelationshipInsight? {
            val values = listOf("阶段标签", "阶段", "趋势", "下一步动作建议", "亲密度", "信任度", "承诺度", "激情", "安全感", "向量解读")
                .mapNotNull { key -> fields[key]?.let { "$key：$it" } }
            return values.takeIf { it.isNotEmpty() }?.let { RelationshipInsight("旧版关系状态", it.joinToString("\n")) }
        }

        fun memories(): List<MemoryItem> = markdown.lineSequence()
            .dropWhile { !it.trim().startsWith("## 关键事件") }
            .drop(1)
            .takeWhile { !it.trim().startsWith("## ") }
            .mapNotNull { numberedItem.matchEntire(it.trim())?.groupValues?.get(1) }
            .mapNotNull(::meaningful)
            .filterNot { it.startsWith("事件简短描述") }
            .mapIndexed { index, line ->
                val date = eventDate.find(line)?.value
                val title = line.substringBefore(" / ").take(100)
                MemoryItem("M" + (index + 1), date ?: "日期未记录", title, line, MemoryStatus.OCCURRED)
            }.toList()
    }

    private class LegacyMessage(val role: MessageRole, val text: StringBuilder, val round: Int, val time: LocalDateTime?)

    private fun parseLegacyChats(id: String, files: List<File>): List<ChatMessageEntity> {
        val messages = mutableListOf<LegacyMessage>()
        var round = 0
        for (file in files.filter(File::exists)) {
            var time: LocalDateTime? = null
            var previous: LegacyMessage? = null
            round++
            for (raw in file.readUtf8().lineSequence()) {
                val line = raw.trim()
                val dated = chatTimestamp.matchEntire(line)
                val body = if (dated == null) line else {
                    time = LocalDateTime.parse(dated.groupValues[1], timestampFormat)
                    round++
                    previous = null
                    dated.groupValues[2].trim()
                }
                val dialog = chatSpeaker.matchEntire(body)
                val final = finalReply.matchEntire(body)
                val role = when {
                    final != null || dialog?.groupValues?.get(1) in setOf("ME", "我") -> MessageRole.SELF
                    dialog != null -> MessageRole.OTHER
                    else -> null
                }
                if (role != null) {
                    val text = (final?.groupValues?.get(1) ?: checkNotNull(dialog).groupValues[2]).trim()
                    previous = LegacyMessage(role, StringBuilder(text), round, time).also { messages += it }
                } else if (body.startsWith('#') || body.startsWith("<!--") || body.startsWith("我的想法：") || body.startsWith("（用户偏好")) {
                    previous = null
                } else if (body.isNotEmpty()) {
                    previous?.text?.append('\n')?.append(body)
                }
            }
        }
        val zone = ZoneId.systemDefault()
        return messages.filter { it.text.isNotBlank() }.mapIndexed { index, msg ->
            ChatMessageEntity(
                id = id + "_legacy_$index",
                personId = id,
                roundId = id + "_round_" + msg.round,
                role = msg.role.name,
                text = msg.text.toString().trim(),
                epochMillis = (msg.time?.atZone(zone)?.toInstant()?.toEpochMilli() ?: 0L) + index,
                dayKey = msg.time?.toLocalDate()?.toString() ?: "日期未记录"
            )
        }
    }

    private fun File.readUtf8(): String =
        InputStreamReader(inputStream(), Charsets.UTF_8.newDecoder()).buffered().use { it.readText().removePrefix("\uFEFF") }

    private companion object {
        val fieldPattern = Regex("^(?:[-*]\\s+)?([^：:]+)[：:]\\s*(.*)$")
        val listSeparator = Regex("[、，,；;]")
        val numberedItem = Regex("^\\d+[.)、]\\s*(.+)$")
        val eventDate = Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b")
        val chatTimestamp = Regex("^(?:-\\s+)?\\[(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2})]\\s*(.*)$")
        val chatSpeaker = Regex("^(ME|HER|我|她)\\s*[:：]\\s*(.*)$")
        val finalReply = Regex("^我[（(]最终回复[:：].*?[）)]\\s*[:：]\\s*(.*)$")
        val timestampFormat = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT)
        val placeholder = Regex("^(?:待了解|待积累|待排查|待观察|待评估|待定|待补充|未知|未填写)(?:\\s*[（(].*|[;；].*|/100)?$")
        val movedSelfKeys = setOf("称呼/年龄/职业/城市", "姓名", "昵称", "称呼", "年龄", "城市", "职业", "家庭背景", "兴趣库", "雷区", "核心特质", "MBTI", "星座")

        fun meaningful(value: String?): String? = value?.trim()?.takeUnless { it.isBlank() || it == "..." || it == "…" || placeholder.matches(it) }

        fun fieldsOf(text: String): Map<String, String> = text.lineSequence().mapNotNull { line ->
            val match = fieldPattern.matchEntire(line.trim()) ?: return@mapNotNull null
            val key = match.groupValues[1].trim('*', ' ').replace('／', '/')
            val value = meaningful(match.groupValues[2]) ?: return@mapNotNull null
            key to value
        }.toMap()
    }
}
