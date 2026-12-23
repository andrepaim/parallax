package dev.parallax.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.app.ActivityOptionsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.text.PDFTextStripper
import dev.parallax.app.ui.BriefPage
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File

class BriefDeviceTest {
    @get:Rule val ui = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val story = Story(Article("https://press.example/article?key=PRIVATE", "City transit", "Press",
        "2025-06-12", listOf("R$ 2 milhões para os ônibus da cidade.")))
    private val authority = "${context.packageName}.briefs"

    @Test fun previewAndCanceledPickerPreserveScopeAndASecondSaveWritesExactMarkdown() {
        var request = 0
        lateinit var intent: Intent
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
                    options: ActivityOptionsCompat?) {
                    request = requestCode
                    intent = contract.createIntent(context, input)
                }
            }
        }
        val stories = mutableStateOf(listOf(story))
        val actions = mutableListOf<Action>()
        var closed = false
        ui.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                ParallaxTheme { BriefPage("Transit", stories.value, { actions.add(it) }, { closed = true }) }
            }
        }
        fun waitFor(text: String) = ui.waitUntil(10_000) {
            ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        fun save() {
            ui.onNodeWithText("Export").performClick()
            ui.onNodeWithText("Markdown").performScrollTo().performClick()
            ui.onNodeWithText("Save file").performScrollTo().performClick()
            ui.waitForIdle()
        }
        waitFor("Export")
        ui.onNodeWithText("Português").performClick()
        waitFor("Exportar")
        ui.onNodeWithText("English").performClick()
        waitFor("Export")
        save()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("text/markdown", intent.type)
        assertEquals("Parallax.md", intent.getStringExtra(Intent.EXTRA_TITLE))
        ui.runOnIdle { owner.activityResultRegistry.dispatchResult(request, Activity.RESULT_CANCELED, null) }
        waitFor("Save canceled.")
        assertFalse(closed)
        assertTrue(actions.isEmpty())
        val folder = File(context.cacheDir, "briefs").apply { mkdirs() }
        val target = File.createTempFile("test-", ".md", folder)
        try {
            val uri = FileProvider.getUriForFile(context, authority, target)
            save()
            ui.runOnIdle { stories.value = listOf(story, story) }
            waitFor("Export")
            ui.runOnIdle { owner.activityResultRegistry.dispatchResult(request, Activity.RESULT_OK, Intent().setData(uri)) }
            waitFor("The brief changed. Review it before saving.")
            assertEquals(0L, target.length())
            save()
            ui.runOnIdle { owner.activityResultRegistry.dispatchResult(request, Activity.RESULT_OK, Intent().setData(uri)) }
            waitFor("Brief saved.")
            assertEquals(researchBrief("Transit", stories.value, false).markdown(), target.readText())
            ui.onNodeWithContentDescription("Back from research brief").performClick()
            ui.runOnIdle { assertTrue(closed) }
        } finally {
            target.delete()
        }
    }

    @Test fun chooserUsesTemporaryReadAccessAndBothFormatsReopen() = runBlocking {
        val brief = researchBrief("Trânsito", List(10) { i ->
            story.copy(seed = story.seed.copy(title = "Transit report $i", url = "https://press.example/article/$i?key=PRIVATE"))
        }, true)
        val leaked = runCatching { FileProvider.getUriForFile(context, authority, File(context.cacheDir, "outside.md")) }
        assertTrue(leaked.isFailure)
        for (format in BriefFormat.entries) {
            val send = requireNotNull(brief.export(context, format, null))
            val uri = requireNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
            try {
                assertEquals(Intent.ACTION_SEND, send.action)
                assertEquals(format.mime, send.type)
                assertEquals("content", uri.scheme)
                assertEquals(authority, uri.authority)
                assertEquals(uri, send.clipData!!.getItemAt(0).uri)
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
                val chooser = Intent.createChooser(send, "Share file")
                assertEquals(Intent.ACTION_CHOOSER, chooser.action)
                assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
                assertEquals(0, chooser.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                assertFalse(uri.toString().contains("PRIVATE"))
                val input = requireNotNull(context.contentResolver.openInputStream(uri))
                input.use {
                    if (format == BriefFormat.MARKDOWN) {
                        assertEquals(brief.markdown(), it.bufferedReader().readText())
                    } else PDDocument.load(it).use { pdf ->
                        assertTrue(pdf.numberOfPages > 1)
                        val text = PDFTextStripper().getText(pdf)
                        assertTrue("Trânsito" in text)
                        assertTrue("ônibus" in text)
                        assertFalse("PRIVATE" in text)
                        val links = pdf.pages.flatMap { page -> page.annotations.filterIsInstance<PDAnnotationLink>() }
                        assertEquals((0..9).map { n -> "https://press.example/article/$n" },
                            links.map { link -> (link.action as PDActionURI).uri })
                    }
                }
            } finally {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }
}
