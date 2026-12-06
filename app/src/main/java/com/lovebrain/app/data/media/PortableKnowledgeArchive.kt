package com.lovebrain.app.data.media

import android.content.ContentResolver
import android.net.Uri
import com.lovebrain.app.data.RoomKnowledgeRepository
import com.lovebrain.app.domain.backup.ImportParseResult
import com.lovebrain.app.domain.backup.PortableBackupParser
import com.lovebrain.app.domain.backup.IMPORT_MAX_BYTES
import com.lovebrain.app.domain.backup.readBounded
import com.lovebrain.app.domain.port.KnowledgeArchivePort
import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId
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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PortableKnowledgeArchive(
    private val resolver: ContentResolver,
    private val repository: RoomKnowledgeRepository,
    private val media: PrivateMediaStore
) : KnowledgeArchivePort {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun exportTo(targetUri: String, personIds: List<PersonId>?) = io {
        val manifest = repository.exportPreparedArchive(personIds)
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
                zip.putNextEntry(ZipEntry("media/$key"))
                media.openAttachment(key).use { budget.copy(it, zip, limitFor(key)) }
                zip.closeEntry()
            }
        }
    }

    override suspend fun preview(sourceUri: String): KnowledgeExportEnvelope = io {
        readSource(sourceUri, onLegacy = { readManifest(it, 1, MAX_ARCHIVE_BYTES) }, onArchive = ::archiveManifest)
    }

    override suspend fun importFrom(sourceUri: String, preview: KnowledgeExportEnvelope): CommitResult = io {
        val staged = linkedMapOf<String, String>()
        try {
            val context = currentCoroutineContext()
            val verified = readSource(
                sourceUri,
                onLegacy = { readManifest(it, 1, MAX_ARCHIVE_BYTES).verifiedAgainst(preview) },
                onArchive = { zip ->
                    val manifest = archiveManifest(zip).verifiedAgainst(preview)
                    val expected = manifest.attachmentKeys()
                    val manifestSize = json.encodeToString(manifest).toByteArray(Charsets.UTF_8).size
                    val budget = ArchiveBytes(MAX_ARCHIVE_BYTES - manifestSize) { context.ensureActive() }
                    while (true) {
                        context.ensureActive()
                        val entry = zip.nextEntry ?: break
                        val key = entry.name.removePrefix("media/")
                        if (entry.isDirectory || entry.name != "media/$key" || key !in expected || key in staged) {
                            throw IOException("备份包含未知或重复附件")
                        }
                        staged[key] = media.stageAttachment(key) {
                            budget.copy(zip, it, limitFor(key))
                        }
                        zip.closeEntry()
                    }
                    if (staged.keys != expected) throw IOException("备份缺少所需的头像或录音")
                    manifest.copy(records = manifest.records.map { record ->
                        record.copy(
                            photoPath = record.photoPath?.let(staged::getValue),
                            supplements = record.supplements.map { supplement ->
                                supplement.copy(audioPath = supplement.audioPath?.let(staged::getValue))
                            }
                        )
                    })
                }
            )
            if (verified.version == 1) repository.importPortable(verified)
            else repository.importPreparedArchive(verified)
        } finally {
            withContext(NonCancellable) {
                media.discardUnreferenced(staged.values)
            }
        }
    }

    private fun archiveManifest(zip: ZipInputStream): KnowledgeExportEnvelope {
        val entry = zip.nextEntry ?: throw IOException("备份缺少人物清单")
        if (entry.isDirectory || entry.name != MANIFEST) throw IOException("备份的第一项必须是人物清单")
        return readManifest(zip, 2, MAX_MANIFEST_BYTES.toLong()).also { zip.closeEntry() }
    }

    private fun readManifest(input: InputStream, version: Int, limit: Long): KnowledgeExportEnvelope {
        val text = readBounded(input, limit).toString(Charsets.UTF_8)
        if (version == 1) {
            return when (val parsed = PortableBackupParser.parse(text)) {
                is ImportParseResult.Ready -> parsed.envelope
                is ImportParseResult.Rejected -> throw IOException(parsed.reason.message)
            }
        }
        val manifest = try {
            json.decodeFromString<KnowledgeExportEnvelope>(text)
        } catch (e: SerializationException) {
            throw IOException("文件不是有效的知识库备份", e)
        }
        if (manifest.format != "persona-album-preview" || manifest.version != version ||
            manifest.records.isEmpty() || manifest.records.any { it.name.isBlank() }
        ) {
            throw IOException("备份格式或人物列表无效")
        }
        manifest.attachmentKeys()
        return manifest
    }

    private fun KnowledgeExportEnvelope.attachmentKeys(): Set<String> = buildSet {
        records.forEach { record ->
            record.photoPath?.let { key ->
                if (!PrivateMediaKey.isAvatar(key)) throw IOException("备份头像标识无效")
                add(key)
            }
            record.supplements.forEach supplementLoop@{ supplement ->
                val key = supplement.audioPath
                val mime = supplement.audioMime
                if (key == null && mime == null) return@supplementLoop
                if (key == null || !PrivateMediaKey.isAudio(key) ||
                    PrivateMediaFormat.audioExtension(mime) != key.substringAfterLast('.')
                ) {
                    throw IOException("备份录音标识或 MIME 无效")
                }
                add(key)
            }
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

    private class ArchiveBytes(private var remaining: Long, private val checkActive: () -> Unit) {
        fun copy(input: InputStream, output: OutputStream, limit: Long) {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var written = 0L
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) return
                written += count
                remaining -= count
                if (written > limit || remaining < 0) throw IOException("备份或附件大小超出限制")
                output.write(buffer, 0, count)
            }
        }
    }

    private companion object {
        const val MANIFEST = "manifest.json"
        const val MAX_ARCHIVE_BYTES = IMPORT_MAX_BYTES
        const val MAX_MANIFEST_BYTES = 16 * 1024 * 1024
        val ZIP_HEADER = byteArrayOf(0x50, 0x4b, 0x03, 0x04)

        fun limitFor(key: String) =
            if (PrivateMediaKey.isAvatar(key)) PrivateMediaFormat.AVATAR_LIMIT else PrivateMediaFormat.AUDIO_LIMIT
    }
}
