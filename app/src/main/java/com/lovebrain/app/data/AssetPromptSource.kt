package com.lovebrain.app.data

import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.port.PromptSourcePort
import com.lovebrain.app.util.L
import java.io.InputStream

/**
 * [PromptSourcePort] 的 assets 实现（v1.5 改为 fail-closed：资产缺失或空白时显式抛出 [PromptAssetMissingException]，
 * 严禁静默返回空串导致向模型发送空 System Prompt）。
 */
class AssetPromptSource(private val openAsset: (String) -> InputStream) : PromptSourcePort {

    override fun read(path: String): String {
        val text = try {
            openAsset(path).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            L.e("readAsset missing/failed: $path", e)
            throw PromptAssetMissingException(path, e)
        }
        if (text.isBlank()) {
            L.e("readAsset empty: $path")
            throw PromptAssetMissingException(path)
        }
        return text
    }
}
