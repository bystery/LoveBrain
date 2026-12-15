package com.lovebrain.app.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.lovebrain.app.core.designsystem.LoveBrainMotion
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.media.AssetImageCache
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import java.util.Locale

sealed interface AssetImageState {
    data object Loading : AssetImageState

    /**
     * [fromCache] 为真表示这张图来自进程级缓存（切回首页、重组等），未经过异步解码；
     * 为假表示是本组合内首次解码出来的。[AssetImage] 据此决定是否播淡入。
     */
    data class Ready(val image: ImageBitmap, val fromCache: Boolean = false) : AssetImageState
}

/**
 * 从 assets 解码一张图片并缓存（同一路径全进程只解码一次）。
 *
 * Why 走进程级 [AssetImageCache]：首页被底栏 Crossfade 切走时整段组合销毁，原先的 produceState 随之丢弃位图，
 * 切回来又重走 IO 解码、闪一下空白。现在命中缓存时同步就绪（零 IO、零闪烁），未命中才在 IO 线程解码。
 *
 * [retain] 为真时把这张图划入驻留层（首页封面工作集），此后不被知识库的立绘列表挤出 LRU。
 * 驻留只在图真正进了缓存之后才生效，离开组合时解除，工作集随主题 / 人物切换自然更替。
 */
@Composable
fun rememberAssetImage(assetPath: String, retain: Boolean = false): State<AssetImageState> {
    val context = LocalContext.current.applicationContext
    val cached = remember(assetPath) { AssetImageCache.get(assetPath) }
    if (retain) {
        DisposableEffect(assetPath, retain) {
            // 命中时立刻驻留；未命中时由下面的 produceState 在解码写入时原子驻留
            if (cached != null) AssetImageCache.retain(assetPath)
            onDispose { AssetImageCache.release(assetPath) }
        }
    }
    return produceState<AssetImageState>(
        initialValue = cached?.let { AssetImageState.Ready(it, fromCache = true) } ?: AssetImageState.Loading,
        key1 = assetPath,
        key2 = retain
    ) {
        if (cached != null) return@produceState
        val image = AssetImageCache.load(
            assetPath = assetPath,
            open = { context.assets.open(assetPath) },
            retain = retain
        )
        value = AssetImageState.Ready(image)
    }
}

/**
 * 画一张资产图；解码完成前不占位（封面与卡片底图都是装饰，晚一帧出现优于画一块假底色）。
 *
 * 首次解码完成后做一次 150ms 淡入；命中进程级缓存时首帧即 alpha = 1，不重播淡入
 * （切走再切回首页不该看到封面再闪一次）。淡入走 Compose 动画时钟，系统动画比例自动套用。
 *
 * [retain] 透传给 [rememberAssetImage]：封面这类工作集图片传 true，普通装饰图用默认值。
 */
@Composable
fun AssetImage(
    assetPath: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    retain: Boolean = false
) {
    val state = rememberAssetImage(assetPath, retain).value
    if (state is AssetImageState.Ready) {
        // 起点由「这张图是否来自缓存」决定：命中 → 直接 1（不播淡入）；刚解码 → 0（150ms 淡入）
        val alpha = remember(assetPath, state.fromCache) {
            Animatable(if (state.fromCache) 1f else 0f)
        }
        if (!state.fromCache) {
            LaunchedEffect(assetPath, state.fromCache) {
                alpha.animateTo(1f, tween(AssetImageCache.FADE_IN_MS, easing = LoveBrainMotion.StandardEasing))
            }
        }
        Image(
            bitmap = state.image,
            contentDescription = null,
            modifier = modifier.graphicsLayer {
                this.alpha = if (state.fromCache) 1f else alpha.value
            },
            contentScale = contentScale,
            alignment = alignment
        )
    }
}

/** 主题氛围图的 5 个槽位，顺序与 [AssetRegistry.THEME_IMAGE_PATHS] 每主题那一段逐一对应。 */
enum class ThemeArtSlot { ROOM, CHESS, COFFEE, FLOWERS, MOTIF }

/** 主题 × 槽位 → 资产路径；槽位数从注册表自身推导，不在 ui 侧再抄一遍「每主题 5 张」。 */
fun themeArtPath(theme: ThemeId, slot: ThemeArtSlot): String {
    val slotsPerTheme = AssetRegistry.THEME_IMAGE_PATHS.size / ThemeId.entries.size
    return AssetRegistry.THEME_IMAGE_PATHS[ThemeId.entries.indexOf(theme) * slotsPerTheme + slot.ordinal]
}

internal fun mbtiArtPath(type: String?): String? {
    val normalized = type?.trim()?.uppercase(Locale.ROOT) ?: return null
    val index = AssetRegistry.MBTI_TYPES.indexOf(normalized)
    return AssetRegistry.MBTI_IMAGE_PATHS.getOrNull(index)
}

/**
 * 星座中文名 → 资产 key，成对写死。
 * Why 不能像 [mbtiArtPath] 那样直接查表：落盘值是中文名（`04_bg_facts.schema.json` 的枚举），
 * 而 [AssetRegistry.ZODIAC_KEYS] 是字母序英文键——按下标去配会把「白羊座」配上「水瓶座」的图。
 */
private val ZODIAC_ASSET_KEYS = mapOf(
    "白羊座" to "aries", "金牛座" to "taurus", "双子座" to "gemini", "巨蟹座" to "cancer",
    "狮子座" to "leo", "处女座" to "virgo", "天秤座" to "libra", "天蝎座" to "scorpio",
    "射手座" to "sagittarius", "摩羯座" to "capricorn", "水瓶座" to "aquarius", "双鱼座" to "pisces"
)

/** 与 [mbtiArtPath] 同一把尺：只认 schema 枚举内的 12 个中文名，其余一律 null（不画图，不猜）。 */
internal fun zodiacArtPath(name: String?): String? {
    val trimmed = name?.trim() ?: return null
    val key = ZODIAC_ASSET_KEYS[trimmed] ?: return null
    return AssetRegistry.ZODIAC_IMAGE_PATHS.getOrNull(AssetRegistry.ZODIAC_KEYS.indexOf(key))
}

@Composable
internal fun HomePersonAvatar(person: PersonSummary, modifier: Modifier) {
    val image = rememberPrivateAvatar(person.photoPath, maxEdge = 216)
    Box(modifier) {
        if (image == null) {
            AssetImage(
                assetPath = AssetRegistry.roleAvatarPath(person.avatarIndex),
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}
