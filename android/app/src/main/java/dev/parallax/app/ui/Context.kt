package dev.parallax.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State
import dev.parallax.app.companion.Entity

@Composable
internal fun Passage(
    text: String, index: Int, entities: List<Entity>, active: Boolean, modifier: Modifier,
    compare: (() -> Unit)?, inspect: (Entity) -> Unit, explain: () -> Unit
) {
    val p = LocalPalette.current
    val styles = TextLinkStyles(SpanStyle(color = p.blue, fontWeight = FontWeight.Medium,
        textDecoration = TextDecoration.Underline))
    val annotated = buildAnnotatedString {
        append(text)
        for (entity in entities) {
            for (mention in entity.mentions) {
                if (mention.sentenceIndex != index) continue
                addLink(LinkAnnotation.Clickable(entity.name, styles) { inspect(entity) }, mention.start, mention.end)
            }
        }
    }
    // Names load after the text and rebuild it. Handling taps outside it keeps a press that is under way.
    Box(modifier.fillMaxWidth().padding(bottom = 13.dp).drawBehind {
            // Paint in the gutter so returning to a sentence never reflows its text or links.
            if (compare != null && !active) {
                val x = if (layoutDirection == LayoutDirection.Ltr) -13.dp.toPx() else size.width + 11.dp.toPx()
                drawRect(p.blue.copy(alpha = .55f), Offset(x, 0f), Size(2.dp.toPx(), size.height))
            }
            if (active) {
                val margin = 13.dp.toPx()
                val edge = 3.dp.toPx()
                val start = if (layoutDirection == LayoutDirection.Ltr) -margin else 0f
                drawRect(p.wash, Offset(start, 0f), Size(size.width + margin, size.height))
                val left = if (layoutDirection == LayoutDirection.Ltr) start else size.width + margin - edge
                drawRect(p.blue, Offset(left, 0f), Size(edge, size.height))
            }
        }.combinedClickable(
            onClickLabel = if (compare != null) "Compare claim" else "Explain passage",
            onClick = compare ?: explain, onLongClickLabel = "Explain passage", onLongClick = explain
        ).semantics {
            selected = active
            if (compare != null) customActions = listOf(CustomAccessibilityAction("Explain passage") {
                explain()
                true
            })
        }) {
        Text(annotated, Modifier.fillMaxWidth(), color = p.readingText, style = LocalArticleStyle.current)
    }
}

/** Sits under a claim in the article. It opens the same comparison as the sentence above it. */
@Composable
internal fun ClaimMark(tally: String, compare: () -> Unit) {
    val p = LocalPalette.current
    Text(tally, Modifier.padding(bottom = 10.dp).heightIn(min = 48.dp).clickable(role = Role.Button,
        onClickLabel = "Compare claim", onClick = compare).wrapContentHeight(Alignment.Top),
        color = p.blue, style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun QuotedDetails(story: Story, details: List<Detail>, act: (Action) -> Unit) {
    var preview by remember(story) { mutableStateOf<Article?>(null) }
    for (ref in details) {
        val source = story.sources.getOrNull(ref.articleIndex) ?: continue
        val text = source.sentences.getOrNull(ref.sentenceIndex) ?: continue
        QuoteRow(source, text, open = when {
            story.demo -> ({ preview = source })
            source.url.isNotBlank() -> ({ act(Action.Browse(source.url)) })
            else -> null
        })
    }
    preview?.let { SourceSheet(it) { preview = null } }
}

@Composable
internal fun AdditionalCoverage(story: Story, act: (Action) -> Unit) {
    if (story.seed.restricted) {
        val excerpts = story.overviewEvidence.orEmpty()
        val count = excerpts.distinctBy { it.articleIndex }.size
        Eyebrow("Original article unavailable")
        Spacer(Modifier.height(10.dp))
        Headline("Accessible coverage", size = 32)
        Spacer(Modifier.height(15.dp))
        Body("These reports match public details about the story. We can’t compare them with the original text.")
        Spacer(Modifier.height(22.dp))
        SectionTitle(if (count == 1) "1 matching report" else "$count matching reports")
        QuotedDetails(story, excerpts, act)
    } else {
        Spacer(Modifier.height(22.dp))
        SectionTitle("What else was reported?")
        Spacer(Modifier.height(10.dp))
        if (story.additions.isNullOrEmpty()) {
            Body(if (story.additions == null) "Compare again to check this saved article for additional details."
                else "No additional details stood out in the reviewed passages. Other coverage may contain more.")
        } else {
            Body("Only excerpts were reviewed. The full article may include these details.")
            QuotedDetails(story, story.additions, act)
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ExplainSheet(
    state: State, index: Int, act: (Action) -> Unit, close: () -> Unit, connect: () -> Unit, highlight: (() -> Unit)?
) {
    val story = state.story ?: return
    val sentence = story.seed.sentences.getOrNull(index) ?: return
    var portuguese by rememberSaveable { mutableStateOf(state.settings.language.usePortuguese()) }
    var simple by rememberSaveable { mutableStateOf(state.settings.simplerWording) }
    val request = Action.Explain(index, portuguese, simple)
    val answer = state.explanation?.takeIf { it.request == request }
    val busy = state.progress.isNotEmpty()
    if (story.demo) {
        LaunchedEffect(request) {
            if (answer == null && !busy) act(request)
        }
    }
    ParallaxSheet(story.seed.publisher.ifBlank { "Article" }, "Explain this passage", close) {
        Text("“$sentence”", color = LocalPalette.current.readingText, fontFamily = Newsreader,
            fontSize = 19.sp, lineHeight = 26.sp)
        if (highlight != null) Link("Highlight and note", highlight)
        Spacer(Modifier.height(18.dp))
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("English", !portuguese, { portuguese = false }, !busy)
            Choice("Português", portuguese, { portuguese = true }, !busy)
        }
        Spacer(Modifier.height(16.dp))
        Choice("Simpler wording", simple, { simple = !simple }, !busy)
        Spacer(Modifier.height(18.dp))
        Rule()
        Spacer(Modifier.height(18.dp))
        if (answer != null) {
            Eyebrow(if (story.demo) "Example explanation · Based on nearby text" else "ChatGPT · Based on nearby text")
            Spacer(Modifier.height(16.dp))
            Body(answer.text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = LocalPalette.current.ink)
            Spacer(Modifier.height(16.dp))
            Primary("Done", close, Modifier.fillMaxWidth())
        } else if (busy) {
            Body(state.progress, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (state.progress == "Explaining this passage…") Link("Cancel", { act(Action.Cancel) })
        } else {
            if (!story.demo) {
                Body("Only this sentence and up to one sentence on either side will be sent to ChatGPT. This uses your plan. Check the explanation against the original.")
                Spacer(Modifier.height(16.dp))
            }
            if (state.error.isNotBlank()) {
                Body(state.error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
            }
            if (!story.demo && !state.connected) {
                Primary("Connect ChatGPT", { close(); connect() }, Modifier.fillMaxWidth())
            } else {
                Primary(if (story.demo) "Explain" else "Send and explain", { act(request) }, Modifier.fillMaxWidth())
            }
        }
    }
}
