package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.State
import dev.parallax.app.Story
import dev.parallax.app.researchPublishers

internal enum class ResearchView { DOCUMENTS, QUALITY, GAPS, PROFILES, MAP }

@Composable
internal fun ResearchReader(
    state: State, initial: ResearchView, selected: Int?, publisher: String?, act: (Action) -> Unit,
    openAccount: () -> Unit, close: () -> Unit,
) {
    val story = state.story ?: return
    val pages = rememberSaveableStateHolder()
    var target by rememberSaveable { mutableStateOf<Int?>(null) }
    var outlet by rememberSaveable { mutableStateOf<String?>(null) }
    val back = {
        when {
            target != null -> target = null
            outlet != null -> outlet = null
            else -> close()
        }
    }
    BackHandler { back() }
    val page = when {
        target != null -> ResearchView.DOCUMENTS
        outlet != null -> ResearchView.PROFILES
        else -> initial
    }
    pages.SaveableStateProvider("${page.name}:${target ?: outlet.orEmpty()}") {
        when (page) {
            ResearchView.PROFILES -> PublisherPage(state, act, openAccount, outlet ?: publisher, back)
            ResearchView.MAP -> SourceMapPage(story, act, { outlet = it }, back)
            ResearchView.DOCUMENTS -> DocumentsPage(state, target, act, openAccount, back)
            ResearchView.QUALITY, ResearchView.GAPS -> EvidencePage(story, selected, page == ResearchView.GAPS,
                { target = it }, act, back)
        }
    }
}

@Composable
internal fun ResearchLinks(story: Story, open: (ResearchView) -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        if (!story.seed.restricted) Link("Primary sources", { open(ResearchView.DOCUMENTS) })
        if (story.claims.isNotEmpty()) Link("Evidence quality", { open(ResearchView.QUALITY) })
        if (story.researchPublishers().size > 1) Link("Source map", { open(ResearchView.MAP) })
    }
}
