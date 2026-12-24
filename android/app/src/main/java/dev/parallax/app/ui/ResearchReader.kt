package dev.parallax.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import dev.parallax.app.Action
import dev.parallax.app.State

/** Pages opened from Compare: the evidence for one claim, or every source when [claim] is null. */
@Composable
internal fun ResearchReader(
    state: State, claim: Int?, act: (Action) -> Unit, openAccount: () -> Unit, close: () -> Unit
) {
    val story = state.story ?: return
    val pages = rememberSaveableStateHolder()
    var records by rememberSaveable { mutableStateOf(false) }
    var outlet by rememberSaveable { mutableStateOf<String?>(null) }
    val back = {
        when {
            records -> records = false
            outlet != null -> outlet = null
            else -> close()
        }
    }
    BackHandler { back() }
    pages.SaveableStateProvider(when {
        records -> "records"
        outlet != null -> "publisher:$outlet"
        else -> "start"
    }) {
        when {
            records -> DocumentsPage(state, claim, act, openAccount, back)
            outlet != null -> PublisherPage(state, act, openAccount, outlet, back)
            claim != null -> EvidencePage(story, claim, { records = true }, act, back)
            else -> SourcesPage(story, act, { outlet = it }, { records = true }, back)
        }
    }
}
