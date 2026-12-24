package com.polemarxos.scanleaf.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polemarxos.scanleaf.R
import com.polemarxos.scanleaf.data.Doc
import com.polemarxos.scanleaf.data.Page
import com.polemarxos.scanleaf.scan.Pictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

@Composable fun loc(): Locale = LocalConfiguration.current.locales[0]

fun dateText(ms: Long, l: Locale): String =
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(l).format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Bar(title: String, onBack: (() -> Unit)?, onTitle: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, if (onTitle != null) Modifier.clickable(onClick = onTitle) else Modifier, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
    actions = actions,
)

/** The picture of a page; while it is being made there is a turning circle. */
@Composable
fun PageImage(vm: AppVM, doc: Doc, page: Page, side: Int, modifier: Modifier, fit: ContentScale = ContentScale.Fit) {
    var bmp by remember(doc.id, page.id) { mutableStateOf(Pictures.cached(doc, page, side)) }
    LaunchedEffect(doc.id, page.id, page.rev, page.signs) {
        if (page.rev > 0) withContext(Dispatchers.IO) { Pictures.thumb(vm.store, doc, page, side) }?.let { bmp = it }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = fit) }
        if (page.id in vm.working || bmp == null) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

/** An icon with a short word below, for the bars at the bottom. The word shrinks instead of breaking. */
@Composable
fun RowScope.BarButton(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    val c = if (enabled) tint else tint.copy(alpha = 0.38f)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(24.dp), tint = c)
        FitText(label, c, 12)
    }
}

@Composable
fun FitText(text: String, color: Color, size: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Medium) =
    BasicText(text, modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelMedium.copy(color = color, fontWeight = weight, textAlign = TextAlign.Center),
        maxLines = 1, overflow = TextOverflow.Ellipsis, autoSize = TextAutoSize.StepBased(8.sp, size.sp, 0.5.sp))

@Composable
fun Ask(title: String, text: String?, yes: String, onNo: () -> Unit, danger: Boolean = false, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onNo,
    title = { Text(title) },
    text = text?.let { { Text(it) } },
    confirmButton = { TextButton(onClick = { onNo(); onYes() }) { Text(yes, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) } },
    dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.cancel)) } },
)

@Composable
fun AskText(title: String, start: String, yes: String, onNo: () -> Unit, password: Boolean = false, onYes: (String) -> Unit) {
    var v by remember { mutableStateOf(start) }
    val ok = if (password) v.isNotEmpty() else v.isNotBlank()
    AlertDialog(
        onDismissRequest = onNo,
        title = { Text(title) },
        text = {
            if (password) PasswordField(v, { v = it }, stringResource(R.string.password)) { if (ok) { onNo(); onYes(v) } }
            else OutlinedTextField(v, { v = it }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { if (ok) { onNo(); onYes(v.trim()) } })
        },
        confirmButton = { TextButton(enabled = ok, onClick = { onNo(); onYes(if (password) v else v.trim()) }) { Text(yes) } },
        dismissButton = { TextButton(onClick = onNo) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, onDone: () -> Unit = {}) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions { onDone() },
        trailingIcon = { IconButton(onClick = { shown = !shown }) { Icon(if (shown) Icons.Default.VisibilityOff else Icons.Default.Visibility, stringResource(R.string.show_password)) } })
}

class Choice(val title: String, val options: List<String>, val selected: Int, val onPick: (Int) -> Unit)

@Composable
fun ChoiceDialog(ch: Choice, close: () -> Unit) = AlertDialog(
    onDismissRequest = close,
    title = { Text(ch.title) },
    text = {
        androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(ch.options.size) { i ->
                Row(Modifier.fillMaxWidth().selectable(i == ch.selected, role = Role.RadioButton) { ch.onPick(i); close() }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(i == ch.selected, null)
                    Text(ch.options[i], Modifier.padding(start = 12.dp))
                }
            }
        }
    },
    confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.cancel)) } },
)
