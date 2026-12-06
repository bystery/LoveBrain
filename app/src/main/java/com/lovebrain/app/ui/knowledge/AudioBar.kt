package com.lovebrain.app.ui.knowledge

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
import androidx.compose.ui.platform.testTag
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.Spacing
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import com.lovebrain.app.ui.media.LocalPrivateMediaStore
import java.io.IOException

/**
 * 一个音频文件的回放器：同一时刻只播一个文件，离开组合即释放。
 *
 * [playingPath] 是可观察状态：播放/停止/播完三种变化都要触发播放条重绘。
 * `stop()` 是幂等的，`DisposableEffect.onDispose` 与 `OnCompletionListener` 都会调它。
 */
class AudioPlayback(private val media: PrivateMediaStorePort) {
    var playingPath: String? by mutableStateOf(null)
        private set

    private var player: MediaPlayer? = null

    var error: String? by mutableStateOf(null)
        private set

    fun toggle(key: String) {
        error = null
        if (playingPath == key) {
            stop()
            return
        }
        stop()
        val next = MediaPlayer()
        try {
            val opened = media.openAudio(key) ?: throw IOException("录音文件缺失或无效")
            opened.use { next.setDataSource(it.descriptor) }
            next.setOnCompletionListener { stop() }
            next.setOnErrorListener { _, _, _ ->
                stop()
                error = "录音无法播放。"
                true
            }
            next.prepare()
            next.start()
        } catch (e: IOException) {
            next.release()
            error = "录音无法播放。"
            return
        } catch (e: IllegalStateException) {
            next.release()
            error = "录音无法播放。"
            return
        }
        player = next
        playingPath = key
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
    val media = LocalPrivateMediaStore.current
    val playback = remember(audioPath, media) { AudioPlayback(media) }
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
                Text(playback.error ?: "语音", style = KnowledgeText.Caption, color = palette.textSecondary)
            }
        }
    )
}
