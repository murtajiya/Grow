package com.example.data.repository

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.data.local.PortfolioPdfDao
import com.example.data.local.PortfolioPdfEntity
import com.example.domain.model.PortfolioPdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

open class PortfolioPdfRepository(
    private val context: Context,
    private val dao: PortfolioPdfDao
) {
    private val pdfDirectory: File
        get() = File(context.applicationContext.filesDir, PDF_SUBDIR).apply { mkdirs() }

    open fun observePdfs(): Flow<List<PortfolioPdfDocument>> {
        return dao.observeAll().map { entities -> entities.map { it.toDomain() } }
    }

    open suspend fun attachFromUri(uri: Uri): Result<PortfolioPdfDocument> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.applicationContext.contentResolver
            val resolvedName = queryDisplayName(uri)
                ?.takeIf { it.isNotBlank() }
                ?: "Portfolio_${System.currentTimeMillis()}.pdf"
            val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Could not open selected PDF file.")
            attachFromBytesInternal(resolvedName, bytes)
        }
    }

    open suspend fun attachFromBytes(
        fileName: String,
        bytes: ByteArray
    ): Result<PortfolioPdfDocument> = withContext(Dispatchers.IO) {
        runCatching {
            attachFromBytesInternal(fileName, bytes)
        }
    }

    open suspend fun extractText(document: PortfolioPdfDocument): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            PdfTextExtractor.extractText(context, File(document.localFilePath))
        }
    }

    open suspend fun deletePdf(id: String) = withContext(Dispatchers.IO) {
        val existing = dao.getById(id)
        if (existing != null) {
            runCatching { File(existing.localFilePath).delete() }
        }
        dao.deleteById(id)
    }

    private suspend fun attachFromBytesInternal(
        rawFileName: String,
        bytes: ByteArray
    ): PortfolioPdfDocument {
        if (bytes.isEmpty()) {
            throw IllegalArgumentException("Selected PDF file is empty.")
        }
        val cleanName = rawFileName.trim()
            .ifEmpty { "Portfolio_${System.currentTimeMillis()}.pdf" }
            .let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }

        val now = System.currentTimeMillis()
        val id = "pdf_${now}_${UUID.randomUUID().toString().take(6)}"
        val destFile = File(pdfDirectory, "$id.pdf")
        destFile.writeBytes(bytes)

        val pageCount = countPdfPages(destFile)
        if (pageCount <= 0) {
            destFile.delete()
            throw IllegalArgumentException("Selected file is not a valid readable PDF.")
        }

        val doc = PortfolioPdfDocument(
            id = id,
            fileName = cleanName,
            localFilePath = destFile.absolutePath,
            fileSizeBytes = destFile.length(),
            pageCount = pageCount,
            addedAtMillis = now
        )
        dao.upsert(PortfolioPdfEntity.fromDomain(doc))
        return doc
    }

    private fun countPdfPages(file: File): Int {
        val hasPdfHeader = runCatching {
            file.inputStream().use { input ->
                val header = ByteArray(5)
                val read = input.read(header)
                read >= 4 && header[0] == '%'.code.toByte() &&
                    header[1] == 'P'.code.toByte() &&
                    header[2] == 'D'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
        if (!hasPdfHeader) return 0

        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.pageCount.coerceAtLeast(1)
                }
            }
        }.getOrDefault(1)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.applicationContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private companion object {
        const val PDF_SUBDIR = "portfolio_pdfs"
    }
}
