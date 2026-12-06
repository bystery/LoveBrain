package com.lovebrain.app.ui.knowledge

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import java.io.IOException

/**
 * 一个音频文件的回放器：同一时刻只播一个文件，离开组合即释放。
 *
 * [playingPath] 是可观察状态：播放/停止/播完三种变化都要触发播放条重绘。
 * `stop()` 是幂等的，`DisposableEffect.onDispose` 与 `OnCompletionListener` 都会调它。
 */
class AudioPlayback(private val context: Context) {
    var playingPath: String? by mutableStateOf(null)
        private set

    private var player: MediaPlayer? = null

    /** 开始播放 [fileName]；若正是自己在播则停止。文件读不出来时保持未播放。 */
    fun toggle(fileName: String) {
        if (playingPath == fileName) {
            stop()
            return
        }
        stop()
        val next = MediaPlayer()
        val opened = try {
            context.openFileInput(fileName)
        } catch (e: IOException) {
            // 文件可能已被清理：读不出来时保持「未播放」，不让整张抽屉崩掉。
            // 只捕获 IOException：文件不存在是它的子类，而 ui 层禁止触碰 java.io.File 前缀
            next.release()
            return
        }
        try {
            next.setDataSource(opened.fd)
            next.setOnCompletionListener { stop() }
            next.prepare()
            next.start()
        } catch (e: IOException) {
            next.release()
            opened.close()
            return
        } catch (e: IllegalStateException) {
            next.release()
            opened.close()
            return
        }
        opened.close()
        player = next
        playingPath = fileName
    }

    fun stop() {
        val current = player ?: return
        player = null
        playingPath = null
        try {
            current.stop()
        } catch (e: IllegalStateException) {
            // 还没开始播就被 stop：MediaPlayer 的状态机不允许，这里只需释放
        } finally {
            current.release()
        }
    }
}

/** 音频播放条：播放/停止。 */
@Composable
fun AudioBar(audioPath: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val playback = remember(audioPath) { AudioPlayback(context) }
    // 离开组合必停：播放条随抽屉关闭而消失时，声音不能继续播
    DisposableEffect(playback) {
        onDispose { playback.stop() }
    }
    val playing = playback.playingPath == audioPath
    val palette = LoveBrainTheme.colors

    PressScaleBox(
        onClick = { playback.toggle(audioPath) },
        modifier = modifier.testTag(KnowledgeTags.AUDIO_BAR),
        contentAlignment = Alignment.CenterStart,
        centerContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (playing) "■ 停止" else "▶ 播放",
                    style = KnowledgeText.Small,
                    color = palette.accent
                )
                Spacer(Modifier.width(Spacing.sm))
                Text("语音", style = KnowledgeText.Caption, color = palette.textSecondary)
            }
        }
    )
}
