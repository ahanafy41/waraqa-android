package io.github.ahanafy41.waraqa.service

import io.github.ahanafy41.waraqa.domain.BookMeta
import io.github.ahanafy41.waraqa.storage.BookStore
import java.io.File

interface PageImageRenderer {
    fun renderPage(bookMeta: BookMeta, pageNumber: Int): File
}

fun interface PageAnalyzer {
    suspend fun analyzePage(imagePath: String, pageNumber: Int, configJson: String): String
}

interface BookRepository {
    fun loadMeta(bookId: String): BookMeta?
    fun saveMeta(meta: BookMeta)
    fun loadCompletedPageNumbers(bookId: String): Set<Int>
    fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String)
}

internal class StoreBookRepository(private val bookStore: BookStore) : BookRepository {
    override fun loadMeta(bookId: String): BookMeta? = bookStore.loadMeta(bookId)
    override fun saveMeta(meta: BookMeta) = bookStore.saveMeta(meta)
    override fun loadCompletedPageNumbers(bookId: String): Set<Int> = bookStore.loadCompletedPageNumbers(bookId)
    override fun savePageJson(bookId: String, pageNumber: Int, rawPageJson: String) = bookStore.savePageJson(bookId, pageNumber, rawPageJson)
}
