package com.lovebrain.app.domain.usecase

import com.lovebrain.app.model.KnowledgeSnapshot
import com.lovebrain.app.model.PersonId
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ProviderSnapshot
import com.lovebrain.app.model.RoundContext
import com.lovebrain.app.model.SelectedModel

/** 跨模块上下文解析纯规则（对齐 Phase6BusinessContracts.kt） */
object ResolveContext {
    /** 优先级：有效最近选择 -> 有效特别关注 -> 首个人物 -> null */
    fun person(knowledge: KnowledgeSnapshot, recent: PersonId?): PersonSummary? =
        knowledge.people.firstOrNull { it.id == recent }
            ?: knowledge.people.firstOrNull { it.id == knowledge.pinnedId }
            ?: knowledge.people.firstOrNull()

    fun model(snapshot: ProviderSnapshot): SelectedModel? {
        val provider = snapshot.providers.firstOrNull { it.id == snapshot.activeId } ?: return null
        val model = provider.models.firstOrNull { it.id == provider.activeModelId } ?: return null
        val credential = provider.credentialRef ?: return null
        if (provider.endpoint.isBlank() || model.name.isBlank()) return null
        return SelectedModel(
            providerId = provider.id,
            modelId = model.id,
            modelName = model.name,
            credentialRef = credential,
            endpoint = provider.endpoint,
            thinkingMode = if (model.thinking) 1 else 0,
            timeoutSeconds = provider.timeoutSeconds
        )
    }

    /** 换人物后禁止向旧轮次追加消息/生成 */
    fun roundCanAccept(round: RoundContext?, current: PersonId?): Boolean =
        current != null && (round == null || round.personId == current)
}
