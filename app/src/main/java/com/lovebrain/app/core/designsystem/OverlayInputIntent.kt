package com.lovebrain.app.core.designsystem

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** 文本框已获焦时，宿主可在一次未取消的轻点后重试平台录入焦点。 */
fun Modifier.overlayInputIntent(onInputIntent: (() -> Unit)?): Modifier =
    if (onInputIntent == null) this
    else composed {
        val latestIntent = rememberUpdatedState(onInputIntent)
        pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (waitForUpOrCancellation(PointerEventPass.Initial) != null) latestIntent.value()
            }
        }
    }
