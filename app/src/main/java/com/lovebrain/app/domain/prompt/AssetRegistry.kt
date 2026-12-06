package com.lovebrain.app.domain.prompt

import com.lovebrain.app.model.PromptTask
import com.lovebrain.app.model.ThemeId

/**
 * 全仓 assets 资产唯一注册表：5 套 Prompt + 5 份 JSON Schema + 66 张 Phase 7.8 图片。
 */
object AssetRegistry {

    val PROMPT_PATHS: List<String> = PromptTask.entries.map { it.promptPath }
    val SCHEMA_PATHS: List<String> = PromptTask.entries.map { it.schemaPath }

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

    const val APP_ICON_I09_PNG = "images/app-icon/I09-attraction-1024.png"

    /** 全部 66 张 Phase 7.8 图片资产 */
    val IMAGE_PATHS: List<String> =
        listOf(APP_ICON_I09_PNG) +
            MBTI_IMAGE_PATHS +
            ZODIAC_IMAGE_PATHS +
            ROLE_AVATAR_PATHS +
            THEME_IMAGE_PATHS

    /** 全仓必需资产（10 份 Prompt/Schema + 66 张图片 = 76 份） */
    val ALL_REQUIRED: List<String> = PROMPT_PATHS + SCHEMA_PATHS + IMAGE_PATHS

    fun roleAvatarPath(index: Int): String =
        ROLE_AVATAR_PATHS[index.coerceIn(0, ROLE_AVATAR_PATHS.lastIndex)]
}
