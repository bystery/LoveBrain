package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.text.TextStyle

/**
 * 知识库字阶的唯一入口：每个样式都是 [KnowledgeSpec] 里逐值转录的原型规格，这里只负责按**用途**命名。
 *
 * Why 再包一层而不让各处直接写 `KnowledgeSpec.X`：规格表按「属于哪个原型选择器」命名（`CARD_BIO`、`LIFE_VALUE`），
 * 页面按「这段文字是什么」取用。原型改版时只动规格表，页面的取用名不跟着改。
 *
 * 不复用 `ui/home` 的 `HomeText`：跨任务包 import 会制造 home ↔ knowledge 的横向耦合。
 */
object KnowledgeText {
    // —— 列表页 ——
    val Eyebrow: TextStyle = KnowledgeSpec.EYEBROW
    val Heading: TextStyle = KnowledgeSpec.HEADING
    val SectionTitle: TextStyle = KnowledgeSpec.SECTION
    val SectionCount: TextStyle = KnowledgeSpec.SECTION_COUNT
    val CardName: TextStyle = KnowledgeSpec.CARD_NAME
    val HeroName: TextStyle = KnowledgeSpec.HERO_NAME
    val CardBio: TextStyle = KnowledgeSpec.CARD_BIO
    val HeroBio: TextStyle = KnowledgeSpec.HERO_BIO
    val Phase: TextStyle = KnowledgeSpec.PHASE
    val Tag: TextStyle = KnowledgeSpec.TAG
    val HeroTag: TextStyle = KnowledgeSpec.HERO_TAG
    val Pinned: TextStyle = KnowledgeSpec.PINNED_STYLE
    val Pending: TextStyle = KnowledgeSpec.RADAR_PENDING_STYLE
    val EmptyTitle: TextStyle = KnowledgeSpec.EMPTY_TITLE
    val EmptyBody: TextStyle = KnowledgeSpec.EMPTY_BODY

    // —— 详情页 ——
    val TopBarTitle: TextStyle = KnowledgeSpec.TOP_BAR_TITLE
    val CoverName: TextStyle = KnowledgeSpec.COVER_NAME
    val CoverTrait: TextStyle = KnowledgeSpec.COVER_TRAIT
    val CoverPhase: TextStyle = KnowledgeSpec.COVER_PHASE
    val RingValue: TextStyle = KnowledgeSpec.RING_VALUE
    val RingNote: TextStyle = KnowledgeSpec.RING_NOTE
    val TabLabel: TextStyle = KnowledgeSpec.TAB_LABEL
    val CardTitle: TextStyle = KnowledgeSpec.CARD_TITLE
    val CardNote: TextStyle = KnowledgeSpec.CARD_NOTE
    val Body: TextStyle = KnowledgeSpec.BODY
    val InlineMore: TextStyle = KnowledgeSpec.INLINE_MORE
    val EmptyBlockBody: TextStyle = KnowledgeSpec.EMPTY_BLOCK_BODY
    val PersonaTitle: TextStyle = KnowledgeSpec.PERSONA_TITLE
    val PersonaInline: TextStyle = KnowledgeSpec.PERSONA_INLINE
    val TraitLabel: TextStyle = KnowledgeSpec.TRAIT_LABEL
    val TraitValue: TextStyle = KnowledgeSpec.TRAIT_VALUE
    val GuideTitle: TextStyle = KnowledgeSpec.GUIDE_TITLE
    val LifeKey: TextStyle = KnowledgeSpec.LIFE_KEY
    val LifeValue: TextStyle = KnowledgeSpec.LIFE_VALUE
    val MemoryDate: TextStyle = KnowledgeSpec.MEMORY_DATE
    val MemoryTitle: TextStyle = KnowledgeSpec.MEMORY_TITLE
    val MemoryBody: TextStyle = KnowledgeSpec.MEMORY_BODY
    val TrendTitle: TextStyle = KnowledgeSpec.TREND_TITLE
    val TrendInsightTitle: TextStyle = KnowledgeSpec.TREND_INSIGHT_TITLE
    val TrendDate: TextStyle = KnowledgeSpec.TREND_DATE
    val TrendFocus: TextStyle = KnowledgeSpec.TREND_FOCUS
    val TrendEmpty: TextStyle = KnowledgeSpec.TREND_EMPTY
    val StateSummary: TextStyle = KnowledgeSpec.STATE_SUMMARY
    val StateChip: TextStyle = KnowledgeSpec.STATE_CHIP
    val ChatField: TextStyle = KnowledgeSpec.CHAT_FIELD_TEXT
    val ChatDay: TextStyle = KnowledgeSpec.CHAT_DAY
    val ChatDayChip: TextStyle = KnowledgeSpec.CHAT_DAY_CHIP
    val ChatBubble: TextStyle = KnowledgeSpec.CHAT_BUBBLE
    val ChatTime: TextStyle = KnowledgeSpec.CHAT_TIME
    val ChatFoot: TextStyle = KnowledgeSpec.CHAT_FOOT
    val MeBox: TextStyle = KnowledgeSpec.ME_BOX
    val SuppTitle: TextStyle = KnowledgeSpec.SUPP_TITLE
    val SuppNote: TextStyle = KnowledgeSpec.SUPP_NOTE
    val SuppItemTop: TextStyle = KnowledgeSpec.SUPP_ITEM_TOP
    val SuppKind: TextStyle = KnowledgeSpec.SUPP_KIND
    val SuppBody: TextStyle = KnowledgeSpec.SUPP_ITEM_BODY
    val SuppSource: TextStyle = KnowledgeSpec.SUPP_SOURCE
    val SuppEdit: TextStyle = KnowledgeSpec.SUPP_EDIT

    // —— 抽屉 ——
    val SheetTitle: TextStyle = KnowledgeSpec.SHEET_TITLE
    val SheetNote: TextStyle = KnowledgeSpec.SHEET_NOTE
    val FieldLabel: TextStyle = KnowledgeSpec.FIELD_LABEL
    val FieldHint: TextStyle = KnowledgeSpec.FIELD_HINT
    val FieldInput: TextStyle = KnowledgeSpec.FIELD_INPUT_TEXT
    val SectionLabel: TextStyle = KnowledgeSpec.SECTION_LABEL
    val Button: TextStyle = KnowledgeSpec.BUTTON_TEXT
    val FooterNote: TextStyle = KnowledgeSpec.FOOTER_NOTE
    val Error: TextStyle = KnowledgeSpec.ERROR
    val ActionRow: TextStyle = KnowledgeSpec.ACTION_ROW_TEXT
    val ActionNote: TextStyle = KnowledgeSpec.ACTION_ROW_NOTE
    val ManageName: TextStyle = KnowledgeSpec.MANAGE_NAME
    val ManageNote: TextStyle = KnowledgeSpec.MANAGE_NOTE
    val TransferIntro: TextStyle = KnowledgeSpec.TRANSFER_INTRO
    val TransferNote: TextStyle = KnowledgeSpec.TRANSFER_NOTE
    val TransferRow: TextStyle = KnowledgeSpec.TRANSFER_PREVIEW_ROW
    val TransferPhase: TextStyle = KnowledgeSpec.TRANSFER_PREVIEW_PHASE
    val TransferError: TextStyle = KnowledgeSpec.TRANSFER_ERROR
    val AssetCaption: TextStyle = KnowledgeSpec.ASSET_CAPTION
    val ConfirmTitle: TextStyle = KnowledgeSpec.CONFIRM_TITLE
    val ConfirmBody: TextStyle = KnowledgeSpec.CONFIRM_BODY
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
