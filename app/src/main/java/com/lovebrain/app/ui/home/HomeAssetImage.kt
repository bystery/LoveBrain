package com.lovebrain.app.ui.home

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.PersonSummary
import com.lovebrain.app.model.ThemeId
import com.lovebrain.app.ui.media.rememberPrivateAvatar
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface AssetImageState {
    data object Loading : AssetImageState
    data class Ready(val image: ImageBitmap) : AssetImageState
}

/**
 * 从 assets 的 images 目录解码并在组合内缓存（同一路径重组不重复解码）。
 *
 * 解码放 [Dispatchers.IO]：封面与立绘是整屏级位图，主线程解码会掉帧。
 * 不捕获任何异常——资产随包发且由 PromptComposerTest 逐个核对存在性，读不出即是程序错误，让它当场崩。
 */
@Composable
fun rememberAssetImage(assetPath: String): State<AssetImageState> {
    val context = LocalContext.current.applicationContext
    return produceState<AssetImageState>(AssetImageState.Loading, assetPath) {
        val bitmap = withContext(Dispatchers.IO) {
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
        } ?: throw IllegalStateException("asset 解码返回 null：$assetPath")
        value = AssetImageState.Ready(bitmap.asImageBitmap())
    }
}

/** 画一张资产图；解码完成前不占位（封面与卡片底图都是装饰，晚一帧出现优于画一块假底色）。 */
@Composable
fun AssetImage(
    assetPath: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center
) {
    val state = rememberAssetImage(assetPath).value
    if (state is AssetImageState.Ready) {
        Image(bitmap = state.image, contentDescription = null, modifier = modifier, contentScale = contentScale, alignment = alignment)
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
