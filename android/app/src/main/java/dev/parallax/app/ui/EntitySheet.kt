package dev.parallax.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.account.WebAnswer
import dev.parallax.app.companion.Entity
import dev.parallax.app.companion.contextMention
import java.net.URI

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun EntitySheet(
    state: State, entity: Entity, act: (Action) -> Unit,
    close: () -> Unit, connect: () -> Unit, jump: (Int) -> Unit
) {
    val story = state.story ?: return
    val dismiss = {
        if (state.lookup?.entity == entity && state.progress.isNotEmpty()) act(Action.Cancel)
        close()
    }
    val name = entity.contextMention(story)?.let {
        story.seed.sentences[it.sentenceIndex].substring(it.start, it.end)
    } ?: entity.name
    ParallaxSheet(entity.kind, name, dismiss) {
        if (story.demo) {
            Eyebrow("Example background · Offline")
            Spacer(Modifier.height(8.dp))
            Body(when (entity.name) {
                "Harbor Transit" -> "Harbor Transit is the fictional agency that runs the city buses in this example."
                "pilot" -> "A pilot is a short trial. Here, the city is testing free Saturday bus rides for six months."
                "ridership" -> "Ridership measures how much people use a transit service. Here it means the number of Saturday boardings."
                else -> "This example is fictional. Web search is available for articles you open."
            }, color = LocalPalette.current.ink)
        } else if (!story.seed.restricted) {
            WebBackground(state, entity, act) { dismiss(); connect() }
        }
        Spacer(Modifier.height(17.dp))
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SectionTitle("In this article", Modifier.padding(end = 12.dp))
            val count = entity.mentions.size
            Eyebrow(if (count == 1) "1 mention" else "$count mentions")
        }
        entity.mentions.groupBy { it.sentenceIndex }.forEach { (index, mentions) ->
            val sentence = story.seed.sentences.getOrNull(index) ?: return@forEach
            val emphasis = SpanStyle(color = LocalPalette.current.blue, fontWeight = FontWeight.Medium)
            val passage = buildAnnotatedString {
                append(sentence)
                mentions.forEach { addStyle(emphasis, it.start, it.end) }
            }
            MentionRow(passage, index) { dismiss(); jump(index) }
            Rule()
        }
        if (entity.related.isNotEmpty()) {
            var expanded by rememberSaveable(entity) { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }) {
                Icon(if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
                Spacer(Modifier.width(6.dp))
                Text("In other reports")
            }
            if (expanded) QuotedDetails(story, entity.related, act)
        }
    }
}

private val returnIcon = PathParser().parsePathString("M6 5h12M6 10h12M6 15h6m9-2v6h-5m2-3-3 3 3 3").toPath()

@Composable
private fun MentionRow(sentence: AnnotatedString, index: Int, jump: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .clickable(onClickLabel = "Go to sentence ${index + 1}", onClick = jump).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(sentence, Modifier.weight(1f), color = p.readingText, fontFamily = Newsreader,
            fontSize = 17.sp, lineHeight = 23.sp)
        Canvas(Modifier.size(22.dp)) {
            scale(size.width / 24f, pivot = Offset.Zero) {
                drawPath(returnIcon, p.ink, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

@Composable
private fun WebBackground(state: State, entity: Entity, act: (Action) -> Unit, connect: () -> Unit) {
    val story = state.story ?: return
    val mention = entity.contextMention(story) ?: return
    val answer = state.background?.takeIf { it.entity == entity }?.answer
    val requested = state.lookup?.entity == entity
    val busy = state.progress.isNotEmpty()
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Canvas(Modifier.size(17.dp)) {
            scale(size.width / 24f, pivot = Offset.Zero) {
                drawCircle(p.blue, 9f, Offset(12f, 12f), style = Stroke(1.8f))
                drawOval(p.blue, Offset(8f, 3f), Size(8f, 18f), style = Stroke(1.8f))
                drawLine(p.blue, Offset(3f, 12f), Offset(21f, 12f), strokeWidth = 1.8f)
            }
        }
        Text("Web background · ChatGPT", style = MaterialTheme.typography.labelMedium, color = p.blue)
    }
    Spacer(Modifier.height(8.dp))
    when {
        requested && busy -> {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Body(state.progress, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Link("Cancel search", { act(Action.Cancel) })
        }
        answer != null -> CitedBackground(answer, act)
        else -> {
            if (requested && state.error.isNotBlank()) {
                SectionTitle("No verified background available")
                Body(state.error, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(8.dp))
            }
            if (!state.connected) {
                Body("Connect ChatGPT to look up background with sources. You can read the saved passages below offline.")
                Link("Connect ChatGPT", connect)
            } else if (busy) {
                Body("You can search the web when your current request finishes.")
            } else {
                Body("ChatGPT will receive the highlighted term and up to 320 characters from sentence ${mention.sentenceIndex + 1}. Web search may count toward your plan’s usage limit.")
                Spacer(Modifier.height(12.dp))
                Primary(if (requested) "Retry web search" else "Search the web",
                    { act(Action.Lookup(entity)) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun CitedBackground(answer: WebAnswer, act: (Action) -> Unit) {
    val p = LocalPalette.current
    val styles = TextLinkStyles(SpanStyle(color = p.blue, fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
    val sources = answer.links.map { it.url }.distinct()
    val cited = buildAnnotatedString {
        // These offsets address the original UTF-16 text, before the shorter labels are inserted.
        var cursor = 0
        for (link in answer.links) {
            append(answer.text, cursor, link.start)
            withLink(LinkAnnotation.Clickable(link.url, styles) { act(Action.Browse(link.url)) }) {
                append("[${sources.indexOf(link.url) + 1}]")
            }
            cursor = link.start + link.label.length
        }
        append(answer.text, cursor, answer.text.length)
    }
    Text(cited, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = p.ink, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(17.dp))
    SectionTitle("Web sources")
    sources.forEachIndexed { index, url ->
        WebSource(index + 1, url) { act(Action.Browse(url)) }
        Rule()
    }
    Spacer(Modifier.height(10.dp))
    Text("Check the sources for a possible mismatch or missing context.", color = p.detail,
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun WebSource(number: Int, url: String, open: () -> Unit) {
    val p = LocalPalette.current
    val uri = URI(url)
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .clickable(onClickLabel = "Open web source $number", onClick = open).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.background(p.wash, CircleShape).defaultMinSize(26.dp, 26.dp).padding(3.dp),
            contentAlignment = Alignment.Center) {
            Text(number.toString(), color = p.blue, style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.weight(1f)) {
            Text(requireNotNull(uri.host), color = p.ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val path = uri.rawPath.orEmpty()
            if (path.length > 1) {
                Spacer(Modifier.height(4.dp))
                Text(path, color = p.detail, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        OpenExternalIcon()
    }
}
