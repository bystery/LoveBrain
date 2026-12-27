package com.lovebrain.app.data.media

import android.content.ContentResolver
import android.net.Uri
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.domain.backup.ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.IMPORT_MAX_BYTES
import com.lovebrain.app.domain.backup.ImportParseResult
import com.lovebrain.app.domain.backup.LEGACY_ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.PORTABLE_VERSION
import com.lovebrain.app.domain.backup.PortableBackupParser
import com.lovebrain.app.domain.backup.archiveAttachmentKeys
import com.lovebrain.app.domain.backup.limitFor
import com.lovebrain.app.domain.backup.readBounded
import com.lovebrain.app.domain.backup.remapArchiveMedia
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.SupplementKind
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

class PortableKnowledgeArchive(
    private val resolver: ContentResolver,
    private val repository: RoomKnowledgeRepository,
    private val media: PrivateMediaStore
) : KnowledgeArchivePort {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun exportTo(targetUri: String, personIds: List<PersonId>?) = io {
        val manifest = repository.exportPreparedArchive(personIds)
        if (manifest.records.isEmpty() && manifest.userProfile == null) throw IOException("没有可导出的资料")
        val attachments = manifest.archiveAttachmentKeys()
        val bytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_MANIFEST_BYTES) throw IOException("人物档案超出备份大小限制")
        val output = resolver.openOutputStream(Uri.parse(targetUri), "wt")
            ?: throw IOException("无法写入选定位置")
        val context = currentCoroutineContext()
        output.use { raw ->
            val budget = ArchiveBytes(MAX_ARCHIVE_BYTES - bytes.size) { context.ensureActive() }
            ZipOutputStream(raw.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(bytes)
                zip.closeEntry()
                attachments.forEach { key ->
                    context.ensureActive()
                    val attachment = media.openAttachment(key)
                    if (attachment == null) {
                        if (PrivateMediaKey.isChatMedia(key)) throw IOException("聊天图片附件缺失，无法完成备份")
                        return@forEach
                    }
                    attachment.use { input ->
                        zip.putNextEntry(ZipEntry("media/$key"))
                        budget.copy(input, zip, PrivateMediaFormat.limitFor(key))
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    override suspend fun preview(sourceUri: String): KnowledgeExportEnvelope = io {
        readSource(sourceUri, onLegacy = ::legacyManifest, onArchive = { archiveManifest(it).envelope })
    }

    override suspend fun importFrom(sourceUri: String, preview: KnowledgeExportEnvelope): CommitResult = io {
        val staged = linkedMapOf<String, String>()
        try {
            val context = currentCoroutineContext()
            val verified = readSource(
                sourceUri,
                onLegacy = { legacyManifest(it).verifiedAgainst(preview) },
                onArchive = { zip ->
                    val decoded = archiveManifest(zip)
                    val manifest = decoded.envelope.verifiedAgainst(preview)
                    zip.stageArchiveMedia(
                        expected = manifest.archiveAttachmentKeys(),
                        legacyAudioKeys = decoded.legacyAudioKeys,
                        remainingBytes = MAX_ARCHIVE_BYTES - decoded.bytes,
                        staged = staged,
                        ensureActive = { context.ensureActive() },
                        stage = { key, persist -> media.stageAttachment(key, persist) }
                    )
                    manifest.remapArchiveMedia(staged)
                }
            )
            if (verified.version == PORTABLE_VERSION) repository.importPortable(verified)
            else repository.importPreparedArchive(verified)
        } finally {
            if (staged.isNotEmpty()) {
                withContext(Dispatchers.IO + NonCancellable) {
                    media.discardUnreferenced(staged.values)
                }
            }
        }
    }

    private data class ArchiveManifest(
        val envelope: KnowledgeExportEnvelope,
        val bytes: Int,
        val legacyAudioKeys: Set<String>
    )

    private fun archiveManifest(zip: ZipInputStream): ArchiveManifest {
        val entry = zip.nextEntry ?: throw IOException("备份缺少人物清单")
        if (entry.isDirectory || entry.name != MANIFEST) throw IOException("备份的第一项必须是人物清单")
        val bytes = readBounded(zip, MAX_MANIFEST_BYTES.toLong())
        zip.closeEntry()
        val legacyAudioKeys = mutableSetOf<String>()
        val manifest = try {
            val root = json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
                ?: throw IOException("文件不是有效的知识库备份")
            val version = (root["version"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.intOrNull
            if (version != LEGACY_ARCHIVE_VERSION && version != ARCHIVE_VERSION) {
                throw IOException("备份格式或版本无效")
            }
            val normalized = if (version == LEGACY_ARCHIVE_VERSION) root.withoutLegacyAudio(legacyAudioKeys) else root
            PortableBackupParser.parseArchiveManifest(normalized.toString())
        } catch (e: IllegalArgumentException) {
            throw IOException("文件不是有效的知识库备份", e)
        }
        return ArchiveManifest(manifest, bytes.size, legacyAudioKeys)
    }

    private fun JsonObject.withoutLegacyAudio(keys: MutableSet<String>): JsonObject {
        val records = this["records"] as? JsonArray ?: return this
        val updated = records.map { item ->
            val record = item as? JsonObject ?: return@map item
            val supplements = record["supplements"] as? JsonArray ?: return@map record
            val normalized = supplements.map { value ->
                val supplement = value as? JsonObject ?: return@map value
                val key = (supplement["audioPath"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
                if (key != null && LEGACY_AUDIO_KEY.matches(key)) keys += key
                val textOnly = supplement - setOf("audioPath", "audioMime")
                val rawKind = (supplement["kind"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull
                val mappedKind = rawKind?.let { LEGACY_AUDIO_KIND_MAP[it] ?: it }
                when (mappedKind) {
                    SupplementKind.MEET.name,
                    SupplementKind.CALL.name,
                    SupplementKind.GIFT.name,
                    SupplementKind.OTHER.name -> JsonObject(textOnly + ("kind" to JsonPrimitive(mappedKind)))
                    else -> JsonObject(textOnly)
                }
            }
            JsonObject(record + ("supplements" to JsonArray(normalized)))
        }
        return JsonObject(this + ("records" to JsonArray(updated)))
    }

    private fun legacyManifest(input: InputStream): KnowledgeExportEnvelope {
        val text = readBounded(input, MAX_ARCHIVE_BYTES).toString(Charsets.UTF_8)
        return when (val parsed = PortableBackupParser.parse(text)) {
            is ImportParseResult.Ready -> parsed.envelope
            is ImportParseResult.Rejected -> throw IOException(parsed.reason.message)
        }
    }

    private fun KnowledgeExportEnvelope.verifiedAgainst(expected: KnowledgeExportEnvelope): KnowledgeExportEnvelope {
        if (this != expected) throw IOException("备份在预览后已变化，请重新选择")
        return this
    }

    private fun <T> readSource(
        uri: String,
        onLegacy: (InputStream) -> T,
        onArchive: (ZipInputStream) -> T
    ): T {
        val source = resolver.openInputStream(Uri.parse(uri)) ?: throw IOException("无法读取选定的备份")
        return PushbackInputStream(source.buffered(), 4).use { input ->
            val header = input.readBytesPrefix()
            input.unread(header)
            if (header.contentEquals(ZIP_HEADER)) ZipInputStream(input).use(onArchive)
            else onLegacy(input)
        }
    }

    private fun InputStream.readBytesPrefix(): ByteArray {
        val prefix = ByteArray(4)
        var offset = 0
        while (offset < prefix.size) {
            val count = read(prefix, offset, prefix.size - offset)
            if (count < 0) break
            offset += count
        }
        return prefix.copyOf(offset)
    }

    private suspend fun <T> io(action: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw IOException("没有权限访问选定的备份文件", e)
        }
    }

    private companion object {
        const val MANIFEST = "manifest.json"
        const val MAX_ARCHIVE_BYTES = IMPORT_MAX_BYTES
        const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
        val LEGACY_AUDIO_KEY = Regex("lb_audio_[A-Za-z0-9_-]{1,120}\\.[a-z0-9]{1,5}")
        val ZIP_HEADER = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
        val LEGACY_AUDIO_KIND_MAP = mapOf(
            "VOICE" to SupplementKind.OTHER.name,
            "NOTE" to SupplementKind.OTHER.name,
            SupplementKind.MEET.wireValue to SupplementKind.MEET.name,
            SupplementKind.CALL.wireValue to SupplementKind.CALL.name,
            SupplementKind.GIFT.wireValue to SupplementKind.GIFT.name,
            SupplementKind.OTHER.wireValue to SupplementKind.OTHER.name,
            SupplementKind.MEET.label to SupplementKind.MEET.name,
            SupplementKind.CALL.label to SupplementKind.CALL.name,
            SupplementKind.GIFT.label to SupplementKind.GIFT.name,
            SupplementKind.OTHER.label to SupplementKind.OTHER.name
        )
    }
}

/**
 * 逐个读取 manifest 之后的附件条目，按类别限流后交给 [stage] 落盘，写入 [staged]（原 key → 落盘后的新 key）。
 * 目录、非 `media/` 前缀、重复或未声明的条目一律拒收；整包受 [remainingBytes] 字节预算约束。
 * 调用方负责在任一步失败后用 [staged] 回滚已落盘的附件。
 */
internal fun ZipInputStream.stageArchiveMedia(
    expected: Set<String>,
    legacyAudioKeys: Set<String>,
    remainingBytes: Long,
    staged: MutableMap<String, String>,
    ensureActive: () -> Unit,
    stage: (key: String, persist: (OutputStream) -> Unit) -> String
) {
    val entries = mutableSetOf<String>()
    val budget = ArchiveBytes(remainingBytes, ensureActive)
    while (true) {
        ensureActive()
        val entry = nextEntry ?: break
        val key = entry.name.removePrefix("media/")
        if (entry.isDirectory || entry.name != "media/$key" || !entries.add(key)) {
            throw IOException("备份包含未知或重复附件")
        }
        when {
            key in expected -> staged[key] = stage(key) { budget.copy(this, it, PrivateMediaFormat.limitFor(key)) }
            key in legacyAudioKeys -> budget.copy(this, null, LEGACY_AUDIO_LIMIT)
            else -> throw IOException("备份包含未知或重复附件")
        }
        closeEntry()
    }
}

private const val LEGACY_AUDIO_LIMIT = 2_900_000L

private class ArchiveBytes(private var remaining: Long, private val checkActive: () -> Unit) {
    fun copy(input: InputStream, output: OutputStream?, limit: Long) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var written = 0L
        while (true) {
            checkActive()
            val count = input.read(buffer)
            if (count < 0) return
            written += count
            remaining -= count
            if (written > limit || remaining < 0) throw IOException("备份或附件大小超出限制")
            output?.write(buffer, 0, count)
        }
    }
}
