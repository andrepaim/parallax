package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.discovery.topic.*
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
internal fun ExplorePage(state: State, explore: Explore, act: (Action) -> Unit, openAccount: () -> Unit) {
    val run = explore.run
    var editing by remember(run?.revision) { mutableStateOf(run == null) }
    val back = {
        if (editing && run != null) editing = false else act(Action.CloseTopics)
    }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Link(if (editing && run != null) "Results" else "Back", back)
            Eyebrow("Explore · Preview")
        }
        Rule()
        key(run?.revision, editing) {
            val scroll = rememberScrollState()
            Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(scroll)
                .padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (editing || run == null) TopicForm(state, explore, act, openAccount)
                else TopicResults(state, run, act) { editing = true }
            }
        }
    }
}

@Composable
private fun TopicForm(state: State, explore: Explore, act: (Action) -> Unit, openAccount: () -> Unit) {
    val last = explore.run?.query
    val today = remember { LocalDate.now(ZoneOffset.UTC) }
    val draft = explore.draft ?: TopicDraft(last?.phrase.orEmpty(), (last?.start ?: today.minusDays(6)).toString(),
        (last?.end ?: today).toString(), last?.language ?: "pt", last?.region ?: "BR", last?.searches ?: 1)
    val (phrase, from, to, language, region, searches) = draft
    fun change(next: TopicDraft) = act(Action.EditTopic(next))
    var review by remember(explore.session, state.connected) { mutableStateOf<TopicQuery?>(null) }
    val query = runCatching { TopicQuery(phrase.trim(), language, region, LocalDate.parse(from),
        LocalDate.parse(to), searches) }.getOrNull()?.takeIf { it.end <= today }

    Headline("Explore a topic")
    Body("Look for reports and official sources. Coverage varies by publisher. Leave out private details.")
    OutlinedTextField(phrase, { change(draft.copy(phrase = it.take(240))) }, label = { Text("Public question or topic") },
        modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5)
    Choice("Language", listOf("pt" to "Português", "en" to "English"), language) { change(draft.copy(language = it)) }
    Choice("Country", listOf("BR" to "Brazil", "US" to "United States"), region) { change(draft.copy(region = it)) }
    key(region) { TrendPicker(region) { change(draft.copy(phrase = it)) } }
    Eyebrow("Publication dates · UTC")
    OutlinedTextField(from, { change(draft.copy(from = it.take(10))) }, label = { Text("From · YYYY-MM-DD") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(to, { change(draft.copy(to = it.take(10))) }, label = { Text("Through · YYYY-MM-DD") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    if (phrase.isNotBlank() && query == null) Body("Check the dates and use one line for the question. End by today.")
    Choice("Search depth", listOf("1" to "Quick", "2" to "Local + national"), searches.toString()) {
        change(draft.copy(searches = it.toInt()))
    }
    Body("Up to $searches ChatGPT web search requests and ${searches * 10} public links. No background searches.")
    if (state.connected) Primary("Review search", { review = query }, Modifier.fillMaxWidth(), query != null)
    else Primary("Connect ChatGPT", openAccount, Modifier.fillMaxWidth())
    review?.let { approved ->
        RequestConfirmation(state, act, title = "Search this topic?", everyTime = true,
            detail = "ChatGPT receives these requests. They may count toward your subscription. Parallax contacts publishers directly to check up to ${approved.searches * 10} links. Language and country are search instructions. Results stay in this session until you open a story or save a topic.\n\n" +
                (0 until approved.searches).joinToString("\n\n") { approved.prompt(it) },
            confirm = "Start search", dismiss = { review = null }) {
            act(Action.SearchTopic(approved, explore.session))
        }
    }
}

@Composable
private fun Choice(label: String, options: List<Pair<String, String>>, value: String, choose: (String) -> Unit) {
    Eyebrow(label)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, name) ->
            FilterChip(value == id, { choose(id) }, { Text(name) }, Modifier.weight(1f))
        }
    }
}

private val sections = mapOf(
    Access.REPORT to "Dated reports", Access.OFFICIAL to "Government and court links",
    Access.UNDATED to "Publication date unknown", Access.OUTSIDE to "Outside your dates",
    Access.COPY to "Possible copies", Access.RESTRICTED to "Access restricted",
    Access.DOCUMENT to "Document links", Access.UNAVAILABLE to "Could not read",
)

@Composable
private fun TopicResults(state: State, run: TopicRun, act: (Action) -> Unit, edit: () -> Unit) {
    val active = run.stage == Stage.SEARCHING
    val selected = state.explore?.selection.orEmpty()
    val reports = run.hits.filter { it.access == Access.REPORT }
    val publishers = reports.filter { it.url in selected }.map { it.publisher }
    Headline(run.query.phrase, size = 28)
    Body("${run.query.start} – ${run.query.end} · ${run.query.language} · ${run.query.region}")
    val progress = when (run.stage) {
        Stage.SEARCHING -> "Checking links · ${run.hits.size} of ${run.candidates}"
        Stage.FAILED -> "Search failed"
        Stage.PARTIAL -> "Partial results"
        Stage.CANCELLED -> "Search cancelled"
        Stage.COMPLETE -> "Search complete"
    }
    Body("$progress · ${run.calls} requests", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (active) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Secondary("Cancel search", { act(Action.CancelTopic) })
        run.hits.mapNotNull { it.article }.forEach { Body(it.title) }
        return
    }
    run.warnings.forEach { Body(it) }
    Secondary("Edit search", edit, Modifier.fillMaxWidth())
    if (run.hits.isEmpty()) return
    Body("${reports.size} dated reports. Missing dates, possible copies and restricted links are shown separately. Check the event and attribution before comparing.")
    if (reports.isNotEmpty()) SaveTopic(state, run, act)
    state.explore?.let { GroupedReports(it, state, act) }
    if (reports.size > 1) Body("Select up to eight other publishers, then open a reference. Review your choices under Compare.")
    for ((type, label) in sections) {
        val group = run.hits.filter { it.access == type }
        if (group.isEmpty()) continue
        Rule(strong = true)
        Headline("$label · ${group.size}", size = 23)
        if (type == Access.OFFICIAL) Body("Identified by domain. Check the issuing body, text and date.")
        for (hit in group) {
            val article = hit.article
            val samePublisher = hit.publisher in publishers
            val selectedHere = hit.url in selected
            val canOpen = type == Access.REPORT && !samePublisher
            Eyebrow(hit.publisher + (hit.date?.let { " · $it" } ?: ""))
            Body(article?.title ?: hit.url, color = LocalPalette.current.ink)
            if (type == Access.OFFICIAL && article == null) Body("Link only · text unavailable")
            hit.copyOf?.let { url -> Body("Overlaps " + run.hits.first { it.url == url }.publisher) }
            if (article != null) {
                Body(article.sentences.firstOrNull().orEmpty().take(240))
                if (type == Access.REPORT && reports.size > 1) {
                    FilterChip(selectedHere, { act(Action.SelectTopic(run.revision, if (selectedHere) selected - hit.url else selected + hit.url)) },
                        { Text(if (selectedHere) "Selected for Compare" else "Add to Compare") },
                        enabled = selectedHere || (!samePublisher && selected.size < 8))
                }
                if (!samePublisher || type != Access.REPORT) {
                    val other = if (canOpen) selected.toList() else emptyList()
                    Secondary(if (other.isEmpty()) "Open and save" else "Open reference · ${other.size} selected",
                        { act(Action.ReadTopic(run.revision, hit.url, other)) }, Modifier.fillMaxWidth())
                }
            }
            Link("Original link", { act(Action.Browse(hit.url)) })
            Rule()
        }
    }
    if (state.error.isNotEmpty()) Body(state.error)
}

@Composable
internal fun TopicComparison(state: State, act: (Action) -> Unit) {
    val plan = state.explore ?: return
    val run = plan.run ?: return
    if (plan.also.isEmpty() || plan.reference != state.story?.seed?.url) return
    var confirm by remember(run.revision) { mutableStateOf(false) }
    Eyebrow("Your reference from Explore")
    if (run.hits.none { it.article == state.story?.seed })
        Body("Your saved comparison uses an earlier version. Check Updates before comparing these reports.")
    Primary("Compare selected reports · ${plan.also.size}", { confirm = true }, Modifier.fillMaxWidth())
    if (confirm) RequestConfirmation(state, act, "Compare these reports?",
        "Parallax will read the selected links again. ChatGPT receives event details and excerpts from the saved reference and these reports. This may count toward your usage. Existing comparison results may change.\n\n" +
            plan.also.joinToString("\n"), "Compare selected", everyTime = true, dismiss = { confirm = false }) {
        act(Action.CompareTopic(run.revision))
    }
}

@Composable
private fun GroupedReports(plan: Explore, state: State, act: (Action) -> Unit) {
    val run = plan.run ?: return
    val reports = remember(run) { EventInputs(run).reports.associateBy { it.url } }
    if (reports.size < 2) return
    var confirm by remember(run.revision) { mutableStateOf(false) }
    plan.groupMessage?.let { Body(it) }
    if (plan.grouping) {
        Body("Checking event passages…")
        Link("Cancel grouping", { act(Action.CancelGroups) })
        return
    }
    if (plan.groups == null) {
        Secondary("Group by event", { confirm = true }, Modifier.fillMaxWidth())
        if (confirm) RequestConfirmation(state, act, "Look for shared events?",
            "One ChatGPT request sends titles, publication dates, publishers and up to 2,400 characters of public passages from each of ${reports.size} dated reports (up to 20 reports). It may count toward your usage. Check the suggested groups before comparing.",
            "Group reports", everyTime = true, dismiss = { confirm = false }) { confirm = false; act(Action.GroupReports(run.revision)) }
        return
    }
    if (plan.beforeSplit != null) Link("Undo separation", { act(Action.UndoSeparation) })
    if (plan.groups.isEmpty()) {
        if (plan.beforeSplit != null) Body("No suggested events remain. All reports are still listed below.")
        return
    }
    Headline("Suggested events", size = 24)
    Body("Check that the action, place and time match. Shared passages can come from one reporting source.")
    plan.groups.forEachIndexed { index, group ->
        var show by remember(group) { mutableStateOf(false) }
        val anchor = reports[group.matches.first().url]?.article ?: return@forEachIndexed
        val passageTitle = anchor.sentences.getOrNull(group.matches.first().sentence) ?: return@forEachIndexed
        ActionRow(passageTitle.take(180), { show = !show }, "Event ${index + 1} · ${group.matches.size} reports · " +
            if (show) "Hide passages" else "Check passages")
        if (show) {
            for (match in group.matches) {
                val hit = reports[match.url] ?: continue
                val passage = hit.article?.sentences?.getOrNull(match.sentence) ?: continue
                Eyebrow("${hit.publisher} · Published ${hit.date}")
                Snippet(passage)
                Link("Separate this report", { act(Action.SeparateReport(match)) })
                val others = group.matches.mapNotNull { reports[it.url] }
                    .filter { it.publisher != hit.publisher }.distinctBy { it.publisher }.take(8).map { it.url }
                Secondary(if (others.isEmpty()) "Open and save" else "Open reference · ${others.size} for Compare",
                    { act(Action.ReadTopic(run.revision, match.url, others)) })
            }
        }
    }
}
