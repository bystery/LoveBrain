package com.lovebrain.app.domain.port

/**
 * 提示词与 Schema 资产读取端口（fail-closed：缺失或空白由调用边界/实现显式抛错，禁止发空 System Prompt）。
 */
fun interface PromptSourcePort {
    fun read(path: String): String
}

class PromptAssetMissingException(val path: String, cause: Throwable? = null) :
    IllegalStateException("Required prompt/schema asset missing or empty: $path", cause)
