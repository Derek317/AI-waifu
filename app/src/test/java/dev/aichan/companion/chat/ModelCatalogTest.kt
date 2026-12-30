package dev.aichan.companion.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ModelCatalogTest {
    private val models = ModelCatalog.parse(File("src/main/assets/catalog/chat-models.json").readText())

    @Test
    fun `lists E2B first, then E4B`() =
        assertEquals(listOf("gemma-4-e2b", "gemma-4-e4b"), models.map { it.id })

    @Test
    fun `every model is pinned and checkable`() {
        for (model in models) {
            val pinned = Regex("https://huggingface\\.co/litert-community/[\\w.-]+/resolve/[0-9a-f]{40}/[\\w.-]+\\.litertlm")
            assertTrue(model.url, pinned.matches(model.url))
            assertTrue(Regex("[0-9a-f]{64}").matches(model.sha256))
            assertTrue(model.sizeBytes > 1_000_000_000 && model.minRamGb >= 6 && model.license == "Apache-2.0")
        }
    }

    @Test
    fun `an 8 GB phone counts as 8 GB although it reports less`() {
        assertEquals(8, ModelStore.ramGb(7_900_000_000))
        assertEquals(6, ModelStore.ramGb(5_800_000_000))
    }

    @Test
    fun `starts with E4B from 8 GB and E2B below, but never leaves a model that is already here`() {
        val (e2b, e4b) = models
        fun pick(ramGb: Int, vararg complete: ChatModel, partial: List<ChatModel> = emptyList()) =
            ModelStore.defaultModel(models, complete.toList(), partial, ramGb)
        assertEquals(listOf(e2b, e2b, e4b, e4b), listOf(4, 6, 8, 12).map { pick(it) })
        assertEquals(e2b, pick(12, e2b))
        assertEquals(e4b, pick(6, e4b))
        assertEquals(e2b, pick(12, e2b, partial = listOf(e4b)))
        assertEquals(e2b, pick(12, partial = listOf(e2b)))
        assertEquals(listOf(e2b, e4b), listOf(6, 8).map { pick(it, e2b, e4b) })
    }

    @Test
    fun `missing storage counts what is already downloaded`() {
        assertEquals(0, ModelStore.missingSpace(size = 2_000_000_000, have = 1_900_000_000, free = 700_000_000))
        assertEquals(1_800_000_000, ModelStore.missingSpace(size = 2_000_000_000, have = 0, free = 700_000_000))
    }
}
