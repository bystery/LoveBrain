package com.lovebrain.app.ui.media

import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.lovebrain.app.core.designsystem.LbIcons
import com.lovebrain.app.core.designsystem.LoveBrainText
import com.lovebrain.app.core.designsystem.LoveBrainTheme
import com.lovebrain.app.core.designsystem.MotionTokens
import com.lovebrain.app.domain.port.PrivateMediaKey
import com.lovebrain.app.domain.port.PrivateMediaStorePort
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

private const val TAG = "PrivateChatImage"
internal const val PRIVATE_CHAT_LIGHTBOX_TAG = "private_chat_lightbox"
internal const val PRIVATE_CHAT_LIGHTBOX_SUMMARY_TAG = "private_chat_lightbox_summary"
internal const val PRIVATE_CHAT_LIGHTBOX_SUMMARY_MAX_CHARS = 2000
private const val LIGHTBOX_SUMMARY_HEADER = "聊天截图记录"
private const val LIGHTBOX_SUMMARY_SCROLL_HINT = "上下滑动查看完整对话"
private val LIGHTBOX_DIALOGUE_SPEAKER_PREFIXES = listOf("对方：", "我：", "对方:", "我:")
private val LightboxSummaryCollapsedMaxHeight = 180.dp
private val LightboxSummaryFallbackMaxHeight = 112.dp
private val LightboxSummaryShape = RoundedCornerShape(14.dp)
private val LightboxCloseButtonSize = 48.dp

/** 缩略图在连尺寸都探不出时的方块占位边长（图片已失效 / 加载初帧）。 */
private val THUMBNAIL_PLACEHOLDER = 96.dp

/** 归一化灯箱底部对话描述：保留 `\n` 多行换行并按 2000 字上限截断。 */
internal fun normalizeLightboxSummary(summary: String?): String? {
    val normalized = summary
        ?.replace("\r\n", "\n")
        ?.replace('\r', '\n')
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: return null
    if (normalized.length <= PRIVATE_CHAT_LIGHTBOX_SUMMARY_MAX_CHARS) return normalized
    return normalized.take(PRIVATE_CHAT_LIGHTBOX_SUMMARY_MAX_CHARS).trimEnd().takeIf { it.isNotEmpty() }
}

private fun formatLightboxSummaryText(summary: String): AnnotatedString = buildAnnotatedString {
    val speakerColor = Color.White
    val speakerBg = Color.White.copy(alpha = 0.14f)
    val bodyColor = Color.White.copy(alpha = 0.92f)
    val lines = summary.split('\n')
    lines.forEachIndexed { index, line ->
        if (index > 0) append('\n')
        val trimmedStart = line.trimStart()
        val speakerPrefix = LIGHTBOX_DIALOGUE_SPEAKER_PREFIXES.firstOrNull { trimmedStart.startsWith(it) }
        if (speakerPrefix != null) {
            withStyle(SpanStyle(color = speakerColor, fontWeight = FontWeight.SemiBold, background = speakerBg)) {
                append(" $speakerPrefix ")
            }
            withStyle(SpanStyle(color = bodyColor)) {
                append(trimmedStart.removePrefix(speakerPrefix))
            }
        } else {
            withStyle(SpanStyle(color = bodyColor)) {
                append(line)
            }
        }
    }
}

/** 解码调度器：生产恒为 [Dispatchers.IO]，测试可按需注入测试调度器。 */
val LocalPrivateChatImageDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

internal fun isValidPrivateMediaKey(key: String): Boolean =
    key.isNotBlank() && '/' !in key && '\\' !in key && !key.contains("..") &&
        (PrivateMediaKey.isChatMedia(key) || PrivateMediaKey.isAvatar(key))

/** 计算缩略图/大图解码的 2 的幂次下采样倍率，避免小缩略图直接全尺寸解码造成内存抖动。 */
internal fun computeChatInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
    if (maxEdge <= 0 || width <= 0 || height <= 0) return 1
    val longEdge = maxOf(width, height)
    var sample = 1
    while (longEdge / sample > maxEdge * 2) sample *= 2
    return sample
}

/** 按解码后的真实像素尺寸计算缩略图宽高比，钳制极端长图/竖屏比例避免撑高卡片。 */
internal fun computeThumbnailAspectRatio(imageWidth: Int, imageHeight: Int): Float {
    if (imageWidth <= 0 || imageHeight <= 0) return 1f
    return (imageWidth.toFloat() / imageHeight.toFloat()).coerceIn(0.45f, 2.2f)
}

/**
 * 纯 Kotlin 线程安全 LRU 缓存（按 KiB 计重，超出容量时按最近最少使用顺序淘汰）。
 * 单项体积大于总容量时保留该唯一项，避免空表死循环。
 */
internal class ChatImageLruCache<V : Any>(
    private val maxKib: Int,
    private val sizeOf: (V) -> Int
) {
    private val entries = LinkedHashMap<String, V>(16, 0.75f, true)
    private var totalKib = 0

    @Synchronized
    fun get(key: String): V? = entries[key]

    @Synchronized
    fun put(key: String, value: V) {
        val previous = entries.remove(key)
        if (previous != null) totalKib -= sizeOf(previous).coerceAtLeast(0)
        entries[key] = value
        totalKib += sizeOf(value).coerceAtLeast(0)
        evict()
    }

    @Synchronized
    fun remove(key: String) {
        val removed = entries.remove(key) ?: return
        totalKib -= sizeOf(removed).coerceAtLeast(0)
    }

    @Synchronized
    fun removeMatching(predicate: (String) -> Boolean) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (predicate(entry.key)) {
                totalKib -= sizeOf(entry.value).coerceAtLeast(0)
                iterator.remove()
            }
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        totalKib = 0
    }

    @Synchronized
    fun sizeKib(): Int = totalKib

    private fun evict() {
        val iterator = entries.entries.iterator()
        while (totalKib > maxKib && iterator.hasNext()) {
            val entry = iterator.next()
            if (entries.size <= 1) break
            totalKib -= sizeOf(entry.value).coerceAtLeast(0)
            iterator.remove()
        }
    }
}

/** 图片头探测得到的原始像素尺寸，用于缩略图提前占位并复用到像素解码，避免重复打开文件。 */
internal data class ProbedImageSize(val width: Int, val height: Int)

/** 聊天图片进程级轻量 LRU 内存缓存（16 MiB 上限），缩略图与大图按目标边长隔离并按 key 并行去重解码。 */
internal object PrivateChatImageCache {
    const val THUMBNAIL_MAX_EDGE = 480
    const val LIGHTBOX_MAX_EDGE = 1280
    const val MAX_KIB = 16 * 1024
    private const val PROBED_SIZE_MAX_ENTRIES = 256

    private val lru = ChatImageLruCache<ImageBitmap>(MAX_KIB) { it.width * it.height * 4 / 1024 }
    private val probedSizes = object : LinkedHashMap<String, ProbedImageSize>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ProbedImageSize>?): Boolean =
            size > PROBED_SIZE_MAX_ENTRIES
    }
    private val inFlightLock = Any()
    private val inFlight = HashMap<String, CompletableDeferred<ImageBitmap?>>()

    private fun cacheKey(mediaKey: String, maxEdge: Int): String = "$maxEdge:$mediaKey"

    fun get(mediaKey: String, maxEdge: Int): ImageBitmap? = lru.get(cacheKey(mediaKey, maxEdge))

    internal fun getProbedSize(mediaKey: String): ProbedImageSize? = synchronized(probedSizes) {
        probedSizes[mediaKey]
    }

    internal fun putProbedSize(mediaKey: String, size: ProbedImageSize) {
        synchronized(probedSizes) {
            probedSizes[mediaKey] = size
        }
    }

    fun evict(mediaKey: String) {
        lru.remove(cacheKey(mediaKey, THUMBNAIL_MAX_EDGE))
        lru.remove(cacheKey(mediaKey, LIGHTBOX_MAX_EDGE))
        synchronized(probedSizes) {
            probedSizes.remove(mediaKey)
        }
    }

    internal fun clear() {
        lru.clear()
        synchronized(probedSizes) {
            probedSizes.clear()
        }
    }

    suspend fun loadOrDecode(
        mediaKey: String,
        maxEdge: Int,
        decode: suspend () -> ImageBitmap?
    ): ImageBitmap? {
        while (true) {
            currentCoroutineContext().ensureActive()
            get(mediaKey, maxEdge)?.let { return it }
            val key = cacheKey(mediaKey, maxEdge)
            var ownsDecode = false
            val deferred = synchronized(inFlightLock) {
                get(mediaKey, maxEdge)?.let { return it }
                inFlight[key]?.also {
                    ownsDecode = false
                } ?: CompletableDeferred<ImageBitmap?>().also { created ->
                    inFlight[key] = created
                    ownsDecode = true
                }
            }
            if (!ownsDecode) {
                try {
                    return deferred.await()
                } catch (_: CancellationException) {
                    // 首调协程被取消时会传导给共享 deferred；若当前等待者仍活跃则重新接力解码，避免被连带毒化
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                currentCoroutineContext().ensureActive()
                val decoded = decode()
                currentCoroutineContext().ensureActive()
                if (decoded != null) {
                    lru.put(key, decoded)
                }
                synchronized(inFlightLock) {
                    if (inFlight[key] === deferred) {
                        inFlight.remove(key)
                    }
                }
                deferred.complete(decoded)
                return decoded
            } catch (t: Throwable) {
                synchronized(inFlightLock) {
                    if (inFlight[key] === deferred) {
                        inFlight.remove(key)
                    }
                }
                deferred.completeExceptionally(t)
                throw t
            }
        }
    }
}

private sealed interface ChatImageLoadState {
    /** [aspectRatio] 为已探得的宽高比（图片头探测先于像素解码到达）；null 表示尚未探得。 */
    data class Loading(val aspectRatio: Float?) : ChatImageLoadState
    data class Ready(val image: ImageBitmap) : ChatImageLoadState
    data object Unavailable : ChatImageLoadState
}

/** 仅解码图片头拿原始像素尺寸，不分配位图内存；读不出或非法时返回 null。 */
private suspend fun probePrivateChatImageSize(
    store: PrivateMediaStorePort,
    mediaKey: String
): ProbedImageSize? {
    PrivateChatImageCache.getProbedSize(mediaKey)?.let { return it }
    return try {
        currentCoroutineContext().ensureActive()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        store.openChatMedia(mediaKey)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        currentCoroutineContext().ensureActive()
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            ProbedImageSize(bounds.outWidth, bounds.outHeight).also {
                PrivateChatImageCache.putProbedSize(mediaKey, it)
            }
        } else {
            null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        // 与像素解码同一语义：单张私有图读不出属于可恢复状态，交给调用方显示「已失效」占位。
        Log.w(TAG, "Unable to read private chat image bounds")
        null
    }
}

@Composable
private fun rememberPrivateChatImage(
    mediaKey: String,
    maxEdge: Int
): ChatImageLoadState {
    val keyValid = remember(mediaKey) { isValidPrivateMediaKey(mediaKey) }
    if (!keyValid) return ChatImageLoadState.Unavailable
    val store = LocalPrivateMediaStore.current
    val dispatcher = LocalPrivateChatImageDispatcher.current
    val cached = remember(store, mediaKey, maxEdge) {
        PrivateChatImageCache.get(mediaKey, maxEdge)
    }
    val cachedProbed = remember(mediaKey) {
        PrivateChatImageCache.getProbedSize(mediaKey)
    }
    return key(store, mediaKey, maxEdge) {
        val state by produceState<ChatImageLoadState>(
            initialValue = when {
                cached != null -> ChatImageLoadState.Ready(cached)
                cachedProbed != null -> ChatImageLoadState.Loading(
                    aspectRatio = computeThumbnailAspectRatio(cachedProbed.width, cachedProbed.height)
                )
                else -> ChatImageLoadState.Loading(aspectRatio = null)
            },
            key1 = store,
            key2 = mediaKey,
            key3 = maxEdge
        ) {
            if (cached != null) return@produceState
            // 先只读图片头拿尺寸并立刻发布：缩略图在像素到位前就按真实比例占好位，
            // 气泡高度一次到位，不会在解码完成时突然撑开。
            val probed = withContext(dispatcher) {
                probePrivateChatImageSize(store, mediaKey)
            } ?: run {
                value = ChatImageLoadState.Unavailable
                return@produceState
            }
            if (cachedProbed == null) {
                value = ChatImageLoadState.Loading(
                    aspectRatio = computeThumbnailAspectRatio(probed.width, probed.height)
                )
            }
            val loaded = withContext(dispatcher) {
                PrivateChatImageCache.loadOrDecode(mediaKey, maxEdge) {
                    decodePrivateChatImage(store, mediaKey, maxEdge, probed)
                }
            }
            value = if (loaded != null) ChatImageLoadState.Ready(loaded) else ChatImageLoadState.Unavailable
        }
        state
    }
}

private suspend fun decodePrivateChatImage(
    store: PrivateMediaStorePort,
    mediaKey: String,
    maxEdge: Int,
    knownSize: ProbedImageSize? = null
): ImageBitmap? {
    if (maxEdge <= 0 || !isValidPrivateMediaKey(mediaKey)) return null
    return try {
        currentCoroutineContext().ensureActive()
        val size = knownSize ?: run {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            store.openChatMedia(mediaKey)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                ProbedImageSize(bounds.outWidth, bounds.outHeight).also {
                    PrivateChatImageCache.putProbedSize(mediaKey, it)
                }
            } else {
                null
            }
        } ?: return null
        currentCoroutineContext().ensureActive()
        val sample = computeChatInSampleSize(size.width, size.height, maxEdge)
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = store.openChatMedia(mediaKey)?.use {
            BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
        }
        currentCoroutineContext().ensureActive()
        decoded
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Log.w(TAG, "Unable to read private chat image")
        null
    }
}

/**
 * 私有聊天图片缩略图：供悬浮窗消息气泡与知识库聊天气泡共用。
 * 命中 LRU 时同步渲染，未命中在 IO 线程下采样解码至 480px 内。
 *
 * 未命中时先只读图片头探得真实宽高比并立即按该比例占位，再解码像素：
 * 占位与成图走同一套几何规则，缩略图高度一次到位，解码完成不会突然撑开把气泡/底栏顶跳。
 * 尺寸也探不出（或图片已失效）才退回 [THUMBNAIL_PLACEHOLDER] 方块占位。
 */
@Composable
fun PrivateChatThumbnail(
    mediaKey: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    onClick: (() -> Unit)? = null
) {
    val palette = LoveBrainTheme.colors
    val shape = RoundedCornerShape(MotionTokens.RadiusSm)
    val loadState = rememberPrivateChatImage(mediaKey, PrivateChatImageCache.THUMBNAIL_MAX_EDGE)
    val interactiveModifier = if (onClick != null) {
        modifier
            .clip(shape)
            .clickable(
                role = Role.Button,
                onClickLabel = "查看大图",
                onClick = onClick
            )
    } else {
        modifier.clip(shape)
    }
    val imageModifier = when (loadState) {
        is ChatImageLoadState.Ready -> Modifier.aspectRatio(
            computeThumbnailAspectRatio(loadState.image.width, loadState.image.height),
            matchHeightConstraintsFirst = false
        )
        // 已探得真实比例：按它占位，与成图同几何，解码完成不跳高。
        is ChatImageLoadState.Loading -> loadState.aspectRatio?.let { ratio ->
            Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = false)
        } ?: Modifier.size(THUMBNAIL_PLACEHOLDER)
        ChatImageLoadState.Unavailable -> Modifier.size(THUMBNAIL_PLACEHOLDER)
    }

    Box(
        modifier = interactiveModifier
            .then(imageModifier)
            .background(palette.soft)
            .border(1.dp, palette.line, shape),
        contentAlignment = Alignment.Center
    ) {
        when (loadState) {
            is ChatImageLoadState.Ready -> Image(
                bitmap = loadState.image,
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
            is ChatImageLoadState.Loading -> Icon(
                imageVector = LbIcons.Capture,
                contentDescription = contentDescription,
                tint = palette.textHint,
                modifier = Modifier.size(18.dp)
            )
            ChatImageLoadState.Unavailable -> Icon(
                imageVector = LbIcons.Info,
                contentDescription = contentDescription,
                tint = palette.textHint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * 全屏聊天图片灯箱预览：
 * - 默认 `usePopup = true` 供主壳 Activity（知识库）使用，支持点击遮罩、右上角关闭按钮及系统返回键关闭；
 * - 悬浮窗侧传入 `usePopup = false` 直接在宿主顶层容器内渲染非聚焦覆盖层（零 `Popup`、零 `AlertDialog`、
 *   零抢宿主输入法焦点），通过点击遮罩或右上角关闭按钮关闭；
 * - 底部说明区支持最多 [PRIVATE_CHAT_LIGHTBOX_SUMMARY_MAX_CHARS] 字多行「对方：/我：」对话描述，
 *   外层套 `verticalScroll` 与高度上限，避免长对话将大图顶出屏幕外。
 */
@Composable
fun PrivateChatLightbox(
    mediaKey: String,
    summary: String? = null,
    onDismiss: () -> Unit,
    usePopup: Boolean = true,
    modifier: Modifier = Modifier
) {
    val latestOnDismiss by rememberUpdatedState(onDismiss)
    val loadState = rememberPrivateChatImage(mediaKey, PrivateChatImageCache.LIGHTBOX_MAX_EDGE)
    val normalizedSummary = remember(summary) { normalizeLightboxSummary(summary) }
    val surfaceModifier = if (usePopup) {
        modifier.fillMaxSize()
    } else if (modifier == Modifier) {
        Modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp)
    } else {
        modifier
    }

    if (usePopup) {
        Popup(
            alignment = Alignment.Center,
            onDismissRequest = { latestOnDismiss() },
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = false
            )
        ) {
            PrivateChatLightboxSurface(
                loadState = loadState,
                trimmedSummary = normalizedSummary,
                onDismiss = { latestOnDismiss() },
                usePopup = true,
                rootModifier = surfaceModifier
            )
        }
    } else {
        PrivateChatLightboxSurface(
            loadState = loadState,
            trimmedSummary = normalizedSummary,
            onDismiss = { latestOnDismiss() },
            usePopup = false,
            rootModifier = surfaceModifier
        )
    }
}

@Composable
private fun PrivateChatLightboxSurface(
    loadState: ChatImageLoadState,
    trimmedSummary: String?,
    onDismiss: () -> Unit,
    usePopup: Boolean,
    rootModifier: Modifier
) {
    BoxWithConstraints(
        modifier = rootModifier
            .background(Color.Black.copy(alpha = 0.92f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag(PRIVATE_CHAT_LIGHTBOX_TAG)
    ) {
        val topInset = if (usePopup) {
            WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        } else {
            0.dp
        }
        val bottomInset = if (usePopup) {
            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        } else {
            0.dp
        }
        val hasSummary = trimmedSummary != null
        val isLongSummary = trimmedSummary != null && (trimmedSummary.contains('\n') || trimmedSummary.length > 60)
        val summaryMaxHeight = if (isLongSummary) LightboxSummaryCollapsedMaxHeight else LightboxSummaryFallbackMaxHeight
        val summaryMaxHeightPx = with(LocalDensity.current) { summaryMaxHeight.roundToPx() }
        val summaryScrollState = rememberScrollState()
        var summaryExtraHeight by remember(trimmedSummary) { mutableIntStateOf(0) }
        var isSummaryScrollable by remember(trimmedSummary) { mutableStateOf(false) }
        LaunchedEffect(trimmedSummary, summaryScrollState) {
            isSummaryScrollable = summaryScrollState.maxValue > 0
            snapshotFlow { summaryScrollState.maxValue > 0 }.collect { scrollable ->
                isSummaryScrollable = scrollable
            }
        }
        val summaryReserve = when {
            usePopup && !hasSummary -> 64.dp
            usePopup && isLongSummary -> (summaryMaxHeight + summaryExtraHeight.dp + 16.dp).coerceAtMost(maxHeight * 0.42f)
            usePopup -> 136.dp
            !hasSummary -> 16.dp
            isLongSummary -> (summaryMaxHeight + summaryExtraHeight.dp + 10.dp).coerceAtMost(maxHeight * 0.40f)
            else -> 80.dp
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxSize()
                .padding(
                    start = if (usePopup) 16.dp else 12.dp,
                    end = if (usePopup) 16.dp else 12.dp,
                    top = if (usePopup) topInset + 64.dp else 56.dp,
                    bottom = bottomInset + summaryReserve
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            contentAlignment = Alignment.Center
        ) {
            when (loadState) {
                is ChatImageLoadState.Ready -> Image(
                    bitmap = loadState.image,
                    contentDescription = "聊天图片预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
                is ChatImageLoadState.Loading -> Text(
                    text = "图片加载中…",
                    style = LoveBrainText.Body,
                    color = Color.White.copy(alpha = 0.78f)
                )
                ChatImageLoadState.Unavailable -> Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = LbIcons.Info,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "图片已失效或无法读取",
                        style = LoveBrainText.Body,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(
                    top = if (usePopup) topInset + 12.dp else 10.dp,
                    end = if (usePopup) 16.dp else 12.dp
                )
                .size(LightboxCloseButtonSize)
                .clickable(
                    role = Role.Button,
                    onClickLabel = "关闭预览",
                    onClick = onDismiss
                )
                .semantics { contentDescription = "关闭预览" },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(if (usePopup) 40.dp else 36.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = LbIcons.Close,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        if (trimmedSummary != null) {
            val annotatedSummary = remember(trimmedSummary) {
                formatLightboxSummaryText(trimmedSummary)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = if (usePopup) 16.dp else 12.dp,
                        end = if (usePopup) 16.dp else 12.dp,
                        bottom = if (usePopup) bottomInset + 16.dp else 10.dp
                    )
                    .widthIn(max = if (usePopup) 560.dp else 420.dp)
                    .heightIn(max = summaryMaxHeight)
                    .clip(LightboxSummaryShape)
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), LightboxSummaryShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .onSizeChanged { size ->
                        val extra = (size.height - summaryMaxHeightPx).coerceAtLeast(0)
                        if (extra != summaryExtraHeight) {
                            summaryExtraHeight = extra
                        }
                    }
                    .testTag(PRIVATE_CHAT_LIGHTBOX_SUMMARY_TAG)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(summaryScrollState)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = LIGHTBOX_SUMMARY_HEADER,
                            style = LoveBrainText.Caption.copy(fontWeight = FontWeight.Medium),
                            color = Color.White.copy(alpha = 0.68f)
                        )
                        if (isSummaryScrollable) {
                            Text(
                                text = LIGHTBOX_SUMMARY_SCROLL_HINT,
                                style = LoveBrainText.Micro,
                                color = Color.White.copy(alpha = 0.56f)
                            )
                        }
                    }
                    Text(
                        text = annotatedSummary,
                        style = LoveBrainText.Body.copy(lineHeight = 21.sp),
                        color = Color.White.copy(alpha = 0.94f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
