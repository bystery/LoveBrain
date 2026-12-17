package com.lovebrain.app.ui.media

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

val LocalPrivateMediaStore = staticCompositionLocalOf<PrivateMediaStorePort> {
    error("PrivateMediaStorePort must be provided by the app shell")
}

@Composable
fun rememberPrivateAvatar(key: String?, maxEdge: Int = 720): ImageBitmap? {
    if (key.isNullOrBlank()) return null
    val store = LocalPrivateMediaStore.current
    return key(store, key, maxEdge) {
        val avatar by produceState<ImageBitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                try {
                    currentCoroutineContext().ensureActive()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    store.openAvatar(key)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                    val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
                    var sample = 1
                    while (longEdge / sample > maxEdge * 2) sample *= 2
                    currentCoroutineContext().ensureActive()
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    store.openAvatar(key)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    android.util.Log.w("PrivateAvatar", "Unable to read a private avatar")
                    null
                }
            }
        }
        avatar
    }
}
