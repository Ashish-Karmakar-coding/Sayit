package org.quicknotes.pocket

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*

val entrySaver = listSaver<Entry?, Any>(
    save = { if (it == null) emptyList() else listOf(it) },
    restore = { it.firstOrNull() as? Entry }
)

@Composable
fun Editor(original: Entry, saving: Boolean, onBack: () -> Unit, onSave: (Entry) -> Unit, delete: (Entry) -> Unit) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(original.text)) }
    var styles by rememberSaveable { mutableStateOf(NoteStyles(original.formatting)) }
    var focusedCaption by remember { mutableStateOf<Long?>(null) }
    val text = field.text
    val kind = original.kind
    val bookContext = LocalContext.current
    val book = (LocalContext.current.applicationContext as QuickNotes).notebook
    val labels by book.categories.collectAsState()
    var draft by rememberSaveable { mutableStateOf(original) }
    var discard by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme
    fun back() {
        if (saving) return
        if (draft != original || text != original.text || styles.marks != original.formatting) discard = true
        else onBack()
    }
    BackHandler { back() }
    Surface(Modifier.fillMaxSize(), color = colors.background) {
        // Paint one stationary sheet behind the list, toolbar and navigation inset.
        // Only the controls move when the keyboard appears.
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        Column(Modifier.fillMaxSize().sketchbook(fadeStart = top + 60.dp)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .navigationBarsPadding().imePadding().enterPage()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 19.dp).heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
                HeaderAction(::back) { Icon(Icons.Outlined.Close, "Close editor") }
                Spacer(Modifier.weight(1f))
                if (original.id != 0L) {
                    IconButton({ delete(original) }, enabled = !saving) { Icon(Icons.Outlined.Delete, "Delete") }
                }
                Spacer(Modifier.width(8.dp))
                Button({ onSave(draft.copy(text = text, formatting = if(kind==Kind.NOTE) styles.marks else "")) },
                    Modifier.pressSpring(), enabled = !saving && text.isNotBlank()) {
                    Text(if (saving) "Saving…" else "Save")
                }
            }
            LazyColumn(Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 19.dp)) {
                item {
                    Pills(listOf("Auto") + labels, if (draft.manual) draft.category else "Auto") {
                        draft = draft.copy(category=it,manual=it!="Auto")
                    }
                    // Keep the field mounted when reminder controls change size.
                    Column(Modifier.fillMaxWidth().animateContentSize(
                        spring(dampingRatio = .78f, stiffness = 310f)
                    )) {
                        if (kind==Kind.TASK) ReminderOptions(draft.due,draft.repeatDays,draft.alarm) { due,repeat,alarm ->
                            draft = draft.copy(due=due,repeatDays=repeat,alarm=alarm,fired=false,snooze=0)
                        }
                        if (original.id!=0L && kind==Kind.NOTE) {
                            TextButton({
                                book.activate(original.id)
                                android.widget.Toast.makeText(bookContext,"Collecting here for 30 minutes",android.widget.Toast.LENGTH_SHORT).show()
                            }) { Text("Collect screenshots here") }
                        }
                    }
                }
                item {
                    val marks = if(kind==Kind.NOTE) styles.marks else ""
                    val links = remember(text,kind) { if (kind == Kind.NOTE) webLinks(text) else emptyList() }
                    var layout by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
                    BasicTextField(field, { next ->
                        styles = styles.edit(field,next)
                        field = next
                    }, Modifier.testTag("entry-text").fillMaxWidth().heightIn(min = 94.dp).padding(vertical=12.dp).focusRequester(focus)
                        .editableLinks(links,{ layout },bookContext::openWebLink),
                        onTextLayout = { layout = it },
                        visualTransformation = remember(marks,kind) {
                            VisualTransformation {
                                val body = formattedNote(it.text,marks)
                                TransformedText(if (kind==Kind.NOTE) body.withWebLinks(webLinks(it.text)) else body,OffsetMapping.Identity)
                            }
                        },
                        enabled = !saving, cursorBrush = SolidColor(colors.primary),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onBackground,
                            fontFamily = Handwriting, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 0.sp),
                        decorationBox = { input ->
                            Box(Modifier.fillMaxWidth()) {
                                if (text.isEmpty()) Text(if (kind == Kind.NOTE) "Write a note…" else "What needs doing?",
                                    fontFamily = Handwriting, fontSize = 24.sp, lineHeight = 32.sp, letterSpacing = 0.sp, color = colors.onSurfaceVariant)
                                input()
                            }
                        })
                }
                items(draft.parts, key={ it.id }) { p ->
                    Column(Modifier.animateItem().padding(bottom=18.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            if (p.image) Attachment(original.id,p.id)
                            Spacer(Modifier.weight(1f))
                            if (draft.parts.size>1) Text("≡",Modifier.pointerInput(p.id) {
                                var distance = 0f
                                detectDragGesturesAfterLongPress(onDragStart={distance=0f}) { change,offset ->
                                    change.consume()
                                    distance += offset.y
                                    if (kotlin.math.abs(distance)>48.dp.toPx()) {
                                        val list = draft.parts.toMutableList()
                                        val from = list.indexOfFirst { it.id==p.id }
                                        val to = from + if (distance>0) 1 else -1
                                        if (to in list.indices) {
                                            list.add(to,list.removeAt(from))
                                            draft=draft.copy(parts=list)
                                        }
                                        distance=0f
                                    }
                                }
                            }.padding(16.dp),fontSize=24.sp)
                        }
                        OutlinedTextField(p.caption,{ v ->
                            draft=draft.copy(parts=draft.parts.map { if (it.id==p.id) it.copy(caption=v) else it })
                        }, Modifier.fillMaxWidth().onFocusChanged {
                            if (it.isFocused) focusedCaption = p.id
                            else if (focusedCaption == p.id) focusedCaption = null
                        },
                            label={Text(if (p.image) "Caption" else "Text")},
                            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Handwriting,
                                fontSize = 21.sp, lineHeight = 28.sp, letterSpacing = 0.sp))
                    }
                }
            }
            if (kind==Kind.NOTE && focusedCaption==null) Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                NoteToolbar(field,styles) { mark -> styles=styles.toggle(field,mark) }
            }
        }
    }
    if (original.id == 0L) LaunchedEffect(Unit) { focus.requestFocus() }
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text("Discard changes?") }, text = { Text("Your edits haven’t been saved.") },
        confirmButton = { TextButton(onBack) { Text("Discard", color = colors.error) } },
        dismissButton = { TextButton({ discard = false }) { Text("Keep editing") } })
}
