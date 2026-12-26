package dev.parallax.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import dev.parallax.app.Action
import dev.parallax.app.discovery.topic.*
import dev.parallax.app.formatSavedAt

@Composable
internal fun WatchControls(topic: FollowedTopic, act: (Action) -> Unit) {
    val active = topic.watch
    if (active != null) {
        Body("Page checks · " + if (topic.paused) "Paused" else active.status)
        Body(active.url)
        if (topic.lastAttempt > 0) {
            if (topic.lastAttempt > System.currentTimeMillis()) Body("The device clock moved back. Checks wait until the next eligible time to protect the daily limit.")
            Body("Last topic attempt ${formatSavedAt(topic.lastAttempt)} · Next eligible ${formatSavedAt(topic.lastAttempt + CHECK_INTERVAL)}")
        }
        Body(if (active.alerts && !topic.muted) "Possible correction alerts requested. Device settings apply."
            else "Device alerts off")
        Link("Stop page checks", { act(Action.WatchTopic(topic.id, null, false)) })
        return
    }
    if (topic.paused) return
    var choosing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var alerts by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        alerts = granted
    }
    Link(if (choosing) "Hide page choices" else "Check for corrections", { choosing = !choosing })
    if (!choosing) return
    val pages = remember(topic.items) { topic.items.filter(::watchable) }
    Body("Choose one public report to monitor. Only direct page links without query parameters are eligible.")
    if (pages.isEmpty()) Body("No eligible links yet.")
    for (page in pages) ActionRow(page.title, {
        selected = page.url
        alerts = false
    }, page.publisher)
    val url = selected ?: return
    AlertDialog(onDismissRequest = { selected = null },
        title = { Text("Allow background checks?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Body(url)
                Body("The publisher receives a page request and your network address. No redirects, account, search query or AI. Checks may continue while the app is closed.")
                Body("Up to one attempt per topic every 24 hours on unmetered networks, starting between 8 am and 8 pm local time. Android may delay checks. Reopen after restarting your device.")
                Body("Only metadata and text fingerprints are saved. A changed correction phrase can trigger a false alarm. Other edits can be missed. Pause, stop or delete in Library. Muting hides updates but keeps checking.")
                Row {
                    Checkbox(checked = alerts, onCheckedChange = { on ->
                        if (on && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else alerts = on
                    })
                    Body("Notify me of possible corrections on unmuted topics. If permission is denied, updates stay in the app.")
                }
            }
        },
        confirmButton = { TextButton(onClick = {
            selected = null
            choosing = false
            act(Action.WatchTopic(topic.id, url, alerts))
        }) { Text("Allow checks") } },
        dismissButton = { TextButton(onClick = { selected = null }) { Text("Cancel") } })
}
