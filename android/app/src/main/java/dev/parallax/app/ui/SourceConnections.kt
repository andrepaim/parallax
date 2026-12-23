package dev.parallax.app.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SourceConnections(story: Story, act: (Action) -> Unit) {
    var showing by rememberSaveable(story) { mutableStateOf(false) }
    ActionRow("Source connections", { showing = true }, "Check for citations and shared wording")
    if (!showing) return

    val findings by produceState<List<SourceConnection>?>(null, story) {
        value = withContext(Dispatchers.Default) { story.sourceConnections() }
    }
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    fun open(article: Article): (() -> Unit)? = when {
        story.demo -> ({ sample = article })
        article.url.isNotBlank() -> ({ act(Action.Browse(article.url)) })
        else -> null
    }

    // Open at the final height. Replacing a short loading sheet mid-animation
    // changes its anchors while it is moving on older Android versions.
    val connections = findings
    if (connections == null) {
        Body("Checking saved passages…")
        return
    }
    ParallaxSheet("Compare", "Source connections", { showing = false }) {
        if (story.seed.restricted) {
            Body("Only accessible reports are compared here. The original is unavailable.")
            Spacer(Modifier.height(12.dp))
        }
        val summary = when (connections.size) {
            0 -> "No connections detected in the checked passages."
            1 -> "1 possible connection"
            else -> "${connections.size} possible connections"
        }
        Body(summary, color = LocalPalette.current.ink)
        Spacer(Modifier.height(12.dp))
        Body("A credit or shared phrase can point to common reporting. These checks can’t establish independence or prove copying.")
        var visible by rememberSaveable { mutableIntStateOf(6) }
        for (finding in connections.take(visible)) {
            Spacer(Modifier.height(20.dp))
            SectionTitle(when (finding.kind) {
                ConnectionKind.CITATION -> "${finding.first.publisher} cites ${finding.second.publisher}"
                ConnectionKind.SHARED_CREDIT -> "Both credit ${finding.agency}"
                ConnectionKind.WORDING -> "Shared wording"
            })
            QuoteRow(finding.first, finding.firstPassage, open = open(finding.first))
            QuoteRow(finding.second, finding.secondPassage,
                relation = if (finding.kind == ConnectionKind.CITATION) "Cited source" else null,
                open = open(finding.second))
        }
        if (connections.size > visible) Link("Show more connections", { visible += 6 })
        Spacer(Modifier.height(20.dp))
        SectionTitle("What the checks miss")
        Spacer(Modifier.height(8.dp))
        Body("Parallax looks for explicit credits in English and Portuguese and runs of 14 matching words. It can miss other names, translations, paraphrases and uncredited sources.")
        Spacer(Modifier.height(12.dp))
        Body("Checks use up to 80 saved sentences and 10,000 characters per report, skipping very long sentences. Reports excluded as duplicates aren’t included.")
    }
    sample?.let { SourceSheet(it) { sample = null } }
}
