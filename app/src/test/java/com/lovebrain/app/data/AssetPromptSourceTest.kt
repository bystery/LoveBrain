package com.lovebrain.app.data

import com.lovebrain.app.domain.port.PromptAssetMissingException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

class AssetPromptSourceTest {

    @Test
    fun `reads existing non-empty asset text verbatim`() {
        val source = AssetPromptSource { path ->
            assertEquals("prompts/01_reply.md", path)
            ByteArrayInputStream("static system prompt".toByteArray(Charsets.UTF_8))
        }
        assertEquals("static system prompt", source.read("prompts/01_reply.md"))
    }

    @Test
    fun `fails closed when asset is missing`() {
        val source = AssetPromptSource { path -> throw FileNotFoundException(path) }
        assertThrows(PromptAssetMissingException::class.java) {
            source.read("prompts/missing.md")
        }
    }

    @Test
    fun `fails closed when asset is blank`() {
        val source = AssetPromptSource { ByteArrayInputStream("   \n\t ".toByteArray(Charsets.UTF_8)) }
        assertThrows(PromptAssetMissingException::class.java) {
            source.read("prompts/01_reply.md")
        }
    }
}
