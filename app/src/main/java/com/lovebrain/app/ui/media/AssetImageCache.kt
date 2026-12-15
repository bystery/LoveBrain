package com.lovebrain.app.ui.media

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * assets 图片的进程级内存缓存：首页封面与图鉴立绘共用同一份解码结果。
 *
 * Why 分两层而不是单个 LruCache：12 张立绘解码后单张约 6 MiB，24 MiB 的 LRU 只容得下 4 张。
 * 知识库列表一屏就能把首页封面挤出去，回到首页又得重走 IO 解码、闪一下空白。
 * - 驻留层：首页封面工作集（当前主题 5 张氛围图 + 当前人物立绘）经 [retain] 声明后不被 LRU 淘汰；
 * - LRU 层：其余按访问序淘汰，容量与计重口径沿用原 KnowledgeImageCache（24 MiB，按解码后字节计）。
 *
 * 同一路径并发未命中只解码一次：后到者等同一把 [Mutex]，拿到锁后再查一次缓存即命中。
 *
 * 不捕获任何异常：资产随包发且由 PromptComposerTest 逐个核对存在性，读不出即是程序错误，让它当场崩。
 */
object AssetImageCache {
    /** LRU 层容量（KiB），与原 KnowledgeImageCache 对齐。 */
    const val MAX_KIB = 24 * 1024

    /** 首次异步解码完成后的一次性淡入时长；缓存命中不走动画。 */
    const val FADE_IN_MS = 150

    private val lock = Any()
    private val store = AssetEvictionStore<ImageBitmap>(MAX_KIB) { it.width * it.height * 4 / 1024 }
    private val loads = Mutex()

    /** 命中返回位图，未命中返回 null。命中时刷新该键的 LRU 访问序。 */
    fun get(assetPath: String): ImageBitmap? = synchronized(lock) { store.get(assetPath) }

    /**
     * 把键划入驻留层：此后不被 LRU 淘汰，也不再占 LRU 容量。键不在缓存时无操作。
     * 按引用计数管理：同一资产可同时被多处组合驻留，需全部释放后才回到 LRU 层。
     */
    fun retain(assetPath: String) {
        synchronized(lock) { store.retain(assetPath) }
    }

    /** 解除一次驻留；计数归零时回到 LRU 层并立即按容量淘汰。键不在缓存时无操作。 */
    fun release(assetPath: String) {
        synchronized(lock) { store.release(assetPath) }
    }

    /**
     * 解码并缓存一张资产图；调用方保证不在主线程上调用。
     *
     * [open] 由调用方提供（ui 层只经 `context.assets` 读资产，不碰文件路径），
     * 在 [dispatcher] 上打开并解码；返回的实例与之后 [get] 到的是同一个对象。
     * [retain] 为真时在同一把锁内原子完成写入与驻留，避免写入后瞬间被并发写入挤出。
     */
    suspend fun load(
        assetPath: String,
        open: () -> InputStream,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        retain: Boolean = false
    ): ImageBitmap {
        peek(assetPath)?.let { cached ->
            if (retain) retain(assetPath)
            return cached
        }
        return loads.withLock {
            peek(assetPath)?.let { cached ->
                if (retain) retain(assetPath)
                return@withLock cached
            }
            val image = withContext(dispatcher) {
                open().use { BitmapFactory.decodeStream(it) }
            }?.asImageBitmap()
                ?: throw IllegalStateException("asset 解码返回 null：$assetPath")
            synchronized(lock) {
                store.put(assetPath, image)
                if (retain) store.retain(assetPath)
            }
            image
        }
    }

    private fun peek(assetPath: String): ImageBitmap? = synchronized(lock) { store.peek(assetPath) }

    /** 写入 LRU 层；键已存在时覆盖并刷新访问序。 */
    fun put(assetPath: String, image: ImageBitmap) {
        synchronized(lock) { store.put(assetPath, image) }
    }

    /** 仅供测试：清空两层。 */
    internal fun clear() {
        synchronized(lock) { store.clear() }
    }
}

/**
 * 两层淘汰内核（纯 Kotlin、不依赖 Android 类，便于纯 JVM 单测）：
 * 驻留的键不被 LRU 淘汰、不计 LRU 容量；其余键按访问序在总量超过 [maxKib] 时从最久未用起淘汰。
 *
 * 计重口径与原 KnowledgeImageCache 的 `LruCache.sizeOf` 一致：`宽 × 高 × 4 / 1024`（KiB，整数除法）。
 * 调用方负责加锁，本类自身不是线程安全的。
 */
internal class AssetEvictionStore<V : Any>(private val maxKib: Int, private val sizeOf: (V) -> Int) {
    private class Entry<V>(
        val value: V,
        val kib: Int,
        var retainCount: Int = 0
    ) {
        val retained: Boolean get() = retainCount > 0
    }

    // 插入序 LinkedHashMap：peek O(1) 只读不刷新序；get 命中时 O(1) 移到末尾更新 LRU 序
    private val entries = LinkedHashMap<String, Entry<V>>(16, 0.75f, false)
    private var lruKib = 0

    /** 命中返回并刷新 LRU 访问序。 */
    fun get(key: String): V? {
        val entry = entries.remove(key) ?: return null
        entries[key] = entry
        return entry.value
    }

    /** 只读查询，不刷新 LRU 访问序（用于 load 路径避免把已有键误提成最近使用）。 */
    fun peek(key: String): V? = entries[key]?.value

    fun put(key: String, value: V) {
        // 覆盖已有键时继承它的驻留计数：驻留是「这个键属于工作集」的属性，不随换值丢失
        val previous = entries.remove(key)
        if (previous != null && !previous.retained) lruKib -= previous.kib
        val entry = Entry(value, sizeOf(value), previous?.retainCount ?: 0)
        entries[key] = entry
        if (!entry.retained) lruKib += entry.kib
        evict()
    }

    fun retain(key: String) {
        val entry = entries[key] ?: return
        if (!entry.retained) lruKib -= entry.kib
        entry.retainCount++
    }

    fun release(key: String) {
        val entry = entries[key] ?: return
        if (!entry.retained) return
        entry.retainCount--
        if (!entry.retained) {
            lruKib += entry.kib
            evict()
        }
    }

    fun clear() {
        entries.clear()
        lruKib = 0
    }

    private fun evict() {
        val iterator = entries.entries.iterator()
        while (lruKib > maxKib && iterator.hasNext()) {
            val entry = iterator.next().value
            if (entry.retained) continue
            // 单张体量本身大于 maxKib 时保留这唯一一项，避免空表死循环
            if (entries.size <= 1) break
            iterator.remove()
            lruKib -= entry.kib
        }
    }
}
