package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.*
import dev.parallax.app.State
import dev.parallax.app.companion.Entity
import java.util.Locale

@Composable
internal fun Passage(
    text: String, index: Int, entities: List<Entity>, active: Boolean, modifier: Modifier,
    compare: (() -> Unit)?, inspect: (Entity) -> Unit, explain: () -> Unit
) {
    val p = LocalPalette.current
    val annotated = buildAnnotatedString {
        append(text)
        if (active) append("  ↓")
        for (entity in entities) {
            for (mention in entity.mentions) {
                if (mention.sentenceIndex != index) continue
                val style = SpanStyle(color = p.blue, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline)
                addLink(LinkAnnotation.Clickable(entity.name, TextLinkStyles(style)) { inspect(entity) },
                    mention.start, mention.end)
            }
        }
    }
    Text(annotated, color = if (active) p.blue else p.ink, fontFamily = FontFamily.Serif,
        fontSize = 18.sp, lineHeight = 28.sp,
        modifier = modifier.fillMaxWidth().background(if (active) p.wash else Color.Transparent)
            .combinedClickable(onClickLabel = if (compare != null) "Compare claim" else "Explain passage",
                onClick = compare ?: explain, onLongClickLabel = "Explain passage", onLongClick = explain)
            .semantics { if (compare != null) selected = active }
            .padding(horizontal = 8.dp, vertical = if (compare == null) 5.dp else 9.dp))
}

@Composable
internal fun QuotedDetails(story: Story, details: List<Detail>, act: (Action) -> Unit) {
    for (ref in details) {
        val source = story.sources.getOrNull(ref.articleIndex) ?: continue
        val text = source.sentences.getOrNull(ref.sentenceIndex) ?: continue
        Spacer(Modifier.height(14.dp))
        Eyebrow(source.publisher)
        Spacer(Modifier.height(5.dp))
        Text("“$text”", color = LocalPalette.current.ink, fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 25.sp)
        if (!story.demo) Link("Read at ${source.publisher} ↗", { act(Action.Browse(source.url)) })
    }
}

@Composable
internal fun AdditionalCoverage(story: Story, act: (Action) -> Unit) {
    Spacer(Modifier.height(24.dp))
    Rule()
    Spacer(Modifier.height(16.dp))
    Headline(if (story.seed.restricted) "Accessible reporting" else "What am I missing?", size = 23)
    Spacer(Modifier.height(8.dp))
    if (story.seed.restricted) {
        Body("The original is unavailable. These passages come only from reports matched using public information.")
        QuotedDetails(story, story.overviewEvidence.orEmpty(), act)
    } else if (story.additions.isNullOrEmpty()) {
        Body(if (story.additions == null) "Compare again to check this saved article for additional details."
            else "No additional details stood out in the reviewed passages. Other coverage may contain more.")
    } else {
        Body("These details may add to the original excerpt. We reviewed limited text and can’t tell what a publisher left out.")
        QuotedDetails(story, story.additions, act)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EntitySheet(story: Story, entity: Entity, act: (Action) -> Unit, close: () -> Unit, jump: (Int) -> Unit) {
    ModalBottomSheet(onDismissRequest = close, containerColor = LocalPalette.current.paper,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Eyebrow("${entity.kind} · ${entity.mentions.size} " + if (entity.mentions.size == 1) "mention" else "mentions")
            Headline(entity.name, size = 28)
            Spacer(Modifier.height(12.dp))
            Body("In this article")
            entity.mentions.distinctBy { it.sentenceIndex }.forEach { mention ->
                val index = mention.sentenceIndex
                Spacer(Modifier.height(8.dp))
                Text(story.seed.sentences[index], fontFamily = FontFamily.Serif, fontSize = 17.sp, lineHeight = 25.sp)
                Link("Go to sentence ${index + 1} →", { close(); jump(index) })
            }
            if (entity.related.isNotEmpty()) {
                Rule()
                Spacer(Modifier.height(16.dp))
                Headline("In other reports", size = 21)
                QuotedDetails(story, entity.related, act)
            }
            Link("Done", close)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExplainSheet(state: State, index: Int, act: (Action) -> Unit, close: () -> Unit, connect: () -> Unit) {
    val story = state.story ?: return
    var portuguese by rememberSaveable { mutableStateOf(Locale.getDefault().language == "pt") }
    var simple by rememberSaveable { mutableStateOf(false) }
    val request = Action.Explain(index, portuguese, simple)
    val answer = state.explanation?.takeIf { it.request == request }
    val busy = state.progress.isNotEmpty()
    ModalBottomSheet(onDismissRequest = close, containerColor = LocalPalette.current.paper,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Headline("Explain this passage", size = 26)
            Spacer(Modifier.height(14.dp))
            Text("“${story.seed.sentences[index]}”", fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 26.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterChip(!portuguese, { portuguese = false }, { Text("English") }, enabled = !busy)
                FilterChip(portuguese, { portuguese = true }, { Text("Português") }, enabled = !busy)
            }
            FilterChip(simple, { simple = !simple }, { Text("Simpler wording") }, enabled = !busy)
            if (answer != null) {
                Rule()
                Spacer(Modifier.height(12.dp))
                Eyebrow(if (story.demo) "Example explanation" else "ChatGPT · Based on nearby text")
                Spacer(Modifier.height(8.dp))
                Text(answer.text, fontSize = 17.sp, lineHeight = 25.sp)
            } else {
                Body(if (story.demo) "This example works offline." else
                    "Only this sentence and up to one sentence on either side will be sent to ChatGPT. This uses your plan. Check the explanation against the original.")
                Spacer(Modifier.height(14.dp))
                if (state.error.isNotBlank()) Body(state.error, color = MaterialTheme.colorScheme.error)
                when {
                    busy -> { Body(state.progress); Link("Cancel", { act(Action.Cancel) }) }
                    !story.demo && !state.connected -> Primary("Connect ChatGPT", { close(); connect() })
                    else -> Primary(if (story.demo) "Explain" else "Send and explain", { act(request) }, Modifier.fillMaxWidth())
                }
            }
            Link("Done", close)
        }
    }
}
