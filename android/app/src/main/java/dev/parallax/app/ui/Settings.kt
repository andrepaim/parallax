package dev.parallax.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.parallax.app.Action
import dev.parallax.app.Appearance
import dev.parallax.app.AppUpdates
import dev.parallax.app.ArticleTypeface
import dev.parallax.app.ExplanationLanguage
import dev.parallax.app.LineSpacing
import dev.parallax.app.ReaderSettings
import dev.parallax.app.RequestConsent
import dev.parallax.app.State
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SettingsPage(state: State, act: (Action) -> Unit, openAccount: () -> Unit, back: () -> Unit) {
    val settings = state.settings
    fun save(value: ReaderSettings) = act(Action.UpdateSettings(value))
    LaunchedEffect(state.connected) {
        if (state.connected && !state.catalog.refreshing) act(Action.RefreshModels)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back from settings")
            }
            Headline("Settings", size = 28)
        }
        Rule()
        Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp).padding(top = 12.dp, bottom = 32.dp)) {
            ActionRow("ChatGPT account", openAccount, when {
                state.connected -> "Connected"
                state.accountMessage.isNotBlank() -> state.accountMessage
                else -> "Signed out"
            })
            ModelSettings(state, act)
            Rule()
            RequestSettings(settings, ::save)
            Rule()
            AutomaticSettings(state) { save(settings.copy(automatic = it)) }
            Rule()
            SectionTitle("Start screen")
            Body("Choose where to start when you launch Parallax. Today uses your saved topics. Shared links always open the article field.")
            FlowRow(Modifier.selectableGroup().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Article reader", !settings.startInToday, { save(settings.copy(startInToday = false)) })
                Choice("Today", settings.startInToday, { save(settings.copy(startInToday = true)) })
            }
            Rule()
            AppearanceSettings(settings, ::save)
            SectionTitle("Passage explanations", Modifier.padding(top = 18.dp, bottom = 6.dp))
            Body("Choose defaults here. You can change them for each passage.")
            FlowRow(Modifier.selectableGroup().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ExplanationLanguage.entries.forEach { language ->
                    val label = when (language) {
                        ExplanationLanguage.DEVICE -> "Device default"
                        ExplanationLanguage.ENGLISH -> "English"
                        ExplanationLanguage.PORTUGUESE -> "Português"
                    }
                    Choice(label, settings.language == language, { save(settings.copy(language = language)) })
                }
            }
            Row(Modifier.fillMaxWidth().toggleable(settings.simplerWording, role = Role.Switch) {
                save(settings.copy(simplerWording = it))
            }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Simpler wording", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(settings.simplerWording, onCheckedChange = null)
            }
            Rule()
            AboutParallax(act)
        }
    }
}

@Composable
private fun RequestSettings(settings: ReaderSettings, save: (ReaderSettings) -> Unit) {
    val asking = settings.requests != RequestConsent.ALLOWED
    Headline("ChatGPT requests", Modifier.padding(top = 24.dp, bottom = 8.dp), size = 24)
    Row(Modifier.fillMaxWidth().toggleable(asking, role = Role.Switch) {
        save(settings.copy(requests = if (it) RequestConsent.EACH_TIME else RequestConsent.ALLOWED))
    }.heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Ask before each request", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(asking, onCheckedChange = null)
    }
    Body(if (asking) "Parallax explains what it will send each time you start a comparison, search, publisher lookup or question."
        else "Comparisons, searches, publisher lookups and questions start as soon as you tap. They send headlines, links, publisher names, article excerpts (including text you pasted) and your questions to ChatGPT.")
    Body("Imported PDF text always asks first.", Modifier.padding(top = 6.dp, bottom = 20.dp))
}

@Composable
private fun AppearanceSettings(settings: ReaderSettings, save: (ReaderSettings) -> Unit) {
    val p = LocalPalette.current
    Headline("Appearance", Modifier.padding(top = 24.dp), size = 24)
    ReadingChoices("Theme", settings.appearance,
        Appearance.DEVICE to "Device", Appearance.LIGHT to "Light", Appearance.DARK to "Dark"
    ) { save(settings.copy(appearance = it)) }
    ReadingChoices("Article text size", settings.largeText, false to "Standard", true to "Large") {
        save(settings.copy(largeText = it))
    }
    ReadingChoices("Article typeface", settings.typeface,
        ArticleTypeface.SERIF to "Serif", ArticleTypeface.SANS_SERIF to "Sans serif"
    ) { save(settings.copy(typeface = it)) }
    ReadingChoices("Line spacing", settings.lineSpacing,
        LineSpacing.COMPACT to "Compact", LineSpacing.REGULAR to "Regular", LineSpacing.RELAXED to "Relaxed"
    ) { save(settings.copy(lineSpacing = it)) }
    Surface(Modifier.fillMaxWidth().padding(top = 18.dp), color = p.reading,
        border = BorderStroke(1.dp, p.line), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Eyebrow("Article preview")
            Text("The first ferry crossed the harbor at dawn, carrying commuters to the city.",
                style = LocalArticleStyle.current, color = p.readingText)
        }
    }
}

@Composable
private fun <T> ReadingChoices(label: String, selected: T, vararg choices: Pair<T, String>, select: (T) -> Unit) {
    SectionTitle(label, Modifier.padding(top = 18.dp, bottom = 6.dp))
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (value, text) -> Choice(text, selected == value, { select(value) }) }
    }
}

@Composable
private fun ModelSettings(state: State, act: (Action) -> Unit) {
    val p = LocalPalette.current
    val catalog = state.catalog
    val preferred = state.settings.preferredModel
    val active = catalog.resolve(preferred)
    Headline("AI model", Modifier.padding(top = 24.dp, bottom = 8.dp), size = 24)
    if (!state.connected) {
        Body("Connect ChatGPT to see the models available on your plan.", Modifier.padding(bottom = 22.dp))
        return
    }
    Body("Comparisons, Perspectives, primary source and publisher research, questions, explanations and web searches use this model and count toward your plan.")
    Column(Modifier.padding(vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
        when {
            catalog.refreshing -> LinearProgressIndicator(Modifier.fillMaxWidth())
            catalog.error != null -> Body("Couldn’t refresh models. ${catalog.error}", color = p.warm)
            active == null -> Body("No models are available for this account.", color = p.warm)
        }
        if (active != null && preferred.isNotEmpty() && preferred != active) {
            Body("Your saved model, $preferred, is unavailable. Parallax is using $active.", color = p.warm)
        }
    }
    if (active != null) {
        Surface(color = p.sheet, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                ModelRow("Automatic", preferred.isEmpty(), "First available · ${catalog.models.first()}") {
                    act(Action.UpdateSettings(state.settings.copy(preferredModel = "")))
                }
                catalog.models.forEach { model ->
                    Rule()
                    ModelRow(model, preferred.isNotEmpty() && model == active) {
                        act(Action.UpdateSettings(state.settings.copy(preferredModel = model)))
                    }
                }
            }
        }
    }
    if (catalog.refreshing) Body("Refreshing models…", Modifier.padding(vertical = 16.dp))
    else Link("Refresh models", { act(Action.RefreshModels) }, Modifier.padding(vertical = 4.dp))
}

@Composable
private fun ModelRow(label: String, selected: Boolean, detail: String? = null, select: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = select)
        .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        RadioButton(selected, onClick = null)
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.detail)
        }
    }
}

@Composable
internal fun AboutParallax(act: (Action) -> Unit, check: (suspend () -> String)? = null) {
    val context = LocalContext.current
    val info = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0) }
    val version = info.versionName.orEmpty()
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    var latest by rememberSaveable { mutableStateOf<String?>(null) }

    Headline("About Parallax", Modifier.padding(top = 24.dp, bottom = 8.dp), size = 24)
    Body("Version $version · Build ${info.longVersionCode}", color = LocalPalette.current.ink)
    Spacer(Modifier.height(8.dp))
    val update = latest?.takeIf { AppUpdates.newer(it, version) }
    val status = when {
        checking -> "Checking GitHub for updates…"
        failed -> "Couldn’t check for updates. Check your connection or try again later."
        update != null -> "Parallax $update is available."
        latest != null -> "You’re up to date."
        "-alpha." in version -> "Check GitHub for new Android releases, including alpha versions."
        else -> "Check GitHub for stable Android releases."
    }
    Body(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (failed) LocalPalette.current.warm else LocalPalette.current.detail)
    Spacer(Modifier.height(12.dp))
    if (update != null) {
        ActionRow("Get $update", { act(Action.Browse(AppUpdates.releaseUrl(update))) },
            detail = "Open the release on GitHub", external = true)
    }
    Secondary("Check for updates", {
        if (!checking) {
            checking = true
            failed = false
            latest = null
            scope.launch {
                try {
                    latest = check?.invoke() ?: AppUpdates.check(version)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                } finally {
                    checking = false
                }
            }
        }
    }, Modifier.fillMaxWidth().padding(vertical = 8.dp), enabled = !checking)
    ActionRow("Release notes", { act(Action.Browse(AppUpdates.releaseUrl(version))) }, external = true)
}
