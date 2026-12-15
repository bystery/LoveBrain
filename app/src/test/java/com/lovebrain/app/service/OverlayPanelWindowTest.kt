package com.lovebrain.app.service

import android.content.Context
import android.graphics.PixelFormat
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.lovebrain.app.AppConfig
import com.lovebrain.app.BubbleSizeTier
import com.lovebrain.app.core.testing.UiProbeApplication
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 面板这一扇窗的几何规则（FloatingService 拆出来的那一格）。
 *
 * 四条规则各自都对应过一次真实 bug：贴边、顶部对齐、超屏裁剪、拖出屏幕。
 * 全用 identity 的 dp（1dp=1px）跑，断言写成看得懂的数——
 * 尺子本身不是这一格要审的东西，规则才是。
 *
 * ═══ M04 之后：贴边定位多了一颗 `bubbleSizeDp` 入参 ═══
 * 面板贴哪一边是拿**球心**判的，球心 = 球的左边 + 当前档位半径。以前这颗半径藏在函数里
 * 读全仓唯一的 56，所以这一族的旧格（pw=300 那几个读数）钉的就是**标准档 56 那一档**；
 * 现在同一个 `bubbleSizeDp` 必须一路走到这里，三档各跑一遍，
 * 并且有一格专门量"档位变了、结论也会变"——写死 56 的实现会在那一格红。
 */
class OverlayPanelWindowTest {

    private val dp: (Int) -> Int = { it }

    /** 与悬浮球那一族同一颗尺：三档由被测对象自己数出来 */
    private val tiers: List<Int> = BubbleSizeTier.ALLOWED_DP

    // ═══════════ 贴边定位 ═══════════

    @Test
    fun `球在左半屏时面板贴左边缘`() {
        val (px, _) = panelPositionFor(
            pw = 300, ph = 420, screenW = 1080, screenH = 2400,
            bubbleLeft = 2, bubbleTop = 48, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals("左半屏必须贴左 4dp，而不是落在屏幕中间", 4, px)
    }

    @Test
    fun `球在右半屏时面板贴右边缘`() {
        val (px, _) = panelPositionFor(
            pw = 300, ph = 420, screenW = 1080, screenH = 2400,
            bubbleLeft = 700, bubbleTop = 48, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals("右半屏贴右：1080-300-4", 776, px)
    }

    @Test
    fun `球还没建时回落到默认起点贴左`() {
        val (px, py) = panelPositionFor(
            pw = 300, ph = 420, screenW = 1080, screenH = 2400,
            bubbleLeft = null, bubbleTop = null, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals("没有球就没有参照，按左上默认位贴左", 4, px)
        // 默认 bTop = dp(48)，再上提 12 → 36，未触底部/顶部 clamp
        assertEquals(36, py)
    }

    @Test
    fun `面板顶部与球对齐并上提 12dp`() {
        val (_, py) = panelPositionFor(
            pw = 300, ph = 420, screenW = 1080, screenH = 2400,
            bubbleLeft = 2, bubbleTop = 500, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals(488, py)
    }

    @Test
    fun `面板过高时被压回底部安全区`() {
        val (_, py) = panelPositionFor(
            pw = 300, ph = 2000, screenW = 1080, screenH = 2400,
            bubbleLeft = 2, bubbleTop = 2200, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals("2400-2000-60：底部至少留 60dp 导航区", 340, py)
    }

    @Test
    fun `面板顶边不得越过 24dp 上限`() {
        val (_, py) = panelPositionFor(
            pw = 300, ph = 420, screenW = 1080, screenH = 2400,
            bubbleLeft = 2, bubbleTop = 5, bubbleSizeDp = BubbleSizeTier.STANDARD_DP, dp = dp
        )
        assertEquals("5-12 是负数，必须被钉回 24", 24, py)
    }

    @Test
    fun `贴哪一边按当前档位的球心算，档位不同结论会变`() {
        // bubbleLeft=510：球心 = 510 + 半径。48 档 534、56 档 538 还在左半屏；64 档 542 越过中线。
        // 面板若还在函数里自己读那颗写死的 56，64 档这一句就会仍然贴左 → 与球贴的边分家。
        val left = panelPositionFor(
            300, 420, 1080, 2400, 510, 48, BubbleSizeTier.SMALL_DP, dp
        ).first
        val stillLeft = panelPositionFor(
            300, 420, 1080, 2400, 510, 48, BubbleSizeTier.STANDARD_DP, dp
        ).first
        val right = panelPositionFor(
            300, 420, 1080, 2400, 510, 48, BubbleSizeTier.LARGE_DP, dp
        ).first
        assertEquals("48 档球心 534 < 540 → 贴左", 4, left)
        assertEquals("56 档球心 538 < 540 → 贴左", 4, stillLeft)
        assertEquals("64 档球心 542 > 540 → 贴右 1080-300-4", 776, right)
    }

    @Test
    fun `三档下面板都贴屏幕边而不是贴某个写死的球径`() {
        // 远左 / 远右两个位置在三档下结论必须一致（贴边这件事本身不随档位翻转），
        // 但纵向读数与贴边读数都得是算式而不是抄数——这一格防的是"半径换了、面板算错边"。
        for (size in tiers) {
            val (pxLeft, _) = panelPositionFor(
                300, 420, 1080, 2400, 2, 48, size, dp
            )
            assertEquals("$size 档球在左沿时贴左 4dp", 4, pxLeft)

            val (pxRight, _) = panelPositionFor(
                300, 420, 1080, 2400, 1000, 48, size, dp
            )
            assertEquals("$size 档球在右沿时贴右：1080-300-4", 776, pxRight)

            val (_, py) = panelPositionFor(
                300, 420, 1080, 2400, 2, 500, size, dp
            )
            assertEquals("$size 档顶部与球对齐并上提 12（这条与半径无关）", 488, py)
        }
        assertTrue("三档必须真的各有半径，读数全相同说明尺失效", tiers.distinct().size == 3)
    }

    // ═══════════ 尺寸裁剪 ═══════════

    @Test
    fun `尺寸先按屏幕裁剪：左右各留 8dp、顶底共留 80dp`() {
        val (pw, ph) = panelFittedSize(
            panelW = 4000, panelH = 4000, screenW = 1080, screenH = 2400, dp = dp
        )
        assertEquals(1072, pw)
        assertEquals(2320, ph)
    }

    @Test
    fun `用户拖出来的尺寸落在允许的区间里`() {
        val (minW, minH) = panelClampedSize(newWpx = 1, newHpx = 1, dp = dp)
        assertEquals("太小的面板读不清：下限 260dp", AppConfig.PANEL_MIN_W, minW)
        assertEquals(AppConfig.PANEL_MIN_CAP_H, minH)

        val (maxW, maxH) = panelClampedSize(newWpx = 99_999, newHpx = 99_999, dp = dp)
        assertEquals("太大的面板会压死宿主 App：上限 350dp", AppConfig.PANEL_MAX_W, maxW)
        assertEquals(AppConfig.PANEL_MAX_H, maxH)

        val (w, h) = panelClampedSize(newWpx = 320, newHpx = 500, dp = dp)
        assertEquals(320 to 500, w to h)
    }

    // ═══════════ 自适应高度上限与安全边界 ═══════════

    @Test
    fun `默认最大高度上限为屏幕高度 50%`() {
        assertEquals(220, AppConfig.PANEL_MIN_CAP_H)
        assertEquals(0.50f, AppConfig.PANEL_DEFAULT_HEIGHT_FRACTION)
        assertEquals(0.78f, AppConfig.PANEL_MAX_HEIGHT_FRACTION)

        assertEquals(960, panelDefaultMaxHeightCap(screenH = 1920, dp = dp))
        assertEquals(1200, panelDefaultMaxHeightCap(screenH = 2400, dp = dp))
        assertEquals(960, panelDefaultMaxHeightCap(screenH = 1920, dp = { it * 2 }))
    }

    @Test
    fun `高度上限钳制在最小保护高度 220dp 与最大 78% 安全上限之间`() {
        assertEquals("低于最小保护高度时钳回 220dp", 220, panelClampedMaxHeightCap(100, screenH = 1920, dp = dp))
        assertEquals(220, panelClampedMaxHeightCap(0, screenH = 1920, dp = dp))
        assertEquals(220, panelClampedMaxHeightCap(-50, screenH = 1920, dp = dp))

        assertEquals("区间内保留原值", 640, panelClampedMaxHeightCap(640, screenH = 1920, dp = dp))
        assertEquals("超上限钳到屏幕 78%", 1498, panelClampedMaxHeightCap(1800, screenH = 1920, dp = dp))
        assertEquals(1872, panelClampedMaxHeightCap(2400, screenH = 2400, dp = dp))

        // 极矮屏：78% (390) 与 screenH-80dp (420) 取更小者，避免盖住输入栏
        assertEquals(390, panelClampedMaxHeightCap(999, screenH = 500, dp = dp))
        assertEquals(220, panelClampedMaxHeightCap(50, screenH = 500, dp = dp))
    }

    // ═══════════ 拖拽移动 ═══════════

    @Test
    fun `拖拽移动不许把面板推出屏幕`() {
        val (x, y) = panelMovedOrigin(
            x = 10, y = 20, dxPx = -500f, dyPx = -500f,
            viewW = 300, viewH = 420, screenW = 1080, screenH = 2400
        )
        assertEquals(0 to 0, x to y)

        val (x2, y2) = panelMovedOrigin(
            x = 1000, y = 2000, dxPx = 500f, dyPx = 500f,
            viewW = 300, viewH = 420, screenW = 1080, screenH = 2400
        )
        assertEquals("右下角钳位按面板实际尺寸留白", 780 to 1980, x2 to y2)
    }

    @Test
    fun `屏幕比面板还小时钳位下限保住 0 不抛异常`() {
        val (x, y) = panelMovedOrigin(
            x = 500, y = 500, dxPx = 0f, dyPx = 0f,
            viewW = 2000, viewH = 3000, screenW = 1080, screenH = 2400
        )
        assertEquals(0 to 0, x to y)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = UiProbeApplication::class)
class OverlayPanelWindowAdaptiveHeightTest {

    private data class Harness(
        val panel: OverlayPanelWindow,
        val view: PanelComposeView,
        val params: WindowManager.LayoutParams
    )

    private fun createHarness(
        initialWidth: Int = 300,
        initialHeight: Int = 0,
        screenW: Int = 1080,
        screenH: Int = 1920,
        bubbleOrigin: () -> Pair<Int, Int>? = { null },
        persistSize: (Int, Int) -> Unit = { _, _ -> },
        allowUpdate: () -> Boolean = { true }
    ): Harness {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        lateinit var cv: PanelComposeView
        val params = WindowManager.LayoutParams(
            initialWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            panelFlagsFor(PanelFocusMode.PASSIVE),
            PixelFormat.RGBA_8888
        )
        val host = mockk<OverlayWindowHost>(relaxed = true)
        every { host.dp(any()) } answers { firstArg<Int>() }
        every { host.screenWidth() } returns screenW
        every { host.screenHeight() } returns screenH
        every { host.overlayParams(any(), any(), any()) } answers {
            params.width = firstArg()
            params.height = secondArg()
            params.flags = thirdArg()
            params
        }
        every { host.newPanelComposeView(any()) } answers {
            PanelComposeView(ctx, firstArg()).also { cv = it }
        }
        every { host.attach(any(), any(), any()) } answers {
            cv.layoutParams = secondArg()
            OverlayAttach.ATTACHED
        }
        every { host.updateLayout(any(), any()) } answers { allowUpdate() }

        val panel = OverlayPanelWindow(
            host = host,
            bubbleOrigin = bubbleOrigin,
            initialWidth = initialWidth,
            initialHeight = initialHeight,
            persistSize = persistSize,
            content = {}
        )
        assertEquals(OverlayAttach.ATTACHED, panel.ensureCreated())
        return Harness(panel, cv, params)
    }

    @Test
    fun `系统窗口始终使用 WRAP_CONTENT 且默认最大高度上限为屏幕 50%`() {
        val (panel, _, params) = createHarness(initialHeight = 0, screenH = 1920)
        assertEquals(960, panel.currentMaxHeightCapPx)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)

        assertTrue(panel.present())
        assertEquals(300, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(960, panel.currentMaxHeightCapPx)
    }

    @Test
    fun `初始高度按最小 220dp 与最大 78% 安全边界钳制`() {
        val (lowPanel, _, lowParams) = createHarness(initialHeight = 100, screenH = 1920)
        assertEquals(220, lowPanel.currentMaxHeightCapPx)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, lowParams.height)

        val (highPanel, _, highParams) = createHarness(initialHeight = 5000, screenH = 1920)
        assertEquals(1498, highPanel.currentMaxHeightCapPx)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, highParams.height)

        val (midPanel, _, midParams) = createHarness(initialHeight = 620, screenH = 1920)
        assertEquals(620, midPanel.currentMaxHeightCapPx)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, midParams.height)
    }

    @Test
    fun `拖拽缩放更新宽度与最大高度上限并保持 WRAP_CONTENT，仅在 commitSize 落盘`() {
        var persisted: Pair<Int, Int>? = null
        val (panel, _, params) = createHarness(
            initialHeight = 0,
            screenH = 1920,
            persistSize = { w, h -> persisted = w to h }
        )
        assertTrue(panel.present())

        panel.resize(340, 720)
        assertEquals(340, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(720, panel.currentMaxHeightCapPx)
        assertEquals(null, persisted)

        panel.commitSize()
        assertEquals(340 to 720, persisted)

        // 向上超界钳制到 350dp 宽与屏幕 78% 高
        panel.resize(999, 99_999)
        assertEquals(AppConfig.PANEL_MAX_W, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(1498, panel.currentMaxHeightCapPx)

        // 向下超界钳制到 260dp 宽与 220dp 最小保护高
        panel.resize(10, 10)
        assertEquals(AppConfig.PANEL_MIN_W, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(AppConfig.PANEL_MIN_CAP_H, panel.currentMaxHeightCapPx)

        panel.commitSize()
        assertEquals(AppConfig.PANEL_MIN_W to AppConfig.PANEL_MIN_CAP_H, persisted)
    }

    private fun setMeasuredHeight(view: View, height: Int) {
        val method = View::class.java.getDeclaredMethod(
            "setMeasuredDimension",
            Int::class.java,
            Int::class.java
        )
        method.isAccessible = true
        method.invoke(view, 300, height)
    }

    @Test
    fun `高度增长触发布局边界回收，防止底边越出屏幕`() {
        val (panel, cv, params) = createHarness(initialWidth = 300, initialHeight = 700, screenH = 1920)
        assertTrue(panel.present())

        // 初始内容高 500，面板位于 y=1300 时 1300+500=1800 <= 1920，位置不变
        params.y = 1300
        setMeasuredHeight(cv, 500)
        cv.layout(0, 0, 300, 500)
        assertEquals(500, cv.measuredHeight)
        assertEquals(1300, params.y)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)

        // 内容增高到 700：1300+700=2000 > 1920，必须自动上移至 1920-700=1220
        setMeasuredHeight(cv, 700)
        cv.layout(0, 0, 300, 700)
        assertEquals(700, cv.measuredHeight)
        assertEquals(1220, params.y)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)

        // 缩放宽/上限时同样按实测高度回收越界 y（1500 + 700 > 1920 → 1220）
        params.y = 1500
        panel.resize(340, 800)
        assertEquals(1220, params.y)
        assertEquals(340, params.width)
        assertEquals(800, panel.currentMaxHeightCapPx)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
    }

    @Test
    fun `present 贴边定位按实测高度与最大高度上限较小值计算`() {
        val (panel, cv, params) = createHarness(
            initialWidth = 300,
            initialHeight = 0,
            screenH = 1920,
            bubbleOrigin = { 300 to 1500 }
        )
        val wSpec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY)

        // 实测高 320 < 上限 960：用 320 算底部留白 → 1920 - 320 - 60 = 1540
        cv.measure(wSpec, View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY))
        cv.layout(0, 0, 300, 320)
        assertTrue(panel.present(restorePosition = false))
        assertEquals(1540, params.y)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)

        // 实测高 1200 > 上限 960：封顶用 960 算底部留白 → 1920 - 960 - 60 = 900
        cv.measure(wSpec, View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY))
        cv.layout(0, 0, 300, 1200)
        assertTrue(panel.present(restorePosition = false))
        assertEquals(900, params.y)
    }

    @Test
    fun `updateLayout 失败时回滚宽度、位置与最大高度上限`() {
        var allow = true
        val (panel, _, params) = createHarness(initialWidth = 300, initialHeight = 500, screenH = 1920, allowUpdate = { allow })
        assertTrue(panel.present())
        val originX = params.x
        val originY = params.y

        allow = false
        panel.resize(350, 800)
        assertEquals(300, params.width)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, params.height)
        assertEquals(originX, params.x)
        assertEquals(originY, params.y)
        assertEquals(500, panel.currentMaxHeightCapPx)
    }
}
