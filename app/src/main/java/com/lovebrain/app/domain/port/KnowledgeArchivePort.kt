package com.lovebrain.app.domain.port

import com.lovebrain.app.model.CommitResult
import com.lovebrain.app.model.KnowledgeExportEnvelope
import com.lovebrain.app.model.PersonId

interface KnowledgeArchivePort {
    suspend fun exportTo(targetUri: String, personIds: List<PersonId>?)
    suspend fun preview(sourceUri: String): KnowledgeExportEnvelope
    suspend fun importFrom(sourceUri: String, preview: KnowledgeExportEnvelope): CommitResult
}
