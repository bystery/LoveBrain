package com.lovebrain.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.lovebrain.app.data.db.LoveBrainDatabase
import com.lovebrain.app.data.db.PersonEntity
import com.lovebrain.app.data.db.UserProfileEntity
import com.lovebrain.app.domain.port.Clock
import com.lovebrain.app.domain.port.SettingsStorePort
import com.lovebrain.app.model.LifeItem
import com.lovebrain.app.model.MemoryItem
import com.lovebrain.app.model.MemoryStatus
import com.lovebrain.app.model.Observation
import com.lovebrain.app.model.ObservationTrait
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.ProfileCategory
import com.lovebrain.app.model.RelationPhase
import com.lovebrain.app.model.RelationshipInsight
import com.lovebrain.app.util.L
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class LegacyV142Migrator(
    private val legacyKnowledgeRoot: File,
    private val db: LoveBrainDatabase,
    private val settings: SettingsStorePort,
    private val clock: Clock,
    private val personContext: SettingsPersonContextRepository,
    private val profileOptions: Map<ProfileCategory, Map<String, List<String>>>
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

    private data class Source(val directory: File, val index: Int, val meta: LegacyKbMeta)

    suspend fun migrateIfNeeded(): Int = lock.withLock {
        if (settings.v15MigrationV2Completed) return 0
        repairStoredData()
        val allowCreate = !settings.v15MigrationCompleted
        // V1 完成后缺失的 Room 人物可能已被用户删除，旧文件目录仍然存在。
        val existingIds = if (allowCreate) null else db.personDao().getAll().mapTo(mutableSetOf()) { it.id }
        val dirs = if (legacyKnowledgeRoot.exists()) {
            check(legacyKnowledgeRoot.isDirectory) { "旧知识库路径不是目录" }
            checkNotNull(legacyKnowledgeRoot.listFiles()) { "无法列出旧知识库目录" }
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .filter { existingIds == null || "legacy_${it.name}" in existingIds }
                .sortedBy { it.name }
        } else {
            emptyList()
        }
        val sources = dirs.mapIndexedNotNull { index, dir ->
            attempt(index) {
                val meta = json.decodeFromString<LegacyKbMeta>(File(dir, "kb.json").readUtf8())
                require(meta.name == dir.name) { "旧知识库元数据与目录不匹配" }
                Source(dir, index, meta)
            }
        }.sortedByDescending { it.meta.active }

        var migrated = 0
        var failed = dirs.size - sources.size
        for (source in sources) {
            when (attempt(source.index) { migratePerson(source, allowCreate) }) {
                true -> migrated++
                false -> Unit
                null -> failed++
            }
        }
        if (failed == 0) {
            // V2 独立检查。保留 V1 完成标记供已发布版本识别。
            settings.v15MigrationCompleted = true
            settings.v15MigrationV2Completed = true
        }
        L.w("旧知识库迁移结果为成功 $migrated，失败 $failed")
        migrated
    }

    private suspend fun <T> attempt(index: Int, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e !is IOException && e !is IllegalArgumentException &&
            e !is DateTimeParseException && e !is SQLiteConstraintException
        ) {
            throw e
        }
        // 原数据保留，失败目录将在下次启动重试。异常原文可能包含用户正文。
        L.w("旧知识库第 ${index + 1} 个目录迁移失败，原因类型为 ${e.javaClass.simpleName}")
        null
    }

    private suspend fun repairStoredData() = db.withTransaction {
        db.userProfileDao().getSelf()?.let { self ->
            val cleanIntro = cleanStoredIntro(self.intro)
            if (cleanIntro != self.intro) db.userProfileDao().upsert(self.copy(intro = cleanIntro))
        }
        for (person in db.personDao().getAll()) {
            val ratio = computeLocalRatio(db.chatDao().getForPerson(person.id))
            if (ratio != null && ratio != person.ratio) db.personDao().upsert(person.copy(ratio = ratio))
        }
    }

    private suspend fun migratePerson(source: Source, allowCreate: Boolean): Boolean {
        val (dir, _, meta) = source
        val id = "legacy_" + dir.name
        val history = chatFiles.mapNotNull { path ->
            File(dir, path).readIfPresent()?.let { parseLegacyChatRounds(it, path == "memory/raw_topic.md") }
        }
        val now = clock.epochMs()

        val changed = db.withTransaction {
            val stored = db.personDao().getById(id)
            if (stored == null && !allowCreate) return@withTransaction null
            val person = stored ?: createPerson(source, id, now)
            if (stored == null) db.personDao().upsert(person)

            val chats = db.chatDao().getInArchiveOrder(id)
            val previousLegacy = chats.filter { it.isLegacyChat() }
            val legacy = mergeLegacyChats(id, history, chats)
            val historyChanged = legacy != previousLegacy
            if (historyChanged) {
                // Persist logical positions in row order while keeping original IDs and timestamps.
                db.chatDao().deleteLegacyRows(id)
                db.chatDao().insertMigrationRows(legacy)
            }
            val merged = if (historyChanged) db.chatDao().getInArchiveOrder(id) else chats
            val rounds = merged.groupByArchiveRound()
            val nativeCursor = person.factsCursorRoundId?.takeIf { cursor ->
                rounds[cursor]?.any { !it.isLegacyChat() } == true
            }
            val historicalCursor = rounds.entries.lastOrNull { (_, rows) -> rows.any { it.isLegacyChat() } }?.key
            if (merged.isNotEmpty()) {
                val updated = person.copy(
                    ratio = computeLocalRatio(merged),
                    trendJson = json.encodeToString(computeLocalTrend(merged)),
                    archivedRoundCount = rounds.size,
                    factsCursorRoundId = nativeCursor ?: historicalCursor ?: person.factsCursorRoundId
                )
                if (updated != person) db.personDao().upsert(updated)
            }

            if (db.userProfileDao().getSelf() == null) {
                dir.readLegacyProfile("understand/me.md", "global/me.md")
                    ?.let { LegacyProfile(cleanLegacyProfile(it)).toUserEntity(now) }
                    ?.let { db.userProfileDao().upsert(it) }
            }
            stored == null || historyChanged
        } ?: return false

        if (meta.active) personContext.rememberLegacyIfUnset(PersonId(id))
        return changed
    }

    private suspend fun createPerson(source: Source, id: String, now: Long): PersonEntity {
        val (dir, index, meta) = source
        val partner = LegacyProfile(
            dir.readLegacyProfile("understand/her.md", "understand/you.md", "global/her.md").orEmpty()
        )
        val warmth = LegacyWarmth(dir.readLegacyProfile("understand/warmth.md", "global/status.md").orEmpty())
        val canPin = meta.active && db.personDao().getAll().none { it.pinned }
        return toPerson(id, meta, partner, warmth, index, now).copy(pinned = canPin)
    }

    private fun toPerson(
        id: String,
        meta: LegacyKbMeta,
        profile: LegacyProfile,
        warmth: LegacyWarmth,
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
            archivedRoundCount = 0,
            updatedAtMillis = now
        )
    }

    private fun legacyPhase(raw: String): RelationPhase {
        val label = raw.substringBefore('；').substringBefore(';').trim()
        return RelationPhase.fromWireOrLegacy(label).takeUnless { it == RelationPhase.UNKNOWN }
            ?: RelationPhase.fromWireOrLegacy(label + "期")
    }

    private fun LegacyProfile.toUserEntity(now: Long): UserProfileEntity? {
        val choices = mutableMapOf<String, Map<String, List<String>>>()
        val customOptions = mutableMapOf<String, List<String>>()
        val categories = listOf(
            Triple(ProfileCategory.FAMILY, "raised", fields["家庭背景"]?.let(::listOf)),
            Triple(ProfileCategory.INTERESTS, "life", fields["兴趣库"]?.split(listSeparator)),
            Triple(ProfileCategory.VALUES, "bounds", fields["雷区"]?.split(listSeparator)),
            Triple(ProfileCategory.TAGS, "traits", fields["核心特质"]?.split(listSeparator))
        )
        for ((category, defaultGroup, options) in categories) {
            val cleaned = options.orEmpty().mapNotNull(::meaningful).distinct()
            if (cleaned.isEmpty()) continue
            val builtIn = profileOptions.getValue(category)
            val selected = cleaned.groupBy { option ->
                if (option in builtIn.getValue(defaultGroup)) {
                    defaultGroup
                } else {
                    builtIn.entries.firstOrNull { (_, values) -> option in values }?.key ?: defaultGroup
                }
            }
            choices[category.wireKey] = selected
            for ((group, values) in selected) {
                val custom = values.filterNot { it in builtIn.getValue(group) }
                if (custom.isNotEmpty()) customOptions["${category.wireKey}:$group"] = custom
            }
        }
        val notes = markdown.lineSequence().mapNotNull { line ->
            val field = fieldPattern.matchEntire(line.trim())
            when {
                line.trim().startsWith('#') -> null
                field == null -> meaningful(line.trim())
                field.profileFieldKey() in movedSelfKeys -> null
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
            customOptionsJson = json.encodeToString(customOptions),
            choicesJson = json.encodeToString(choices),
            updatedAtMillis = now
        )
    }

    private class LegacyProfile(raw: String) {
        val markdown = stripComments(raw)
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

    private class LegacyWarmth(raw: String) {
        private val markdown = stripComments(raw)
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

    private fun File.readUtf8(): String =
        InputStreamReader(inputStream(), Charsets.UTF_8.newDecoder()).buffered().use { it.readText().removePrefix("\uFEFF") }

    private fun File.readIfPresent(): String? = if (exists()) readUtf8() else null

    private fun File.readLegacyProfile(vararg paths: String): String? =
        paths.firstNotNullOfOrNull { path -> File(this, path).readIfPresent()?.takeIf(String::isNotBlank) }

    private companion object {
        val chatFiles = listOf("memory/raw_topic.md", "memory/raw_chat.md", "moment/recent.md", "recent/chatlog.md")
        val fieldPattern = Regex("^(?:[-*]\\s+)?([^：:]+)[：:]\\s*(.*)$")
        val listSeparator = Regex("[、，,；;]")
        val numberedItem = Regex("^\\d+[.)、]\\s*(.+)$")
        val eventDate = Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b")
        val htmlComment = Regex("""<!--.*?(?:-->|\z)""", RegexOption.DOT_MATCHES_ALL)
        val closedHtmlComment = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)
        val updateMetadata = Regex("""^(?:#{1,6}\s+)?(?:[-*]\s+)?\**更新(规则|频率)\**\s*(?:[:：]\**.*)?$""")
        val placeholder = Regex("""^(?:待了解|待积累|待排查|待观察|待评估|待定|待补充|待填写|未知|未填写)(?:\s*[（(].*|[;；].*|/100)?$""")
        val historyPlaceholder = Regex("""\s*[;；]\s*过去曾(?:经是)?\s*(?:\.{2,}|…+)\s*$""")
        val movedSelfKeys = setOf("称呼/年龄/职业/城市", "姓名", "昵称", "称呼", "年龄", "城市", "职业", "家庭背景", "兴趣库", "雷区", "核心特质", "MBTI", "星座")
        val selfTemplateKeys = movedSelfKeys + setOf("依恋类型", "安抚方式")

        fun stripComments(value: String): String = htmlComment.replace(value, "")

        fun meaningful(value: String?): String? {
            val clean = value?.trim()?.replace(historyPlaceholder, "") ?: return null
            val unwrapped = clean.trim('*', ' ', '（', '）', '(', ')', '[', ']', '【', '】')
            return clean.takeUnless {
                unwrapped.isEmpty() || unwrapped.all { it in ".…-—" } ||
                    placeholder.matches(clean) || placeholder.matches(unwrapped)
            }
        }

        // 存量简介没有模板的章节边界，只删除可辨认的元数据和占位行。
        fun cleanStoredIntro(raw: String): String = filterProfileLines(raw, closedHtmlComment.replace(raw, "")) { line ->
            !updateMetadata.matches(line) && !isProfilePlaceholder(line)
        }

        fun cleanLegacyProfile(raw: String): String {
            var rulesSection = false
            return filterProfileLines(raw, stripComments(raw)) { line ->
                if (line.startsWith('#')) rulesSection = false
                val metadata = updateMetadata.matchEntire(line)
                if (metadata?.groupValues?.get(1) == "规则" && (line.startsWith('#') || ':' !in line && '：' !in line)) {
                    rulesSection = true
                }
                !rulesSection && metadata == null && !isProfilePlaceholder(line)
            }
        }

        fun filterProfileLines(raw: String, uncommented: String, keep: (String) -> Boolean): String {
            val lines = uncommented.lines()
            val cleaned = lines.filter { keep(it.trim()) }
            return if (uncommented == raw && cleaned.size == lines.size) raw else cleaned.joinToString("\n").trim()
        }

        fun isProfilePlaceholder(line: String): Boolean {
            if (line.isEmpty()) return false
            val field = fieldPattern.matchEntire(line)
            if (field == null) return meaningful(line.removePrefix("- ")) == null
            return field.profileFieldKey() in selfTemplateKeys && meaningful(field.groupValues[2]) == null
        }

        fun MatchResult.profileFieldKey(): String = groupValues[1].trim('*', ' ').replace('／', '/')

        fun fieldsOf(text: String): Map<String, String> = text.lineSequence().mapNotNull { line ->
            val match = fieldPattern.matchEntire(line.trim()) ?: return@mapNotNull null
            val value = meaningful(match.groupValues[2]) ?: return@mapNotNull null
            match.profileFieldKey() to value
        }.toMap()
    }
}
