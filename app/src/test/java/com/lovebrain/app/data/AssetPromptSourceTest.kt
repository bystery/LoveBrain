package com.lovebrain.app.data

import com.lovebrain.app.domain.port.PromptAssetMissingException
import com.lovebrain.app.domain.prompt.AssetRegistry
import com.lovebrain.app.model.PromptTask
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
            assertEquals("prompts/01_reply_daily.md", path)
            ByteArrayInputStream("static system prompt".toByteArray(Charsets.UTF_8))
        }
        assertEquals("static system prompt", source.read("prompts/01_reply_daily.md"))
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
            source.read("prompts/01_reply_daily.md")
        }
    }

    @Test
    fun `prompt task asset paths are real files and contain no dead 01_reply path`() {
        // 每个任务显式声明的资产路径必须是真实存在的文件，且不含已删除的 prompts/01_reply.md
        val deadPaths = setOf("prompts/01_reply.md")
        PromptTask.entries.flatMap { it.promptAssetPaths }.forEach { path ->
            assertFalse("dead prompt path must not be referenced: $path", path in deadPaths)
            assertTrue("prompt asset must exist: $path", realAssetSource().read(path).isNotBlank())
        }
        assertEquals(
            "REPLY 必须恰好暴露 daily/flirt 两份 Prompt 资产",
            listOf("prompts/01_reply_daily.md", "prompts/01_reply_flirt.md"),
            PromptTask.REPLY.promptAssetPaths
        )
        assertEquals(
            "AssetRegistry.PROMPT_PATHS 必须与各任务显式资产路径一致",
            PromptTask.entries.flatMap { it.promptAssetPaths },
            AssetRegistry.PROMPT_PATHS
        )
    }

    @Test
    fun `all prompt assets exist and exclude legacy strategy slots and image_summaries`() {        val source = realAssetSource()
        val legacyTokens = listOf(
            "\"tones\"",
            "\"social_moves\"",
            "\"escalation\"",
            "\"directions\"",
            "image_summaries",
            "[图片#N]",
        )

        val dailyPrompt = source.read("prompts/01_reply_daily.md")
        val flirtPrompt = source.read("prompts/01_reply_flirt.md")
        listOf("01_reply_daily.md" to dailyPrompt, "01_reply_flirt.md" to flirtPrompt).forEach { (name, prompt) ->
            assertTrue("$name must contain recommended", prompt.contains("\"recommended\""))
            assertTrue("$name must contain ideas", prompt.contains("\"ideas\""))
            assertTrue("$name must contain text", prompt.contains("\"text\""))
            assertTrue("$name must contain tag", prompt.contains("\"tag\""))
            assertTrue("$name must keep 14 条 ideas", prompt.contains("14 条"))
            legacyTokens.forEach { token ->
                assertFalse("$name should not contain $token", prompt.contains(token))
            }
        }
        assertNotEquals("daily 与 flirt 必须是两份不同 Prompt", dailyPrompt, flirtPrompt)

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
        assertTrue(visionPrompt.contains("`对方：`（左侧气泡）"))
        assertTrue(visionPrompt.contains("`我：`（右侧气泡）"))
        assertTrue(visionPrompt.contains("群聊按气泡上方昵称标注他人发言"))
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
