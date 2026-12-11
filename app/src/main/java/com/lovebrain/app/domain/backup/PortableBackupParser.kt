package com.lovebrain.app.domain.backup

import com.lovebrain.app.model.KnowledgeExportEnvelope
import kotlinx.serialization.json.Json

/** 导入校验失败的原因，文案直接面向用户。 */
sealed class ImportRejection(val message: String) {
    data object TooLarge : ImportRejection("文件过大，请选择 64 MB 以内的备份。")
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

/**
 * 解析并校验一份便携备份的 JSON 文本。
 *
 * 只回答「这份文件能不能交给 [com.lovebrain.app.domain.port.KnowledgeRepository.importPortable]」：
 * 格式标识、版本、至少一条昵称非空的人物。逐行的长度截断与去重由仓库负责，避免双份校验规则漂移。
 * 解析失败返回 [ImportRejection.NotJson]，由调用方内联提示。
 */
object PortableBackupParser {

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): ImportParseResult {
        val envelope = try {
            json.decodeFromString<KnowledgeExportEnvelope>(text)
        } catch (e: kotlinx.serialization.SerializationException) {
            return ImportParseResult.Rejected(ImportRejection.NotJson)
        }
        if (envelope.format != PORTABLE_FORMAT || envelope.version != PORTABLE_VERSION) {
            return ImportParseResult.Rejected(ImportRejection.UnsupportedFormat)
        }
        val importable = envelope.records.isNotEmpty() && envelope.records.all { it.name.isNotBlank() } &&
            envelope.records.none { it.photoPath != null || it.supplements.isNotEmpty() }
        if (!importable) {
            return ImportParseResult.Rejected(ImportRejection.UnsupportedFormat)
        }
        return ImportParseResult.Ready(envelope)
    }
}
