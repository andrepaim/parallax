package dev.parallax.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.parallax.app.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

// Retain only a digest while Android's picker is open. The brief itself can include private
// excerpts and be much larger than an activity's saved-state bundle.
private class Preview(val brief: ResearchBrief) {
    val digest: ByteArray = MessageDigest.getInstance("SHA-256").digest(brief.markdown().toByteArray())
}

@Composable
internal fun BriefPage(name: String, stories: List<Story>, act: (Action) -> Unit, close: () -> Unit) {
    BackHandler(onBack = close)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var portuguese by rememberSaveable { mutableStateOf(Locale.getDefault().language == "pt") }
    fun tr(en: String, pt: String) = if (portuguese) pt else en
    var sheet by rememberSaveable { mutableStateOf(false) }
    var format by rememberSaveable { mutableStateOf(BriefFormat.PDF) }
    var message by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<ByteArray?>(null) }
    suspend fun prepare() = withContext(Dispatchers.Default) { Preview(researchBrief(name, stories, portuguese)) }
    val preview = key(name, stories, portuguese) {
        produceState<Preview?>(null) { value = prepare() }.value
    }
    val brief = preview?.brief
    val failure = tr("Couldn’t export the brief. Check available storage or choose another app.",
        "Não foi possível exportar o relatório. Confira o espaço disponível ou escolha outro aplicativo.")
    fun export(destination: Uri?) {
        val expected = pending
        pending = null
        busy = true
        message = ""
        sheet = false
        scope.launch {
            try {
                // After rotation the picker can return before the preview is ready. Do not write a
                // different story or collection if the saved selection changed while away.
                val ready = preview ?: prepare()
                if (destination != null && !expected.contentEquals(ready.digest)) {
                    message = tr("The brief changed. Review it before saving.", "O relatório mudou. Confira antes de salvar.")
                    return@launch
                }
                val send = ready.brief.export(context, format, destination)
                if (send != null) context.startActivity(Intent.createChooser(send, tr("Share brief", "Compartilhar relatório")))
                else message = tr("Brief saved.", "Relatório salvo.")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                message = failure
            } finally {
                busy = false
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(format.mime)) { uri ->
        if (uri != null) export(uri)
        else {
            pending = null
            message = tr("Save canceled.", "Salvamento cancelado.")
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back from research brief", "Voltar do relatório"))
                }
                Headline(tr("Research brief", "Relatório de pesquisa"), Modifier.weight(1f), size = 23)
                if (!busy && brief != null && stories.isNotEmpty()) {
                    Link(tr("Export", "Exportar"), { sheet = true })
                }
            }
            Rule()
            if (busy || message.isNotBlank()) Body(if (busy) tr("Preparing file…", "Preparando arquivo…") else message,
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
            if (stories.isEmpty()) {
                Body(tr("Add an article before creating a brief.", "Adicione um artigo para criar um relatório."), Modifier.padding(20.dp))
            } else if (brief == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
                item {
                    Eyebrow(tr("Preview · Created on this device", "Prévia · Criado neste aparelho"))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice("English", !portuguese, { portuguese = false; message = "" }, !busy)
                        Choice("Português", portuguese, { portuguese = true; message = "" }, !busy)
                    }
                    Headline(brief.title, Modifier.padding(top = 10.dp, bottom = 8.dp))
                    Body(brief.scope)
                }
                for (section in brief.sections) {
                    item {
                        Spacer(Modifier.height(22.dp))
                        Rule(strong = true)
                        Headline(section.heading, Modifier.padding(top = 16.dp), size = 24)
                    }
                    items(section.entries) { entry ->
                        Spacer(Modifier.height(12.dp))
                        if (entry.label.isNotBlank()) Text(entry.label, Modifier.padding(bottom = 4.dp),
                            style = MaterialTheme.typography.labelMedium, color = LocalPalette.current.blue)
                        Snippet(entry.text)
                        entry.link?.let { url ->
                            ActionRow(tr("Open source", "Abrir fonte"), { act(Action.Browse(url)) }, url, external = true)
                        }
                    }
                }
            }
        }
    }
    if (sheet && preview != null && stories.isNotEmpty()) {
        ParallaxSheet(tr("Research brief", "Relatório de pesquisa"), tr("Export brief", "Exportar relatório"), { sheet = false }) {
            Body(tr("The file includes the excerpts and links in this preview. Review any pasted text and imported documents before sharing.",
                "O arquivo inclui os trechos e links desta prévia. Confira textos colados e documentos importados antes de compartilhar."))
            FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("PDF", format == BriefFormat.PDF, { format = BriefFormat.PDF })
                Choice("Markdown", format == BriefFormat.MARKDOWN, { format = BriefFormat.MARKDOWN })
            }
            Primary(tr("Save file", "Salvar arquivo"), {
                sheet = false
                pending = preview.digest
                try {
                    picker.launch(format.filename)
                } catch (_: Exception) {
                    pending = null
                    message = failure
                }
            }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            Secondary(tr("Share file", "Compartilhar arquivo"), { export(null) }, Modifier.fillMaxWidth())
        }
    }
}
