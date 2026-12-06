package com.lovebrain.app.ui.knowledge

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer

/**
 * 把内容按 [mask] 的透明度羽化（原型 `mask-image`）：先画进离屏图层，再用 DstIn 只保留蒙版内的像素。
 * Why 必须离屏：否则 DstIn 会连同下层已画好的卡片底色一起抠掉。
 * Why 不复用 `ui/home` 的同名修饰符：跨任务包 import 会制造 home ↔ knowledge 的横向耦合。
 */
internal fun Modifier.feather(mask: DrawScope.(Size) -> Brush): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    drawRect(brush = mask(size), blendMode = BlendMode.DstIn)
}
