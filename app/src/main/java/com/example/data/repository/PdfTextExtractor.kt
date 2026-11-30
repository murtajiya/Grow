package com.example.data.repository

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.Inflater

object PdfTextExtractor {

    private val pdfBoxInitialized = AtomicBoolean(false)

    fun extractText(context: Context?, file: File): String {
        if (!file.exists() || !file.isFile) return ""

        if (context != null && pdfBoxInitialized.compareAndSet(false, true)) {
            runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
        }

        val pdfBoxText = runCatching {
            PDDocument.load(file).use { doc ->
                val stripper = PDFTextStripper().apply {
                    sortByPosition = true
                }
                stripper.getText(doc)
            }
        }.getOrNull()?.trim().orEmpty()

        if (pdfBoxText.isNotBlank()) return pdfBoxText

        // Lightweight fallback for minimal/synthetic PDF streams
        return runCatching { extractFromRawPdfBytes(file.readBytes()) }.getOrDefault("")
    }

    internal fun extractFromRawPdfBytes(bytes: ByteArray): String {
        val rawLatin1 = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()

        // 1. Extract from decoded content streams (supports FlateDecode & plain text streams)
        val streamStartRegex = Regex("stream\\r?\\n")
        var searchFrom = 0
        while (searchFrom < rawLatin1.length) {
            val startMatch = streamStartRegex.find(rawLatin1, searchFrom) ?: break
            val contentStart = startMatch.range.last + 1
            val endIdx = rawLatin1.indexOf("endstream", contentStart)
            if (endIdx < 0) break

            val streamBytes = bytes.copyOfRange(contentStart, endIdx)
            val decodedText = tryInflate(streamBytes) ?: String(streamBytes, Charsets.ISO_8859_1)
            appendPdfTextOperators(decodedText, out)
            searchFrom = endIdx + 9
        }

        if (out.isBlank()) {
            appendPdfTextOperators(rawLatin1, out)
        }
        return out.toString().trim()
    }

    private fun tryInflate(compressed: ByteArray): String? {
        return runCatching {
            val trimmed = trimTrailingEol(compressed)
            val inflater = Inflater()
            inflater.setInput(trimmed)
            val baos = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    baos.write(buf, 0, count)
                }
            }
            inflater.end()
            if (baos.size() > 0) String(baos.toByteArray(), Charsets.ISO_8859_1) else null
        }.getOrNull()
    }

    private fun trimTrailingEol(data: ByteArray): ByteArray {
        var end = data.size
        while (end > 0 && (data[end - 1] == '\n'.code.toByte() || data[end - 1] == '\r'.code.toByte())) {
            end--
        }
        return if (end == data.size) data else data.copyOf(end)
    }

    private fun appendPdfTextOperators(content: String, out: StringBuilder) {
        val tjRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)\\s*(?:Tj|'|\\\")")
        for (m in tjRegex.findAll(content)) {
            val decoded = unescapePdfLiteral(m.groupValues[1]).trim()
            if (decoded.isNotEmpty()) {
                out.appendLine(decoded)
            }
        }
        val tjArrayRegex = Regex("\\[(.*?)\\]\\s*TJ", RegexOption.DOT_MATCHES_ALL)
        val innerLitRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)")
        for (arrMatch in tjArrayRegex.findAll(content)) {
            val lineBuf = StringBuilder()
            for (lit in innerLitRegex.findAll(arrMatch.groupValues[1])) {
                lineBuf.append(unescapePdfLiteral(lit.groupValues[1]))
            }
            val cleaned = lineBuf.toString().trim()
            if (cleaned.isNotEmpty()) {
                out.appendLine(cleaned)
            }
        }
    }

    private fun unescapePdfLiteral(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    'n' -> { sb.append('\n'); i += 2 }
                    'r' -> { sb.append('\r'); i += 2 }
                    't' -> { sb.append('\t'); i += 2 }
                    'b' -> { sb.append('\b'); i += 2 }
                    'f' -> { sb.append('\u000C'); i += 2 }
                    '(', ')', '\\' -> { sb.append(next); i += 2 }
                    else -> { sb.append(next); i += 2 }
                }
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
