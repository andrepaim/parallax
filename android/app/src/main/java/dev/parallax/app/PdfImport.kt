package dev.parallax.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringWriter
import java.text.BreakIterator
import java.util.Locale
import kotlin.coroutines.CoroutineContext

private const val maxPdfBytes = 10 * 1024 * 1024
internal const val maxImportedPdfs = 6
internal const val maxPdfPages = 100
internal const val maxPdfCharacters = 32_000
internal const val maxPdfPassages = 500
private const val encrypted = "Encrypted PDFs can’t be imported. Choose an unencrypted text PDF."
private const val unavailable = "Couldn’t open this PDF. Choose a readable file you can access."
private const val tooLarge = "This PDF is too large. Choose a file up to 10 MiB and 100 pages."

// Expose only our own errors. Provider and parser messages can contain local paths or document text.
private class PdfProblem(message: String) : IOException(message)

internal suspend fun importPdf(context: Context, uri: Uri): PrimaryRecord = withContext(Dispatchers.IO) {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw IOException(unavailable)
    val resolver = context.contentResolver
    val name = try {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: RuntimeException) { null }
    ensureActive()
    val input = try {
        resolver.openInputStream(uri)
    } catch (_: Exception) { null } ?: throw IOException(unavailable)
    extractPdf(context, name.orEmpty(), input)
}

// Count bytes as they arrive. The picker may return a stream with an unknown or inaccurate length.
private class PdfInput(input: InputStream, private val jobContext: CoroutineContext) : FilterInputStream(input) {
    private var remaining = maxPdfBytes

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        jobContext.ensureActive()
        val count = super.read(buffer, offset, minOf(remaining + 1, length))
        if (count > remaining) throw PdfProblem(tooLarge)
        if (count > 0) remaining -= count
        return count
    }

    override fun read(): Int {
        jobContext.ensureActive()
        val byte = super.read()
        if (byte != -1 && remaining-- == 0) throw PdfProblem(tooLarge)
        return byte
    }
}

internal suspend fun extractPdf(context: Context, name: String, input: InputStream): PrimaryRecord {
    val jobContext = kotlin.coroutines.coroutineContext
    try {
        input.buffered().use { stream ->
            jobContext.ensureActive()
            stream.mark(5)
            if (!"%PDF-".all { stream.read() == it.code }) throw PdfProblem(unavailable)
            stream.reset()
            PDFBoxResourceLoader.init(context)
            val memory = MemoryUsageSetting.setupMainMemoryOnly(24L * 1024 * 1024)
            PDDocument.load(PdfInput(stream, jobContext), memory).use { document ->
                if (document.isEncrypted) throw PdfProblem(encrypted)
                if (document.numberOfPages > maxPdfPages) throw PdfProblem(tooLarge)
                val excerpts = PdfPassages()
                val pageText = StringWriter()
                val stripper = object : PDFTextStripper() {
                    private var characters = 0

                    override fun processPage(page: PDPage) {
                        jobContext.ensureActive()
                        if (currentPageNo > maxPdfPages) throw PdfProblem(tooLarge)
                        if (excerpts.truncated) return
                        characters = 0
                        super.processPage(page)
                        excerpts.add(currentPageNo, pageText.toString())
                        pageText.buffer.setLength(0)
                    }

                    // PDFBox buffers a page before writing. Bound expanded text during parsing too.
                    override fun processTextPosition(text: TextPosition) {
                        jobContext.ensureActive()
                        characters += maxOf(1, text.unicode.length)
                        if (characters > 64_000) throw PdfProblem(tooLarge)
                        super.processTextPosition(text)
                    }
                }
                stripper.sortByPosition = true
                stripper.writeText(document, pageText)
                jobContext.ensureActive()
                return excerpts.record(name, document.numberOfPages)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: PdfProblem) {
        throw IOException(e.message)
    } catch (_: InvalidPasswordException) {
        throw IOException(encrypted)
    } catch (_: NoClassDefFoundError) {
        // Optional PDFBox handlers for certificate-encrypted files are excluded from the app.
        throw IOException("Encrypted or unsupported PDF. Choose an unencrypted text PDF.")
    } catch (_: Exception) {
        throw IOException(unavailable)
    }
}

private val spaces = Regex("""[\s\p{Z}\p{Cc}]+""")

// A passage never crosses a physical page boundary, even when pages contain no selectable text.
internal class PdfPassages {
    private val sentences = mutableListOf<String>()
    private val pages = mutableListOf<Int>()
    private var remaining = maxPdfCharacters
    var truncated = false
        private set

    fun add(page: Int, raw: String) {
        val text = raw.replace(spaces, " ").trim()
        if (text.none(Char::isLetter)) return
        val breaks = BreakIterator.getSentenceInstance(Locale.ROOT)
        breaks.setText(text)
        var start = breaks.first()
        var end = breaks.next()
        while (end != BreakIterator.DONE) {
            // Tables and lists often have no sentence breaks. Keep excerpts within Ask’s input limit.
            while (start < end) {
                val stop = if (end - start <= 2_000) end
                    else text.lastIndexOf(' ', start + 2_000).takeIf { it > start } ?: end
                val passage = text.substring(start, stop).trim()
                if (passage.isNotEmpty()) {
                    if (sentences.size == maxPdfPassages || passage.length > remaining) {
                        truncated = true
                        return
                    }
                    sentences.add(passage)
                    pages.add(page)
                    remaining -= passage.length
                }
                start = stop + 1
            }
            start = end
            end = breaks.next()
        }
    }

    fun record(name: String, pageCount: Int): PrimaryRecord {
        if (sentences.isEmpty()) {
            if (truncated) throw PdfProblem("This PDF’s first passage exceeds 32,000 characters. Try a shorter document.")
            throw PdfProblem("No readable text found. Scans and image-only PDFs need OCR, which Parallax doesn’t provide.")
        }
        val title = name.substringAfterLast('/').substringAfterLast('\\').replace(spaces, " ")
            .replace(Regex("""[\p{Cf}]"""), "").trim().take(180).ifBlank { "Untitled PDF" }
        val description = "Text saved from ${pages.distinct().size} of $pageCount pages." +
            if (truncated) " Excerpt limit reached. Later text was omitted." else ""
        return PrimaryRecord(
            Article("", title, "Imported PDF", "", sentences.toList(), description = description, pageNumbers = pages.toList()),
            RecordKind.IMPORTED_PDF, emptyList()
        )
    }
}
