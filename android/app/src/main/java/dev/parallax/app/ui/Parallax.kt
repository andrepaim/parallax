package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.Action
import dev.parallax.app.R
import dev.parallax.app.State
import dev.parallax.app.Story
import dev.parallax.app.ReadingMark
import dev.parallax.app.formatSavedAt
import dev.parallax.app.account.SignInPhase

@Composable
fun Parallax(state: State, act: (Action) -> Unit) {
    ParallaxTheme(settings = state.settings) {
        val p = LocalPalette.current
        var section by rememberSaveable { mutableStateOf(Section.HOME) }
        var today by rememberSaveable {
            mutableStateOf(state.settings.startInToday && state.shareId == 0L && state.url.isEmpty() && state.story == null && state.explore == null)
        }
        var following by rememberSaveable { mutableStateOf(false) }
        var account by rememberSaveable { mutableStateOf(false) }
        val openAccount = { account = true }
        var settings by rememberSaveable(state.story?.seed?.url, state.url) { mutableStateOf(false) }
        val openSettings = { settings = true }
        // Incoming Android shares must reveal the link field, even from a nested library page.
        var seenShare by rememberSaveable { mutableLongStateOf(state.shareId) }
        var previousUrl by remember { mutableStateOf(state.url) }
        LaunchedEffect(state.url, state.shareId) {
            val newShare = state.shareId != 0L && seenShare != state.shareId
            if ((newShare || state.url.isNotEmpty() && previousUrl != state.url) && state.story == null) {
                section = Section.HOME
                if (newShare) {
                    settings = false
                    account = false
                }
                following = false
                today = false
            }
            seenShare = state.shareId
            previousUrl = state.url
        }
        val previous = rememberSaveableStateHolder()
        BackHandler(settings) { settings = false }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (settings || state.story == null) p.paper else p.reading, contentColor = p.ink
        ) {
            Box(Modifier.safeDrawingPadding()) {
                if (settings) {
                    SettingsPage(state, act, openAccount) { settings = false }
                } else previous.SaveableStateProvider("reading") {
                    val pages = rememberSaveableStateHolder()
                    when {
                        state.story != null -> key(state.story.seed.url) {
                            val url = state.story.seed.url
                            val analysis = state.analysis[url]
                            val active = analysis?.takeIf { it.active && state.progress.isEmpty() }
                            val readerState = if (active == null) state else state.copy(progress = active.message)
                            Reader(readerState, { action ->
                                act(if (active != null && action == Action.Cancel) Action.CancelAnalysis(url) else action)
                            }, openAccount, openSettings)
                        }
                        state.explore != null -> pages.SaveableStateProvider("topics") {
                            ExplorePage(state, state.explore, act, openAccount)
                        }
                        today -> pages.SaveableStateProvider("today") {
                            TodayPage(state, act, library = {
                                today = false
                                section = Section.LIBRARY
                            }) { today = false }
                        }
                        following -> pages.SaveableStateProvider("following") {
                            FollowingPage(state, act) { following = false }
                        }
                        section == Section.LIBRARY -> pages.SaveableStateProvider("library") {
                            LibraryPage(state, act, openAccount, { SectionBar(section) { section = it } }) {
                                section = Section.HOME
                            }
                        }
                        // Not kept: skipping analysis applies to one link, so leaving Home clears that choice.
                        else -> Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                Home(state, act, openAccount, openSettings, { today = true }) { following = true }
                            }
                            SectionBar(section) { section = it }
                        }
                    }
                }
            }
        }
        if (account) AccountSheet(state, act) { account = false }
    }
}

private enum class Section(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_home), LIBRARY("Library", R.drawable.ic_library)
}

@Composable
private fun SectionBar(current: Section, select: (Section) -> Unit) {
    val p = LocalPalette.current
    Column {
        Rule()
        NavigationBar(containerColor = p.paper, tonalElevation = 0.dp, windowInsets = WindowInsets(0, 0, 0, 0)) {
            Section.entries.forEach { section ->
                NavigationBarItem(selected = current == section, onClick = { select(section) },
                    icon = { Icon(painterResource(section.icon), contentDescription = null) },
                    label = { Text(section.label) })
            }
        }
    }
}

@Composable
private fun HomeBar(state: State, openAccount: () -> Unit, openSettings: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 22.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Icon(painterResource(R.drawable.ic_mark), contentDescription = null, tint = p.blue)
        Text("Parallax", Modifier.weight(1f).padding(top = 5.dp), fontFamily = Newsreader,
            fontSize = 28.sp, fontWeight = FontWeight.Medium, lineHeight = 30.sp, letterSpacing = (-1).sp)
        IconButton(onClick = openSettings, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.Settings, contentDescription = "Settings")
        }
        val pending = state.signInPhase != SignInPhase.READY
        IconButton(onClick = openAccount, modifier = Modifier.size(48.dp).semantics {
            stateDescription = when {
                state.connected -> "Connected"
                state.signInPhase == SignInPhase.RETRY -> "Connection needs attention"
                pending -> "Sign-in in progress"
                else -> "Signed out"
            }
        }) {
            Box {
                Icon(painterResource(R.drawable.ic_account), contentDescription = "Account")
                if (pending) Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(p.blue, CircleShape))
            }
        }
    }
}

@Composable
private fun Home(state: State, act: (Action) -> Unit, openAccount: () -> Unit, openSettings: () -> Unit,
    openToday: () -> Unit, checkFollowing: () -> Unit) {
    var paste by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = state.progress.isNotBlank()
    val focus = LocalFocusManager.current
    val automatic = state.settings.automatic.enabled
    var analyze by rememberSaveable(automatic) { mutableStateOf(true) }
    val read = {
        focus.clearFocus()
        act(if (automatic && !analyze) Action.ReadWithoutAnalysis else Action.Read)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        HomeBar(state, openAccount, openSettings)
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(top = 32.dp, bottom = 30.dp)) {
            Headline("Open an article")
            Spacer(Modifier.height(15.dp))
            LinkField(state.url, { act(Action.Url(it)) }, busy, read)
            if (busy) {
                ReadingProgress(state.progress) { act(Action.Cancel) }
            } else {
                if (automatic) {
                    if (state.connected || state.signInPhase == SignInPhase.STARTING) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(analyze, role = Role.Checkbox) { analyze = it },
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(analyze, onCheckedChange = null)
                            Body("Analyze this link if new", Modifier.padding(start = 12.dp), LocalPalette.current.ink)
                        }
                    } else Link("Connect ChatGPT for automatic analysis", openAccount)
                }
                Link("Paste article text", { focus.clearFocus(); paste = true })
                Rule()
                ActionRow("Explore a topic", { focus.clearFocus(); act(Action.ExploreTopics) },
                    "Preview · Search public reporting with ChatGPT")
                if (state.follows.isNotEmpty() || state.settings.startInToday) ActionRow("Today", openToday, "Changes in your followed topics")
            }
            val pending = state.analysis.filterValues { it.active }
            pending.entries.firstOrNull()?.let { (url, status) ->
                state.history.firstOrNull { it.seed.url == url }?.let { story ->
                    Rule()
                    Eyebrow("Automatic analysis" + if (pending.size > 1) " · ${pending.size - 1} waiting" else "",
                        Modifier.padding(top = 14.dp))
                    ActionRow(story.seed.title.ifBlank { story.seed.publisher }, { act(Action.Open(story)) }, status.message)
                    Link("Cancel analysis", { act(Action.CancelAnalysis(url)) })
                }
            }
            if (state.error.isNotEmpty() && !paste) ErrorMessage(state.error)
            if (state.history.isEmpty()) {
                SampleStory { act(Action.Demo) }
                Spacer(Modifier.height(12.dp))
            }
            val following = state.history.filter { it.followed }
            if (following.isNotEmpty()) {
                SectionTitle("Following", Modifier.padding(top = 14.dp, bottom = 6.dp))
                if (!busy) Link("Check followed stories", checkFollowing)
                following.forEach { story ->
                    HistoryRow(story, { act(Action.Open(story)) }, { removing = story.seed.url }, state.library[story.seed.url])
                }
            }
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                SectionTitle("Recent articles")
                Text("On this device", style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.detail)
            }
            if (following.size == state.history.size) Body("Articles you open will appear here.")
            if (state.history.isNotEmpty()) {
                state.history.filterNot { it.followed }.forEach { story ->
                    HistoryRow(story, { act(Action.Open(story)) }, { removing = story.seed.url }, state.library[story.seed.url])
                }
                Spacer(Modifier.height(12.dp))
                SampleStory { act(Action.Demo) }
            }
        }
    }
    if (paste) PasteSheet(state, act) { paste = false }
    state.history.firstOrNull { it.seed.url == removing }?.let { story ->
        ParallaxSheet("On this device", "Remove from history?", { removing = null }) {
            Snippet(story.seed.title.ifBlank { story.seed.publisher })
            Spacer(Modifier.height(12.dp))
            Body("This removes the article, all versions, comparisons, imported documents, highlights, notes and library entries from this device.")
            Spacer(Modifier.height(16.dp))
            Primary("Remove", { removing = null; act(Action.Delete(story)) }, Modifier.fillMaxWidth())
            Link("Cancel", { removing = null }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun LinkField(url: String, change: (String) -> Unit, busy: Boolean, read: () -> Unit) {
    val p = LocalPalette.current
    val enabled = !busy && url.isNotBlank()
    Row(
        Modifier.fillMaxWidth().background(p.sheet, RoundedCornerShape(15.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(painterResource(R.drawable.ic_link), contentDescription = null)
        BasicTextField(
            value = url, onValueChange = change, readOnly = busy, singleLine = true,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Article link" },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = p.ink), cursorBrush = SolidColor(p.blue),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (enabled) read() })
        ) { input ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (url.isEmpty()) Body("Paste an article or X link")
                input()
            }
        }
        IconButton(
            onClick = read, enabled = enabled, modifier = Modifier.size(48.dp).background(p.blue, CircleShape),
            colors = IconButtonDefaults.iconButtonColors(contentColor = p.onBlue, disabledContentColor = p.onBlue.copy(alpha = .65f))
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open link", modifier = Modifier.size(22.dp))
        }
    }
}

private val tiles = listOf(
    Color(0xFF34466B), Color(0xFF6B3434), Color(0xFF36543F),
    Color(0xFF5A4628), Color(0xFF463A5C), Color(0xFF2A5055)
)

@Composable
internal fun HistoryRow(story: Story, open: () -> Unit, options: () -> Unit, mark: ReadingMark) {
    val seed = story.seed
    val publisher = seed.publisher.ifBlank { "Article" }
    val label = when {
        seed.pasted -> "$publisher · Pasted copy"
        seed.restricted -> "$publisher · Restricted"
        else -> publisher
    }
    val title = seed.title.ifBlank { "Restricted article" }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = open).padding(vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val tile = tiles[Math.floorMod(publisher.hashCode(), tiles.size)]
            val name = publisher.removePrefix("The ")
            Box(Modifier.size(40.dp, 44.dp).background(tile, RoundedCornerShape(9.dp)).clearAndSetSemantics {},
                contentAlignment = Alignment.Center) {
                Text(name.take(1).uppercase(), fontFamily = Newsreader, fontWeight = FontWeight.Medium,
                    color = Color(0xFFFBF7EF), fontSize = with(LocalDensity.current) { 24.dp.toSp() })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.detail)
                Snippet(title)
                val notes = listOfNotNull("Bookmarked".takeIf { mark.bookmarked },
                    "${mark.percent}% read".takeIf { mark.percent > 0 }, mark.tags.takeIf { it.isNotEmpty() }?.joinToString { "#$it" })
                if (notes.isNotEmpty()) Eyebrow(notes.joinToString(" · "))
                if (story.followed) {
                    if (story.unread) Text("Unread changes", color = LocalPalette.current.blue,
                        style = MaterialTheme.typography.labelLarge)
                    Eyebrow(formatSavedAt(story.checkedAt)?.let { "Checked $it" } ?: "Not checked yet")
                }
            }
        }
        IconButton(onClick = options, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.MoreVert, contentDescription = "Article options for $title")
        }
    }
    Rule()
}

@Composable
private fun SampleStory(open: () -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(p.sheet).clickable(role = Role.Button, onClick = open).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HarborIllustration()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Explore a sample story", style = MaterialTheme.typography.titleSmall)
                Text("Fictional example · Works offline", style = MaterialTheme.typography.bodySmall, color = p.detail)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun ErrorMessage(message: String) {
    Body(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 8.dp),
        color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ReadingProgress(message: String, cancel: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Body(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
        Link("Cancel", cancel)
    }
}

@Composable
private fun PasteSheet(state: State, act: (Action) -> Unit, close: () -> Unit) {
    var headline by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    val busy = state.progress.isNotBlank()
    val dismiss = { if (busy) act(Action.Cancel); close() }
    ParallaxSheet("Local copy", "Paste article text", dismiss) {
        Body("Use text you have permission to share. Include the original link and at least three sentences totaling 240 characters. Parallax saves this copy on this device and marks it as pasted.")
        Spacer(Modifier.height(12.dp))
        Field(state.url, { act(Action.Url(it)) }, "Original link", url = true)
        Spacer(Modifier.height(8.dp))
        Field(headline, { headline = it.take(500) }, "Headline")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            body, { body = it.take(24_000) }, Modifier.fillMaxWidth(), label = { Text("Article text") },
            minLines = 3, maxLines = 6, shape = RoundedCornerShape(12.dp)
        )
        if (submitted && state.error.isNotEmpty()) ErrorMessage(state.error)
        Spacer(Modifier.height(16.dp))
        if (busy) ReadingProgress(state.progress) { act(Action.Cancel) }
        else Primary("Read copy", { submitted = true; act(Action.Paste(headline, body)) }, Modifier.fillMaxWidth(),
            enabled = state.url.isNotBlank() && headline.isNotBlank() && body.trim().length >= 240)
    }
}

@Composable
private fun AccountSheet(state: State, act: (Action) -> Unit, close: () -> Unit) {
    val phase = state.signInPhase
    val working = phase == SignInPhase.STARTING || phase == SignInPhase.FINISHING
    ParallaxSheet("Account", "Your connection", close) {
        if (state.connected) {
            Body("You can compare sources and ask questions about an article.")
        } else if (phase == SignInPhase.READY) {
            Body("Connect ChatGPT to compare reports, research documents and publishers, explain passages and ask questions. When you confirm or allow requests, or enable automatic analysis for new links, relevant headlines, dates, publisher domains, excerpts or questions are sent to OpenAI. These requests may count toward your subscription usage allowance.")
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.accountMessage.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Body(state.accountMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = LocalPalette.current.ink)
        }
        Spacer(Modifier.height(16.dp))
        if (state.connected) {
            Primary("Done", close, Modifier.fillMaxWidth())
            Link("Disconnect", { act(Action.Disconnect); close() }, Modifier.fillMaxWidth())
        } else if (!working) {
            val label = when (phase) {
                SignInPhase.BROWSER -> "Reopen browser"
                SignInPhase.RETRY -> "Retry connection"
                else -> "Connect ChatGPT"
            }
            Primary(label, { act(Action.Connect) }, Modifier.fillMaxWidth())
            if (phase == SignInPhase.BROWSER || phase == SignInPhase.RETRY) {
                Link("Cancel sign-in", { act(Action.CancelSignIn) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun PostPasteSheet(state: State, act: (Action) -> Unit, close: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val busy = state.progress.isNotBlank()
    ParallaxSheet("X post", "Paste post text", { if (busy) act(Action.Cancel); close() }) {
        Body("Only paste text you have permission to use. Parallax labels this copy as unverified and saves it on this device.")
        OutlinedTextField(text, { text = it.take(24_000) }, Modifier.fillMaxWidth().padding(vertical = 14.dp),
            label = { Text("Post text") }, minLines = 3, maxLines = 7)
        ReaderError(state.error)
        if (busy) ReadingProgress(state.progress) { act(Action.Cancel) }
        else Primary("Read post", { act(Action.PastePost(text)); close() }, Modifier.fillMaxWidth(), text.isNotBlank())
    }
}
