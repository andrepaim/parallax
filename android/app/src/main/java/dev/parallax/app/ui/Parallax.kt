package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import dev.parallax.app.companion.Entity
import dev.parallax.app.companion.entityIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State
import dev.parallax.app.account.SignInPhase
import androidx.compose.runtime.saveable.rememberSaveable

private val Paper = Color(0xFFFFFEF9)
private val Ink = Color(0xFF22272F)
private val Detail = Color(0xFF60656D)
private val Blue = Color(0xFF294BB0)
private val Wash = Color(0xFFE9EEFF)
private val Line = Color(0xFFDADBD5)
private val Warm = Color(0xFF985519)
private val DarkPaper = Color(0xFF1D2023)
private val DarkInk = Color(0xFFF1EFE8)
private val DarkBlue = Color(0xFFB4C8FF)

internal data class Palette(val paper: Color, val ink: Color, val detail: Color, val blue: Color, val wash: Color, val line: Color, val warm: Color)
internal val LocalPalette = staticCompositionLocalOf { Palette(Paper, Ink, Detail, Blue, Wash, Line, Warm) }

@Composable
fun Parallax(state: State, act: (Action) -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val p = if (dark) Palette(DarkPaper, DarkInk, Color(0xFFB2BAC5), DarkBlue, Color(0xFF303D60), Color(0xFF474C52), Color(0xFFFFC588)) else Palette(Paper, Ink, Detail, Blue, Wash, Line, Warm)
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = p.blue, surface = p.paper, background = p.paper, onSurface = p.ink) else lightColorScheme(primary = p.blue, surface = p.paper, background = p.paper, onSurface = p.ink)) {
            var account by rememberSaveable { mutableStateOf(false) }
            Surface(color = p.paper, modifier = Modifier.fillMaxSize()) {
                if (state.story == null) Home(state, act) { account = true } else Reader(state, act) { account = true }
            }
            if (account) AccountDialog(state, act) { account = false }
        }
    }
}

@Composable private fun Brand() {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(26.dp)) {
            val s = size.width
            drawRect(p.blue, topLeft = androidx.compose.ui.geometry.Offset(s*.05f, s*.23f), size = androidx.compose.ui.geometry.Size(s*.57f, s*.57f), style = Stroke(2.dp.toPx()))
            drawRect(p.blue, topLeft = androidx.compose.ui.geometry.Offset(s*.34f, s*.08f), size = androidx.compose.ui.geometry.Size(s*.57f, s*.57f), style = Stroke(2.dp.toPx()))
            drawRect(p.blue, topLeft = androidx.compose.ui.geometry.Offset(s*.34f, s*.23f), size = androidx.compose.ui.geometry.Size(s*.28f, s*.42f))
        }
        Spacer(Modifier.width(8.dp))
        Text("Parallax", color = p.ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 25.sp, letterSpacing = (-1).sp)
    }
}

@Composable internal fun Rule(strong: Boolean = false) { HorizontalDivider(thickness = if (strong) 2.dp else 1.dp, color = if (strong) LocalPalette.current.ink else LocalPalette.current.line) }
@Composable internal fun Eyebrow(text: String, modifier: Modifier = Modifier) { Text(text.uppercase(), modifier, color = LocalPalette.current.detail, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 10.sp, letterSpacing = 1.sp, lineHeight = 15.sp) }
@Composable internal fun Headline(text: String, modifier: Modifier = Modifier, size: Int = 34) { Text(text, modifier, color = LocalPalette.current.ink, fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = (size * 1.12f).sp, letterSpacing = (-0.8).sp) }
@Composable internal fun Body(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.detail) { Text(text, modifier, color = color, fontSize = 14.sp, lineHeight = 21.sp) }
@Composable internal fun Link(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) { TextButton(onClick = onClick, modifier = modifier.defaultMinSize(minHeight = 48.dp), contentPadding = PaddingValues(horizontal = 0.dp)) { Text(text, color = LocalPalette.current.blue, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) } }
@Composable internal fun Primary(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) { Button(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = LocalPalette.current.blue, contentColor = LocalPalette.current.paper)) { Text(text, fontWeight = FontWeight.SemiBold) } }
@Composable private fun Field(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, url: Boolean = false) { OutlinedTextField(value = value, onValueChange = onValue, label = { Text(label) }, modifier = modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text), shape = RoundedCornerShape(6.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LocalPalette.current.blue, unfocusedBorderColor = LocalPalette.current.line)) }

@Composable private fun Home(state: State, act: (Action) -> Unit, openAccount: () -> Unit) {
    val p = LocalPalette.current
    var paste by remember(state.url) { mutableStateOf(false) }
    var headline by remember(state.url) { mutableStateOf("") }
    var excerpt by remember(state.url) { mutableStateOf("") }
    var removing by remember { mutableStateOf<Story?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Brand()
            Link(if (state.connected) "Account" else if (state.signInPhase == SignInPhase.BROWSER) "Sign in…" else "Connect", openAccount)
        }
        Rule(true)
        Spacer(Modifier.height(32.dp))
        Eyebrow("A clearer view of the story")
        Spacer(Modifier.height(12.dp))
        Headline("Read beyond\nthe headline.")
        Spacer(Modifier.height(14.dp))
        Body("Bring an article. See how its claims are reported across other sources.", color = p.ink)
        Spacer(Modifier.height(26.dp))
        Field(state.url, { act(Action.Url(it)) }, "Paste an article URL", url = true)
        Spacer(Modifier.height(12.dp))
        Primary(if (state.progress.isNotEmpty()) state.progress else "Read article  →", { act(Action.Read) }, Modifier.fillMaxWidth(), state.progress.isEmpty() && state.url.isNotBlank())
        if (state.progress.isNotEmpty()) Link("Cancel", { act(Action.Cancel) })
        else if (state.url.isNotBlank()) Link("Paste article text instead", { paste = true })
        if (state.error.isNotEmpty()) { Spacer(Modifier.height(8.dp)); Body(state.error, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth().background(p.wash, RoundedCornerShape(6.dp)).padding(start = 16.dp, top = 13.dp, bottom = 13.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Eyebrow("No account needed"); Spacer(Modifier.height(4.dp)); Text("Try an interactive example", color = p.ink, fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 22.sp) }
            Link("Explore →", { act(Action.Demo) })
        }
        Spacer(Modifier.height(32.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Eyebrow("Your reading history"); Eyebrow("${state.history.size} saved") }
        Spacer(Modifier.height(10.dp)); Rule()
        if (state.history.isEmpty()) { Spacer(Modifier.height(18.dp)); Body("Articles you read will appear here."); Spacer(Modifier.height(24.dp)) }
        state.history.forEach { story ->
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { act(Action.Open(story)) }.padding(vertical = 4.dp)) {
                    Eyebrow(story.seed.publisher.ifBlank { "Article" } + if (story.seed.pasted) " · Pasted copy" else if (story.seed.restricted) " · Restricted" else "")
                    Spacer(Modifier.height(5.dp))
                    Text(story.seed.title.ifBlank { "Restricted article" }, color = p.ink, fontFamily = FontFamily.Serif, fontSize = 19.sp, lineHeight = 23.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { removing = story }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp), contentPadding = PaddingValues(4.dp)) { Text("Remove", color = p.detail, fontSize = 12.sp) }
            }
            Rule()
        }
        Spacer(Modifier.height(30.dp))
    }

    if (paste) AlertDialog(
        onDismissRequest = { paste = false },
        title = { Text("Use your own copy") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Body("Use text you have permission to share. Include at least three sentences and 240 characters. Parallax saves this copy locally and marks it as pasted.")
                Spacer(Modifier.height(12.dp))
                Field(headline, { headline = it.take(500) }, "Headline")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(excerpt, { excerpt = it.take(24_000) },
                    label = { Text("Article text") }, minLines = 3, maxLines = 6)
            }
        },
        confirmButton = {
            TextButton(enabled = headline.isNotBlank() && excerpt.trim().length >= 240,
                onClick = { paste = false; act(Action.Paste(headline, excerpt)) }) { Text("Read copy") }
        },
        dismissButton = { TextButton(onClick = { paste = false }) { Text("Cancel") } }
    )
    removing?.let { story -> AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove from history?") }, text = { Body("This removes the saved article and its comparisons from this device.") }, confirmButton = { TextButton(onClick = { act(Action.Delete(story)); removing = null }) { Text("Remove") } }, dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } }) }
}

@Composable private fun AccountDialog(state: State, act: (Action) -> Unit, close: () -> Unit) {
    val phase = state.signInPhase
    val working = phase == SignInPhase.STARTING || phase == SignInPhase.FINISHING
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Your connection", fontFamily = FontFamily.Serif) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (state.connected) {
                    Body("You can now compare sources and ask questions about an article.")
                } else if (phase == SignInPhase.READY) {
                    Body("Connect ChatGPT to compare reports, explain passages and ask questions. When you confirm a request, relevant headlines, article excerpts or questions are sent to OpenAI. These requests may count toward your subscription usage allowance.")
                }
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.accountMessage.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Body(state.accountMessage, color = LocalPalette.current.ink)
                }
                if (phase == SignInPhase.BROWSER || phase == SignInPhase.RETRY) {
                    Link("Cancel sign-in", { act(Action.CancelSignIn) })
                }
            }
        },
        confirmButton = {
            when {
                state.connected -> TextButton(onClick = close) { Text("Done") }
                !working -> TextButton(onClick = { act(Action.Connect) }) {
                    Text(when (phase) {
                        SignInPhase.BROWSER -> "Reopen browser"
                        SignInPhase.RETRY -> "Retry connection"
                        else -> "Connect ChatGPT"
                    })
                }
            }
        },
        dismissButton = {
            if (state.connected) TextButton(onClick = { act(Action.Disconnect); close() }) { Text("Disconnect") }
            else TextButton(onClick = close) { Text("Close") }
        }
    )
}

@Composable private fun Reader(state: State, act: (Action) -> Unit, openAccount: () -> Unit) {
    val story = state.story ?: return
    val p = LocalPalette.current
    var tab by remember(story.seed.url) { mutableStateOf(0) }
    var selected by remember(story.seed.url) { mutableIntStateOf(story.claims.firstOrNull()?.sentenceIndex ?: -1) }
    LaunchedEffect(story.claims) {
        if (story.claims.none { it.sentenceIndex == selected }) selected = story.claims.firstOrNull()?.sentenceIndex ?: -1
    }
    val restricted = story.seed.restricted
    val needsHeadline = restricted && story.seed.title.isBlank()
    var headline by remember(story.seed) { mutableStateOf("") }
    var explaining by remember(story) { mutableStateOf<Int?>(null) }
    var inspecting by remember(story) { mutableStateOf<Entity?>(null) }
    val entities by produceState(emptyList<Entity>(), story) {
        value = withContext(Dispatchers.Default) { entityIndex(story) }
    }
    val positions = remember(story.seed) {
        story.seed.sentences.indices.map { BringIntoViewRequester() }
    }
    var pendingJump by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(tab, pendingJump) {
        if (tab == 0) pendingJump?.let { index ->
            withFrameNanos { }
            positions[index].bringIntoView()
            pendingJump = null
        }
    }
    var disclosure by remember { mutableStateOf(false) }
    var askDisclosure by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var extra by remember { mutableStateOf("") }
    var question by remember(story.seed.url) { mutableStateOf("") }
    val scroll = remember(story.seed.url, tab) { ScrollState(0) }
    val ready = state.progress.isEmpty() && (!needsHeadline || headline.isNotBlank())
    BackHandler { act(Action.Home) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Link("← Home", { act(Action.Home) })
            Brand()
        }
        Box(Modifier.padding(horizontal = 22.dp)) { Rule(true) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            listOf("Article", "Overview", "Ask").forEachIndexed { index, title ->
                Column(Modifier.clickable { tab = index }.heightIn(min = 50.dp).semantics { this.selected = tab == index }, verticalArrangement = Arrangement.Bottom) {
                    Text(title, color = if (tab == index) p.ink else p.detail, fontWeight = if (tab == index) FontWeight.SemiBold else FontWeight.Normal, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))
                    Box(Modifier.height(2.dp).width(if (tab == index) 42.dp else 0.dp).background(p.blue))
                }
            }
        }
        Rule()
        if (state.progress.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { LinearProgressIndicator(Modifier.fillMaxWidth()); Spacer(Modifier.height(4.dp)); Body(state.progress) }
                Spacer(Modifier.width(16.dp)); Link("Cancel", { act(Action.Cancel) })
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 22.dp)) {
            Spacer(Modifier.height(24.dp))
            if (state.error.isNotEmpty()) { Eyebrow("Could not complete request"); Spacer(Modifier.height(4.dp)); Body(state.error, color = MaterialTheme.colorScheme.error); Spacer(Modifier.height(12.dp)) }
            if (story.demo) { Eyebrow("Fictional example · Works offline"); Spacer(Modifier.height(10.dp)) }
            if (story.seed.pasted) {
                Eyebrow("Pasted copy · Text unverified")
                Spacer(Modifier.height(10.dp))
            }
            when (tab) {
                0 -> {
                    Eyebrow(listOf(story.seed.publisher, story.seed.publishedAt.substringBefore("T")).filter { it.isNotBlank() }.joinToString(" · "))
                    Spacer(Modifier.height(10.dp)); Headline(story.seed.title.ifBlank { "Restricted article" }, size = 30)
                    if (!story.demo && story.seed.url.isNotBlank()) Link("Open original ↗", { act(Action.Browse(story.seed.url)) }) else Spacer(Modifier.height(18.dp))
                    if (restricted) {
                        Eyebrow("Original body unavailable")
                        Body("This publisher may require a subscription or sign-in. Open the original to read there, or find other reporting on this event.")
                        story.seed.description?.let { Spacer(Modifier.height(8.dp)); Body(it) }
                        if (needsHeadline) {
                            Spacer(Modifier.height(12.dp))
                            Field(headline, { headline = it.take(300) }, "Enter the public headline")
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (!story.demo) {
                        if (!state.connected) Link("Connect ChatGPT", openAccount)
                        Primary(if (restricted) "Find accessible coverage" else if (story.claims.isEmpty()) "Compare sources" else "Compare again", { if (!state.connected) openAccount() else { extra = ""; disclosure = true } }, Modifier.fillMaxWidth(), ready)
                        if (ready) Link("Add source URLs", { if (state.connected) adding = true else openAccount() })
                    }
                    if (story.hasComparison && (story.notes.firstOrNull()?.startsWith("This article changed") == true ||
                            story.notes.firstOrNull()?.startsWith("Kept the last") == true)) Body(story.notes.first())
                    if (restricted && story.hasComparison) {
                        AdditionalCoverage(story, act)
                        Link("Review sources and limits →", { tab = 1 })
                    } else if (!story.demo && story.hasComparison) {
                        Body(story.summary)
                        Link("Review claims and source access →", { tab = 1 })
                    } else if (story.notes.isNotEmpty()) {
                        Eyebrow("Coverage and source access")
                        Spacer(Modifier.height(6.dp))
                        story.notes.forEach { Body(it); Spacer(Modifier.height(6.dp)) }
                    }
                    Rule(); Spacer(Modifier.height(18.dp))
                    if (!restricted) {
                        Body(if (entities.isEmpty()) "Hold a sentence to explain it." else "Tap an underlined name for context. Hold any sentence to explain it.")
                        if (story.claims.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Eyebrow("Tap a marked claim to compare")
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    story.seed.sentences.forEachIndexed { index, sentence ->
                        val claim = story.claims.firstOrNull { it.sentenceIndex == index }
                        val active = claim != null && selected == index
                        Row(Modifier.fillMaxWidth().bringIntoViewRequester(positions[index]).height(IntrinsicSize.Min)) {
                            Box(Modifier.width(3.dp).fillMaxHeight().background(when {
                                active -> p.blue
                                claim != null -> p.line
                                else -> Color.Transparent
                            }))
                            Passage(sentence, index, entities, active, Modifier.weight(1f),
                                compare = if (claim == null) null else ({ selected = index; pendingJump = index }),
                                inspect = { inspecting = it }, explain = { explaining = index })
                        }
                        if (active && claim != null) {
                            Spacer(Modifier.height(16.dp)); Rule(true); Spacer(Modifier.height(14.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("How other sources put it", color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                Text(if (claim.evidence.size == 1) "1 source" else "${claim.evidence.size} sources", color = p.detail, fontSize = 11.sp)
                            }
                            if (claim.evidence.isEmpty()) { Spacer(Modifier.height(14.dp)); Body("No matching evidence was found in the reviewed text for this claim.") }
                            claim.evidence.forEach { EvidenceRow(it, story, act) }
                            Spacer(Modifier.height(20.dp))
                        }
                    }
                }
                1 -> {
                    Eyebrow("The story at a glance"); Spacer(Modifier.height(10.dp)); Headline("Overview", size = 30); Spacer(Modifier.height(18.dp)); Rule()
                    Spacer(Modifier.height(18.dp))
                    if (story.hasComparison) AdditionalCoverage(story, act)
                    if (entities.isNotEmpty()) {
                        Spacer(Modifier.height(22.dp))
                        Eyebrow("Names and concepts")
                        entities.forEach { item ->
                            Link("${item.name} · ${item.mentions.size}", { inspecting = item })
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (story.summary.isNotBlank()) {
                        Text(story.summary, color = p.ink, fontFamily = FontFamily.Serif, fontSize = 19.sp, lineHeight = 29.sp)
                    } else if (!story.hasComparison) {
                        Body(if (restricted) "Use the Article tab to find accessible coverage."
                            else "Compare sources to see an overview of this story.")
                    }
                    if (!story.demo && story.claims.isNotEmpty()) {
                        Spacer(Modifier.height(20.dp))
                        Eyebrow("Jump to a claim")
                        story.claims.forEach { claim ->
                            val quoted = claim.evidence.count { it.sentenceIndex != null }
                            Column(Modifier.fillMaxWidth().clickable {
                                selected = claim.sentenceIndex
                                pendingJump = selected
                                tab = 0
                            }.padding(vertical = 14.dp)) {
                                Text(story.seed.sentences[claim.sentenceIndex], color = p.blue,
                                    fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 24.sp)
                                Spacer(Modifier.height(6.dp))
                                Body("$quoted of ${claim.evidence.size} sources have a passage →")
                            }
                            Rule()
                        }
                    }
                    if (story.notes.isNotEmpty()) { Spacer(Modifier.height(24.dp)); Eyebrow("What to keep in mind"); story.notes.forEach { Spacer(Modifier.height(12.dp)); Body("•  $it", color = p.ink) } }
                    if (story.sources.isNotEmpty()) { Spacer(Modifier.height(28.dp)); Eyebrow("Sources considered"); Spacer(Modifier.height(10.dp)); Rule(); story.sources.forEach { source -> SourceRow(source, story.demo, act) } }
                    if (!restricted && story.claims.isEmpty() && !story.demo) { Spacer(Modifier.height(20.dp)); Primary("Compare sources", { if (!state.connected) openAccount() else { extra = ""; disclosure = true } }, Modifier.fillMaxWidth()) }
                }
                else -> {
                    Eyebrow("Ask about the reporting"); Spacer(Modifier.height(10.dp)); Headline("Follow your curiosity.", size = 30); Spacer(Modifier.height(14.dp))
                    if (restricted) Body("Only accessible reports are available for questions. The original body was unavailable.")
                    Body(if (story.demo) "Ask about this fictional example. Answers use offline keyword matching and point back to the example text." else "Ask a question about this story and its sources. Answers point back to the reporting.")
                    if (!story.demo && !state.connected) Link("Connect ChatGPT", openAccount)
                    Spacer(Modifier.height(20.dp)); Field(question, { question = it.take(2000) }, "Your question")
                    Spacer(Modifier.height(12.dp)); Primary("Ask Parallax", { if (story.demo) { act(Action.Ask(question)); question = "" } else if (!state.connected) openAccount() else askDisclosure = true }, Modifier.fillMaxWidth(), question.isNotBlank() && state.progress.isEmpty() && (!restricted || story.sources.isNotEmpty()))
                    state.answer?.let { answer ->
                        Spacer(Modifier.height(28.dp)); Rule(true); Spacer(Modifier.height(16.dp)); Eyebrow("Your question"); Spacer(Modifier.height(6.dp))
                        Text(answer.question, color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp)
                        Spacer(Modifier.height(16.dp)); Eyebrow("Answer"); Spacer(Modifier.height(8.dp))
                        Text(answer.text, color = p.ink, fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 28.sp)
                        if (answer.evidence.isNotEmpty()) { Spacer(Modifier.height(22.dp)); Eyebrow("Sources"); answer.evidence.forEachIndexed { index, ref ->
                            val source = if (ref.articleIndex == -1) story.seed else story.sources[ref.articleIndex]
                            val label = "[${index+1}] ${source.publisher}"
                            if (story.demo) Body(label) else Link("$label ↗", { act(Action.Browse(source.url)) })
                        } }
                    }
                }
            }
            Spacer(Modifier.height(42.dp))
        }
    }
    inspecting?.let { entity ->
        EntitySheet(story, entity, act, { inspecting = null }) { index ->
            selected = index
            pendingJump = index
            tab = 0
        }
    }
    explaining?.let { index ->
        ExplainSheet(state, index, act, {
            if (state.progress == "Explaining this passage…") act(Action.Cancel)
            explaining = null
        }, openAccount)
    }
    if (disclosure) AlertDialog(
        onDismissRequest = { disclosure = false },
        title = { Text(if (restricted) "Find other reports?" else "Compare this story?", fontFamily = FontFamily.Serif) },
        text = {
            Body(if (restricted) "ChatGPT will receive the headline, publisher, public date and description when available, and excerpts from accessible reports to match this event. This may count toward your usage allowance. The original body is unavailable."
                else "ChatGPT will receive event details and article excerpts. Automatic search also sends the public article URL without query parameters, or just the host for a pasted copy. This may count toward your usage allowance. Results may be incomplete. Check the original sources for context.")
        },
        confirmButton = {
            TextButton(onClick = {
                disclosure = false
                val urls = extra.lines().map { it.trim() }.filter { it.isNotEmpty() }
                act(Action.Compare(urls, headline.takeIf { needsHeadline }))
            }) { Text(if (restricted) "Find reports" else "Compare sources") }
        },
        dismissButton = { TextButton(onClick = { disclosure = false }) { Text("Not now") } }
    )
    if (askDisclosure) AlertDialog(onDismissRequest = { askDisclosure = false }, title = { Text("Send your question?", fontFamily = FontFamily.Serif) }, text = { Body("Your question and relevant source excerpts will be sent to ChatGPT to prepare an answer. This requires a connection and may count toward your usage allowance. Check the cited reporting for context.") }, confirmButton = { TextButton(onClick = { askDisclosure = false; act(Action.Ask(question)); question = "" }) { Text("Send question") } }, dismissButton = { TextButton(onClick = { askDisclosure = false }) { Text("Not now") } })
    if (adding) AlertDialog(onDismissRequest = { adding = false }, title = { Text("Add sources", fontFamily = FontFamily.Serif) }, text = { Column { Body("Add article URLs, one per line, then run the comparison again."); Spacer(Modifier.height(12.dp)); OutlinedTextField(value = extra, onValueChange = { extra = it }, label = { Text("Source URLs") }, minLines = 3, modifier = Modifier.fillMaxWidth()) } }, confirmButton = { TextButton(enabled = extra.isNotBlank(), onClick = { adding = false; disclosure = true }) { Text("Continue") } }, dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } })
}

@Composable private fun EvidenceRow(evidence: Evidence, story: Story, act: (Action) -> Unit) {
    val p = LocalPalette.current
    val source = if (evidence.articleIndex == -1) story.seed else story.sources.getOrNull(evidence.articleIndex)
    val label = when (evidence.relation) { Relation.AGREES -> "Agrees"; Relation.QUALIFIES -> "Adds context"; Relation.DISAGREES -> "Differs"; Relation.NOT_FOUND -> "Not found in reviewed text"; Relation.UNCLEAR -> "Unclear" }
    val tone = when (evidence.relation) { Relation.AGREES -> p.blue; Relation.QUALIFIES, Relation.DISAGREES -> p.warm; else -> p.detail }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
            Text(source?.publisher?.ifBlank { "Source" } ?: "Source", modifier = Modifier.weight(1f), color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp)); Text(label, color = tone, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(6.dp))
        val quote = evidence.sentenceIndex?.let { source?.sentences?.getOrNull(it) }
        if (quote != null) Text("“$quote”", color = p.ink, fontFamily = FontFamily.Serif, fontSize = 16.sp, lineHeight = 23.sp)
        else Body(if (evidence.relation == Relation.NOT_FOUND) "Not found in the reviewed text." else "The source does not clearly establish this claim.")
        if (source != null && source.url.isNotBlank() && !story.demo) Link("Open source ↗", { act(Action.Browse(source.url)) }) else Spacer(Modifier.height(14.dp))
        Rule()
    }
}

@Composable private fun SourceRow(source: Article, demo: Boolean, act: (Action) -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Eyebrow(source.publisher)
        Spacer(Modifier.height(4.dp))
        Text(source.title, color = p.ink, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 23.sp)
        if (!demo && source.url.isNotBlank()) Link("Open source ↗", { act(Action.Browse(source.url)) }) else Spacer(Modifier.height(14.dp))
        Rule()
    }
}
