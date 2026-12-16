package com.lovebrain.app.ui.knowledge

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.ui.media.AssetImageCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

sealed interface KnowledgeImageState {
    data object Loading : KnowledgeImageState
    data class Ready(val image: ImageBitmap) : KnowledgeImageState
}

/**
 * assets 图片的进程级内存缓存委托给 [AssetImageCache]（24 MiB LRU + 驻留层，与首页封面共用同一份解码结果）。
 */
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
    val cached = remember(assetPath) { AssetImageCache.get(assetPath) }
    return produceState<KnowledgeImageState>(
        initialValue = cached?.let(KnowledgeImageState::Ready) ?: KnowledgeImageState.Loading,
        key1 = assetPath
    ) {
        if (cached != null) return@produceState
        val image = AssetImageCache.load(assetPath, { context.assets.open(assetPath) }, dispatcher)
        value = KnowledgeImageState.Ready(image)
    }
}

/**
 * 画一张资产图；解码完成前不占位（装饰图晚一帧出现优于画一块假底色）。
 *
 * [alignment] 是裁切 / 对齐时的锚点：默认居中，调用方按展示位需求显式传入。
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
