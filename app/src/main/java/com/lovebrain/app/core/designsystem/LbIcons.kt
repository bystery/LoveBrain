package com.lovebrain.app.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 全仓线框图标集（24 网格、圆头圆角）。
 * 颜色一律由调用方 tint，这里只定义几何与笔触。
 */
object LbIcons {

    /** 统一图标笔触宽度（24 网格下的矢量单位）。 */
    const val LB_ICON_STROKE_F = 1.5f

    val Home: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Home",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m3 10 9-7 9 7v10h-6v-6H9v6H3z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val OpenBook: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.OpenBook",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 5c-3-2-6-2-9-1v15c3-1 6-1 9 1 3-2 6-2 9-1V4c-3-1-6-1-9 1zm0 0v15"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Person: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Person",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M15.5 8C15.5 9.933 13.933 11.5 12 11.5C10.067 11.5 8.5 9.933 8.5 8C8.5 6.067 10.067 4.5 12 4.5C13.933 4.5 15.5 6.067 15.5 8Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M5 21v-2a7 7 0 0 1 14 0v2"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val ChevronRight: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.ChevronRight",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m9 6 6 6-6 6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val ChevronDown: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.ChevronDown",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m5 9 7 7 7-7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Back: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Back",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m14 5-7 7 7 7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Close: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Close",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m6 6 12 12M18 6 6 18"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Check: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Check",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m5 12 4 4L19 6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Plus: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Plus",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 5v14M5 12h14"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Spark: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Spark",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m12 2 2.5 7.5L22 12l-7.5 2.5L12 22l-2.5-7.5L2 12l7.5-2.5L12 2z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Heart: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Heart",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M20.8 8.6c0 4.1-8.8 9.4-8.8 9.4S3.2 12.7 3.2 8.6a4.8 4.8 0 0 1 8.8-2.7 4.8 4.8 0 0 1 8.8 2.7Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Leaf: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Leaf",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M20 3c-1 13-7 16-13 13C2 10 8 4 20 3ZM4 20l10-10"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Chat: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Chat",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M21 11.5a8.5 8.5 0 0 1-8.5 8.5H4l1.5-4.5a8.5 8.5 0 1 1 15.5-4Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M8 11h.01M12 11h.01M16 11h.01"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Chart: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Chart",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 20V4m0 16h16M8 15l4-5 4 2 4-6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Plug: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Plug",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M9 3v5m6-5v5M7 8h10v3a5 5 0 0 1-10 0V8Zm5 8v5"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Capture: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Capture",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M9 3H4v5m11-5h5v5M4 16v5h5m11-5v5h-5M4 12h16"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 一键截屏（四角取景框 + 居中快门圆，24 网格统一笔触）。 */
    val Screenshot: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Screenshot",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M8 4H5a1 1 0 0 0-1 1v3M16 4h3a1 1 0 0 1 1 1v3M20 16v3a1 1 0 0 1-1 1h-3M4 16v3a1 1 0 0 0 1 1h3"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M15 12C15 13.6569 13.6569 15 12 15C10.3431 15 9 13.6569 9 12C9 10.3431 10.3431 9 12 9C13.6569 9 15 10.3431 15 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 相册图片（圆角相框 + 山峰折线 + 太阳圆点，24 网格统一笔触）。 */
    val Image: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Image",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M6 4H18C19.6569 4 21 5.3431 21 7V17C21 18.6569 19.6569 20 18 20H6C4.3431 20 3 18.6569 3 17V7C3 5.3431 4.3431 4 6 4Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("m4 16 4.5-4.5 3.5 3.5 2.5-2.5L20 17"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M16.5 9C16.5 9.8284 15.8284 10.5 15 10.5C14.1716 10.5 13.5 9.8284 13.5 9C13.5 8.1716 14.1716 7.5 15 7.5C15.8284 7.5 16.5 8.1716 16.5 9Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Stop: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Stop",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M8 6H16C17.1046 6 18 6.8954 18 8V16C18 17.1046 17.1046 18 16 18H8C6.8954 18 6 17.1046 6 16V8C6 6.8954 6.8954 6 8 6Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Play: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Play",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m8 5 12 7-12 7z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Panel: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Panel",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M6 4H18C19.6569 4 21 5.3431 21 7V17C21 18.6569 19.6569 20 18 20H6C4.3431 20 3 18.6569 3 17V7C3 5.3431 4.3431 4 6 4Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M3 9h18M15 9v11M7 6.5h.01"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Info: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Info",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M21 12C21 16.9706 16.9706 21 12 21C7.0294 21 3 16.9706 3 12C3 7.0294 7.0294 3 12 3C16.9706 3 21 7.0294 21 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M12 11v5M12 7h.01"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val BadgeBook: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.BadgeBook",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M7 3H17C18.6569 3 20 4.3431 20 6V18C20 19.6569 18.6569 21 17 21H7C5.3431 21 4 19.6569 4 18V6C4 4.3431 5.3431 3 7 3Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M14.5 9C14.5 10.3807 13.3807 11.5 12 11.5C10.6193 11.5 9.5 10.3807 9.5 9C9.5 7.6193 10.6193 6.5 12 6.5C13.3807 6.5 14.5 7.6193 14.5 9Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M8 17c0-4 8-4 8 0"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Notebook: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Notebook",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M6 4h9l4 4v12H6zM15 4v4h4M9 13h6M9 17h6M9 9h2"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Edit: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Edit",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m4 16 11-11 4 4L8 20H4zM13 7l4 4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Trash: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Trash",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 7h16M9 7V4h6v3M6 7l1 14h10l1-14M10 11v6M14 11v6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val PushPin: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.PushPin",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M8 3h8l-1 7 4 4H5l4-4-1-7M12 14v7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Import: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Import",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Export: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Export",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 15V3m-5 5 5-5 5 5M4 16v4h16v-4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Transfer: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Transfer",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M7 3v15m-4-4 4 4 4-4M17 21V6m-4 4 4-4 4 4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val AddPerson: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.AddPerson",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12.5 7.3C12.5 9.233 10.933 10.8 9 10.8C7.067 10.8 5.5 9.233 5.5 7.3C5.5 5.367 7.067 3.8 9 3.8C10.933 3.8 12.5 5.367 12.5 7.3Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M2.8 20v-1.8a6.2 6.2 0 0 1 12.4 0V20M18.5 8v8M14.5 12h8"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val TransferBook: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.TransferBook",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 5.5C9.5 3.8 6.7 3.5 3.5 4v15c3.2-.5 6-.2 8.5 1.5 2.5-1.7 5.3-2 8.5-1.5V4c-3.2-.5-6-.2-8.5 1.5zM12 5.5v15M6.5 8h2.5M6.5 11h2.5M15 8h2.5M15 11h2.5"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val More: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.More",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M6 12C6 12.5523 5.5523 13 5 13C4.4477 13 4 12.5523 4 12C4 11.4477 4.4477 11 5 11C5.5523 11 6 11.4477 6 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M13 12C13 12.5523 12.5523 13 12 13C11.4477 13 11 12.5523 11 12C11 11.4477 11.4477 11 12 11C12.5523 11 13 11.4477 13 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M20 12C20 12.5523 19.5523 13 19 13C18.4477 13 18 12.5523 18 12C18 11.4477 18.4477 11 19 11C19.5523 11 20 11.4477 20 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Life: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Life",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M7 4h10M12 4v16M6 9c2 1.2 3.6 3 4.6 5.4M18 9c-2 1.2-3.6 3-4.6 5.4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Clock: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Clock",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M20 12C20 16.4183 16.4183 20 12 20C7.5817 20 4 16.4183 4 12C4 7.5817 7.5817 4 12 4C16.4183 4 20 7.5817 20 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M12 7v5l3 3"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Trend: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Trend",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 14c3-5 6-7 8-7 2.3 0 3.6 1.6 5 1.6 1.5 0 2.4-1.2 3-2.6M3 20h18"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Mic: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Mic",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 3H12C13.6569 3 15 4.3431 15 6V12C15 13.6569 13.6569 15 12 15H12C10.3431 15 9 13.6569 9 12V6C9 4.3431 10.3431 3 12 3Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M5 11v1a7 7 0 0 0 14 0v-1M12 19v3M9 22h6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Phone: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Phone",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M7 3 4 5c-1 7 8 16 15 15l2-3-5-3-2 2c-3-1-5-3-6-6l2-2z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Music: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Music",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M9 18V5l12-2v13M9 18a3 3 0 1 1-3-3h3m12 1a3 3 0 1 1-3-3h3"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Cat: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Cat",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M5 10V4l5 4h4l5-4v6q4 10-7 10T5 10Z M9 13h.1M15 13h.1M11 16h2"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Coffee: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Coffee",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 7h13v6a5 5 0 0 1-5 5H9a5 5 0 0 1-5-5zM17 8h2a3 3 0 0 1 0 6h-2M3 21h16"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Calendar: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Calendar",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M6 5H18C19.6569 5 21 6.3431 21 8V18C21 19.6569 19.6569 21 18 21H6C4.3431 21 3 19.6569 3 18V8C3 6.3431 4.3431 5 6 5Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M7 3v4M17 3v4M3 10h18"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Shield: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Shield",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m12 3 8 3v6c0 4-5 7-8 9-3-2-8-5-8-9V6z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Compass: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Compass",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M21 12C21 16.9706 16.9706 21 12 21C7.0294 21 3 16.9706 3 12C3 7.0294 7.0294 3 12 3C16.9706 3 21 7.0294 21 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("m15.8 8.2-2.2 5.4-5.4 2.2 2.2-5.4z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Sun: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Sun",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M16 12C16 14.2091 14.2091 16 12 16C9.7909 16 8 14.2091 8 12C8 9.7909 9.7909 8 12 8C14.2091 8 16 9.7909 16 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M12 2v2m0 16v2M2 12h2m16 0h2M4.9 4.9l1.5 1.5m11.2 11.2 1.5 1.5m0-14.2-1.5 1.5M6.4 17.6l-1.5 1.5"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Family: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Family",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M3 11 12 3l9 8v10H3z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M9 21v-6h6v6M9 10h6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Tag: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Tag",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M3 4h8l10 10-7 7L3 10z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M8 8C8 8.5523 7.5523 9 7 9C6.4477 9 6 8.5523 6 8C6 7.4477 6.4477 7 7 7C7.5523 7 8 7.4477 8 8Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Gear: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Gear",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M19.14 12.94c.04-.31.06-.62.06-.94s-.02-.63-.07-.94l2.03-1.58a.5.5 0 0 0 .12-.64l-1.92-3.32a.5.5 0 0 0-.61-.22l-2.39.96a7.3 7.3 0 0 0-1.63-.94l-.36-2.54A.5.5 0 0 0 13.87 2h-3.74a.5.5 0 0 0-.5.42L9.27 4.96c-.59.22-1.14.54-1.63.94l-2.39-.96a.5.5 0 0 0-.61.22L2.72 8.48a.5.5 0 0 0 .12.64l2.03 1.58a6.6 6.6 0 0 0 0 1.88l-2.03 1.58a.5.5 0 0 0-.12.64l1.92 3.32a.5.5 0 0 0 .61.22l2.39-.96c.49.4 1.04.72 1.63.94l.36 2.54a.5.5 0 0 0 .5.42h3.74a.5.5 0 0 0 .5-.42l.36-2.54c.59-.22 1.14-.54 1.63-.94l2.39.96a.5.5 0 0 0 .61-.22l1.92-3.32a.5.5 0 0 0-.12-.64l-2.03-1.58ZM12 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7Z"),
                pathFillType = PathFillType.EvenOdd,
                fill = SolidColor(Color.Black)
            )
        }.build()
    }

    val Copy: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Copy",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M10 8H18C19.1046 8 20 8.8954 20 10V18C20 19.1046 19.1046 20 18 20H10C8.8954 20 8 19.1046 8 18V10C8 8.8954 8.8954 8 10 8Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M16 8V4H4v12h4"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Supplement: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Supplement",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M11 3 13.5 9.5 20 12 13.5 14.5 11 21 8.5 14.5 2 12 8.5 9.5 11 3Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M20 2v6m-3-3h6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val FloatingBack: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.FloatingBack",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m15 18-6-6 6-6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val FloatingPlus: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.FloatingPlus",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 5v14M5 12h14"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val FloatingCheck: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.FloatingCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m5 12 4 4L19 6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Send: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Send",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M21 3 10 14M21 3l-7 18-4-7-7-4 18-7Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    // ---- 首页图标变体 ----
    // Why: 与上方同语义图标（Back/Plus/Edit/Trash/Shield/Clock）几何不同，故以 Home 前缀区分、不合并。

    val HomeBack: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.HomeBack",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m14 5-7 7 7 7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val HomePlus: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.HomePlus",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 5v14M5 12h14"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val HomeEdit: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.HomeEdit",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m4 15 12-12 5 5L9 20H4zM13 6l5 5"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val HomeTrash: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.HomeTrash",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M4 6h16M9 6V3h6v3M6 6l1 15h10l1-15M10 10v7m4-7v7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 带勾盾牌（区别于上方无勾的 [Shield]）。 */
    val ShieldCheck: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.ShieldCheck",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m12 3 8 3v6c0 4-8 9-8 9s-8-5-8-9V6zM8 12l3 3 5-6"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 首页表 r=9 的时钟（区别于上方 knowledge 表 r=8 的 [Clock]）。 */
    val HomeClock: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.HomeClock",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M21 12C21 16.9706 16.9706 21 12 21C7.0294 21 3 16.9706 3 12C3 7.0294 7.0294 3 12 3C16.9706 3 21 7.0294 21 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M12 7v5l3 2"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 五角星（灵感页「收藏」用）。 */
    val Star: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Star",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("m12 3 2.8 5.7 6.2.9-4.5 4.4 1.1 6.2-5.6-3-5.6 3 1.1-6.2L3 9.6l6.2-.9z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    val Refresh: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Refresh",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M20 11a8 8 0 1 0-2 6M20 4v7h-7"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 密钥可见性（供应商配置「显示/隐藏密钥」用）。 */
    val Eye: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Eye",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M15 12C15 13.6569 13.6569 15 12 15C10.3431 15 9 13.6569 9 12C9 10.3431 10.3431 9 12 9C13.6569 9 15 10.3431 15 12Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    /** 调色盘（首页主题按钮与「主题风格」卡用）。 */
    val Palette: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.Palette",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M12 3a9 9 0 1 0 0 18h1.3a1.8 1.8 0 0 0 1-3.3 1.7 1.7 0 0 1 1-3.1H18a3 3 0 0 0 3-3C21 6.8 17 3 12 3Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M8.3 10C8.3 10.4418 7.9418 10.8 7.5 10.8C7.0582 10.8 6.7 10.4418 6.7 10C6.7 9.5582 7.0582 9.2 7.5 9.2C7.9418 9.2 8.3 9.5582 8.3 10Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M11.8 7C11.8 7.4418 11.4418 7.8 11 7.8C10.5582 7.8 10.2 7.4418 10.2 7C10.2 6.5582 10.5582 6.2 11 6.2C11.4418 6.2 11.8 6.5582 11.8 7Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M15.8 7.5C15.8 7.9418 15.4418 8.3 15 8.3C14.5582 8.3 14.2 7.9418 14.2 7.5C14.2 7.0582 14.5582 6.7 15 6.7C15.4418 6.7 15.8 7.0582 15.8 7.5Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }

    // ---- 知识库详情图标变体 ----

    /** 定位针（区别于上方图钉形的 [PushPin]）。 */
    val LocationPin: ImageVector by lazy {
        ImageVector.Builder(
            name = "LbIcons.LocationPin",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            addPath(
                pathData = addPathNodes("M19 10c0 5-7 11-7 11S5 15 5 10a7 7 0 1 1 14 0Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
            addPath(
                pathData = addPathNodes("M14 10C14 11.1046 13.1046 12 12 12C10.8954 12 10 11.1046 10 10C10 8.8954 10.8954 8 12 8C13.1046 8 14 8.8954 14 10Z"),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = LB_ICON_STROKE_F,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }.build()
    }
}
