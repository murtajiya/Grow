package com.example.data.repository

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater
import kotlin.math.abs

/**
 * Lightweight zero-dependency coordinate-aware PDF text extractor.
 *
 * Tracks the PDF graphics transform stack (`q`/`Q`/`cm`) and text matrices (`Tm`/`Td`/`TD`/`T*`)
 * so table-based broker statements (BlinkX / JM Financial, Zerodha, Groww, Upstox, etc.) reconstruct
 * each visual row left-to-right with `" | "` column separators instead of splitting every cell onto
 * its own line. Falls back cleanly to sequential extraction when positioning operators are absent.
 */
object PdfTextExtractor {

    fun extractText(context: Context?, file: File): String {
        if (!file.exists() || !file.isFile) return ""
        return runCatching { extractFromRawPdfBytes(file.readBytes()) }.getOrDefault("")
    }

    internal fun extractFromRawPdfBytes(bytes: ByteArray): String {
        val rawLatin1 = String(bytes, Charsets.ISO_8859_1)
        val out = StringBuilder()

        // Extract from decoded content streams (supports FlateDecode & plain text streams)
        val streamStartRegex = Regex("stream\\r?\\n")
        var searchFrom = 0
        while (searchFrom < rawLatin1.length) {
            val startMatch = streamStartRegex.find(rawLatin1, searchFrom) ?: break
            val contentStart = startMatch.range.last + 1
            val endIdx = rawLatin1.indexOf("endstream", contentStart)
            if (endIdx < 0) break

            val streamBytes = bytes.copyOfRange(contentStart, endIdx)
            val decodedText = tryInflate(streamBytes) ?: String(streamBytes, Charsets.ISO_8859_1)
            val streamLines = extractStreamRows(decodedText)
            if (streamLines.isNotEmpty()) {
                for (line in streamLines) {
                    out.appendLine(line)
                }
            }
            searchFrom = endIdx + 9
        }

        if (out.isBlank()) {
            val fallbackLines = extractStreamRows(rawLatin1)
            for (line in fallbackLines) {
                out.appendLine(line)
            }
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

    private data class Matrix2D(
        val a: Double = 1.0,
        val b: Double = 0.0,
        val c: Double = 0.0,
        val d: Double = 1.0,
        val e: Double = 0.0,
        val f: Double = 0.0
    ) {
        fun multiply(other: Matrix2D): Matrix2D = Matrix2D(
            a = a * other.a + b * other.c,
            b = a * other.b + b * other.d,
            c = c * other.a + d * other.c,
            d = c * other.b + d * other.d,
            e = e * other.a + f * other.c + other.e,
            f = e * other.b + f * other.d + other.f
        )

        fun transformX(x: Double, y: Double): Double = a * x + c * y + e
        fun transformY(x: Double, y: Double): Double = b * x + d * y + f
    }

    private data class PositionedFragment(
        val x: Double,
        val y: Double,
        val text: String,
        val cellId: Int
    )

    private val pdfTokenRegex = Regex(
        """\(([^()\\]*(?:\\.[^()\\]*)*)\)|<([0-9A-Fa-f\s]*)>|\[(.*?)\]\s*TJ|-?\d+(?:\.\d+)?|[A-Za-z*'"]+""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val innerTjTokenRegex = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)|<([0-9A-Fa-f\s]{2,})>""")

    private fun extractStreamRows(content: String): List<String> {
        if (!content.contains("Tj") && !content.contains("TJ") && !content.contains("'")) {
            return emptyList()
        }

        val ctmStack = ArrayDeque<Matrix2D>()
        var ctm = Matrix2D()
        var tm = Matrix2D()
        var tlm = Matrix2D()
        var leading = 12.0
        var inTextBlock = false
        var cellId = 0
        var hasExplicitPositioning = false

        val numStack = ArrayList<Double>(8)
        val fragments = ArrayList<PositionedFragment>(128)
        val sequentialFallback = ArrayList<String>(128)

        fun emitText(raw: String) {
            val cleaned = raw.trim()
            if (cleaned.isEmpty()) return
            sequentialFallback.add(cleaned)
            val m = tm.multiply(ctm)
            fragments.add(
                PositionedFragment(
                    x = m.transformX(0.0, 0.0),
                    y = m.transformY(0.0, 0.0),
                    text = cleaned,
                    cellId = cellId
                )
            )
        }

        for (match in pdfTokenRegex.findAll(content)) {
            val lit = match.groups[1]?.value
            val hex = match.groups[2]?.value
            val tjArr = match.groups[3]?.value

            when {
                lit != null -> {
                    // Wait for operator (Tj / ' / ") — stash decoded via side channel?
                    // Simpler: handle directly via pendingString
                    pendingStrings.add(unescapePdfLiteral(lit))
                }
                hex != null -> {
                    pendingStrings.add(decodePdfHexString(hex))
                }
                tjArr != null -> {
                    val buf = StringBuilder()
                    for (tok in innerTjTokenRegex.findAll(tjArr)) {
                        val tLit = tok.groupValues[1]
                        val tHex = tok.groupValues[2]
                        if (tLit.isNotEmpty()) buf.append(unescapePdfLiteral(tLit))
                        else if (tHex.isNotEmpty()) buf.append(decodePdfHexString(tHex))
                    }
                    emitText(buf.toString())
                    numStack.clear()
                }
                else -> {
                    val tok = match.value
                    val num = tok.toDoubleOrNull()
                    if (num != null) {
                        numStack.add(num)
                        if (numStack.size > 8) numStack.removeAt(0)
                    } else {
                        when (tok) {
                            "q" -> {
                                ctmStack.addLast(ctm)
                                numStack.clear()
                            }
                            "Q" -> {
                                if (ctmStack.isNotEmpty()) ctm = ctmStack.removeLast()
                                cellId++
                                numStack.clear()
                            }
                            "cm" -> {
                                if (numStack.size >= 6) {
                                    val n = numStack.size
                                    val m = Matrix2D(
                                        numStack[n - 6], numStack[n - 5],
                                        numStack[n - 4], numStack[n - 3],
                                        numStack[n - 2], numStack[n - 1]
                                    )
                                    ctm = m.multiply(ctm)
                                    if (abs(m.e) > 0.5 || abs(m.f) > 0.5) {
                                        cellId++
                                        hasExplicitPositioning = true
                                    }
                                }
                                numStack.clear()
                            }
                            "BT" -> {
                                inTextBlock = true
                                tm = Matrix2D()
                                tlm = Matrix2D()
                                numStack.clear()
                            }
                            "ET" -> {
                                inTextBlock = false
                                numStack.clear()
                            }
                            "Tm" -> {
                                if (inTextBlock && numStack.size >= 6) {
                                    val n = numStack.size
                                    tm = Matrix2D(
                                        numStack[n - 6], numStack[n - 5],
                                        numStack[n - 4], numStack[n - 3],
                                        numStack[n - 2], numStack[n - 1]
                                    )
                                    tlm = tm
                                    hasExplicitPositioning = true
                                }
                                numStack.clear()
                            }
                            "Td" -> {
                                if (inTextBlock && numStack.size >= 2) {
                                    val n = numStack.size
                                    val tx = numStack[n - 2]
                                    val ty = numStack[n - 1]
                                    val trans = Matrix2D(1.0, 0.0, 0.0, 1.0, tx, ty)
                                    tlm = trans.multiply(tlm)
                                    tm = tlm
                                    hasExplicitPositioning = true
                                }
                                numStack.clear()
                            }
                            "TD" -> {
                                if (inTextBlock && numStack.size >= 2) {
                                    val n = numStack.size
                                    val tx = numStack[n - 2]
                                    val ty = numStack[n - 1]
                                    leading = -ty
                                    val trans = Matrix2D(1.0, 0.0, 0.0, 1.0, tx, ty)
                                    tlm = trans.multiply(tlm)
                                    tm = tlm
                                    hasExplicitPositioning = true
                                }
                                numStack.clear()
                            }
                            "TL" -> {
                                if (numStack.isNotEmpty()) leading = numStack.last()
                                numStack.clear()
                            }
                            "T*" -> {
                                if (inTextBlock) {
                                    val trans = Matrix2D(1.0, 0.0, 0.0, 1.0, 0.0, -leading)
                                    tlm = trans.multiply(tlm)
                                    tm = tlm
                                    hasExplicitPositioning = true
                                }
                                numStack.clear()
                            }
                            "Tj" -> {
                                if (pendingStrings.isNotEmpty()) {
                                    emitText(pendingStrings.removeAt(pendingStrings.lastIndex))
                                }
                                numStack.clear()
                            }
                            "'", "\"" -> {
                                if (inTextBlock) {
                                    val trans = Matrix2D(1.0, 0.0, 0.0, 1.0, 0.0, -leading)
                                    tlm = trans.multiply(tlm)
                                    tm = tlm
                                }
                                if (pendingStrings.isNotEmpty()) {
                                    emitText(pendingStrings.removeAt(pendingStrings.lastIndex))
                                }
                                numStack.clear()
                            }
                            else -> {
                                numStack.clear()
                            }
                        }
                    }
                }
            }
        }
        pendingStrings.clear()

        if (!hasExplicitPositioning || fragments.isEmpty()) {
            return sequentialFallback
        }

        // Group fragments into visual rows by Y coordinate (within 4.0 pt tolerance)
        val sortedByY = fragments.sortedByDescending { it.y }
        data class RowBucket(var anchorY: Double, val items: MutableList<PositionedFragment>)

        val rows = ArrayList<RowBucket>()
        for (frag in sortedByY) {
            val match = rows.lastOrNull { abs(it.anchorY - frag.y) <= 4.0 }
            if (match != null) {
                match.items.add(frag)
            } else {
                rows.add(RowBucket(frag.y, mutableListOf(frag)))
            }
        }

        val result = ArrayList<String>(rows.size)
        for (row in rows) {
            val ordered = row.items.sortedBy { it.x }
            val line = StringBuilder()
            var prev: PositionedFragment? = null
            for (frag in ordered) {
                val p = prev
                if (p == null) {
                    line.append(frag.text)
                } else {
                    val xGap = frag.x - p.x
                    val newCell = frag.cellId != p.cellId && xGap > 8.0
                    if (newCell || (frag.cellId == p.cellId && xGap > 140.0)) {
                        line.append(" | ")
                    } else if (line.isNotEmpty() && !line.endsWith(" ")) {
                        line.append(' ')
                    }
                    line.append(frag.text)
                }
                prev = frag
            }
            val cleaned = line.toString().trim()
            if (cleaned.isNotEmpty()) {
                result.add(cleaned)
            }
        }
        return result
    }

    // Per-call local buffer avoid: keep as ThreadLocal to remain thread-safe across IO workers
    private val pendingStringsLocal = ThreadLocal.withInitial { ArrayList<String>(4) }
    private val pendingStrings: ArrayList<String> get() = pendingStringsLocal.get() ?: ArrayList()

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
