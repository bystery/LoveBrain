package com.lovebrain.app.ui.shell

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.lovebrain.app.core.designsystem.LocalLoveBrainPalette
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.core.testing.UiProbeApplication
import com.lovebrain.app.model.ThemeId
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 主题切换重组范围守卫。
 *
 * AppShellTheme 在切主题的 240ms 里每帧 provide 一个新的动画调色板。调色板 CompositionLocal 是动态的
 * （`compositionLocalOf`，LoveBrainPalette 为 @Immutable 按值比较）：只有真正读到调色板的作用域跟着动画重组，
 * 没读调色板的子树整段过渡期间保持不动。
 *
 * How it breaks red：把 LocalLoveBrainPalette 改回 `staticCompositionLocalOf`，提供者的值一变，它直接包住的
 * content 作用域整段重新执行，被动节点的探针跟着计数，最后一条断言变红。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = UiProbeApplication::class,
    sdk = [35],
    qualifiers = "zh-rCN-w360dp-h800dp-normal-long-notround-any-xhdpi"
)
class ThemeTransitionRecompositionTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `theme transition does not recompose subtrees that never read the palette`() {
        val theme = mutableStateOf(ThemeId.GREEN)
        var passiveCompositions = 0
        var paletteReaderCompositions = 0

        rule.setContent {
            AppShellTheme(theme = theme.value) {
                // 被动节点：不读任何 CompositionLocal，不该为一次换色买单
                passiveCompositions++
                Text("passive")
                PaletteReader { paletteReaderCompositions++ }
            }
        }
        rule.waitForIdle()
        val passiveBaseline = passiveCompositions
        val readerBaseline = paletteReaderCompositions

        // 测试线程改 snapshot 后必须显式通知 Compose，再逐帧走完 240ms 主题过渡。
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            theme.value = ThemeId.ROSE
            Snapshot.sendApplyNotifications()
        }
        rule.waitForIdle()
        repeat(LoveBrainMotion.COMPONENT_MS / 16 + 2) {
            rule.mainClock.advanceTimeByFrame()
            rule.waitForIdle()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        assertTrue(
            "读调色板的节点必须跟着动画逐帧重组，否则本用例量的不是动画期：$paletteReaderCompositions",
            paletteReaderCompositions - readerBaseline > passiveCompositions - passiveBaseline
        )
        assertTrue(
            "不读调色板的子树至多随主题切换重组 1 次，不能跟着动画逐帧重组：$passiveCompositions",
            passiveCompositions - passiveBaseline <= 1
        )
        rule.onNodeWithText("passive").assertExists()
    }

    @Composable
    private fun PaletteReader(onComposed: () -> Unit) {
        val accent = LocalLoveBrainPalette.current.accent
        onComposed()
        // 读完必须用掉：颜色确实画到了节点上
        Text("reader", color = accent)
    }
}
