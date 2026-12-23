package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.PrimaryRecord

@Composable
internal fun PdfReader(record: PrimaryRecord, initialPage: Int?, close: () -> Unit) {
    val article = record.article
    val pages = remember(article) { article.pageNumbers.orEmpty().distinct() }
    var page by rememberSaveable(article, initialPage) {
        mutableStateOf(initialPage?.takeIf { it in pages } ?: pages.firstOrNull())
    }
    var choosing by remember { mutableStateOf(false) }
    ParallaxSheet("Imported PDF · Origin unverified", article.title, close) {
        article.description?.let { Body(it) }
        if (page == null) {
            Body("No saved pages available.")
            return@ParallaxSheet
        }
        val index = pages.indexOf(page)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box {
                if (pages.size == 1) SectionTitle("Page $page", Modifier.padding(vertical = 12.dp))
                else Link("Page $page · Jump to page", { choosing = true })
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    pages.forEach { number ->
                        DropdownMenuItem(text = { Text("Page $number") }, onClick = {
                            page = number
                            choosing = false
                        })
                    }
                }
            }
            if (index > 0) Link("Previous page", { page = pages[index - 1] })
            if (index < pages.lastIndex) Link("Next page", { page = pages[index + 1] })
        }
        Rule()
        article.sentences.forEachIndexed { i, text ->
            if (article.pageNumbers?.getOrNull(i) == page) Snippet(text, Modifier.padding(top = 12.dp))
        }
    }
}

@Composable
internal fun PdfConsent(
    record: PrimaryRecord, claims: Collection<String>, model: String?, close: () -> Unit, send: () -> Unit
) {
    ParallaxSheet("Compare PDF with story", record.article.title, close) {
        when {
            model == null -> Body("Choose an available ChatGPT model in Settings before comparing.")
            claims.isEmpty() -> Body("No readable claims are available for this comparison.")
            else -> {
                val count = record.article.sentences.size
                val scope = if (count == 1) "one saved passage and its page number"
                    else "all $count saved passages and their page numbers"
                Body("ChatGPT will receive $scope and the story text below using $model. " +
                    "The file and filename stay on this device. This uses your plan.")
                Body("An AI match cannot establish who issued the PDF.", Modifier.padding(vertical = 12.dp))
                Rule()
                SectionTitle("Story text to send", Modifier.padding(top = 12.dp))
                claims.forEach { Snippet(it, Modifier.padding(top = 10.dp)) }
                Spacer(Modifier.height(20.dp))
                Primary("Send and compare", send, Modifier.fillMaxWidth())
            }
        }
        Link("Not now", close, Modifier.fillMaxWidth())
    }
}
