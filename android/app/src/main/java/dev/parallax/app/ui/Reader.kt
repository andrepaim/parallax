package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State
import dev.parallax.app.companion.Entity
import dev.parallax.app.companion.entityIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt
import kotlinx.coroutines.withContext

private enum class ReaderTab(val label: String) {
    ARTICLE("Article"), COMPARE("Compare"), OVERVIEW("Overview"), ASK("Ask")
}

private enum class ReaderMenu { OPTIONS, SIZE, PASSAGES, HIGHLIGHTS, ORGANIZE, PASTE_POST }

@Composable
private fun ReaderBar(publisher: String, showSize: Boolean, home: () -> Unit, profile: () -> Unit, open: (ReaderMenu) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = home) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to home", tint = p.ink)
        }
        Text(publisher, Modifier.weight(1f).clickable(onClickLabel = "Publisher profile", onClick = profile)
            .padding(vertical = 14.dp), color = p.ink, fontFamily = Inter,
            fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (showSize) {
            IconButton(onClick = { open(ReaderMenu.SIZE) }) {
                Text("Aa", Modifier.clearAndSetSemantics { contentDescription = "Change reading size" },
                    color = p.ink, fontFamily = Inter, fontSize = 18.sp, maxLines = 1, letterSpacing = (-.6).sp)
            }
        }
        IconButton(onClick = { open(ReaderMenu.OPTIONS) }) {
            Icon(Icons.Filled.MoreVert, "Reading options", tint = p.ink)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReaderTabs(current: ReaderTab, select: (ReaderTab) -> Unit) {
    val p = LocalPalette.current
    val tabs: @Composable () -> Unit = {
        ReaderTab.entries.forEach { tab ->
            val active = current == tab
            Tab(selected = active, onClick = { select(tab) }, modifier = Modifier.heightIn(min = 48.dp),
                selectedContentColor = p.blue, unselectedContentColor = p.detail) {
                Text(tab.label, fontFamily = Inter, fontSize = 14.sp, maxLines = 1,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
    val indicator: @Composable TabIndicatorScope.() -> Unit = {
        Box(Modifier.tabIndicatorOffset(current.ordinal), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth(.7f).height(3.dp).background(p.blue, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 330.dp * LocalDensity.current.fontScale) {
            SecondaryScrollableTabRow(current.ordinal, containerColor = p.reading, edgePadding = 8.dp,
                minTabWidth = 88.dp * LocalDensity.current.fontScale, indicator = indicator, divider = {}, tabs = tabs)
        } else {
            SecondaryTabRow(current.ordinal, Modifier.padding(horizontal = 15.dp), containerColor = p.reading,
                indicator = indicator, divider = {}, tabs = tabs)
        }
    }
    Rule()
}

private class PassageTarget {
    val position = BringIntoViewRequester()
    val focus = FocusRequester()
}

@Composable
internal fun Reader(state: State, act: (Action) -> Unit, openAccount: () -> Unit, openSettings: () -> Unit) {
    val story = state.story ?: return
    val seed = story.seed
    val publisher = seed.publisher.ifBlank { "Parallax" }
    val p = LocalPalette.current
    var tab by rememberSaveable { mutableStateOf(ReaderTab.ARTICLE) }
    var origin by rememberSaveable { mutableStateOf<ReaderTab?>(null) }
    var selected by rememberSaveable(seed) { mutableIntStateOf(-1) }
    val initialPassage = state.openHighlight?.takeIf { it.matches(seed) }?.index
    var marked by rememberSaveable(seed) { mutableIntStateOf(initialPassage ?: -1) }
    var research by rememberSaveable(seed) { mutableStateOf<ResearchView?>(null) }
    var researchClaim by rememberSaveable { mutableStateOf<Int?>(null) }
    var researchOutlet by rememberSaveable { mutableStateOf<String?>(null) }
    fun explore(view: ResearchView, claim: Int? = null, outlet: String? = null) {
        researchClaim = claim
        researchOutlet = outlet
        research = view
    }
    var brief by rememberSaveable { mutableStateOf(false) }
    var evolutionOpen by rememberSaveable { mutableStateOf(false) }
    var archived by rememberSaveable(state.previousVersions) { mutableIntStateOf(-1) }
    var perspectives by rememberSaveable(seed, story.sources) { mutableStateOf(false) }
    var matrix by rememberSaveable(story) { mutableStateOf(false) }
    val large = state.settings.largeText
    var menu by rememberSaveable { mutableStateOf<ReaderMenu?>(null) }
    var explaining by remember(story) { mutableStateOf<Int?>(null) }
    var inspecting by remember(seed, story.sources, story.entities) { mutableStateOf<Entity?>(null) }
    // A refreshed article can keep its URL but needs fresh ranges before drawing links.
    val entities by key(seed, story.sources, story.entities) {
        produceState(emptyList<Entity>()) {
            value = withContext(Dispatchers.Default) { entityIndex(story) }
        }
    }
    val targets = remember(seed) { seed.sentences.map { PassageTarget() } }
    val drafts = rememberSaveableStateHolder()
    val articleScroll = rememberScrollState()
    val readingMark = state.library[seed.url]
    var resumed by rememberSaveable(seed) { mutableStateOf(false) }
    var pendingJump by remember { mutableStateOf(initialPassage.takeUnless { resumed }) }
    val latestAction by rememberUpdatedState(act)
    val savedArticle = !story.demo && !seed.restricted && state.history.any { it.seed.url == seed.url }
    val highlights = remember(seed, state.library.highlights) {
        state.library.highlights.filter { it.matches(seed) }.associateBy { it.index }
    }
    var editing by rememberHighlight()
    fun highlight(index: Int) {
        editing = highlights[index] ?: Highlight(seed.url, index, seed.sentences[index])
    }
    if (savedArticle) {
        LaunchedEffect(seed) {
            val range = snapshotFlow { articleScroll.maxValue }.first { it != Int.MAX_VALUE }
            if (!resumed && initialPassage == null && readingMark.percent > 0 && range > 0 && articleScroll.value == 0)
                articleScroll.scrollTo((range * (readingMark.percent / 100f)).roundToInt())
            resumed = true
            var saved = readingMark.percent
            snapshotFlow {
                if (pendingJump != null || articleScroll.isScrollInProgress ||
                    articleScroll.maxValue <= 0 || articleScroll.maxValue == Int.MAX_VALUE) null
                else (100f * articleScroll.value / articleScroll.maxValue).roundToInt()
            }.distinctUntilChanged().collect { percent ->
                if (percent != null && percent != saved) {
                    saved = percent
                    latestAction(Action.Organize(LibraryEdit.Progress(seed.url, percent)))
                }
            }
        }
    }
    val compareScroll = rememberScrollState()
    val overviewScroll = rememberScrollState()
    val askScroll = rememberScrollState()
    val scroll = when (tab) {
        ReaderTab.ARTICLE -> articleScroll
        ReaderTab.COMPARE -> compareScroll
        ReaderTab.OVERVIEW -> overviewScroll
        ReaderTab.ASK -> askScroll
    }
    LaunchedEffect(tab, pendingJump) {
        pendingJump?.let { index ->
            if (tab == ReaderTab.ARTICLE) {
                withFrameNanos { }
                targets.getOrNull(index)?.let {
                    it.position.bringIntoView()
                    it.focus.requestFocus()
                }
            } else if (tab == ReaderTab.COMPARE) {
                compareScroll.scrollTo(0)
            }
            pendingJump = null
        }
    }
    fun compare(index: Int) {
        if (tab != ReaderTab.COMPARE) origin = tab
        selected = index
        marked = index
        pendingJump = index
        tab = ReaderTab.COMPARE
    }
    fun navigate(destination: ReaderTab) {
        origin = null
        pendingJump = null
        tab = destination
    }
    fun showPassage(index: Int) {
        navigate(ReaderTab.ARTICLE)
        marked = index
        if (story.claims.any { it.sentenceIndex == index }) selected = index
        pendingJump = index
    }
    if (brief) {
        BriefPage(seed.title.ifBlank { seed.publisher }, listOf(story), act) { brief = false }
        return
    }
    research?.let {
        ResearchReader(state, it, researchClaim, researchOutlet, act, openAccount) { research = null }
        return
    }
    if (evolutionOpen) {
        val old = state.previousVersions.getOrNull(archived)
        if (old != null) {
            BackHandler { archived = -1 }
            ArchivedStory(old, act) { archived = -1 }
        } else {
            BackHandler { evolutionOpen = false }
            drafts.SaveableStateProvider("evolution") {
                EvolutionPage(state, { action ->
                    if (action is Action.ViewVersion) archived = state.previousVersions.indexOf(action.story)
                    else act(action)
                }, openAccount) { evolutionOpen = false }
            }
        }
        return
    }
    if (perspectives && story.perspectiveArticles().size >= 2) {
        BackHandler { perspectives = false }
        PerspectivesPage(state, act, openAccount) { perspectives = false }
        return
    }
    if (matrix) {
        BackHandler { matrix = false }
        CoverageMatrix(story, act) { matrix = false }
        return
    }
    BackHandler {
        val previous = origin
        if (previous != null) navigate(previous) else act(Action.Home)
    }
    Column(Modifier.fillMaxSize().background(p.reading), horizontalAlignment = Alignment.CenterHorizontally) {
        ReaderBar(publisher, tab == ReaderTab.ARTICLE && !seed.restricted, { act(Action.Home) },
            { explore(ResearchView.PROFILES, outlet = seed.publisher) }, { menu = it })
        ReaderTabs(tab, ::navigate)
        ReaderProgress(state.progress, act)
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().verticalScroll(scroll)
            .padding(horizontal = 22.dp, vertical = 22.dp)) {
            ReaderError(state.error)
            if (tab == ReaderTab.ARTICLE) state.analysis[seed.url]?.takeIf { !it.active && it.message.isNotEmpty() }?.let {
                Body(it.message, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (tab == ReaderTab.ARTICLE && story.unread) {
                ActionRow("Unread changes", { evolutionOpen = true }, "Review in Story evolution")
            }
            val metadata = listOfNotNull(
                seed.publishedAt.substringBefore("T").takeIf { tab == ReaderTab.ARTICLE && it.isNotBlank() },
                "Fictional example".takeIf { story.demo && tab != ReaderTab.COMPARE },
                "X post".takeIf { seed.postAuthor != null && tab != ReaderTab.ARTICLE },
                "Pasted copy · Text unverified".takeIf { seed.pasted }
            ).joinToString(" · ")
            if (metadata.isNotEmpty()) {
                Eyebrow(metadata)
                Spacer(Modifier.height(10.dp))
            }
            when (tab) {
                ReaderTab.ARTICLE -> ArticleBody(story, entities, targets, marked, highlights, ::highlight, act,
                    compare = ::compare, inspect = { inspecting = it }, explain = { explaining = it },
                    choosePassage = { menu = ReaderMenu.PASSAGES }, coverage = { navigate(ReaderTab.COMPARE) },
                    evidence = { explore(ResearchView.QUALITY, it) }, pastePost = { menu = ReaderMenu.PASTE_POST })
                ReaderTab.COMPARE -> drafts.SaveableStateProvider(tab) {
                    ActionRow("Story evolution", { evolutionOpen = true }, when {
                        story.unread -> "Unread changes · Review the latest version"
                        story.followed -> "Following · Check for developments"
                        else -> "Timeline, changes and revisions"
                    })
                    ResearchLinks(story) { explore(it, selected.takeIf { index -> index >= 0 }) }
                    Comparison(state, selected, act = { action ->
                        if (action is Action.Compare) pendingJump = selected
                        act(action)
                    }, openAccount, ::compare, showInArticle = ::showPassage,
                        reviewSources = { navigate(ReaderTab.OVERVIEW) }, openMatrix = { matrix = true },
                        openPerspectives = { perspectives = true })
                }
                ReaderTab.OVERVIEW -> Overview(story, entities, act, ::compare, { inspecting = it },
                    { explore(ResearchView.PROFILES, outlet = it) }, { explore(ResearchView.GAPS) }) {
                    navigate(ReaderTab.COMPARE)
                }
                ReaderTab.ASK -> drafts.SaveableStateProvider(tab) {
                    Ask(state, story, act, openAccount) { navigate(ReaderTab.COMPARE) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    val close = { menu = null }
    when (menu) {
        ReaderMenu.SIZE -> ParallaxSheet("Article", "Reading size", close) {
            FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Standard", !large, { act(Action.UpdateSettings(state.settings.copy(largeText = false))); close() })
                Choice("Large", large, { act(Action.UpdateSettings(state.settings.copy(largeText = true))); close() })
            }
        }
        ReaderMenu.ORGANIZE -> OrganizeSheet(story, state.library, act, close)
        ReaderMenu.PASTE_POST -> PostPasteSheet(state, act, close)
        ReaderMenu.OPTIONS -> ParallaxSheet("Reading options", publisher, close) {
            if (seed.url.isNotBlank() && !story.demo) {
                ActionRow("Open original", { close(); act(Action.Browse(seed.url)) }, external = true)
            }
            if (savedArticle && seed.sentences.any { it.isNotBlank() }) {
                ActionRow("Highlight a sentence", { menu = ReaderMenu.HIGHLIGHTS }, "Private notes in your notebook")
            }
            ActionRow("Story evolution", { close(); evolutionOpen = true },
                if (story.unread) "Unread changes" else "Timeline, changes and revisions")
            if (!story.demo && state.progress.isBlank()) {
                ActionRow(if (story.followed) "Unfollow story" else "Follow story",
                    { close(); act(Action.ToggleFollow) }, "Manual checks only")
            }
            if (!story.demo) {
                ActionRow(if (readingMark.bookmarked) "Remove bookmark" else "Bookmark article", {
                    act(Action.Organize(LibraryEdit.Bookmark(seed.url, !readingMark.bookmarked)))
                    close()
                })
                ActionRow("Organize article", { menu = ReaderMenu.ORGANIZE }, "Reading queue, collections and tags")
            }
            ActionRow("Research brief", { close(); brief = true }, "Preview, export or share")
            ActionRow("Account", { close(); openAccount() })
            ActionRow("Settings", { close(); openSettings() })
            if (!seed.restricted && seed.sentences.isNotEmpty()) {
                ActionRow("Explain a passage", { menu = ReaderMenu.PASSAGES })
            }
        }
        ReaderMenu.HIGHLIGHTS, ReaderMenu.PASSAGES -> {
            val highlighting = menu == ReaderMenu.HIGHLIGHTS
            ParallaxSheet(publisher, if (highlighting) "Choose a sentence" else "Choose a passage", close) {
                seed.sentences.forEachIndexed { index, text ->
                    if (text.isNotBlank()) ActionRow(text, {
                        close()
                        showPassage(index)
                        if (highlighting) highlight(index) else explaining = index
                    }, if (highlighting && index in highlights) "Highlighted · Edit" else null)
                }
            }
        }
        null -> Unit
    }
    inspecting?.let { entity ->
        EntitySheet(state, entity, act, { inspecting = null }, openAccount, ::showPassage)
    }
    explaining?.let { index ->
        ExplainSheet(state, index, act, {
            if (state.progress == "Explaining this passage…") act(Action.Cancel)
            explaining = null
            pendingJump = index
        }, openAccount, highlight = if (savedArticle && state.progress.isBlank()) ({
            explaining = null
            highlight(index)
        }) else null)
    }
    editing?.takeIf { savedArticle && it.matches(seed) }?.let { item ->
        HighlightEditor(item, item.index in highlights, act) { editing = null }
    }
}

@Composable
private fun ArticleBody(
    story: Story, entities: List<Entity>, targets: List<PassageTarget>, marked: Int,
    highlights: Map<Int, Highlight>, highlight: (Int) -> Unit,
    act: (Action) -> Unit, compare: (Int) -> Unit, inspect: (Entity) -> Unit, explain: (Int) -> Unit,
    choosePassage: () -> Unit, coverage: () -> Unit, evidence: (Int) -> Unit, pastePost: () -> Unit
) {
    val seed = story.seed
    val p = LocalPalette.current
    val headline = when {
        seed.postAuthor == null -> seed.title.ifBlank { if (seed.restricted) "Restricted article" else "Untitled article" }
        seed.pasted -> "Pasted X post"
        seed.restricted || seed.postAuthor.isBlank() -> "X post"
        else -> "Post by ${seed.postAuthor}"
    }
    Headline(headline, size = 32)
    Spacer(Modifier.height(15.dp))
    if (story.notes.any { it.startsWith("This article changed") }) {
        Body("The article has changed since you saved this copy.", color = p.warm)
        Spacer(Modifier.height(12.dp))
    }
    if (seed.restricted) {
        Column(Modifier.fillMaxWidth().background(p.sheet, RoundedCornerShape(16.dp)).padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(19.dp), tint = p.ink)
                SectionTitle(if (seed.postAuthor != null) "X post unavailable" else "Original article unavailable")
            }
            Spacer(Modifier.height(7.dp))
            if (seed.postAuthor == null) Body("The publisher may require a subscription or sign-in. Only public details are available here.", color = p.ink)
            else Link("Paste post text", pastePost)
            seed.description?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(8.dp))
                Body(it)
            }
            if (seed.url.isNotBlank()) {
                Spacer(Modifier.height(15.dp))
                Secondary("Open at ${seed.publisher.ifBlank { "publisher" }} ↗",
                    { act(Action.Browse(seed.url)) }, Modifier.fillMaxWidth())
            }
        }
        Spacer(Modifier.height(22.dp))
        SectionTitle("Other reporting")
        Spacer(Modifier.height(10.dp))
        Body("Accessible reports about this event are matched using the public details above.")
        Spacer(Modifier.height(16.dp))
        Primary(if (story.hasComparison) "View accessible coverage" else "Find accessible coverage",
            coverage, Modifier.fillMaxWidth())
        return
    }
    if (story.demo) {
        HarborIllustration()
        Spacer(Modifier.height(20.dp))
    }
    val claims = remember(story.claims) { story.claims.mapTo(mutableSetOf()) { it.sentenceIndex } }
    val labels by produceState(emptyMap<Int, String>(), story) {
        value = if (claims.isEmpty()) emptyMap() else withContext(Dispatchers.Default) { story.evidenceLabels() }
    }
    seed.sentences.forEachIndexed { index, sentence ->
        val target = targets[index]
        val saved = highlights[index]
        val anchor = Modifier.bringIntoViewRequester(target.position).focusRequester(target.focus)
        Passage(sentence, index, entities, marked == index,
            if (saved != null) anchor.background(p.wash) else anchor,
            compare = if (index in claims) ({ compare(index) }) else null,
            inspect = inspect, explain = { explain(index) })
        if (saved != null) {
            Link(if (saved.note.isBlank()) "Highlighted · Add note" else "Highlighted · View note", { highlight(index) })
        }
        if (index in claims) {
            Link(labels[index]?.let { "Evidence · $it" } ?: "Review evidence", { evidence(index) })
        }
    }
    Rule()
    Spacer(Modifier.height(18.dp))
    val guidance = buildList {
        if (entities.isNotEmpty()) add("Tap an underlined name for context.")
        if (claims.isNotEmpty()) add("Tap a claim to compare it.")
        add("Hold a sentence to explain it.")
    }
    Text(guidance.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = p.detail)
    if (seed.sentences.isNotEmpty()) Link("Choose a passage to explain", choosePassage)
}

@Composable
private fun Overview(
    story: Story, entities: List<Entity>, act: (Action) -> Unit, compare: (Int) -> Unit,
    inspect: (Entity) -> Unit, profile: (String?) -> Unit, gaps: () -> Unit, goToCompare: () -> Unit
) {
    val restricted = story.seed.restricted
    val p = LocalPalette.current
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    Headline(when {
        restricted -> "Reports reviewed"
        story.hasComparison -> "At a glance"
        else -> "Overview"
    }, size = 32)
    Spacer(Modifier.height(15.dp))
    if (restricted) {
        Body("The original article is unavailable. Only accessible reports are included.")
        Link(if (story.hasComparison) "View accessible coverage" else "Find accessible coverage", goToCompare)
    } else {
        if (story.summary.isNotBlank()) {
            Text(story.summary, color = p.readingText, fontFamily = Newsreader, fontSize = 19.sp, lineHeight = 26.sp)
        }
        if (story.hasComparison) {
            AdditionalCoverage(story, act)
        } else {
            Body("Compare reports to see claims, additional details and source limits here.")
            Link("Go to Compare", goToCompare)
        }
        if (entities.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            SectionTitle("Names and concepts")
            entities.forEach { entity ->
                val count = entity.mentions.size
                val mentions = if (count == 1) "1 mention" else "$count mentions"
                ActionRow(entity.name, { inspect(entity) }, "${entity.kind} · $mentions")
            }
        }
        if (story.claims.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            SectionTitle("Jump to a claim")
            story.claims.forEachIndexed { index, claim ->
                val quoted = claim.evidence.count { it.sentenceIndex != null }
                ActionRow(story.claimLabel(index), { compare(claim.sentenceIndex) },
                    "$quoted of ${story.sources.size} sources have a passage")
            }
        }
    }
    Spacer(Modifier.height(18.dp))
    ActionRow("Publisher profiles", { profile(null) }, "Ownership, funding and editorial policies")
    if (story.claims.isNotEmpty()) ActionRow("Evidence gaps", gaps, "Open questions and evidence to look for")
    if (story.notes.isNotEmpty() || restricted) {
        Spacer(Modifier.height(22.dp))
        SectionTitle("What to keep in mind")
        if (restricted) {
            Spacer(Modifier.height(10.dp))
            Body("The reports may describe a different event. Check the dates and the publisher’s account.")
        }
        story.notes.forEach {
            Spacer(Modifier.height(10.dp))
            Body(it)
        }
    }
    if (story.sources.isNotEmpty()) {
        Spacer(Modifier.height(22.dp))
        SectionTitle("Sources reviewed")
        story.sources.forEach { source ->
            val publisher = source.publisher.ifBlank { "Source" }
            val detail = source.title.takeIf { it.isNotBlank() && it != publisher } ?: "Excerpt available"
            if (story.demo || source.url.isNotBlank()) {
                ActionRow(publisher, { profile(source.publisher) }, detail)
                Link(if (story.demo) "Read sample report" else "Open original", {
                    if (story.demo) sample = source else act(Action.Browse(source.url))
                })
            } else {
                Body(publisher, Modifier.padding(vertical = 12.dp))
                Rule()
            }
        }
    }
    sample?.let { SourceSheet(it) { sample = null } }
}

@Composable
private fun Ask(state: State, story: Story, act: (Action) -> Unit, openAccount: () -> Unit, goToCompare: () -> Unit) {
    val seed = story.seed
    val focus = LocalFocusManager.current
    var question by rememberSaveable { mutableStateOf("") }
    var acrossTime by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var sample by remember(story) { mutableStateOf<Article?>(null) }
    var inspecting by remember(story) { mutableStateOf<DatedPassage?>(null) }
    var pdf by remember(story) { mutableStateOf<Pair<PrimaryRecord, Int>?>(null) }
    val busy = state.progress.isNotEmpty()
    val allSources = remember(story) { story.questionSources() }
    val sources = allSources.filter { source -> !source.restricted && source.sentences.any { it.isNotBlank() } }
    fun send(prompt: String) {
        act(Action.Ask(prompt, acrossTime))
        if (question == prompt) question = ""
    }
    fun ask(prompt: String) {
        if (busy) return
        focus.clearFocus()
        when {
            story.demo -> send(prompt)
            !state.connected -> openAccount()
            else -> pending = prompt
        }
    }
    fun open(source: Article): (() -> Unit)? = when {
        story.demo -> ({ sample = source })
        source.url.isNotBlank() -> ({ act(Action.Browse(source.url)) })
        else -> null
    }
    Headline("Ask about the story", size = 32)
    Spacer(Modifier.height(12.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("Current story", !acrossTime, { acrossTime = false }, !busy)
        Choice("Saved versions", acrossTime, { acrossTime = true }, !busy)
    }
    Spacer(Modifier.height(15.dp))
    when {
        acrossTime -> {
            if (state.previousVersions.isEmpty()) {
                Body("Only one version is saved. Open Story evolution in Compare to check for developments.")
                Link("Go to Compare", goToCompare)
                return
            }
            Body("Ask about excerpts from ${state.versions().size} saved versions, including the current one. " +
                if (story.demo) "Try the sample questions offline." else "Only accessible text can be included.")
        }
        seed.restricted && sources.isEmpty() -> {
            Body("The original article is unavailable. Find accessible reports before asking a question.")
            Link("Go to Compare", goToCompare)
            return
        }
        story.demo -> Body("Try a sample question or ask your own. This example matches keywords offline.")
        sources.isEmpty() -> {
            Body("Only ${seed.publisher.ifBlank { "the original article" }} is available. Compare sources to include other reporting.")
            Link("Go to Compare", goToCompare)
        }
        else -> {
            val available = if (seed.restricted) sources else listOf(seed) + sources
            if (seed.restricted) Body("The original article is unavailable. Answers use accessible reports only.")
            Body("Available sources include " + available.joinToString { it.publisher.ifBlank { it.title } } + ".")
        }
    }
    if (!acrossTime && !story.documents?.records.isNullOrEmpty()) {
        val imported = story.documents?.records.orEmpty().any { it.kind == RecordKind.IMPORTED_PDF }
        Eyebrow(if (imported) "Includes saved documents and imported PDF text" else "Includes saved primary sources",
            Modifier.padding(top = 8.dp))
    }
    if (!story.demo && !state.connected) Link("Connect ChatGPT", openAccount)
    Spacer(Modifier.height(16.dp))
    Field(question, { question = it.take(2000) }, "Your question")
    Spacer(Modifier.height(12.dp))
    Primary("Ask Parallax", { ask(question) }, Modifier.fillMaxWidth(), question.isNotBlank() && !busy)
    val prompts = when {
        acrossTime -> timePrompts(story.demo)
        story.demo -> story.claims.indices.map { story.claimLabel(it) }
        else -> emptyList()
    }
    if (prompts.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        prompts.forEach { prompt -> ActionRow(prompt, { ask(prompt) }) }
    }
    // Reveal a new reply once. Reopening the tab should retain its saved position.
    val reply = remember { BringIntoViewRequester() }
    var shown by rememberSaveable { mutableStateOf<String?>(null) }
    val answer = state.answer?.takeIf { it.acrossTime == acrossTime }
    LaunchedEffect(answer) {
        if (answer != null && answer.question != shown) {
            withFrameNanos { }
            reply.bringIntoView()
        }
        shown = answer?.question
    }
    if (answer != null) {
        Column(Modifier.bringIntoViewRequester(reply)) {
            Spacer(Modifier.height(22.dp))
            SectionTitle(answer.question, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.height(10.dp))
            if (answer.evidence.isEmpty()) Body(answer.text)
            else Eyebrow("The saved reporting")
            answer.dated.forEach { citation ->
                val published = citation.published?.let { "Published $it" } ?: "Publication date unknown"
                val saved = formatSavedAt(citation.story.savedAt)?.let { "Saved $it" } ?: "Save date unknown"
                PassageRow(citation.passage, "$published · Version ${citation.version} · $saved") { inspecting = citation }
                Rule()
            }
            answer.evidence.forEach { ref ->
                val source = if (ref.articleIndex == -1) seed else allSources.getOrNull(ref.articleIndex) ?: return@forEach
                val text = ref.sentenceIndex?.let { source.sentences.getOrNull(it) } ?: return@forEach
                val record = story.recordFor(source)
                if (record?.kind == RecordKind.IMPORTED_PDF) {
                    val page = source.pageNumbers?.getOrNull(ref.sentenceIndex) ?: return@forEach
                    QuoteRow(source, "“$text”", "${source.title} · Page $page") { pdf = record to page }
                } else QuoteRow(source, "“$text”", record?.let { "Primary source" }, open(source))
            }
        }
    }
    pdf?.let { (record, page) -> PdfReader(record, page) { pdf = null } }
    sample?.let { SourceSheet(it) { sample = null } }
    inspecting?.let { citation ->
        val saved = formatSavedAt(citation.story.savedAt) ?: "Save date unknown"
        SavedReport(citation.passage, "Version ${citation.version} · $saved", act) { inspecting = null }
    }
    pending?.let { prompt ->
        val model = state.catalog.resolve(state.settings.preferredModel) ?: "the model in Settings"
        val scope = if (acrossTime) "excerpts, publishers and dates from ${state.versions().size} saved versions"
            else if (story.documents?.records.orEmpty().any { it.kind == RecordKind.IMPORTED_PDF })
                "saved reporting and document excerpts, including imported PDF text and page numbers"
            else if (!story.documents?.records.isNullOrEmpty()) "saved reporting and primary source excerpts"
            else "saved source excerpts"
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Send your question?", fontFamily = Newsreader) },
            text = {
                Body("“$prompt”\n\nYour question and $scope will be sent to ChatGPT ($model) to select relevant passages. " +
                    "This may count toward your usage allowance. Check the cited reporting for context.",
                    Modifier.verticalScroll(rememberScrollState()))
            },
            confirmButton = {
                TextButton(onClick = { pending = null; send(prompt) }, enabled = !busy && state.connected) { Text("Send question") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Not now") } }
        )
    }
}

// The offline edition's illustration, in the original 344 × 119 viewport.
private object Harbor {
    private fun path(data: String) = PathParser().parsePathString(data).toPath()
    val hills = path("M0 60L40 48 72 54 110 44 180 58 213 48 265 56 305 43 344 50V119H0Z")
    val city = path("M0 79V47h14v8h6V40h18v20h12V31h9v-5h6v5h7v38h41V55h12V42h15v23h97v-6h26v-8h13v11h16V38h12v9h24V28h16v60z")
    val waves = path("M0 94h57m9 0h45m-75 6h126m25-7h75m8 0h74M0 109h124m14-4h68m-27 8h77m25-5h50M12 114h37m169-13h115")
    val towers = path("M83 82V8m126 74V8")
    val cable = path("M-5 66Q66 52 83 12q62 85 126 0 40 71 153 58")
    val hangers = path("M16 82V61M32 82V55M48 82V48M64 82V37M96 82V27M112 82V42M128 82V51M144 82V55M160 82V53M176 82V45M192 82V32M224 82V33M240 82V47M256 82V55M272 82V61M288 82V65")
    val deck = path("M0 80h344v8H0zM76 88h14l-2 20H78zM202 88h14l-2 20h-10zM320 88h12v20h-12z")
    val bus = path("M130 78V52q0-4 5-4h90q6 0 8 6l4 12v12Z")
    val windshield = path("M220 53h10l4 12h-14z")
    val birds = path("M111 11q5 0 7 4 2-4 7-4m10 11q4 0 6 3 2-3 6-3m142-6q4 0 6 3 2-3 6-3")
}

@Composable
internal fun HarborIllustration() {
    Canvas(Modifier.fillMaxWidth().aspectRatio(344f / 119f).clip(RoundedCornerShape(12.dp)),
        contentDescription = "A bus crossing the harbor bridge") {
        val steel = Color(0xFF344F79)
        val navy = Color(0xFF243E64)
        drawRect(Color(0xFFD6E1EE))
        scale(size.width / 344f, size.height / 119f, pivot = Offset.Zero) {
            drawCircle(Color(0xFFFFF2CD), 24f, Offset(264f, 40f))
            drawPath(Harbor.hills, Color(0xFFB0C5DC))
            drawPath(Harbor.city, Color(0xFF819FBF))
            drawRect(Color(0xFF557DA7), Offset(0f, 76f), Size(344f, 43f))
            drawPath(Harbor.waves, Color(0xFFA7BED6), style = Stroke(1.25f))
            drawPath(Harbor.towers, steel, style = Stroke(3f))
            drawPath(Harbor.cable, steel, style = Stroke(1.5f))
            drawPath(Harbor.hangers, steel, style = Stroke(1f))
            drawPath(Harbor.deck, navy)
            drawPath(Harbor.bus, Color(0xFFF8EEDB))
            drawPath(Harbor.bus, navy, style = Stroke(1.6f))
            drawRect(Color(0xFFBE5A38), Offset(132f, 68f), Size(103f, 6f))
            repeat(7) { drawRoundRect(navy, Offset(135f + it * 12, 53f), Size(10f, 12f), CornerRadius(1f)) }
            drawPath(Harbor.windshield, navy)
            for (x in listOf(153f, 216f)) {
                drawCircle(navy, 6f, Offset(x, 76f))
                drawCircle(Color(0xFFBBCFE3), 2f, Offset(x, 76f))
            }
            drawPath(Harbor.birds, steel, style = Stroke(1.4f, cap = StrokeCap.Round))
        }
    }
}

@Composable
internal fun ReaderProgress(progress: String, act: (Action) -> Unit) {
    if (progress.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Body(progress, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            Spacer(Modifier.width(16.dp))
            Link("Cancel", { act(Action.Cancel) })
        }
    }
}

@Composable
internal fun ReaderError(error: String) {
    if (error.isNotEmpty()) {
        Body(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
    }
}
