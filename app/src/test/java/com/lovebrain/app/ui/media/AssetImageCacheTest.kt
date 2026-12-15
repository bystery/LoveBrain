package com.lovebrain.app.ui.media

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/**
 * [AssetEvictionStore] 与 [AssetImageCache] 同源淘汰契约的纯 JVM 单测：
 * 不依赖 Robolectric、不依赖 Android 运行时类，也不绑定 Compose `ImageBitmap`；
 * 计重口径与生产完全一致（`宽 × 高 × 4 / 1024` KiB，整数除法），像素尺寸取自真实 assets/images 文件。
 */
class AssetImageCacheTest {

    private data class FakeImage(val width: Int, val height: Int)

    private lateinit var store: AssetEvictionStore<FakeImage>

    private fun rolePortrait(index: Int): Pair<String, FakeImage> =
        "images/roles-${index.toString().padStart(2, '0')}.webp" to FakeImage(1254, 1254)

    private fun themeArt(slot: String): Pair<String, FakeImage> =
        "images/themes-rose-$slot.webp" to FakeImage(438, 173)

    private fun floodLruWithPortraits(range: IntRange) {
        range.forEach { i -> rolePortrait(i).let { (p, img) -> store.put(p, img) } }
    }

    @Before
    fun reset() {
        store = AssetEvictionStore(AssetImageCache.MAX_KIB) { it.width * it.height * 4 / 1024 }
    }

    @Test
    fun `cache hit returns the very same instance and peek does not change LRU order`() {
        val held = (1..4).map { rolePortrait(it) }
        assertNull(store.peek(held[0].first))
        held.forEach { (p, img) -> store.put(p, img) }

        // peek 不刷新访问序：紧接着写入第 5 张时，最久未用的第 1 张仍会被淘汰
        assertSame(held[0].second, store.peek(held[0].first))
        val fifth = rolePortrait(5)
        store.put(fifth.first, fifth.second)
        assertNull("peek 后第 1 张仍为最久未用并被淘汰", store.get(held[0].first))
        assertSame(held[1].second, store.get(held[1].first))
        assertSame(fifth.second, store.get(fifth.first))
    }

    @Test
    fun `24MiB LRU holds only four 6MiB portraits and evicts the least recently used`() {
        // 24 MiB = 24576 KiB；4 张 1254x1254 立绘 24572 KiB 刚好装下
        val held = (1..4).map { rolePortrait(it) }
        held.forEach { (p, img) -> store.put(p, img) }
        // 触碰第 1 张：它成为最近使用，接下来被淘汰的应是第 2 张
        assertSame(held[0].second, store.get(held[0].first))

        val fifth = rolePortrait(5)
        store.put(fifth.first, fifth.second)

        assertSame("最近使用过的第 1 张仍在", held[0].second, store.get(held[0].first))
        assertNull("第 2 张作为最久未用被淘汰", store.get(held[1].first))
        assertSame(fifth.second, store.get(fifth.first))
    }

    @Test
    fun `retained home working set survives a flood of knowledge-base portraits`() {
        // 首页工作集：当前主题 5 张氛围图 + 当前人物立绘
        val working = listOf(themeArt("room"), themeArt("chess"), themeArt("coffee"), themeArt("flowers"), rolePortrait(3))
        working.forEach { (p, img) ->
            store.put(p, img)
            store.retain(p)
        }

        // 知识库列表一屏解码 4 张立绘：LRU 被挤爆，但驻留的首页工作集一张不丢
        floodLruWithPortraits(5..8)

        working.forEach { (p, img) ->
            assertSame("$p 属于首页驻留工作集，不应被挤出", img, store.get(p))
        }
    }

    @Test
    fun `retain uses reference counting so one caller releasing does not evict another active caller`() {
        val shared = rolePortrait(3)
        store.put(shared.first, shared.second)
        store.retain(shared.first)
        store.retain(shared.first)

        floodLruWithPortraits(5..8)
        // 释放一次后仍有另一处持有，必须继续驻留
        store.release(shared.first)
        floodLruWithPortraits(9..12)
        assertSame("仍有一处持有驻留，不应被淘汰", shared.second, store.get(shared.first))

        // 第二次释放归零，回到 LRU 层；此时再灌入新立绘会按最久未用把它挤出
        store.release(shared.first)
        floodLruWithPortraits(13..16)
        assertNull("全部释放后回到 LRU 并按最久未用淘汰", store.get(shared.first))
    }

    @Test
    fun `released key returns to the LRU layer and is evicted once it is the least recently used`() {
        val (path, image) = rolePortrait(3)
        val flood = (5..8).map { rolePortrait(it) }
        store.put(path, image)
        store.retain(path)
        flood.forEach { (p, img) -> store.put(p, img) }
        assertSame("驻留期间不被挤出", image, store.get(path))

        // 离开首页 → 解除驻留：它回到 LRU 层。此时 LRU = 5 张立绘超容，从最久未用起淘汰第 5 张后回到容量内，
        // 第 3 张作为最近使用留下。（断言用的 get 会刷新访问序，故统一放在每步的最后。）
        store.release(path)
        assertSame(image, store.get(path))
        assertNull("最久未用的第 5 张被淘汰", store.get(flood[0].first))

        // 再进一张新立绘：又是 5 张超容，淘汰这一轮最久未用的第 6 张；第 3 张仍在
        val ninth = rolePortrait(9)
        store.put(ninth.first, ninth.second)
        assertNull(store.get(flood[1].first))
        assertSame(ninth.second, store.get(ninth.first))
        assertSame(image, store.get(path))
    }

    @Test
    fun `retain and release are no-ops for keys that are not cached`() {
        store.retain("images/missing.webp")
        store.release("images/missing.webp")
        assertNull(store.get("images/missing.webp"))
        // 之后正常写入仍进入 LRU 层并受容量约束
        val (p, img) = themeArt("room")
        store.put(p, img)
        assertSame(img, store.get(p))
    }

    @Test
    fun `re-putting a retained key keeps it retained with the new value`() {
        val (path, first) = rolePortrait(1)
        store.put(path, first)
        store.retain(path)
        val second = FakeImage(1254, 1254)
        store.put(path, second)

        floodLruWithPortraits(5..8)
        assertSame(second, store.get(path))
    }

    @Test
    fun `size accounting rounds down per image like the old LruCache`() {
        // 口径 `宽×高×4/1024` 整数除法：4 张 1254×1254 立绘 = 24572 KiB ≤ 24576，一张不淘汰
        val held = (1..4).map { rolePortrait(it) }
        held.forEach { (p, img) -> store.put(p, img) }
        held.forEach { (p, img) -> assertSame("$p 仍在容量内，不应被淘汰", img, store.get(p)) }

        // 再进一张 438×173（295 KiB）才会挤出最久未用的那张
        val (art, artImage) = themeArt("room")
        store.put(art, artImage)
        assertNull("第 1 张立绘应被挤出", store.get(held[0].first))
        assertSame(artImage, store.get(art))
    }

    @Test
    fun `single item larger than maxKib does not loop forever during eviction`() {
        val huge = "images/huge.webp" to FakeImage(4096, 4096) // 65536 KiB > 24576 KiB
        store.put(huge.first, huge.second)
        assertSame(huge.second, store.get(huge.first))

        // 再写入一张正常图，旧的巨大图应被淘汰且不卡死
        val room = themeArt("room")
        store.put(room.first, room.second)
        assertNull("超出容量的旧图应被淘汰", store.get(huge.first))
        assertSame(room.second, store.get(room.first))
    }
}
