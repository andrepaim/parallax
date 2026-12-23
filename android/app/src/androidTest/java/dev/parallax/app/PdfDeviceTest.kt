package dev.parallax.app

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import dev.parallax.app.account.ModelCatalog
import dev.parallax.app.ui.DocumentsPage
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class PdfDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val claim = "The Harbor bridge will cost 12 million dollars."
    private val passage = "Funding for Harbor bridge repairs is capped at 12 million dollars."
    private val story = Story(Article("https://press.example/bridge", "Bridge", "press.example", "", listOf(claim)))

    private fun fixture(scanOnly: Boolean = false, encrypted: Boolean = false): ByteArray {
        PDFBoxResourceLoader.init(context)
        val bytes = ByteArrayOutputStream()
        PDDocument().use { document ->
            fun page(draw: PDPageContentStream.() -> Unit) {
                val page = PDPage()
                document.addPage(page)
                PDPageContentStream(document, page).use { it.draw() }
            }
            fun PDPageContentStream.text(line: String) {
                beginText()
                setFont(PDType1Font.HELVETICA, 12f)
                newLineAtOffset(48f, 720f)
                showText(line)
                endText()
            }
            if (!scanOnly) page { text("São Paulo meeting minutes.") }
            page {
                val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.BLUE)
                drawImage(LosslessFactory.createFromImage(document, bitmap), 30f, 30f)
                bitmap.recycle()
            }
            if (!scanOnly) page { text(passage) }
            if (encrypted) document.protect(StandardProtectionPolicy("owner", "reader", AccessPermission()))
            document.save(bytes)
        }
        return bytes.toByteArray()
    }

    @Test fun pickerUriImportedOnceKeepsPhysicalPagesWithoutFileAccess() = runBlocking {
        val directory = File(context.cacheDir, "briefs").apply { mkdirs() }
        val file = File.createTempFile("fixture-", ".pdf", directory)
        val record = try {
            file.writeBytes(fixture())
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.briefs", file, "Minutes.pdf")
            importPdf(context, uri)
        } finally {
            file.delete()
        }
        val restored = decodeStory(encodeStory(story.addDocuments(DocumentResearch(listOf(record), emptyList()))))
        val saved = restored.documents!!.records.single()
        assertEquals("Minutes.pdf", saved.article.title)
        assertEquals(listOf("São Paulo meeting minutes.", passage), saved.article.sentences)
        assertEquals(listOf(1, 3), saved.article.pageNumbers)
        assertEquals("", saved.article.url)
        assertFalse(encodeStory(restored).contains(file.name))
        assertTrue(saved.matches.isEmpty())
    }

    @Test fun scansEncryptedFilesOversizeAndUnreadableInputsExplainRecovery() {
        fun failure(bytes: ByteArray, expected: String) {
            try {
                runBlocking { extractPdf(context, "Test.pdf", bytes.inputStream()) }
                fail("Expected $expected")
            } catch (error: IOException) {
                assertTrue(error.message, error.message.orEmpty().contains(expected))
            }
        }
        failure(fixture(scanOnly = true), "OCR")
        failure(fixture(encrypted = true), "Encrypted")
        val pages = ByteArrayOutputStream()
        PDDocument().use { document ->
            repeat(101) { document.addPage(PDPage()) }
            document.save(pages)
        }
        failure(pages.toByteArray(), "100 pages")
        failure(fixture().copyOf(10 * 1024 * 1024 + 1), "10 MiB")
        failure("Not a PDF".toByteArray(), "Couldn’t open")
    }

    @Test fun pickerCancellationAndSelectionNeverStartComparison() {
        val actions = mutableListOf<Action>()
        val uri = Uri.parse("content://documents/report.pdf")
        var cancel = true
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>,
                    input: I, options: ActivityOptionsCompat?) {
                    val intent = contract.createIntent(context, input)
                    assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
                    assertEquals(listOf("application/pdf"), intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList())
                    if (cancel) dispatchResult(requestCode, Activity.RESULT_CANCELED, null)
                    else dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                }
            }
        }
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                ParallaxTheme { DocumentsPage(State(story = story), null, { actions.add(it) }, {}, {}) }
            }
        }
        ui.onNodeWithText("Import PDF").performScrollTo().performClick()
        ui.runOnIdle { assertTrue(actions.isEmpty()); cancel = false }
        ui.onNodeWithText("Import PDF").performClick()
        ui.runOnIdle { assertEquals(listOf(Action.ImportPdf(uri)), actions) }
    }

    @Test fun archiveExampleRestrictedStoryAndFullLibraryDoNotAcceptImports() {
        val records = List(6) { i -> PdfPassages().apply { add(2, passage) }.record("Council-$i.pdf", 2) }
        val saved = story.addDocuments(DocumentResearch(records, emptyList()))
        val archived = mutableStateOf(true)
        val screen = mutableStateOf(State(story = saved, connected = true))
        ui.setContent {
            ParallaxTheme { DocumentsPage(screen.value, null, { error("Unexpected action") }, {}, {}, archived.value) }
        }
        ui.onNodeWithText("Import PDF").assertDoesNotExist()
        ui.onNodeWithText("Compare PDF with story").assertDoesNotExist()
        ui.onNodeWithText("Remove PDF").assertDoesNotExist()
        ui.runOnIdle {
            archived.value = false
            screen.value = State(story = story.copy(demo = true))
        }
        ui.onNodeWithText("Import PDF").assertDoesNotExist()
        ui.runOnIdle { screen.value = State(story = story.copy(seed = story.seed.copy(restricted = true))) }
        ui.onNodeWithText("Import PDF").assertDoesNotExist()
        ui.runOnIdle { screen.value = State(story = saved) }
        ui.onNodeWithText("Import PDF").assertIsNotEnabled()
    }

    @Test fun readOfflineConfirmModelAndScopeBeforeComparingAndConfirmRemoval() {
        val record = PdfPassages().apply {
            add(1, "First page.")
            add(3, passage)
        }.record("Council.pdf", 3)
        val saved = story.addDocuments(DocumentResearch(listOf(record), emptyList()))
        val screen = mutableStateOf(State(story = saved, catalog = ModelCatalog(listOf("model-a", "model-b")),
            settings = ReaderSettings(preferredModel = "model-b")))
        val actions = mutableListOf<Action>()
        ui.setContent { ParallaxTheme { DocumentsPage(screen.value, null, { actions.add(it) }, {}, {}) } }
        fun tap(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        fun find(text: String) {
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
            tap(text)
        }
        find("Read saved PDF text")
        ui.onNodeWithText("First page.").assertExists()
        tap("Next page")
        ui.onNodeWithText("Page 3 · Jump to page").assertExists()
        ui.onNodeWithText(passage).assertExists()
        ui.onNodeWithContentDescription("Close").performClick()
        ui.onNodeWithText("Compare PDF with story").assertDoesNotExist()
        ui.runOnIdle { screen.value = screen.value.copy(connected = true) }
        find("Compare PDF with story")
        ui.onNodeWithText("model-b", substring = true).assertExists()
        ui.onNodeWithText(claim).assertExists()
        tap("Not now")
        assertTrue(actions.isEmpty())
        find("Compare PDF with story")
        tap("Send and compare")
        assertEquals(Action.ComparePdf(record), actions.single())
        find("Remove PDF")
        ui.onNodeWithText("Keep PDF").performClick()
        assertEquals(1, actions.size)
        find("Remove PDF")
        ui.onNodeWithText("Remove").performClick()
        assertEquals(Action.RemovePdf(record), actions.last())
    }
}
