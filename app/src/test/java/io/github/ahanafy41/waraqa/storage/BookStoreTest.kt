package io.github.ahanafy41.waraqa.storage

import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.domain.BookSourceType
import io.github.ahanafy41.waraqa.domain.OcrConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookStoreTest {
    @get:Rule
    val sandboxRule = TemporaryFolder()

    @Test
    fun createAndListBooksSanitizeTitlesAndSortNewestFirst() {
        val store = BookStore(sandboxRule.root)
        val older = store.createBook(sampleMeta("book-old", "  مقدمة ../ ابن خلدون  ", 1000L))
        val newer = store.createBook(sampleMeta("book-new", "صحيح البخاري", 2000L))

        assertEquals("مقدمة ابن خلدون", older.title)
        val books = store.listBooks()
        assertEquals(listOf(newer.bookId, older.bookId), books.map { it.bookId })
    }

    @Test
    fun saveAndLoadPageJsonSupportsAtomicReadAndIgnoresUpstreamPayload() {
        val store = BookStore(sandboxRule.root)
        store.createBook(sampleMeta("book-1", "كتاب", 1000L))
        val rawPage = """
            {"ok":true,"pageNumber":3,"width":1000,"height":1500,
             "upstreamPage":{"lines":[]},
             "uiBlocks":[{"rawRole":"HEADING","roleAr":"عنوان","lines":["الفصل الأول"]}]}
        """.trimIndent()

        store.savePageJson("book-1", 3, rawPage)
        store.savePageJson("book-1", 1, """{"ok":true,"pageNumber":1,"uiBlocks":[]}""")

        assertEquals(setOf(1, 3), store.loadCompletedPageNumbers("book-1"))
        val loaded = store.loadUiPage("book-1", 3)
        assertNotNull(loaded)
        assertEquals(3, loaded!!.pageNumber)
        assertEquals("عنوان", loaded.uiBlocks.first().roleAr)
        assertEquals(listOf("الفصل الأول"), loaded.uiBlocks.first().lines)
        assertNull(store.loadUiPage("book-1", 99))
    }

    @Test
    fun updateReadingPositionAndDeleteBookCleanExports() {
        val store = BookStore(sandboxRule.root)
        store.createBook(sampleMeta("book-del", "كتاب للحذف", 1000L))
        val exportFile = File(store.exportsDir("book-del"), "book.txt")
        exportFile.parentFile?.mkdirs()
        exportFile.writeText("sample")

        val updated = store.updateReadingPosition("book-del", pageNumber = 4, lineIndex = 7, nowEpochMs = 5000L)
        assertNotNull(updated)
        assertEquals(4, updated!!.lastReadPage)
        assertEquals(7, updated.lastReadLineIndex)
        assertEquals(5000L, updated.updatedAtEpochMs)

        assertTrue(store.deleteBook("book-del"))
        assertFalse(store.bookDir("book-del").exists())
        assertFalse(exportFile.exists())
        assertNull(store.loadMeta("book-del"))
    }

    @Test
    fun invalidBookIdRejectsPathTraversal() {
        val store = BookStore(sandboxRule.root)

        assertThrows(SecurityException::class.java) { store.bookDir("../escape") }
        assertThrows(SecurityException::class.java) { store.bookDir("nested/path") }
        assertThrows(SecurityException::class.java) { store.savePageJson("..", 1, "{}") }
    }

    @Test
    fun settingsStoreFallsBackOnCorruptJsonAndEmitsExactEngineConfigKeys() {
        assertEquals(OcrConfig(), SettingsStore.decodeConfig("{not-valid-json"))
        val customConfig = OcrConfig(
            recognizerFile = "v1-int8.onnx",
            useLayout = false,
            noEnglish = true,
            pageSeparator = "=== {page} ===",
        )
        val roundTripped = SettingsStore.decodeConfig(SettingsStore.encodeConfig(customConfig))
        assertEquals(customConfig, roundTripped)

        val engineJson = SettingsStore.toEngineConfigJson(
            config = customConfig,
            modelsDir = File(sandboxRule.root, "models/v1"),
            arabicFontPath = "/data/fonts/NotoNaskhArabic-Regular.ttf",
        )
        val parsed = Json.parseToJsonElement(engineJson).jsonObject
        val expectedKeys = setOf(
            "modelsDir", "recognizerFile", "useLayout", "useTables", "useCouplets",
            "noEnglish", "pageBreaks", "pageSeparator", "fullPage", "noCrop",
            "noSplit", "customModelPath", "customLayoutPath", "arabicFontPath", "executionProvider",
        )
        assertEquals(expectedKeys, parsed.keys)
        assertEquals("v1-int8.onnx", parsed["recognizerFile"]!!.jsonPrimitive.content)
        assertFalse(parsed["useLayout"]!!.jsonPrimitive.boolean)
        assertTrue(parsed["noEnglish"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun uiPageCacheServesHitsInvalidatesOnSaveDeleteAndPersistsPosition() {
        val store = BookStore(sandboxRule.root)
        store.createBook(sampleMeta("book-cache", "كتاب كاش", 1000L))
        val first = """{"ok":true,"pageNumber":1,"uiBlocks":[{"rawRole":"BODY","roleAr":"نص","lines":["أول"]}]}"""
        val second = """{"ok":true,"pageNumber":1,"uiBlocks":[{"rawRole":"BODY","roleAr":"نص","lines":["ثان"]}]}"""
        store.savePageJson("book-cache", 1, first)
        assertEquals(listOf("أول"), store.loadUiPage("book-cache", 1)!!.uiBlocks.first().lines)
        File(store.bookDir("book-cache"), "pages/page_0001.json").writeText(second)
        assertEquals(listOf("أول"), store.loadUiPage("book-cache", 1)!!.uiBlocks.first().lines)
        store.savePageJson("book-cache", 1, second)
        assertEquals(listOf("ثان"), store.loadUiPage("book-cache", 1)!!.uiBlocks.first().lines)
        for (page in 2..17) {
            store.savePageJson("book-cache", page, """{"ok":true,"pageNumber":$page,"uiBlocks":[]}""")
            assertNotNull(store.loadUiPage("book-cache", page))
        }
        File(store.bookDir("book-cache"), "pages/page_0001.json").delete()
        assertNull(store.loadUiPage("book-cache", 1))
        store.updateReadingPosition("book-cache", pageNumber = 5, lineIndex = 9, nowEpochMs = 3000L)
        val reloaded = store.loadMeta("book-cache")
        assertEquals(5, reloaded!!.lastReadPage)
        assertEquals(9, reloaded.lastReadLineIndex)
        assertTrue(store.deleteBook("book-cache"))
        assertNull(store.loadUiPage("book-cache", 17))
    }

    private fun sampleMeta(bookId: String, title: String, updatedAt: Long): BookMeta = BookMeta(
        bookId = bookId,
        title = title,
        sourceType = BookSourceType.PDF,
        totalPages = 10,
        createdAtEpochMs = updatedAt,
        updatedAtEpochMs = updatedAt,
    )
}
