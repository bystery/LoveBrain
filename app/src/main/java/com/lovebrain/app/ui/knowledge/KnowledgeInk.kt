package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.lovebrain.app.core.designsystem.LoveBrainPalette

/**
 * 知识库弱化文字色：将各层级灰紫弱化色统一还原为 `paper` 与 `dark` 的线性插值（即 **dark 的占比**）：
 * 每个常量均由五套主题拟合得出、取最大通道误差最小的一点。
 * 这样五主题同步变色，且不在主题八色槽之外留下任何魔法数。
 */
internal object KnowledgeInk {
    /** 眉标 `.eyebrow`：五主题拟合 dark 占比 58%，最大通道误差 13/255。 */
    const val EYEBROW = 0.58f
    /** 分区标 `.section`、抽屉副文 `.sheet-head p`、关闭钮 `.x`、空态块 `.emptyblock`：五主题拟合 dark 占比 60%，最大通道误差 8/255。 */
    const val SECTION = 0.60f
    /** 分区计数 `.count`：在纸面上保持清晰可读的等宽数字对比度。 */
    const val COUNT = 0.56f
    /** 空库引导 `.empty-state`、确认框正文 `.confirmbox p`、迁移说明 `.transfer-intro`、时间/脚注说明：提升小字可读性。 */
    const val MUTED = 0.70f
    /** 补充互动副文 `.suppbutton small`、生活切片类别 `.lifekey`。 */
    const val CAPTION = 0.67f
    /** 表单提示 `.field small`、动作行附注 `.action small`、补充条目脚注与顶行。 */
    const val HINT = 0.68f
    /** 顶栏新建图标 `#add`、次按钮文字、色票名称——与 [LoveBrainPalette.action] 同档。 */
    const val ACTION = 0.79f
    /** 表单标签 `.field` / `.sectionlabel`、种类胶囊文字。 */
    const val FIELD_LABEL = 0.80f
    /** 卡内弱正文 `.personaDesc` / `.lifevalue` / `.suppitem p`、补语按钮文字。 */
    const val BODY = 0.87f
    /** 状态摘要 `.stateSummary`、信息胶囊值、我方气泡字、抽屉动作行 `.action`。 */
    const val EMPHASIS = 0.93f

    /** 卡片内的次要文字（日期/副标题/图例/时间戳）。 */
    const val SUB = 0.74f

    fun ink(palette: LoveBrainPalette, darkFraction: Float): Color = lerp(palette.paper, palette.dark, darkFraction)
}
