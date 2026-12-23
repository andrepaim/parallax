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
            reader.act(Action.Home)
            val link = sharedLink(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty())
            reader.act(Action.Url(link.orEmpty()))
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
    private val discovery = Discovery(account::search, account::complete)
    private val research = EntityResearch(account::research)
    private val explainer = Explainer(account::complete)
    private val questions = Questions(account::complete)
    private var work: Job? = null

    init {
        viewModelScope.launch {
            account.connection.collect { connection ->
                state.update { it.copy(connected = connection.connected, accountMessage = connection.message,
                    signInPhase = connection.phase, catalog = connection.catalog) }
            }
        }
        updateHistory {}
    }

    fun fail(message: String) = state.update { it.copy(error = message) }

    private fun updateHistory(loadVersionsFor: String? = null, change: History.() -> Unit) {
        viewModelScope.launch {
            storage.withLock {
                try {
                    val (saved, versions) = withContext(Dispatchers.IO) {
                        history.change()
                        history.all() to loadVersionsFor?.let { history.previous(it) }
                    }
                    state.update {
                        if (versions != null && it.story?.seed?.url == loadVersionsFor)
                            it.copy(history = saved, previousVersions = versions)
                        else it.copy(history = saved)
                    }
                } catch (_: android.database.SQLException) {
                    fail("Could not update local history. Check the space on this device.")
                }
            }
        }
    }

    private fun open(story: Story?, versions: List<Story> = emptyList()) {
        work?.cancel()
        state.update { it.copy(story = story, previousVersions = versions, checkMessage = "", documentMessage = "",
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
            it.copy(story = result, previousVersions = older, checkMessage = update.message, documentMessage = "",
                url = if (opening) "" else it.url, answer = null, explanation = null, lookup = null, background = null)
        }
        updateHistory(if (opening) result.seed.url else null) { save(result, archive = update.archive) }
    }

    private fun runTask(progress: String, lookup: Action.Lookup? = null, task: suspend () -> Unit) {
        if (work?.isActive == true) return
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
            Action.Connect, is Action.Browse -> error("Requires an activity")
            is Action.Url -> state.update { it.copy(url = action.value.take(8192), error = "") }
            Action.Home -> open(null)
            is Action.Open -> open(action.story)
            Action.Cancel -> {
                work?.cancel()
                state.update { it.copy(progress = "", error = "", lookup = null) }
            }
            is Action.UpdateSettings -> {
                preferences.save(action.settings)
                state.update { it.copy(settings = action.settings) }
            }
            Action.RefreshModels -> account.refreshModels()
            Action.CancelSignIn -> account.cancelSignIn()
            Action.Disconnect -> {
                act(Action.Cancel)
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
            is Action.Delete -> updateHistory { remove(action.story.seed.url) }
            is Action.Paste, Action.Read -> runTask("Reading article…") {
                val input = current.url.trim()
                val article = withContext(Dispatchers.IO) {
                    if (action is Action.Paste) ArticleText.pasted(input, action.headline, action.body)
                    else discovery.read(input)
                }
                // A quick share after launch can race the initial history load.
                val previous = storage.withLock { state.value.history.firstOrNull { it.seed.url == article.url } }
                saveUpdate(recordRead(previous, article, System.currentTimeMillis()), opening = true)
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
                    val urls = if (action.extraUrls.isEmpty()) emptyList() else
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
