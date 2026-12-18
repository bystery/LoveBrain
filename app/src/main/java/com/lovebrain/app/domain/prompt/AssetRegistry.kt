package com.lovebrain.app.domain.prompt

import com.lovebrain.app.model.PromptTask
import com.lovebrain.app.model.ThemeId

/**
 * 全仓 assets 资产唯一注册表：7 份 Prompt + 5 份 JSON Schema + 65 张图片（共 77 份）。
 *
 * Prompt 路径由 [PromptTask.promptAssetPaths] 显式给出（REPLY 为 daily/flirt 两份，
 * 其余任务各一份），与 [PromptTask.promptPathFor] 的风格路由保持同一口径。
 */
object AssetRegistry {

    val PROMPT_PATHS: List<String> = PromptTask.entries.flatMap { it.promptAssetPaths }
    val SCHEMA_PATHS: List<String> = PromptTask.entries.filter { it.hasSchema }.map { it.schemaPath }

    val MBTI_TYPES: List<String> = listOf(
        "ENFJ", "ENFP", "ENTJ", "ENTP",
        "ESFJ", "ESFP", "ESTJ", "ESTP",
        "INFJ", "INFP", "INTJ", "INTP",
        "ISFJ", "ISFP", "ISTJ", "ISTP"
    )

    val ZODIAC_KEYS: List<String> = listOf(
        "aquarius", "aries", "cancer", "capricorn",
        "gemini", "leo", "libra", "pisces",
        "sagittarius", "scorpio", "taurus", "virgo"
    )

    val ROLE_AVATAR_PATHS: List<String> = (1..12).map { index ->
        "images/roles-${index.toString().padStart(2, '0')}.webp"
    }

    val MBTI_IMAGE_PATHS: List<String> = MBTI_TYPES.map { "images/mbti-$it.webp" }
    val ZODIAC_IMAGE_PATHS: List<String> = ZODIAC_KEYS.map { "images/zodiac-$it.webp" }

    val THEME_IMAGE_PATHS: List<String> = ThemeId.entries.flatMap { theme ->
        val w = theme.wireValue
        listOf(
            "images/themes-$w-room.webp",
            "images/themes-$w-chess.webp",
            "images/themes-$w-coffee.png",
            "images/themes-$w-flowers.png",
            "images/themes-$w-motif.png"
        )
    }

    /** 全部 65 张内置图片资产 */
    val IMAGE_PATHS: List<String> =
        MBTI_IMAGE_PATHS +
            ZODIAC_IMAGE_PATHS +
            ROLE_AVATAR_PATHS +
            THEME_IMAGE_PATHS

    /** 全仓必需资产（7 份 Prompt + 5 份 Schema + 65 张图片 = 77 份） */
    val ALL_REQUIRED: List<String> = PROMPT_PATHS + SCHEMA_PATHS + IMAGE_PATHS

    fun roleAvatarPath(index: Int): String =
        ROLE_AVATAR_PATHS[index.coerceIn(0, ROLE_AVATAR_PATHS.lastIndex)]
}
