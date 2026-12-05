package com.lovebrain.app.model

import kotlinx.serialization.Serializable

/** 「我的」资料六大分组（对齐 Phase 7.8 profile-v3.schema.json） */
@Serializable
enum class ProfileCategory(val wireKey: String, val title: String) {
    INTERESTS("interests", "兴趣爱好"),
    FAMILY("family", "原生家庭"),
    EXPERIENCE("experience", "个人经历"),
    VALUES("values", "价值观与边界"),
    HABITS("habits", "生活习惯"),
    TAGS("tags", "个人标签")
}

@Serializable
data class UserProfile(
    val name: String = "",
    val ageText: String = "",
    val city: String = "",
    val job: String = "",
    val mbti: String? = null,
    val zodiac: String? = null,
    val intro: String = "",
    val photoPath: String? = null,
    val avatarIndex: Int = 0,
    val customOptions: Map<String, List<String>> = emptyMap(),
    val choices: Map<String, Map<String, List<String>>> = emptyMap()
) {
    val isEmpty: Boolean
        get() = name.isBlank() && ageText.isBlank() && city.isBlank() && job.isBlank() &&
            mbti.isNullOrBlank() && zodiac.isNullOrBlank() && intro.isBlank() && choices.isEmpty()

    /** 组装为 Prompt `<self_profile>` 静态摘要文本（空字段自动忽略） */
    fun toPromptSummary(): String {
        val parts = mutableListOf<String>()
        val basics = listOfNotNull(
            name.takeIf { it.isNotBlank() },
            ageText.takeIf { it.isNotBlank() }?.let { "${it}岁" },
            city.takeIf { it.isNotBlank() },
            job.takeIf { it.isNotBlank() },
            mbti?.takeIf { it.isNotBlank() },
            zodiac?.takeIf { it.isNotBlank() }
        )
        if (basics.isNotEmpty()) parts.add(basics.joinToString(" · "))
        if (intro.isNotBlank()) parts.add("简介：${intro.trim()}")
        ProfileCategory.entries.forEach { cat ->
            val selected = choices[cat.wireKey]
                ?.values
                ?.flatten()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty()
            if (selected.isNotEmpty()) {
                parts.add("${cat.title}：${selected.joinToString("、")}")
            }
        }
        return parts.joinToString("\n")
    }
}

data class ProfileDraft(
    val name: String = "",
    val ageText: String = "",
    val city: String = "",
    val job: String = "",
    val mbti: String? = null,
    val zodiac: String? = null,
    val intro: String = "",
    val photoPath: String? = null,
    val avatarIndex: Int = 0
)
