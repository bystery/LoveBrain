package com.lovebrain.app.ui.knowledge

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.lovebrain.app.domain.prompt.AssetRegistry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface KnowledgeImageState {
    data object Loading : KnowledgeImageState
    data class Ready(val image: ImageBitmap) : KnowledgeImageState
}

/**
 * assets 图片的进程内内存缓存。
 *
 * Why 进程级而不是组合级：列表要解码 12 张立绘，图鉴另有 16 张 MBTI 与 12 张星座图。
 * 每次进入组合都重新解码，冷启动时几十次磁盘读会挤占主线程之后的帧；更糟的是这些解码跑在真实
 * [Dispatchers.IO] 上，Robolectric 的 Espresso IdlingResource 等不到它们，直接抛 AppNotIdleException。
 * 缓存命中后重组零 IO，用例也不再依赖真线程池的时序。
 *
 * 不捕获任何异常：资产随包发且由 PromptComposerTest 逐个核对存在性，读不出即是程序错误，让它当场崩。
 */
object KnowledgeImageCache {
    private const val MAX_KIB = 24 * 1024

    private val cache = object : LruCache<String, ImageBitmap>(MAX_KIB) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            value.width * value.height * 4 / 1024
    }

    fun get(assetPath: String): ImageBitmap? = cache.get(assetPath)

    fun put(assetPath: String, image: ImageBitmap) {
        cache.put(assetPath, image)
    }
}

/** 解码调度器：生产恒为 [Dispatchers.IO]，测试经 [LocalKnowledgeImageDispatcher] 注入测试调度器。 */
val LocalKnowledgeImageDispatcher = staticCompositionLocalOf<CoroutineDispatcher> { Dispatchers.IO }

/**
 * 从 assets 解码一张图片并缓存（同一路径全进程只解码一次）。
 *
 * 命中缓存时同步就绪，不挂起；未命中时在 [LocalKnowledgeImageDispatcher] 上解码。
 */
@Composable
fun rememberKnowledgeImage(assetPath: String): State<KnowledgeImageState> {
    val context = LocalContext.current.applicationContext
    val dispatcher = LocalKnowledgeImageDispatcher.current
    val cached = remember(assetPath) { KnowledgeImageCache.get(assetPath) }
    return produceState<KnowledgeImageState>(
        initialValue = cached?.let(KnowledgeImageState::Ready) ?: KnowledgeImageState.Loading,
        key1 = assetPath
    ) {
        if (cached != null) return@produceState
        val bitmap = withContext(dispatcher) {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
        } ?: throw IllegalStateException("asset 解码返回 null：$assetPath")
        val image = bitmap.asImageBitmap()
        KnowledgeImageCache.put(assetPath, image)
        value = KnowledgeImageState.Ready(image)
    }
}

/**
 * 画一张资产图；解码完成前不占位（装饰图晚一帧出现优于画一块假底色）。
 *
 * [alignment] 是裁切 / 对齐时的锚点（CSS `object-position`）：默认居中，调用方按原型的取值显式传入。
 * 它排在参数表末尾并带默认值——既有的位置参数调用（含 `ui/profile`）不需要改。
 */
@Composable
fun KnowledgeAssetImage(
    assetPath: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center
) {
    val state = rememberKnowledgeImage(assetPath).value
    if (state is KnowledgeImageState.Ready) {
        Image(bitmap = state.image, contentDescription = null, modifier = modifier, contentScale = contentScale, alignment = alignment)
    }
}

/** 12 套角色立绘之一。 */
@Composable
fun RoleAvatar(avatarIndex: Int, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop, alignment: Alignment = Alignment.Center) {
    KnowledgeAssetImage(AssetRegistry.roleAvatarPath(avatarIndex), modifier, contentScale, alignment)
}

/** MBTI（[type] 如 "INTJ"）或星座（[key] 如 "leo"）展牌图；[path] 由调用方从注册表取，未选时不画。 */
@Composable
fun CatalogImage(path: String?, modifier: Modifier = Modifier) {
    if (path != null) KnowledgeAssetImage(path, modifier)
}
