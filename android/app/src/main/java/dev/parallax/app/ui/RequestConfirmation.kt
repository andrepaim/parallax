package dev.parallax.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.RequestConsent
import dev.parallax.app.State

/**
 * Explains one ChatGPT request before it is sent. A reader who chose not to be asked goes straight through.
 * [everyTime] keeps the question for material the reader imported, whatever they chose before.
 */
@Composable
internal fun RequestConfirmation(
    state: State, act: (Action) -> Unit, title: String, detail: String, confirm: String,
    everyTime: Boolean = false, dismiss: () -> Unit, send: () -> Unit
) {
    val consent = state.settings.requests
    // A choice in another task must not send a request whose dialog is already open.
    val allowedAtOpen = rememberSaveable { consent == RequestConsent.ALLOWED }
    if (allowedAtOpen && consent == RequestConsent.ALLOWED && !everyTime) {
        LaunchedEffect(Unit) {
            dismiss()
            send()
        }
        return
    }
    val offer = consent == RequestConsent.UNDECIDED && !everyTime
    var skip by rememberSaveable(offer) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title, fontFamily = Newsreader) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Body(detail)
                if (offer) {
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp)
                        .toggleable(skip, role = Role.Checkbox) { skip = it }.heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(skip, onCheckedChange = null)
                        Body("Don’t ask again", Modifier.padding(start = 12.dp), LocalPalette.current.ink)
                    }
                    Eyebrow("Applies to comparisons, searches, publisher lookups and questions, including text you pasted. " +
                        "Imported PDFs still ask. Change this in Settings.")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (offer && skip) act(Action.UpdateSettings(state.settings.copy(requests = RequestConsent.ALLOWED)))
                dismiss()
                send()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Not now") } }
    )
}
