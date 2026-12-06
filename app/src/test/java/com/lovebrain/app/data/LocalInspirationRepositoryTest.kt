package com.lovebrain.app.data

import com.lovebrain.app.domain.port.SettingsStorePort
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 收藏夹点选的仓库层契约：[LocalInspirationRepository.select] 只接受目录内的条目。
 * Why 直接测仓库而不经 ViewModel：未知 id 必须在写入持久化之前就抛出，而不是先落盘再在读取时被回退吞掉。
 */
class LocalInspirationRepositoryTest {

    private var storeCurrentId: String? = null
    private var storeSavedIds: Set<String> = emptySet()
    private val store: SettingsStorePort = mockk()

    private fun repository(): LocalInspirationRepository {
        every { store.inspirationCurrentId } answers { storeCurrentId }
        every { store.inspirationCurrentId = any() } answers { storeCurrentId = firstArg(); Unit }
        every { store.inspirationSavedIds } answers { storeSavedIds }
        every { store.inspirationSavedIds = any() } answers { storeSavedIds = firstArg(); Unit }
        return LocalInspirationRepository(store)
    }

    @Test
    fun `select makes the chosen quote current and persists it`() = runBlocking {
        val repo = repository()
        repo.select("insp_4")
        assertEquals("insp_4", repo.state.first().currentId)
        assertEquals("insp_4", storeCurrentId)
    }

    @Test
    fun `select rejects an unknown id before anything is persisted`() = runBlocking {
        val repo = repository()
        val error = try {
            repo.select("not_in_catalog")
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertEquals("未知的灵感条目 id：not_in_catalog", error?.message)
        assertEquals("坏 id 不得落盘", null, storeCurrentId)
    }
}
