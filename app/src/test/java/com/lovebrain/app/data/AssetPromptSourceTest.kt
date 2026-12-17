package com.lovebrain.app.data

import com.lovebrain.app.domain.port.PromptAssetMissingException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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

    @Test
    fun `real 01_reply prompt and schema assets include optional trailing image_summaries`() {
        val source = AssetPromptSource { path ->
            javaClass.classLoader?.getResourceAsStream(path) ?: throw FileNotFoundException(path)
        }
        val prompt = source.read("prompts/01_reply.md")
        assertTrue(prompt.indexOf("\"directions\"") < prompt.indexOf("\"image_summaries\""))

        val schema = Json.parseToJsonElement(source.read("schemas/01_reply.schema.json")).jsonObject
        val properties = schema.getValue("properties").jsonObject
        val required = schema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        assertEquals("image_summaries", properties.keys.last())
        assertFalse("image_summaries" in required)
        assertEquals("array", properties.getValue("image_summaries").jsonObject.getValue("type").jsonPrimitive.content)
    }
}
