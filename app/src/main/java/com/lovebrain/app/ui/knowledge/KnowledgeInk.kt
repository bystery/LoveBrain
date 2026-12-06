package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.lovebrain.app.core.designsystem.LoveBrainPalette

/**
 * 知识库弱化文字色。原型 rose 基线里一批写死的灰紫字面色，换主题时由 `knowledge-theme-colors.json` 逐个替换；
 * 落地不能带那张 792 项的表，于是把它们全部还原为 `color-mix(in srgb, var(--ink) X%, var(--paper))`：
 * 每个常量即 **dark 的占比**，由脚本对五套主题（含 rose 本身）拟合得出、取最大通道误差最小的一点。
 * 这样五主题同步变色，且不在主题八色槽之外留下任何魔法数。
 */
internal object KnowledgeInk {
    /** 眉标 `.eyebrow`（原型 a78d88 等）：五主题拟合 dark 占比 58%，最大通道误差 13/255。 */
    const val EYEBROW = 0.58f
    /** 分区标 `.section`、抽屉副文 `.sheet-head p`、关闭钮 `.x`、空态块 `.emptyblock`（原型 9c828b 等）：五主题拟合 dark 占比 60%，最大通道误差 8/255。 */
    const val SECTION = 0.60f
    /** 分区计数 `.count`（原型 b5a3a2 等）：五主题拟合 dark 占比 45%，最大通道误差 10/255。 */
    const val COUNT = 0.45f
    /** 空库引导 `.empty-state`、确认框正文 `.confirmbox p`、迁移说明 `.transfer-intro`（原型 987f8b 等）：五主题拟合 dark 占比 62%，最大通道误差 9/255。 */
    const val MUTED = 0.62f
    /** 补充互动副文 `.suppbutton small`、生活切片类别 `.lifekey`、录音状态 `.voice-status`（原型 #967688 / #967785 / #8d7188 等）：五主题拟合 dark 占比 67%，最大通道误差 14/255。 */
    const val CAPTION = 0.67f
    /** 表单提示 `.field small`、动作行附注 `.action small`、补充条目脚注与顶行（原型 #a9909c / #a58a99 / #a08494 / #85727c 等）：五主题拟合 dark 占比 62%，最大通道误差 26/255。 */
    const val HINT = 0.62f
    /** 顶栏新建图标 `#add`、次按钮文字、色票名称——与 [LoveBrainPalette.action] 同档（原型 #7e526b / #775768 / #856d7a 等）：五主题拟合 dark 占比 79%，最大通道误差 21/255。 */
    const val ACTION = 0.79f
    /** 表单标签 `.field` / `.sectionlabel`、种类胶囊文字（原型 #6b5260 / #866779 等）：五主题拟合 dark 占比 80%，最大通道误差 20/255。 */
    const val FIELD_LABEL = 0.80f
    /** 卡内弱正文 `.personaDesc` / `.lifevalue` / `.suppitem p`、补语按钮文字（原型 #6f5a63 / #614b58 / #684f60 / #79536b / #795b74 等）：五主题拟合 dark 占比 87%，最大通道误差 19/255。 */
    const val BODY = 0.87f
    /** 状态摘要 `.stateSummary`、信息胶囊值、我方气泡字、抽屉动作行 `.action`（原型 #644b5a / #694958 / #5d4554 / #5e4856 等）：五主题拟合 dark 占比 93%，最大通道误差 15/255。 */
    const val EMPHASIS = 0.93f

    /** 原型 `--sub: color-mix(in srgb, var(--ink) 68%, var(--paper))`：卡片内的次要文字。 */
    const val SUB = 0.68f

    fun ink(palette: LoveBrainPalette, darkFraction: Float): Color = lerp(palette.paper, palette.dark, darkFraction)
}
