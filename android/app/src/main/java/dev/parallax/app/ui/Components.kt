package dev.parallax.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.parallax.app.R

@Composable
internal fun Rule(strong: Boolean = false) {
    val p = LocalPalette.current
    HorizontalDivider(thickness = 1.dp, color = if (strong) p.detail else p.line)
}

@Composable
internal fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalPalette.current.detail, style = MaterialTheme.typography.labelMedium)
}

@Composable
internal fun Headline(text: String, modifier: Modifier = Modifier, size: Int = 32) {
    Text(text, modifier.semantics { heading() }, color = LocalPalette.current.ink,
        style = MaterialTheme.typography.headlineLarge, fontSize = size.sp, lineHeight = (size * 1.125f).sp)
}

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, color = LocalPalette.current.ink,
        style = MaterialTheme.typography.titleSmall)
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier, color: Color = LocalPalette.current.detail) {
    Text(text, modifier, color = color, style = MaterialTheme.typography.bodyLarge)
}

@Composable
internal fun Snippet(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalPalette.current.readingText, fontFamily = Newsreader,
        fontSize = 17.sp, lineHeight = 23.sp)
}

@Composable
internal fun Link(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
        Text(text, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Primary(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    ActionButton(text, onClick, modifier, enabled, p.blue, p.onBlue)
}

@Composable
internal fun Secondary(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalPalette.current
    ActionButton(text, onClick, modifier, enabled, p.secondary, p.ink)
}

@Composable
private fun ActionButton(
    text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean, background: Color, foreground: Color
) {
    val p = LocalPalette.current
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = background, contentColor = foreground,
            disabledContainerColor = p.ink.copy(alpha = .12f), disabledContentColor = p.ink.copy(alpha = .38f)
        )
    ) { Text(text, textAlign = TextAlign.Center) }
}

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    val p = LocalPalette.current
    FilterChip(
        selected = selected, onClick = onClick, enabled = enabled,
        label = { Text(text, fontWeight = FontWeight.Medium) },
        modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(50), border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = p.secondary, labelColor = p.ink,
            selectedContainerColor = p.wash, selectedLabelColor = p.blue,
            disabledContainerColor = p.ink.copy(alpha = .12f), disabledLabelColor = p.ink.copy(alpha = .38f),
            disabledSelectedContainerColor = p.wash.copy(alpha = .5f)
        )
    )
}

@Composable
internal fun Field(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, url: Boolean = false) {
    OutlinedTextField(
        value, onValue, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text),
        shape = RoundedCornerShape(12.dp)
    )
}

@Composable
internal fun OpenExternalIcon() {
    Icon(painterResource(R.drawable.ic_external), contentDescription = null)
}

@Composable
internal fun ActionRow(text: String, onClick: () -> Unit, detail: String? = null, external: Boolean = false) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, color = p.ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            if (!detail.isNullOrBlank()) Text(detail, color = p.detail, style = MaterialTheme.typography.bodySmall)
        }
        if (external) OpenExternalIcon()
        else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
    }
    Rule()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ParallaxSheet(
    label: String, title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = p.sheet, contentColor = p.ink, scrimColor = p.scrim,
        dragHandle = {
            Box(Modifier.padding(top = 12.dp, bottom = 2.dp).size(34.dp, 4.dp)
                .background(p.detail.copy(alpha = .65f), RoundedCornerShape(2.dp)))
        }
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Eyebrow(label, Modifier.weight(1f))
            IconButton(onClick = close, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close")
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Headline(title, size = 30)
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}
