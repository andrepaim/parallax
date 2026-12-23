package dev.parallax.app

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

private const val WIDTH = 595
private const val HEIGHT = 842
private const val MARGIN = 50
private data class LinkArea(val page: Int, val top: Float, val height: Float, val url: String)

// Android lays out selectable text with fallback fonts. Annotate the exact URL line boxes
// afterwards because PdfDocument has no API for link annotations.
internal suspend fun ResearchBrief.writePdf(context: Context, file: File) {
    val job = coroutineContext
    val ink = Color.rgb(29, 25, 21)
    val blue = Color.rgb(45, 85, 160)
    val detail = Color.rgb(102, 93, 82)
    fun style(font: Int, points: Float, tint: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.resources.getFont(font)
        textSize = points
        color = tint
    }
    val display = style(R.font.newsreader_medium, 28f, ink)
    val heading = style(R.font.newsreader_medium, 20f, ink)
    val label = style(R.font.inter_semibold, 10f, blue)
    val paragraph = style(R.font.newsreader_regular, 14f, ink)
    val small = style(R.font.inter_regular, 10f, detail)
    val url = style(R.font.inter_regular, 10f, blue).apply { isUnderlineText = true }
    val links = mutableListOf<LinkArea>()
    val layout = File.createTempFile("layout-", ".pdf", context.cacheDir)
    try {
        val document = PdfDocument()
        try {
            var page: PdfDocument.Page? = null
            var number = 0
            var y = HEIGHT.toFloat()
            fun newPage() {
                page?.let(document::finishPage)
                page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, ++number).create())
                page!!.canvas.apply {
                    drawText("Parallax", MARGIN.toFloat(), 40f, heading)
                    drawText(number.toString(), WIDTH - 70f, 40f, label)
                    drawLine(MARGIN.toFloat(), 51f, WIDTH - MARGIN.toFloat(), 51f, label)
                }
                y = 69f
            }
            fun block(text: String, paint: TextPaint, gap: Float, keep: Float = 0f, link: String? = null) {
                if (text.isBlank()) return
                val lines = StaticLayout.Builder.obtain(text, 0, text.length, paint, WIDTH - 2 * MARGIN)
                    .setIncludePad(false).setLineSpacing(1f, 1.1f).build()
                // Keep headings with the start of their content. Long passages may span pages.
                val firstLines = if (paint == paragraph) lines.getLineBottom(minOf(1, lines.lineCount - 1)) else lines.height
                if (y + firstLines + keep > HEIGHT - MARGIN) newPage()
                for (i in 0 until lines.lineCount) {
                    val h = (lines.getLineBottom(i) - lines.getLineTop(i)).toFloat()
                    if (y + h > HEIGHT - MARGIN) newPage()
                    val baseline = y + lines.getLineBaseline(i) - lines.getLineTop(i)
                    page!!.canvas.drawText(text, lines.getLineStart(i), lines.getLineEnd(i), MARGIN.toFloat(), baseline, paint)
                    if (link != null) links += LinkArea(number - 1, y, h, link)
                    y += h
                }
                y += gap
            }
            try {
                block(title, display, 8f, 44f)
                block(scope, small, 10f)
                for (section in sections) {
                    y += 12f
                    block(section.heading, heading, 10f, 90f)
                    for (entry in section.entries) {
                        job.ensureActive()
                        block(entry.label, label, 4f, 48f)
                        block(entry.text, paragraph, if (entry.link == null) 11f else 2f)
                        entry.link?.let { block(it, url, 12f, link = it) }
                    }
                }
            } finally {
                page?.let(document::finishPage)
            }
            layout.outputStream().use(document::writeTo)
        } finally {
            document.close()
        }
        job.ensureActive()
        if (links.isEmpty()) {
            layout.copyTo(file, overwrite = true)
            return
        }
        PDFBoxResourceLoader.init(context)
        PDDocument.load(layout).use { pdf ->
            val pages = pdf.pages.toList()
            for (link in links) {
                job.ensureActive()
                pages[link.page].annotations.add(PDAnnotationLink().apply {
                    rectangle = PDRectangle(MARGIN.toFloat(), HEIGHT - link.top - link.height, (WIDTH - 2 * MARGIN).toFloat(), link.height)
                    borderStyle = PDBorderStyleDictionary().apply { width = 0f }
                    action = PDActionURI().apply { uri = link.url }
                })
            }
            pdf.save(file)
        }
    } finally {
        layout.delete()
    }
}
