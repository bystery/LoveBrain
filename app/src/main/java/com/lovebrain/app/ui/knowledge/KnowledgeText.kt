package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 知识库字阶：与首页同一套原型设计（标题走衬线/Georgia，正文沿用 sans），尺寸逐项对齐 `HomeText`。
 * 不直接复用 `ui/home` 的那份：跨任务包 import 会制造 home ↔ knowledge 横向耦合，破坏写域隔离矩阵。
 */
object KnowledgeText {
    private val Serif = FontFamily.Serif

    val PageTitle = TextStyle(fontFamily = Serif, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    val Heading = TextStyle(fontFamily = Serif, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
    val CardTitle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    val StatNumber = TextStyle(fontFamily = Serif, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium)
    val Eyebrow = TextStyle(fontFamily = Serif, fontSize = 9.sp, lineHeight = 12.sp, letterSpacing = 1.4.sp)
    val SectionTitle = TextStyle(fontFamily = Serif, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val Body = TextStyle(fontSize = 12.sp, lineHeight = 17.sp)
    val Small = TextStyle(fontSize = 11.sp, lineHeight = 15.sp)
    val Caption = TextStyle(fontSize = 10.sp, lineHeight = 14.sp)
    val Tiny = TextStyle(fontSize = 9.sp, lineHeight = 12.sp)
    val HeroName = TextStyle(fontFamily = Serif, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)
}

/** 自动化锚点：结构判据靠 tag 而非文案，改一句文案不会把结构守卫弄红。 */
object KnowledgeTags {
    const val ROOT = "kb_root"
    const val LIST = "kb_list"
    const val HERO_CARD = "kb_hero_card"
    const val PERSON_CARD = "kb_person_card"
    const val EMPTY_STATE = "kb_empty_state"
    const val ADD_PERSON = "kb_add_person"
    /** 空态引导卡上的「添加第一个人物」：与顶栏钮是两个入口，tag 不能重名。 */
    const val EMPTY_ADD_PERSON = "kb_empty_add_person"
    const val OPEN_TRANSFER = "kb_open_transfer"
    const val SCRIM = "kb_scrim"
    const val SHEET = "kb_sheet"
    const val EDITOR_SHEET = "kb_editor_sheet"
    const val EDITOR_NAME = "kb_editor_name"
    const val EDITOR_SAVE = "kb_editor_save"
    const val EDITOR_ERROR = "kb_editor_error"
    const val DISCARD_CONFIRM = "kb_discard_confirm"
    const val CONTENT_EDITOR_SAVE = "kb_content_editor_save"
    const val CONTENT_EDITOR = "kb_content_editor"
    const val MANAGE_SHEET = "kb_manage_sheet"
    const val DELETE_CONFIRM = "kb_delete_confirm"
    const val TAB_RAIL = "kb_tab_rail"
    const val SUPPLEMENT_OPEN = "kb_supplement_open"
    const val DETAIL = "kb_detail"
    const val TAB_CHIP = "kb_tab_chip_"
    const val COVER = "kb_cover"
    const val RING = "kb_ring"
    const val RADAR = "kb_radar"
    const val TREND_FOCUS = "kb_trend_focus"
    const val TREND_CHART = "kb_trend_chart"
    const val TREND_RANGE = "kb_trend_range"
    const val TREND_EMPTY = "kb_trend_empty"
    const val CARD_EMPTY = "kb_card_empty"
    const val CARD_EDIT = "kb_card_edit"
    const val MBTI_BADGE = "kb_mbti_badge"
    const val ZODIAC_BADGE = "kb_zodiac_badge"
    const val ASSET_PICKER = "kb_asset_picker"
    const val ASSET_OPTION = "kb_asset_option_"
    const val CHAT_SEARCH = "kb_chat_search"
    const val CHAT_DAY_RAIL = "kb_chat_day_rail"
    const val CHAT_LIST = "kb_chat_list"
    const val CHAT_EMPTY = "kb_chat_empty"
    const val SUPPLEMENT_SHEET = "kb_supplement_sheet"
    const val SUPPLEMENT_SAVE = "kb_supplement_save"
    const val SUPPLEMENT_ERROR = "kb_supplement_error"
    const val SUPPLEMENT_KINDS = "kb_supplement_kinds"
    const val RECORD_TOGGLE = "kb_record_toggle"
    const val RECORD_UPLOAD = "kb_record_upload"
    const val RECORD_STATUS = "kb_record_status"
    const val AUDIO_BAR = "kb_audio_bar"
    const val TRANSFER_SHEET = "kb_transfer_sheet"
    const val TRANSFER_ERROR = "kb_transfer_error"
    const val IMPORT_PREVIEW = "kb_import_preview"
    const val CONFIRM_IMPORT = "kb_confirm_import"
    const val EXPORT_ALL = "kb_export_all"
    const val EXPORT_PERSON = "kb_export_person"
    const val IMPORT_ACTION = "kb_import_action"
    const val TOAST = "kb_toast"
}
