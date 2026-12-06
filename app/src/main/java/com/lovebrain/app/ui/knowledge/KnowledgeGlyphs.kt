package com.lovebrain.app.ui.knowledge

import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 知识库专属线框图标：只收 [com.lovebrain.app.core.designsystem.LbIcons] 里**没有同几何版本**的那几个。
 *
 * Why 不直接复用同名的 `LbIcons.Spark` / `LbIcons.Chat`：那两个的 path 取自首页图标表，与知识库原型表里的同名图标
 * 几何不同（星芒的顶点、气泡的形状都不一样）。图标是 1:1 转录项，宁可内置一份也不混用。
 * 其余全部图标（person / heart / book / life / clock / trend / mic / pin / phone / calendar …）都与 `LbIcons` 逐字一致，直接用；
 * 朝左箭头是图标集缺失的方向，由右箭头镜像而来。
 */
object KnowledgeIcons {
    /**
     * 朝左的细箭头，原型 `‹`（趋势图「查看更早互动」）。图标集只有朝右的 `ChevronRight`，
     * 而原型这两个字符互为镜像，所以这里把右箭头的 path 水平镜像（`x → 24 − x`）得到左箭头。
     */
    val ChevronLeft: ImageVector by lazy {
        ImageVector.Builder(
            name = "KnowledgeIcons.ChevronLeft",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m15 6-6 6 6 6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = KnowledgeSpec.TAB_ICON_STROKE,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            )
        }.build()
    }

    /** 详情卡片标题「人格观察」的星芒，原型 `di.spark`。 */
    val Spark: ImageVector by lazy {
        ImageVector.Builder(
            name = "KnowledgeIcons.Spark",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m12 3 2.6 5.4 5.4 2.6-5.4 2.6L12 19l-2.6-5.4L4 11l5.4-2.6Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = KnowledgeSpec.TAB_ICON_STROKE,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            )
        }.build()
    }

    /** 人物小项图标「沟通」，原型 `di.chat`（带横线的方气泡，不是 `LbIcons.Chat` 的圆气泡）。 */
    val Chat: ImageVector by lazy {
        ImageVector.Builder(
            name = "KnowledgeIcons.Chat",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 5h16v12H9l-5 4zM8 9h8M8 13h5"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = KnowledgeSpec.TAB_ICON_STROKE,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathFillType = PathFillType.NonZero
            )
        }.build()
    }
}

/** 统一的线框图标出口：颜色一律由调用方 tint，图标自身不带语义（语义落在可点容器上）。 */
@Composable
fun KnowledgeIcon(imageVector: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    Icon(imageVector = imageVector, contentDescription = null, tint = tint, modifier = modifier)
}
