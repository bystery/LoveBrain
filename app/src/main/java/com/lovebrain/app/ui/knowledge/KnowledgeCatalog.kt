package com.lovebrain.app.ui.knowledge

import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.feature.knowledge.CatalogKind

/** 一张图鉴展牌的展示数据：[value] 是落盘值。 */
data class CatalogEntry(
    val value: String,
    val title: String,
    val note: String,
    val group: String,
    val assetPath: String
)

/**
 * MBTI 的中文名与四大分组，**按类型显式映射**。
 *
 * Why 不按下标与 [AssetRegistry.MBTI_TYPES] 对齐：注册表是字母序分组排列（ENFJ 开头），
 * 而这份名单若按认知习惯（INTJ 开头）书写，16 个中文名会整体错位——INTJ 会显示成「总经理」。
 * 显式映射没有对齐风险，新增类型也只需加一行。
 */
private val MBTI_INFO: Map<String, Pair<String, String>> = mapOf(
    "INTJ" to ("建筑师" to "分析家"), "INTP" to ("逻辑学家" to "分析家"),
    "ENTJ" to ("指挥官" to "分析家"), "ENTP" to ("辩论家" to "分析家"),
    "INFJ" to ("提倡者" to "外交家"), "INFP" to ("调停者" to "外交家"),
    "ENFJ" to ("主人公" to "外交家"), "ENFP" to ("竞选者" to "外交家"),
    "ISTJ" to ("物流师" to "守护者"), "ISFJ" to ("守卫者" to "守护者"),
    "ESTJ" to ("总经理" to "守护者"), "ESFJ" to ("执政官" to "守护者"),
    "ISTP" to ("鉴赏家" to "探险家"), "ISFP" to ("探险家" to "探险家"),
    "ESTP" to ("企业家" to "探险家"), "ESFP" to ("表演家" to "探险家")
)

/**
 * 12 星座，按黄道顺序（白羊→双鱼）声明：中文名与资产 key **成对写死**。
 *
 * Why 必须成对：[AssetRegistry.ZODIAC_KEYS] 是字母序，落盘值是中文名，
 * 两个列表的下标天生对不齐——按下标去配会把「白羊座」配上「水瓶座」的图。
 */
private val ZODIAC_PAIRS = listOf(
    "白羊座" to "aries",
    "金牛座" to "taurus",
    "双子座" to "gemini",
    "巨蟹座" to "cancer",
    "狮子座" to "leo",
    "处女座" to "virgo",
    "天秤座" to "libra",
    "天蝎座" to "scorpio",
    "射手座" to "sagittarius",
    "摩羯座" to "capricorn",
    "水瓶座" to "aquarius",
    "双鱼座" to "pisces"
)

/** 与 [ZODIAC_PAIRS] 同序的星座元素。 */
private val ZODIAC_ELEMENTS = listOf(
    "火象星座", "土象星座", "风象星座", "水象星座",
    "火象星座", "土象星座", "风象星座", "水象星座",
    "火象星座", "土象星座", "风象星座", "水象星座"
)

/** 知识库图鉴的唯一数据源：编辑抽屉下拉、详情展牌、图鉴选择器都从这里取，不在各处再抄一遍名称。 */
object KnowledgeCatalog {

    val mbti: List<CatalogEntry> = AssetRegistry.MBTI_TYPES.mapIndexed { index, type ->
        val (title, group) = MBTI_INFO.getValue(type)
        CatalogEntry(
            value = type,
            title = title,
            note = "$group · ${type.take(2)}",
            group = group,
            assetPath = AssetRegistry.MBTI_IMAGE_PATHS[index]
        )
    }

    val zodiac: List<CatalogEntry> = ZODIAC_PAIRS.mapIndexed { index, (name, key) ->
        CatalogEntry(
            value = name,
            title = name,
            note = ZODIAC_ELEMENTS[index],
            group = ZODIAC_ELEMENTS[index],
            // 路径只从注册表取：资产命名的唯一真源是 AssetRegistry，这里只负责「中文名 → key」的对照
            assetPath = AssetRegistry.ZODIAC_IMAGE_PATHS[AssetRegistry.ZODIAC_KEYS.indexOf(key)]
        )
    }

    fun entries(kind: CatalogKind): List<CatalogEntry> = when (kind) {
        CatalogKind.MBTI -> mbti
        CatalogKind.ZODIAC -> zodiac
    }

    fun find(kind: CatalogKind, value: String?): CatalogEntry? =
        if (value == null) null else entries(kind).firstOrNull { it.value == value }
}
