package dev.parallax.app.lab

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.parallax.app.account.Account
import dev.parallax.app.account.AiFailure
import dev.parallax.app.account.SignInPhase
import dev.parallax.app.ui.ParallaxTheme
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

class LabActivity : ComponentActivity() {
    private val lab by viewModels<LabModel>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ParallaxTheme {
                DisposableEffect(lab.running) {
                    if (lab.running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
                }
                Surface(Modifier.fillMaxSize()) {
                    LabScreen(lab) { lab.account.connect(this) }
                }
            }
        }
    }
}

internal class LabModel(app: Application) : AndroidViewModel(app) {
    val account = Account(app) { model }
    private val topics = app.assets.open("topics.csv").bufferedReader().use { Topic.parse(it.readLines()) }
    var full by mutableStateOf(false)
    var retryPix by mutableStateOf(false)
    val selected get() = when {
        full -> topics
        retryPix -> topics.filter { it.id == "pix" }
        else -> topics.filter { it.id == "copom" || it.id == "pix" }
    }
    var round by mutableIntStateOf(1)
    var readLinks by mutableStateOf(true)
    var running by mutableStateOf(false)
    var message by mutableStateOf("")
    var results by mutableStateOf(emptyList<PairResult>())
    private var task: Job? = null
    private var model = ""
    private var startedRound = 1
    private var planned = 0

    fun start(key: String) {
        if (running) return
        val connection = account.connection.value
        if (!connection.connected || key.isBlank()) return
        model = connection.catalog.models.firstOrNull() ?: return
        val cases = selected
        planned = cases.size
        startedRound = if (full) 1 else round
        results = emptyList()
        running = true
        task = viewModelScope.launch {
            try {
                Benchmark(chat = { query ->
                    if (model !in account.connection.value.catalog.models)
                        throw LabError("ChatGPT model changed. Start a fresh run.")
                    account.research(query, allowCitationOverflow = true)
                }, post = { monid(key, it) }).run(cases, startedRound, readLinks,
                    progress = { message = it }, finished = { results = results + it })
                message = "Completed ${results.size} ${if (planned == 1) "topic" else "topics"}. Save the results before closing."
            } catch (_: TimeoutCancellationException) {
                message = "The search timed out. You can save any completed topics."
            } catch (_: CancellationException) {
                message = "Stopped. Completed topics are still available."
            } catch (error: LabError) {
                message = error.safeMessage
            } catch (error: AiFailure) {
                // Do not show exception text, which can include private response data.
                val reason = when (error.cause) {
                    is IllegalArgumentException, is org.json.JSONException, is IndexOutOfBoundsException ->
                        "Could not validate the search response."
                    else -> account.connection.value.message
                }
                message = "$message failed. $reason"
            } catch (_: Exception) {
                message = "$message failed. Check your connection, account and usage limits."
            } finally {
                running = false
                task = null
            }
        }
    }

    fun cancel() { task?.cancel() }

    fun save(uri: Uri) {
        val report = JSONObject().put("format", "parallax-lab-1").put("model", model)
            .put("round", startedRound).put("planned", planned)
            .put("results", JSONArray(results.map(PairResult::json)))
        viewModelScope.launch {
            message = try {
                withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(report.toString(2).toByteArray()) }
                }
                "Results saved."
            } catch (_: Exception) { "Could not save. Try a different location." }
        }
    }
}

@Composable
private fun LabScreen(lab: LabModel, connect: () -> Unit) {
    val account by lab.account.connection.collectAsStateWithLifecycle()
    val model = account.catalog.models.firstOrNull()
    LaunchedEffect(account.connected) { if (account.connected && model == null) lab.account.refreshModels() }
    var key by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) lab.save(it)
    }
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val count = lab.selected.size
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("PARALLAX LAB", color = colors.primary, style = type.labelLarge)
        Text("Compare searches", style = type.headlineLarge)
        Text("See what ChatGPT and TinyFish find on the same topics, then compare their combined list.",
            style = type.bodyMedium)
        HorizontalDivider()
        Text(account.message, style = type.bodyMedium)
        if (!account.connected) {
            val phase = account.phase
            Button(onClick = connect, enabled = phase != SignInPhase.STARTING && phase != SignInPhase.FINISHING) {
                Text(when (phase) {
                    SignInPhase.BROWSER -> "Reopen browser"
                    SignInPhase.RETRY -> "Retry connection"
                    else -> "Connect ChatGPT"
                })
            }
            if (phase != SignInPhase.READY) TextButton(onClick = { lab.account.cancelSignIn() }) { Text("Cancel sign-in") }
        } else if (!lab.running) {
            Text(model ?: "Waiting for available models", style = type.titleMedium)
            Row {
                if (model == null) TextButton(onClick = { lab.account.refreshModels() }) { Text("Refresh models") }
                TextButton(onClick = { key = ""; lab.account.disconnect() }) { Text("Disconnect") }
            }
        }
        if (!lab.running) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(!lab.full && !lab.retryPix, { lab.full = false; lab.retryPix = false }, { Text("Copom + Pix") })
                FilterChip(lab.full, { lab.full = true; lab.retryPix = false }, { Text("All 10 topics") })
            }
            if (!lab.full) FilterChip(lab.retryPix, { lab.retryPix = !lab.retryPix }, { Text("Retry Pix only") })
            if (!lab.full) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (1..3).forEach { n -> FilterChip(lab.round == n, { lab.round = n }, { Text("Round $n") }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check article readability", Modifier.weight(1f), style = type.titleMedium)
                Switch(checked = lab.readLinks, onCheckedChange = { lab.readLinks = it })
            }
            if (account.connected) {
                OutlinedTextField(value = key, onValueChange = { key = it.trim() },
                    label = { Text("Monid API key") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                Text("Used for this run only. Only the free TinyFish route is allowed.", style = type.bodySmall)
                Button(onClick = { focus.clearFocus(); confirm = true }, modifier = Modifier.fillMaxWidth(),
                    enabled = key.isNotEmpty() && model != null) { Text(if (count == 1) "Review 1 topic" else "Review $count topics") }
            }
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = lab::cancel) { Text("Stop test") }
        }
        if (lab.message.isNotEmpty()) Text(lab.message, color = colors.primary, style = type.titleMedium)
        if (lab.results.isNotEmpty()) {
            if (!lab.running) {
                Button(onClick = { export.launch("parallax-lab-${System.currentTimeMillis()}.json") }) {
                    Text("Save results")
                }
                Text("JSON includes public URLs, queries, model, times and access status. Review links before sharing.", style = type.bodySmall)
            }
            for (result in lab.results) {
                HorizontalDivider()
                Text(result.topic.query, style = type.titleMedium)
                Text(if (result.checks.isEmpty()) "Distinct links" else "Readable / distinct links", style = type.bodySmall)
                for ((name, links) in listOf("ChatGPT" to result.chat, "TinyFish" to result.news, "Combined" to result.combined)) {
                    Row {
                        Text(name, Modifier.weight(1f))
                        Text(if (result.checks.isEmpty()) "${links.size}" else "${result.count(links)} / ${links.size}")
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Run paired searches?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (lab.retryPix) Text("Round ${lab.round} · Retry Pix only. Keep your saved Copom export for this round.")
                Text("Send the following queries and dates to OpenAI and Monid. ${count * 2} ChatGPT requests may count toward your plan. ${count * 2} TinyFish searches plus a price check.")
                if (lab.readLinks) Text("The phone will also open up to ${count * 40} public pages. Keep this screen open.")
                if (lab.results.isNotEmpty()) Text("Starting again replaces any unsaved results.")
                lab.selected.forEach { topic ->
                    Text(topic.query, style = type.titleSmall)
                    Text("${topic.country} · ${topic.start} to ${topic.end}", style = type.bodySmall)
                }
            }
        }, confirmButton = { TextButton(enabled = account.connected && model != null && key.isNotBlank(),
            onClick = { confirm = false; lab.start(key); key = "" }) { Text("Run test") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Back") } })
}
