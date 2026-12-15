package com.example.data.repository

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

/**
 * Lightweight zero-dependency PDF text extractor.
 *
 * Replaces pdfbox-android (which pulled ~6.5 MB of BouncyCastle PQC tables, CJK CMaps, and TTF
 * fonts into the release APK) while keeping portfolio statement text extraction functional for
 * uncompressed and FlateDecode PDF content streams. Visual PDF viewing continues to use Android's
 * native [android.graphics.pdf.PdfRenderer].
 */
object PdfTextExtractor {

    fun extractText(context: Context?, file: File): String {
        if (!file.exists() || !file.isFile) return ""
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
        val hexTjRegex = Regex("<([0-9A-Fa-f\\s]{4,})>\\s*(?:Tj|'|\\\")")
        for (m in hexTjRegex.findAll(content)) {
            val decoded = decodePdfHexString(m.groupValues[1]).trim()
            if (decoded.isNotEmpty()) {
                out.appendLine(decoded)
            }
        }
        val tjArrayRegex = Regex("\\[(.*?)\\]\\s*TJ", RegexOption.DOT_MATCHES_ALL)
        val innerTokenRegex = Regex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)|<([0-9A-Fa-f\\s]{2,})>")
        for (arrMatch in tjArrayRegex.findAll(content)) {
            val lineBuf = StringBuilder()
            for (tok in innerTokenRegex.findAll(arrMatch.groupValues[1])) {
                val lit = tok.groupValues[1]
                val hex = tok.groupValues[2]
                if (lit.isNotEmpty()) {
                    lineBuf.append(unescapePdfLiteral(lit))
                } else if (hex.isNotEmpty()) {
                    lineBuf.append(decodePdfHexString(hex))
                }
            }
            val cleaned = lineBuf.toString().trim()
            if (cleaned.isNotEmpty()) {
                out.appendLine(cleaned)
            }
        }
    }

    private fun decodePdfHexString(rawHex: String): String {
        val hex = rawHex.filter { !it.isWhitespace() }
        if (hex.length < 2) return ""
        val padded = if (hex.length % 2 == 1) "${hex}0" else hex
        val bytes = ByteArray(padded.length / 2)
        for (i in bytes.indices) {
            val b = padded.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return ""
            bytes[i] = b.toByte()
        }
        val text = if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else {
            String(bytes, Charsets.ISO_8859_1)
        }
        return text.filter { it == '\n' || it == '\r' || it == '\t' || it.code in 32..126 || it.code == 0x20B9 }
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
