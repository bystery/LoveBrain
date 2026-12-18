package com.lovebrain.app.data

import com.lovebrain.app.domain.port.PromptAssetMissingException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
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

    private fun realAssetSource(): AssetPromptSource = AssetPromptSource { path ->
        javaClass.classLoader?.getResourceAsStream(path) ?: throw FileNotFoundException(path)
    }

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
    fun `all prompt assets exist and exclude legacy strategy slots and image_summaries`() {
        val source = realAssetSource()
        val legacyTokens = listOf(
            "\"tones\"",
            "\"social_moves\"",
            "\"escalation\"",
            "\"directions\"",
            "image_summaries",
            "[图片#N]",
        )

        val replyPrompt = source.read("prompts/01_reply.md")
        assertTrue(replyPrompt.contains("\"recommended\""))
        assertTrue(replyPrompt.contains("\"ideas\""))
        assertTrue(replyPrompt.contains("\"text\""))
        assertTrue(replyPrompt.contains("\"tag\""))
        assertTrue(replyPrompt.trimEnd().endsWith("}"))
        legacyTokens.forEach { token ->
            assertFalse("01_reply.md should not contain $token", replyPrompt.contains(token))
        }

        val sharePrompt = source.read("prompts/02_share.md")
        assertTrue(sharePrompt.contains("\"results\""))
        assertTrue(sharePrompt.contains("\"text\""))
        assertTrue(sharePrompt.contains("\"path\""))
        assertTrue(sharePrompt.trimEnd().endsWith("}"))
        legacyTokens.forEach { token ->
            assertFalse("02_share.md should not contain $token", sharePrompt.contains(token))
        }

        val guidePrompt = source.read("prompts/03_guide.md")
        assertTrue(guidePrompt.contains("\"defaultAdvice\""))
        assertTrue(guidePrompt.contains("\"topics\""))
        assertTrue(guidePrompt.contains("\"steps\""))
        assertTrue(guidePrompt.contains("\"shareTypes\""))
        assertTrue(guidePrompt.trimEnd().endsWith("}"))
        legacyTokens.forEach { token ->
            assertFalse("03_guide.md should not contain $token", guidePrompt.contains(token))
        }

        val visionPrompt = source.read("prompts/06_vision_parse.md")
        assertTrue(visionPrompt.contains("【画面还原】"))
        assertTrue(visionPrompt.contains("【意思解读】"))
        assertTrue(visionPrompt.contains("私聊左侧气泡=对方，右侧气泡=我"))
        assertTrue(visionPrompt.contains("群聊按气泡上方昵称标注发言人"))
        assertTrue(visionPrompt.contains("纯文本"))
        legacyTokens.forEach { token ->
            assertFalse("06_vision_parse.md should not contain $token", visionPrompt.contains(token))
        }

        // 保留的后台提取 prompt 仍完整可读
        assertTrue(source.read("prompts/04_bg_facts.md").isNotBlank())
        assertTrue(source.read("prompts/05_bg_profile.md").isNotBlank())
    }

    @Test
    fun `real 01_reply schema requires recommended and ideas without legacy slots or image_summaries`() {
        val rawSchema = realAssetSource().read("schemas/01_reply.schema.json")
        val schema = Json.parseToJsonElement(rawSchema).jsonObject
        val properties = schema.getValue("properties").jsonObject
        val required = schema.getValue("required").jsonArray.map { it.jsonPrimitive.content }

        assertEquals(setOf("recommended", "ideas"), properties.keys)
        assertEquals(listOf("recommended", "ideas"), required)
        assertFalse(schema.getValue("additionalProperties").jsonPrimitive.boolean)

        val recommendedProp = properties.getValue("recommended").jsonObject
        assertEquals("string", recommendedProp.getValue("type").jsonPrimitive.content)
        assertEquals(1, recommendedProp.getValue("minLength").jsonPrimitive.int)

        val ideasProp = properties.getValue("ideas").jsonObject
        assertEquals("array", ideasProp.getValue("type").jsonPrimitive.content)
        assertEquals(1, ideasProp.getValue("minItems").jsonPrimitive.int)
        assertFalse("ideas should not pin maxItems", "maxItems" in ideasProp)

        val itemSchema = ideasProp.getValue("items").jsonObject
        assertEquals("object", itemSchema.getValue("type").jsonPrimitive.content)
        val itemProps = itemSchema.getValue("properties").jsonObject
        val itemRequired = itemSchema.getValue("required").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(setOf("text", "tag"), itemProps.keys)
        assertEquals(listOf("text", "tag"), itemRequired)
        assertFalse(itemSchema.getValue("additionalProperties").jsonPrimitive.boolean)
        assertEquals("string", itemProps.getValue("text").jsonObject.getValue("type").jsonPrimitive.content)
        assertEquals(1, itemProps.getValue("text").jsonObject.getValue("minLength").jsonPrimitive.int)
        assertEquals("string", itemProps.getValue("tag").jsonObject.getValue("type").jsonPrimitive.content)

        listOf("tones", "social_moves", "escalation", "directions", "image_summaries").forEach { removed ->
            assertFalse("schema should not contain $removed", rawSchema.contains(removed))
        }
    }
}
