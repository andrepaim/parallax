package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.parallax.app.AutoAnalysis
import dev.parallax.app.State

private val draftSaver = listSaver<AutoAnalysis?, Boolean>(
    save = { if (it == null) emptyList() else listOf(it.compare, it.perspectives, it.documents, it.publishers) },
    restore = { AutoAnalysis(compare = it[0], perspectives = it[1], documents = it[2], publishers = it[3]) }
)

@Composable
internal fun AutomaticSettings(state: State, save: (AutoAnalysis) -> Unit) {
    val options = state.settings.automatic
    var draft by rememberSaveable(stateSaver = draftSaver) { mutableStateOf<AutoAnalysis?>(null) }

    Headline("Automatic analysis", Modifier.padding(top = 24.dp, bottom = 8.dp), size = 24)
    Body("Share or paste a public article or X link. With ChatGPT connected, analysis runs only the first time you open it.")
    AnalysisSwitch("Analyze new links", options.enabled) { enabled ->
        if (enabled) draft = options else save(options.copy(enabled = false))
    }
    if (options.enabled) {
        Surface(color = LocalPalette.current.sheet, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                AnalysisSteps(options) { save(it.copy(enabled = it.hasSteps)) }
            }
        }
        Body("Changing these settings stops running and queued analyses. Completed results stay saved.", Modifier.padding(top = 12.dp))
    }
    Spacer(Modifier.height(16.dp))

    draft?.let { selection ->
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "your selected model"
        ParallaxSheet("Automatic analysis", "Analyze new links?", { draft = null }) {
            Body("When you open a new link, Parallax can send URLs, headlines, dates, domains and excerpts " +
                "to ChatGPT for web searches and analysis without asking again.")
            Body("Each request uses $model and counts toward your plan. Publisher profiles can add many requests.",
                Modifier.padding(vertical = 12.dp))
            Body("Pasted article or post text, private notes, highlight markers and imported PDFs are excluded. " +
                "Questions and passage explanations stay manual.")
            SectionTitle("Choose at least one task", Modifier.padding(top = 16.dp))
            AnalysisSteps(selection) { draft = it }
            Primary("Turn on", {
                save(selection.copy(enabled = true))
                draft = null
            }, Modifier.fillMaxWidth().padding(top = 16.dp), enabled = selection.hasSteps)
            Link("Not now", { draft = null }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun AnalysisSteps(options: AutoAnalysis, change: (AutoAnalysis) -> Unit) {
    AnalysisSwitch("Compare coverage", options.compare) {
        change(options.copy(compare = it, perspectives = it && options.perspectives))
    }
    Rule()
    AnalysisSwitch("Perspectives", options.perspectives, "Requires Compare coverage") {
        change(options.copy(perspectives = it, compare = it || options.compare))
    }
    Rule()
    AnalysisSwitch("Find primary sources", options.documents) {
        change(options.copy(documents = it))
    }
    Rule()
    val publishers = if (options.compare) "Original publisher and up to 8 others from the comparison"
        else "Original publisher only"
    AnalysisSwitch("Publisher profiles", options.publishers, publishers) {
        change(options.copy(publishers = it))
    }
}

@Composable
private fun AnalysisSwitch(label: String, checked: Boolean, detail: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.detail)
        }
        Switch(checked, onCheckedChange = null)
    }
}
