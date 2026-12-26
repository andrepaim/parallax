package dev.parallax.app

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.parallax.app.account.Account
import dev.parallax.app.companion.EntityResearch
import dev.parallax.app.companion.Explainer
import dev.parallax.app.discovery.topic.*
import dev.parallax.app.discovery.Discovery
import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.ui.Parallax
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

internal fun sharedLink(text: String): String? =
    Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(text.take(16384))?.value
        ?.trimEnd('.', ',', '!', ';', ':', ']', '…')?.let { link ->
            if (link.count { it == ')' } > link.count { it == '(' }) link.removeSuffix(")") else link
        }

class MainActivity : ComponentActivity() {
    private val reader by viewModels<ReaderModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent {
            Parallax(reader.state.collectAsStateWithLifecycle().value) { action ->
                when (action) {
                    Action.Connect -> reader.account.connect(this@MainActivity)
                    is Action.Browse -> browse(action.url)
                    else -> reader.act(action)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            reader.act(Action.CloseTopics)
            reader.act(Action.Home)
            val link = sharedLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            reader.act(Action.Url(link.orEmpty()))
            reader.state.update { it.copy(shareId = maxOf(System.currentTimeMillis(), it.shareId + 1)) }
            if (link == null) reader.fail("No article link found in the shared text. Paste a public URL.")
        }
    }

    private fun browse(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank()) return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            reader.fail("Install a web browser to open the original article.")
        }
    }
}

class ReaderModel(app: Application) : AndroidViewModel(app) {
    private val preferences = SettingsStore(app.getSharedPreferences("parallax-settings", Application.MODE_PRIVATE))
    val state = MutableStateFlow(State(settings = preferences.load()))
    val account = Account(app) { state.value.settings.preferredModel }
    private val history = History(app)
    private val storage = Mutex()
    private val journal = TopicJournal.shared(app)
    private val discovery = Discovery(account::search, account::complete)
    private val topics = TopicSession(viewModelScope, state, { account.generation },
        { prompt, session -> account.topicSearch(prompt, session) }, discovery::read, account::groupReports)
    private val research = EntityResearch(account::research)
    private val explainer = Explainer(account::complete)
    private val questions = Questions(account::complete)
    private var work: Job? = null
    private var searching: Job? = null
    private val automatic = AnalysisQueue(viewModelScope, state, ::analyze)

    private suspend fun analyze(original: Story, options: AutoAnalysis, progress: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val url = original.seed.url
            var expected = original
            fun requireCurrent() {
                val current = state.value
                if (!current.connected || current.settings.automatic != options ||
                    current.history.none { it == expected }) throw CancellationException("Story or settings changed")
            }
            // Wait for the initial insert before making any network request.
            storage.withLock { ensureActive(); requireCurrent() }
            analyzeNewLink(original, options, discovery, account::search, account::complete, progress) { result ->
                storage.withLock {
                    ensureActive()
                    requireCurrent()
                    check(result.seed == original.seed)
                    if (!history.enrich(result)) throw CancellationException("Story removed")
                    state.update { current ->
                        current.copy(history = current.history.map { if (it.seed.url == url) result else it },
                            story = if (current.story == expected) result else current.story)
                    }
                    expected = result
                }
            }
        }

    init {
        addCloseable(preferences.observeRequests { requests ->
            state.update { it.copy(settings = it.settings.copy(requests = requests)) }
        })
        viewModelScope.launch {
            account.connection.collect { connection ->
                if (state.value.connected && !connection.connected) automatic.cancelAll()
                val plan = state.value.explore
                if (plan != null && (plan.session != account.generation || !connection.connected)) {
                    if (plan.run == null && !state.value.connected)
                        state.update { it.copy(explore = plan.copy(session = account.generation)) }
                    else topics.close()
                }
                state.update { it.copy(connected = connection.connected, accountMessage = connection.message,
                    signInPhase = connection.phase, catalog = connection.catalog) }
            }
        }
        viewModelScope.launch {
            try { journal.load() } catch (_: Exception) { ensureActive() }
            journal.topics.collect { rows ->
                state.update { it.copy(follows = rows) }
                runCatching { WatchService.sync(app, rows) }.onFailure { fail("Could not schedule page checks. Try again from Library.") }
            }
        }
        viewModelScope.launch { journal.loadProblem.collect { error -> state.update { it.copy(journalProblem = error) } } }
        updateHistory {}
    }

    private fun editTopics(transform: (List<FollowedTopic>) -> List<FollowedTopic>, done: () -> Unit = {}) {
        viewModelScope.launch {
            try {
                journal.update(transform)
                done()
            } catch (_: Exception) {
                ensureActive()
                fail("Could not save this change. Check your followed topics and available storage.")
            }
        }
    }

    fun fail(message: String) = state.update { it.copy(error = message) }

    private fun updateHistory(loadVersionsFor: String? = null, change: History.() -> Unit) {
        viewModelScope.launch {
            storage.withLock {
                try {
                    val (saved, versions, library) = withContext(Dispatchers.IO) {
                        history.change()
                        Triple(history.all(), loadVersionsFor?.let { history.previous(it) }, history.library())
                    }
                    val retained = saved.mapTo(hashSetOf()) { it.seed.url }
                    state.value.analysis.keys.filterNot(retained::contains).forEach(automatic::forget)
                    state.update {
                        if (versions != null && it.story?.seed?.url == loadVersionsFor)
                            it.copy(history = saved, previousVersions = versions, library = library)
                        else it.copy(history = saved, library = library)
                    }
                } catch (_: android.database.SQLException) {
                    fail("Could not update local history. Check the space on this device.")
                }
            }
        }
    }

    private fun organize(edit: LibraryEdit) {
        viewModelScope.launch {
            storage.withLock {
                try {
                    val library = withContext(Dispatchers.IO) {
                        history.organize(edit)
                        history.library()
                    }
                    state.update { it.copy(library = library) }
                } catch (_: android.database.SQLException) {
                    fail("Could not save your library. Check the space on this device.")
                }
            }
        }
    }

    private fun search(query: LibraryQuery?) {
        searching?.cancel()
        state.update { it.copy(search = null) }
        if (query == null || query.dateError() != null) return
        searching = viewModelScope.launch {
            delay(220)
            try {
                val results = storage.withLock {
                    val current = state.value
                    withContext(Dispatchers.IO) { history.searchLibrary(query, current.history, current.library) }
                }
                ensureActive()
                state.update { it.copy(search = results) }
            } catch (_: android.database.SQLException) {
                fail("Could not search the saved articles.")
            }
        }
    }

    private fun saveDocumentChange(result: Story, message: String) {
        state.update { it.copy(story = result, answer = null, documentMessage = message, documentTarget = null) }
        updateHistory { save(result) }
    }

    private fun open(story: Story?, versions: List<Story> = emptyList(), highlight: Highlight? = null) {
        work?.cancel()
        searching?.cancel()
        state.update { it.copy(story = story, openHighlight = highlight, previousVersions = versions, collectionAnswer = null, search = null, checkMessage = "", documentMessage = "",
            progress = "", error = "", answer = null, explanation = null, lookup = null, background = null) }
        if (story != null && !story.demo) {
            viewModelScope.launch {
                storage.withLock {
                    try {
                        val old = withContext(Dispatchers.IO) { history.previous(story.seed.url) }
                        state.update { if (it.story?.seed?.url == story.seed.url) it.copy(previousVersions = old) else it }
                    } catch (_: android.database.SQLException) {
                        if (state.value.story == story) fail("Could not open previous versions on this device.")
                    }
                }
            }
        }
    }

    private fun saveUpdate(update: StoryUpdate, opening: Boolean = false) {
        val result = update.story
        state.update {
            val older = when {
                opening -> emptyList()
                update.archive -> it.versions().takeLast(PREVIOUS_LIMIT)
                else -> it.previousVersions
            }
            it.copy(story = result, openHighlight = null, previousVersions = older, checkMessage = update.message, documentMessage = "",
                url = if (opening) "" else it.url, answer = null, explanation = null, lookup = null, background = null)
        }
        updateHistory(if (opening) result.seed.url else null) { save(result, archive = update.archive) }
    }

    // Once a write begins, finish publishing the corresponding local state even if the
    // reader cancels the remaining checks. Never hold the database lock during a request.
    private suspend fun saveCheck(original: Story, outcome: CheckOutcome, result: StoryUpdate?) {
        storage.withLock {
            currentCoroutineContext().ensureActive()
            val url = original.seed.url
            if (original !in state.value.history) return
            if (result != null) history.save(result.story, archive = result.archive)
            val library = if (result?.archive == true) history.library() else null
            state.update {
                val saved = if (result == null) it.history else listOf(result.story) + it.history.filterNot { s -> s.seed.url == url }
                it.copy(history = saved, library = library ?: it.library, checks = it.checks + (url to outcome))
            }
        }
    }

    private fun runTask(progress: String, lookup: Action.Lookup? = null, task: suspend () -> Unit) {
        if (work?.isActive == true) return
        val current = state.value
        if (current.story?.seed?.url?.let { current.analysis[it]?.active } == true)
            return fail("Wait for automatic analysis to finish or cancel it first.")
        state.update { it.copy(progress = progress, error = "", lookup = lookup) }
        work = viewModelScope.launch {
            try {
                task()
            } catch (_: TimeoutCancellationException) {
                if (isActive) fail("This took too long. Check your connection and retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val message = when {
                    e is IOException && e.javaClass == IOException::class.java -> e.message
                    e is IOException -> "Could not reach the publisher or ChatGPT. Check your connection and retry."
                    e is dev.parallax.app.account.AiFailure -> account.connection.value.message
                    else -> null
                }
                fail(message?.takeIf { it.isNotBlank() } ?: "Could not complete this request. Please try again.")
            } finally {
                if (isActive) state.update { it.copy(progress = "") }
            }
        }
    }

    fun act(action: Action) {
        val current = state.value
        val story = current.story
        when (action) {
            Action.ExploreTopics -> if (story == null && current.progress.isBlank()) topics.open()
            Action.CloseTopics -> topics.close()
            is Action.RecoverTopics -> viewModelScope.launch {
                try {
                    if (action.reset) journal.resetUnreadable() else journal.load()
                } catch (_: Exception) {
                    ensureActive()
                    fail("Could not load followed topics. Saved articles are still available.")
                }
            }
            is Action.SaveTopic -> {
                val plan = current.explore ?: return
                val run = plan.run ?: return
                if (run.stage !in setOf(Stage.COMPLETE, Stage.PARTIAL) || current.journalProblem) return
                if (plan.session != account.generation || action.revision != run.revision || plan.stored != null) return
                val now = System.currentTimeMillis()
                editTopics({ rows ->
                    val previous = rows.singleOrNull { it.matches(run.query) }
                    require(previous == action.previous)
                    val next = observe(run, previous, now).withReadState(rows)
                    listOf(next) + rows.filterNot { it.id == next.id }
                }) {
                    state.update {
                        val live = it.explore
                        if (live?.run?.revision != run.revision) it else it.copy(
                            explore = live.copy(stored = "Check saved in Library"), error = "")
                    }
                }
            }
            is Action.RevisitTopic -> {
                if (story != null || current.progress.isNotBlank() || current.explore != null)
                    return fail("Finish the current task before starting a new search.")
                val follow = current.follows.singleOrNull { it.id == action.id && !it.paused } ?: return
                val today = java.time.LocalDate.now(java.time.ZoneOffset.UTC)
                val query = follow.query(if (action.nextWindow) follow.nextCompletedEnd(today) ?: return else today)
                topics.open(TopicDraft(query.phrase, query.start.toString(), query.end.toString(),
                    query.language, query.region, query.searches))
            }
            is Action.PauseTopic -> editTopics({ rows -> rows.map {
                if (it.id == action.id) it.copy(paused = action.paused) else it
            } })
            is Action.WatchTopic -> editTopics({ rows -> rows.map { topic ->
                if (topic.id != action.topicId) topic else {
                    val target = action.url?.let { url ->
                        require(!topic.paused && topic.items.any { it.url == url && watchable(it) })
                        Watch(url, action.alerts, java.util.UUID.randomUUID().toString())
                    }
                    topic.copy(watch = target)
                }
            } })
            is Action.MarkTopicRead -> editTopics({ rows -> rows.markRead(action.item, action.read) })
            is Action.MuteTopic -> editTopics({ rows -> rows.map {
                if (it.id == action.id) it.copy(muted = action.muted) else it
            } })
            is Action.RemoveTopic -> editTopics({ rows -> rows.filterNot { it.id == action.id } })
            is Action.SearchTopic -> if (story == null) topics.start(action)
            Action.CancelTopic -> topics.cancel()
            is Action.GroupReports -> if (story == null) topics.group(action.revision)
            Action.CancelGroups -> topics.cancelGroups()
            is Action.SeparateReport -> topics.separate(action.match)
            Action.UndoSeparation -> topics.undoSeparation()
            is Action.EditTopic -> state.update { it.copy(explore = it.explore?.copy(draft = action.draft)) }
            is Action.SelectTopic -> if (current.explore?.run?.revision == action.revision)
                state.update { it.copy(explore = it.explore?.copy(selection = action.urls)) }
            is Action.ReadTopic -> {
                if (story != null || current.progress.isNotEmpty()) return
                val article = topics.choose(action) ?: return
                val previous = current.history.firstOrNull { it.seed.url == article.url }
                val update = topicRead(previous, article, System.currentTimeMillis())
                if (previous == update.story) open(previous) else {
                    if (previous != null) automatic.forget(article.url)
                    saveUpdate(update, opening = true)
                }
            }
            is Action.CompareTopic -> {
                val plan = current.explore ?: return
                if (story == null || plan.reference != story.seed.url || plan.session != account.generation ||
                    plan.run?.revision != action.revision || plan.also.isEmpty()) return
                act(Action.Compare(plan.also, selectedOnly = true))
            }
            Action.Connect, is Action.Browse -> error("Requires an activity")
            is Action.Url -> state.update { it.copy(url = action.value.take(8192), error = "") }
            is Action.Organize -> organize(action.edit)
            is Action.SearchLibrary -> search(action.query)
            Action.CloseCollectionAsk -> {
                if (story == null && current.progress == "Checking the collection…") work?.cancel()
                state.update { it.copy(collectionAnswer = null, progress = "", error = "") }
            }
            is Action.AskCollection -> {
                if (story != null || action.stories.isEmpty() || !current.history.containsAll(action.stories)) return
                if (!current.connected) return fail("Connect ChatGPT before asking a question.")
                runTask("Checking the collection…") {
                    state.update { it.copy(collectionAnswer = null) }
                    val reply = withContext(Dispatchers.Default) {
                        askCollection(action.stories, action.question, account::complete)
                    }
                    currentCoroutineContext().ensureActive()
                    state.update { it.copy(collectionAnswer = reply) }
                }
            }
            is Action.ImportPdf -> {
                if (story == null || story.demo || story.seed.restricted) return
                if (action.uri.scheme != "content") return fail("Choose a PDF with the document picker.")
                if (story.documents?.records.orEmpty().count { it.kind == RecordKind.IMPORTED_PDF } >= maxImportedPdfs)
                    return fail("Remove an imported PDF before adding another. You can keep six per story.")
                runTask("Reading PDF on this device…") {
                    state.update { it.copy(documentMessage = "") }
                    val record = withContext(Dispatchers.IO) { importPdf(getApplication(), action.uri) }
                    if (state.value.story !== story) return@runTask
                    if (story.documents?.records.orEmpty().any { it.article.reportId() == record.article.reportId() })
                        return@runTask fail("This PDF is already saved with this story.")
                    val result = story.addDocuments(DocumentResearch(listOf(record), emptyList()))
                    val tooLarge = withContext(Dispatchers.Default) { encodeStory(result).toByteArray().size > 1_450_000 }
                    if (tooLarge) return@runTask fail("This story has too much saved material. Remove a PDF and retry.")
                    saveDocumentChange(result, "PDF imported. Review the text before comparing.")
                }
            }
            is Action.ComparePdf -> {
                if (story == null || story.demo || story.seed.restricted || action.record.kind != RecordKind.IMPORTED_PDF ||
                    action.record !in story.documents?.records.orEmpty()) return
                if (!current.connected) return fail("Connect ChatGPT before comparing a PDF.")
                runTask("Comparing the imported PDF…") {
                    state.update { it.copy(documentMessage = "") }
                    val record = withContext(Dispatchers.IO) { comparePdf(story, action.record, account::complete) }
                    if (state.value.story !== story) return@runTask
                    if (record.matches.isEmpty()) {
                        state.update { it.copy(documentMessage = "No matching passages were found. Earlier matches are unchanged.") }
                    } else {
                        val docs = requireNotNull(story.documents)
                        saveDocumentChange(story.copy(documents = docs.copy(records = docs.records.map {
                            if (it == action.record) record else it
                        })), "Compared the PDF. Check the cited pages.")
                    }
                }
            }
            is Action.RemovePdf -> {
                val docs = story?.documents ?: return
                if (story.demo || current.progress.isNotBlank() || action.record.kind != RecordKind.IMPORTED_PDF ||
                    action.record !in docs.records) return
                val remaining = docs.copy(records = docs.records - action.record)
                saveDocumentChange(story.copy(documents = remaining.takeIf { it.records.isNotEmpty() || it.leads.isNotEmpty() }),
                    "PDF removed from this version.")
            }
            Action.Home -> open(null)
            is Action.Open -> open(action.story, highlight = action.highlight)
            is Action.CheckFollowing -> {
                if (story != null || action.urls.isEmpty()) return
                runTask("Checking originals…") {
                    state.update { it.copy(checks = emptyMap()) }
                    withContext(Dispatchers.IO) {
                        checkFollowing(current.history, action.urls, discovery, { index, total ->
                            state.update { it.copy(progress = "Checking original $index of $total…") }
                        }, ::saveCheck)
                    }
                }
            }
            is Action.CancelAnalysis -> automatic.cancel(action.url)
            Action.Cancel -> {
                work?.cancel()
                state.update { it.copy(progress = "", error = "", lookup = null) }
            }
            is Action.UpdateSettings -> {
                if (current.settings.preferredModel != action.settings.preferredModel) topics.close()
                if (current.settings.automatic != action.settings.automatic ||
                    current.settings.preferredModel != action.settings.preferredModel) automatic.cancelAll()
                preferences.save(action.settings)
                state.update { it.copy(settings = action.settings) }
            }
            Action.RefreshModels -> account.refreshModels()
            Action.CancelSignIn -> account.cancelSignIn()
            Action.Disconnect -> {
                topics.close()
                automatic.cancelAll()
                act(Action.Cancel)
                // Permission belongs to the connected account. The next one starts by asking again.
                if (current.settings.requests == RequestConsent.ALLOWED)
                    act(Action.UpdateSettings(current.settings.copy(requests = RequestConsent.UNDECIDED)))
                state.update { it.copy(background = null) }
                account.disconnect()
            }
            Action.Demo -> {
                val sample = edition(getApplication<Application>().assets.open("edition.json").bufferedReader().use { it.readText() })
                val versions = sampleVersions(sample)
                open(versions.last(), versions.dropLast(1))
            }
            is Action.ViewVersion -> error("Historical copies are read-only in the reader")
            Action.ToggleFollow, Action.MarkReviewed -> {
                if (story == null || story.demo || current.progress.isNotEmpty()) return
                val result = if (action == Action.MarkReviewed) story.copy(unread = false)
                    else story.copy(followed = !story.followed, unread = false)
                state.update { it.copy(story = result) }
                updateHistory { save(result) }
            }
            is Action.CheckDevelopments -> {
                if (story == null || story.demo || (!action.compare && story.seed.pasted)) return
                if (action.compare && !current.connected) return fail("Connect ChatGPT to check other reports.")
                runTask("Checking for developments…") {
                    state.update { it.copy(checkMessage = "") }
                    val updated = withContext(Dispatchers.IO) {
                        checkDevelopments(story, action.compare, discovery, account::complete, progress = { message ->
                            if (isActive) state.update { it.copy(progress = message) }
                        })
                    }
                    if (state.value.story === story) saveUpdate(updated)
                }
            }
            is Action.Delete -> {
                topics.close()
                automatic.forget(action.story.seed.url)
                search(null)
                updateHistory { remove(action.story.seed.url) }
            }
            is Action.PastePost -> {
                if (story == null || story.seed.postAuthor == null || !story.seed.restricted ||
                    action.text.isBlank() || current.progress.isNotBlank()) return
                val text = action.text.trim().take(24_000)
                val passages = ArticleText.sentences(text)
                if (passages.size > 500) return fail("Paste up to 500 sentences from this post.")
                val copy = story.seed.copy(title = text.take(120), sentences = passages,
                    restricted = false, pasted = true, description = null)
                saveUpdate(recordRead(story, copy, System.currentTimeMillis()))
            }
            is Action.Paste, Action.Read, Action.ReadWithoutAnalysis -> runTask("Reading article…") {
                val input = current.url.trim()
                val article = withContext(Dispatchers.IO) {
                    if (action is Action.Paste) ArticleText.pasted(input, action.headline, action.body)
                    else discovery.read(input)
                }
                // A quick share after launch can race the initial history load.
                val previous = storage.withLock { state.value.history.firstOrNull { it.seed.url == article.url } }
                val update = recordRead(previous, article, System.currentTimeMillis())
                if (previous != null && update.story != previous) automatic.forget(article.url)
                saveUpdate(update, opening = true)
                automatic.submit(action, previous, update.story, current.settings)
            }
            is Action.Compare -> {
                if (story == null || story.demo) return
                if (!current.connected) return fail("Connect ChatGPT to compare this story.")
                val seed = if (story.seed.restricted && story.seed.title.isBlank()) {
                    val title = action.headline.orEmpty().trim().take(300)
                    if (title.isEmpty()) return fail("Enter the headline to find coverage.")
                    story.seed.copy(title = title)
                } else story.seed
                runTask(if (seed.restricted) "Finding accessible coverage…" else "Preparing comparison…") {
                    val urls = if (action.selectedOnly) action.extraUrls else if (action.extraUrls.isEmpty()) emptyList() else
                        (action.extraUrls + story.sources.map { it.url }).distinct()
                    val compared = withContext(Dispatchers.Default) {
                        discovery.compare(seed, urls) { message ->
                            if (isActive) state.update { it.copy(progress = message) }
                        }
                    }
                    saveUpdate(story.recordComparison(compared, System.currentTimeMillis()))
                }
            }
            is Action.FindDocuments -> {
                if (story == null || story.demo || story.seed.restricted) return
                if (!current.connected) return fail("Connect ChatGPT to find primary sources.")
                val target = action.claimIndex
                if (target != null && story.seed.sentences.getOrNull(target).isNullOrBlank()) return
                runTask("Looking for primary sources…") {
                    state.update { it.copy(documentMessage = "", documentTarget = target) }
                    val found = withContext(Dispatchers.IO) {
                        findDocuments(story, target, account::search, discovery::read, account::complete)
                    }
                    if (state.value.story !== story) return@runTask
                    val message = when {
                        found.records.isNotEmpty() -> "Search complete. Check the matched passages below."
                        found.leads.isNotEmpty() -> "Only unverified links were found. Earlier matches are unchanged."
                        else -> "No matching records were found. Earlier results are unchanged."
                    }
                    if (found.records.isEmpty() && found.leads.isEmpty()) {
                        state.update { it.copy(documentMessage = message) }
                        return@runTask
                    }
                    val result = story.addDocuments(found)
                    state.update { it.copy(story = result, answer = null, documentMessage = message) }
                    updateHistory { save(result) }
                }
            }
            is Action.ResearchPublisher -> {
                if (story == null || story.demo || action.publisher !in story.researchPublishers()) return
                if (!current.connected) return fail("Connect ChatGPT to research this publisher.")
                runTask("Checking publisher sources…") {
                    val profile = withContext(Dispatchers.IO) {
                        researchPublisher(action.publisher, account::search, discovery::read, account::complete)
                    }
                    if (state.value.story !== story || profile.publisher != action.publisher) return@runTask
                    val result = story.copy(profiles = listOf(profile) +
                        story.profiles.orEmpty().filterNot { it.publisher == profile.publisher })
                    state.update { it.copy(story = result) }
                    updateHistory { save(result) }
                }
            }
            Action.AnalyzePerspectives -> {
                if (story == null || story.demo || story.perspectiveArticles().size < 2) return
                if (!current.connected) return fail("Connect ChatGPT to analyze perspectives.")
                runTask("Analyzing perspectives…") {
                    val analysis = withContext(Dispatchers.Default) {
                        analyzePerspectives(story, account::complete)
                    }
                    if (state.value.story !== story) return@runTask
                    val result = story.copy(perspectives = analysis)
                    state.update { it.copy(story = result) }
                    updateHistory { save(result) }
                }
            }
            is Action.Lookup -> {
                if (story == null || story.demo || story.seed.restricted) return
                if (!current.connected) return fail("Connect ChatGPT to look up this name.")
                runTask("Looking up background…", lookup = action) {
                    val answer = withContext(Dispatchers.Default) { research.lookup(story, action.entity) }
                    state.update { it.copy(lookup = null, background = Background(action.entity, answer)) }
                }
            }
            is Action.Explain -> {
                if (story == null || action.index !in story.seed.sentences.indices || story.seed.restricted) return
                if (!story.demo && !current.connected) return fail("Connect ChatGPT to explain this passage.")
                runTask("Explaining this passage…") {
                    state.update { it.copy(explanation = null) }
                    val text = withContext(Dispatchers.Default) {
                        explainer.explain(story, action.index, action.portuguese, action.simple)
                    }
                    state.update { it.copy(explanation = Explanation(action, text)) }
                }
            }
            is Action.Ask -> {
                if (story == null) return
                if (!story.demo && !current.connected) return fail("Connect ChatGPT before asking a question.")
                runTask("Checking the passages…") {
                    val result = withContext(Dispatchers.Default) {
                        if (action.acrossTime) askAcrossTime(current.versions(), action.question, account::complete)
                        else questions.ask(story, action.question)
                    }
                    state.update { it.copy(answer = result) }
                }
            }
        }
    }
}
