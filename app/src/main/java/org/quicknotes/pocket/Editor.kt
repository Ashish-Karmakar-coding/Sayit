package org.quicknotes.pocket

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.*

val entrySaver = listSaver<Entry?, Any>(
    save = { if (it == null) emptyList() else listOf(it.id, it.kind.name, it.text, it.done, it.created, it.hasImage) },
    restore = { Entry(it[0] as Long, Kind.valueOf(it[1] as String), it[2] as String, it[3] as Boolean, it[4] as Long, it[5] as Boolean) }
)

@Composable
fun Editor(original: Entry, saving: Boolean, onBack: () -> Unit, onSave: (Entry) -> Unit, delete: (Entry) -> Unit) {
    var text by rememberSaveable { mutableStateOf(original.text) }
    var kind by rememberSaveable { mutableStateOf(original.kind) }
    var discard by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    fun back() {
        if (saving) return
        if (text != original.text || (original.id != 0L && kind != original.kind)) discard = true
        else onBack()
    }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = colors.surface) {
        Column(Modifier.safeDrawingPadding().enterPage().imePadding().padding(horizontal = 19.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(::back) { Icon(Icons.Outlined.Close, "Close editor") }
                Spacer(Modifier.weight(1f))
                if (original.id != 0L) {
                    IconButton({ delete(original) }, enabled = !saving) { Icon(Icons.Outlined.Delete, "Delete") }
                }
                Spacer(Modifier.width(8.dp))
                Button({ onSave(original.copy(text = text, kind = kind)) }, Modifier.pressSpring(), enabled = !saving && text.isNotBlank()) {
                    Text(if (saving) "Saving…" else "Save")
                }
            }
            Segments(Kind.entries.map { it.label }, kind.ordinal) { kind = Kind.entries[it] }
            Spacer(Modifier.height(22.dp))
            if (original.hasImage) Attachment(original.id)
            BasicTextField(text, { text = it }, Modifier.weight(1f).fillMaxWidth().focusRequester(focus),
                enabled = !saving, cursorBrush = SolidColor(colors.primary),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onBackground, fontSize = 19.sp, lineHeight = 29.sp),
                decorationBox = { input ->
                    Box(Modifier.fillMaxSize()) {
                        if (text.isEmpty()) Text(if (kind == Kind.NOTE) "Write a note…" else "What needs doing?",
                            fontSize = 19.sp, color = colors.onSurfaceVariant)
                        input()
                    }
                })
        }
    }
    if (original.id == 0L) LaunchedEffect(Unit) { focus.requestFocus() }
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text("Discard changes?") }, text = { Text("Your edits haven’t been saved.") },
        confirmButton = { TextButton(onBack) { Text("Discard", color = colors.error) } },
        dismissButton = { TextButton({ discard = false }) { Text("Keep editing") } })
}
