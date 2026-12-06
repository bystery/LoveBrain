package com.lovebrain.app.ui.knowledge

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

/** 便携备份的单文件上限（与原型 `parseBackup` 一致）。 */
const val IMPORT_MAX_BYTES: Long = 64L * 1024 * 1024

/** 原型与仓库共用的便携格式标识。 */
const val PORTABLE_FORMAT: String = "persona-album-preview"
const val PORTABLE_VERSION: Int = 1

/**
 * 解析并校验一份便携备份的 JSON 文本。
 *
 * 只回答「这份文件能不能交给 [com.lovebrain.app.domain.port.KnowledgeRepository.importPortable]」：
 * 格式标识、版本、至少一条昵称非空的人物。逐行的长度截断与去重属于仓库的职责，这里不重复一遍，
 * 否则同一套规则会长出两份彼此漂移的实现。
 *
 * 刻意不吞异常以外的任何东西：解析失败就是 [ImportRejection.NotJson]，交给调用方内联显示。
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
        val importable = envelope.records.any { it.name.isNotBlank() }
        if (!importable) {
            return ImportParseResult.Rejected(ImportRejection.UnsupportedFormat)
        }
        return ImportParseResult.Ready(envelope)
    }
}

/** 便携备份的导出文件名（原型：`persona-album-{all|person}-YYYY-MM-DD.json`）。 */
fun exportFileName(scope: ExportScope, today: String): String = "persona-album-${scope.wire}-$today.json"

enum class ExportScope(val wire: String) { ALL("all"), PERSON("person") }
