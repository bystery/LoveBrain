package com.lovebrain.app.domain.backup

import com.lovebrain.app.domain.port.PrivateMediaFormat
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.model.ExportedPersonRecord
import com.lovebrain.app.model.KnowledgeExportEnvelope
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** 导入校验失败的原因，文案直接面向用户。 */
sealed class ImportRejection(val message: String) {
    data object NotJson : ImportRejection("文件不是有效的 JSON 备份。")
    data object UnsupportedFormat : ImportRejection("不支持此备份格式，或文件没有可导入的人物。")
}

sealed interface ImportParseResult {
    data class Ready(val envelope: KnowledgeExportEnvelope) : ImportParseResult
    data class Rejected(val reason: ImportRejection) : ImportParseResult
}

/** 便携备份的单文件上限。 */
const val IMPORT_MAX_BYTES: Long = 64L * 1024 * 1024

/** 便携备份格式标识与版本。 */
const val PORTABLE_FORMAT: String = "persona-album-preview"
const val PORTABLE_VERSION: Int = 1
const val LEGACY_ARCHIVE_VERSION: Int = 2
const val ARCHIVE_VERSION: Int = 3

/** 聊天图片摘要的存储与备份校验上限（字符数），与 Room 层 `RoomKnowledgeRepository.CHAT_MEDIA_SUMMARY_LIMIT` 同口径。 */
const val CHAT_MEDIA_SUMMARY_LIMIT: Int = 2000

/**
 * 解析并校验便携备份与完整归档的 JSON 文本。
 *
 * - [parse]：校验单文件便携备份（version = 1），只回答「这份文件能不能交给
 *   [com.lovebrain.app.domain.port.KnowledgeRepository.importPortable]」：
 *   格式标识、版本、至少一条昵称非空的人物，且每个人物都不含附件与新版归档字段
 *   （见 [isPortableRecordWithoutNewFields]）。
 * - [parseArchiveManifest]：解析 ZIP 归档首项 `manifest.json`（version = 2/3），
 *   校验格式、版本、人物列表非空及全部头像/聊天图片附件键合法性。
 * - [archiveAttachmentKeys]：收集完整归档清单引用的全部媒体附件键（人物头像、个人头像、聊天图片）。
 * - [remapArchiveMedia]：将暂存后的新附件键回填到头像与 [com.lovebrain.app.model.ChatRecord.mediaKey]。
 */
object PortableBackupParser {

    private val json = Json { ignoreUnknownKeys = true }
    private val archiveJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun parse(text: String): ImportParseResult {
        val envelope = try {
            json.decodeFromString<KnowledgeExportEnvelope>(text)
        } catch (e: SerializationException) {
            return ImportParseResult.Rejected(ImportRejection.NotJson)
        }
        if (envelope.format != PORTABLE_FORMAT || envelope.version != PORTABLE_VERSION) {
            return ImportParseResult.Rejected(ImportRejection.UnsupportedFormat)
        }
        val importable = envelope.records.isNotEmpty() && envelope.records.all {
            it.name.isNotBlank() && it.isPortableRecordWithoutNewFields()
        }
        if (!importable) {
            return ImportParseResult.Rejected(ImportRejection.UnsupportedFormat)
        }
        return ImportParseResult.Ready(envelope)
    }

    /**
     * 解析 ZIP 归档中的 `manifest.json`（兼容旧版无聊天图片 v2 与新版含 `lb_chat_*` v3），
     * 同时校验全部附件键与聊天图片摘要长度上限（2000 字）。校验失败时抛出 [IOException]。
     */
    fun parseArchiveManifest(manifestJson: String): KnowledgeExportEnvelope {
        val manifest = try {
            archiveJson.decodeFromString<KnowledgeExportEnvelope>(manifestJson)
        } catch (e: SerializationException) {
            throw IOException("文件不是有效的知识库备份", e)
        }
        if (manifest.format != PORTABLE_FORMAT ||
            (manifest.version != LEGACY_ARCHIVE_VERSION && manifest.version != ARCHIVE_VERSION) ||
            (manifest.records.isEmpty() && manifest.userProfile == null) ||
            manifest.records.any { it.name.isBlank() } ||
            (manifest.version == LEGACY_ARCHIVE_VERSION && manifest.userProfile != null)
        ) {
            throw IOException("备份格式或人物列表无效")
        }
        manifest.archiveAttachmentKeys()
        return manifest
    }
}

/**
 * 便携备份（version = 1）人物是否不含本地附件与新版归档字段。
 *
 * [parse] 在解析阶段就用它拒收，避免放行一个到 `importPortable` 才因
 * 「旧版备份不支持附件 / 包含新版字段」抛错的文件——两处的判定条件必须保持一致。
 */
fun ExportedPersonRecord.isPortableRecordWithoutNewFields(): Boolean =
    photoPath == null && supplements.isEmpty() && chatMessages.isEmpty() &&
        archivedRoundCount == 0 && manuallyEditedFields.isEmpty() &&
        memoryItems == null && lifeItems == null && observationPatch == null &&
        factsCursorRoundId == null && profileCursorRoundId == null && updatedAtMillis == null

/**
 * 收集并校验归档清单引用的全部本地媒体附件键（人物头像、个人头像与聊天图片 `lb_chat_*`）
 * 及聊天图片摘要长度上限（[CHAT_MEDIA_SUMMARY_LIMIT]）。
 * 任意附件键或摘要不合法时立即抛出 [IOException]。
 */
fun KnowledgeExportEnvelope.archiveAttachmentKeys(): Set<String> {
    val hasOversizeSummary = records.any { record ->
        record.chatMessages.any { (it.mediaSummary?.length ?: 0) > CHAT_MEDIA_SUMMARY_LIMIT }
    }
    if (hasOversizeSummary) {
        throw IOException("备份聊天图片摘要过长")
    }
    val chatKeys = if (version == ARCHIVE_VERSION) {
        buildSet {
            records.forEach { record ->
                record.chatMessages.forEach { it.mediaKey?.let(::add) }
            }
        }
    } else {
        // v2 归档不支持聊天图片；出现 mediaKey 时明确报「不支持」，不得混进头像键误报「头像标识无效」
        if (records.any { record -> record.chatMessages.any { it.mediaKey != null } }) {
            throw IOException("备份不支持聊天图片")
        }
        emptySet()
    }
    val avatarKeys = buildSet {
        records.forEach { record -> record.photoPath?.let(::add) }
        userProfile?.profile?.photoPath?.let(::add)
    }
    if (avatarKeys.any { !PrivateMediaKey.isAvatar(it) }) {
        throw IOException("备份头像标识无效")
    }
    if (chatKeys.any { !PrivateMediaKey.isChatMedia(it) }) {
        throw IOException("备份聊天图片标识无效")
    }
    return avatarKeys + chatKeys
}

/**
 * 将暂存后的新附件键回填到人物头像、个人头像与 [com.lovebrain.app.model.ChatRecord.mediaKey]。
 * 头像维持缺失回退默认头像的兼容行为；聊天图片严格要求 ZIP 中存在对应条目。
 */
fun KnowledgeExportEnvelope.remapArchiveMedia(stagedMedia: Map<String, String>): KnowledgeExportEnvelope {
    val missingChatMedia = records.any { record ->
        record.chatMessages.any { it.mediaKey != null && it.mediaKey !in stagedMedia }
    }
    if (missingChatMedia) {
        throw IOException("备份缺少引用的聊天图片附件")
    }
    return copy(
        records = records.map { record ->
            record.copy(
                photoPath = record.photoPath?.let(stagedMedia::get),
                chatMessages = record.chatMessages.map { message ->
                    val key = message.mediaKey ?: return@map message
                    message.copy(mediaKey = stagedMedia.getValue(key))
                }
            )
        },
        userProfile = userProfile?.let { self ->
            self.copy(profile = self.profile.copy(photoPath = self.profile.photoPath?.let(stagedMedia::get)))
        }
    )
}

/** 按附件类别返回单文件字节上限：聊天图片 4 MB，头像 8 MB。 */
fun PrivateMediaFormat.limitFor(key: String): Long = when {
    PrivateMediaKey.isChatMedia(key) -> CHAT_IMAGE_LIMIT
    PrivateMediaKey.isAvatar(key) -> AVATAR_LIMIT
    else -> throw IOException("不支持的媒体附件类型")
}
