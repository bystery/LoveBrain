package com.lovebrain.app.data.media

import android.content.ContentResolver
import android.net.Uri
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.domain.backup.ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.ImportParseResult
import com.lovebrain.app.domain.backup.PortableBackupParser
import com.lovebrain.app.domain.backup.IMPORT_MAX_BYTES
import com.lovebrain.app.domain.backup.LEGACY_ARCHIVE_VERSION
import com.lovebrain.app.domain.backup.PORTABLE_FORMAT
import com.lovebrain.app.domain.backup.PORTABLE_VERSION
import com.lovebrain.app.domain.backup.readBounded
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PortableKnowledgeArchive(
    private val resolver: ContentResolver,
    private val repository: RoomKnowledgeRepository,
    private val media: PrivateMediaStore
) : KnowledgeArchivePort {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun exportTo(targetUri: String, personIds: List<PersonId>?) = io {
        val manifest = repository.exportPreparedArchive(personIds)
        if (manifest.records.isEmpty() && manifest.userProfile == null) throw IOException("没有可导出的资料")
        val attachments = manifest.attachmentKeys()
        val bytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_MANIFEST_BYTES) throw IOException("人物档案超出备份大小限制")
        val output = resolver.openOutputStream(Uri.parse(targetUri), "wt")
            ?: throw IOException("无法写入选定位置")
        val context = currentCoroutineContext()
        val budget = ArchiveBytes(MAX_ARCHIVE_BYTES - bytes.size) { context.ensureActive() }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(bytes)
            zip.closeEntry()
            attachments.forEach { key ->
                context.ensureActive()
                media.openAttachment(key)?.use { attachment ->
                    zip.putNextEntry(ZipEntry("media/$key"))
                    budget.copy(attachment, zip, PrivateMediaFormat.AVATAR_LIMIT)
                    zip.closeEntry()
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
                    val expected = manifest.attachmentKeys()
                    val entries = mutableSetOf<String>()
                    val budget = ArchiveBytes(MAX_ARCHIVE_BYTES - decoded.bytes) { context.ensureActive() }
                    while (true) {
                        context.ensureActive()
                        val entry = zip.nextEntry ?: break
                        val key = entry.name.removePrefix("media/")
                        if (entry.isDirectory || entry.name != "media/$key" || !entries.add(key)) {
                            throw IOException("备份包含未知或重复附件")
                        }
                        when (key) {
                            in expected -> staged[key] = media.stageAttachment(key) {
                                budget.copy(zip, it, PrivateMediaFormat.AVATAR_LIMIT)
                            }
                            in decoded.legacyAudioKeys -> budget.copy(zip, null, LEGACY_AUDIO_LIMIT)
                            else -> throw IOException("备份包含未知或重复附件")
                        }
                        zip.closeEntry()
                    }
                    manifest.copy(records = manifest.records.map { record ->
                        record.copy(photoPath = record.photoPath?.let(staged::get))
                    }, userProfile = manifest.userProfile?.let { self ->
                        self.copy(profile = self.profile.copy(photoPath = self.profile.photoPath?.let(staged::get)))
                    })
                }
            )
            if (verified.version == PORTABLE_VERSION) repository.importPortable(verified)
            else repository.importPreparedArchive(verified)
        } finally {
            withContext(NonCancellable) {
                media.discardUnreferenced(staged.values)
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
            val raw = json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            val version = raw["version"]?.jsonPrimitive?.intOrNull
            if (version != LEGACY_ARCHIVE_VERSION && version != ARCHIVE_VERSION) {
                throw IOException("备份格式或版本无效")
            }
            val normalized = if (version == LEGACY_ARCHIVE_VERSION) raw.withoutLegacyAudio(legacyAudioKeys) else raw
            json.decodeFromJsonElement<KnowledgeExportEnvelope>(normalized)
        } catch (e: IllegalArgumentException) {
            throw IOException("文件不是有效的知识库备份", e)
        }
        if (manifest.format != PORTABLE_FORMAT ||
            (manifest.records.isEmpty() && manifest.userProfile == null) ||
            manifest.records.any { it.name.isBlank() } ||
            (manifest.version == LEGACY_ARCHIVE_VERSION && manifest.userProfile != null)
        ) {
            throw IOException("备份格式或人物列表无效")
        }
        manifest.attachmentKeys()
        return ArchiveManifest(manifest, bytes.size, legacyAudioKeys)
    }

    private fun JsonObject.withoutLegacyAudio(keys: MutableSet<String>): JsonObject {
        val records = this["records"]?.jsonArray ?: return this
        val updated = records.map { item ->
            val record = item.jsonObject
            val supplements = record["supplements"]?.jsonArray ?: return@map record
            val normalized = supplements.map { value ->
                val supplement = value.jsonObject
                val key = supplement["audioPath"]?.jsonPrimitive?.contentOrNull
                if (key != null && LEGACY_AUDIO_KEY.matches(key)) keys += key
                val textOnly = supplement - setOf("audioPath", "audioMime")
                when (supplement["kind"]?.jsonPrimitive?.contentOrNull) {
                    "VOICE", "NOTE" -> JsonObject(textOnly + ("kind" to JsonPrimitive(SupplementKind.OTHER.name)))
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

    private fun KnowledgeExportEnvelope.attachmentKeys(): Set<String> {
        val keys = (records.mapNotNull { it.photoPath } + listOfNotNull(userProfile?.profile?.photoPath)).toSet()
        if (keys.any { !PrivateMediaKey.isAvatar(it) }) throw IOException("备份头像标识无效")
        return keys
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

    private companion object {
        const val MANIFEST = "manifest.json"
        const val MAX_ARCHIVE_BYTES = IMPORT_MAX_BYTES
        const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
        const val LEGACY_AUDIO_LIMIT = 2_900_000L
        val LEGACY_AUDIO_KEY = Regex("lb_audio_[A-Za-z0-9_-]{1,120}\\.[a-z0-9]{1,5}")
        val ZIP_HEADER = byteArrayOf(0x50, 0x4b, 0x03, 0x04)
    }
}
