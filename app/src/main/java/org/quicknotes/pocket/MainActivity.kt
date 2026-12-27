package org.quicknotes.pocket

import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.pager.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class MainActivity : ComponentActivity() {
    private val volume = VolumeChord()

    // Foreground fallback when the optional volume button service is off.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (volume.press(event.keyCode, event.action, event.eventTime, event.repeatCount)) {
            startActivity(captureIntent())
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        volume.press(keyCode, event.action, event.eventTime, event.repeatCount)
        return super.onKeyUp(keyCode, event)
    }

    override fun onPause() {
        volume.reset()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(navigationBarStyle = androidx.activity.SystemBarStyle.auto(
            android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        window.isNavigationBarContrastEnforced = false
        setContent {
            NotesTheme {
                val app = application as QuickNotes
                var settings by rememberSaveable { mutableStateOf(false) }
                if (settings) SettingsPage(app) { settings = false }
                else Home(app.notebook, settings = { settings = true })
            }
        }
    }
}

@Composable
private fun Home(notebook: Notebook, settings: () -> Unit) {
    val items by notebook.entries.collectAsState()
    val labels by notebook.categories.collectAsState()
    var noteLabel by rememberSaveable { mutableStateOf("All") }
    var taskLabel by rememberSaveable { mutableStateOf("All") }
    var manage by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now=System.currentTimeMillis(); kotlinx.coroutines.delay(30000) } }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val folders by notebook.folders.collectAsState()
    var album by rememberSaveable { mutableStateOf<Long?>(null) }
    var createAlbum by rememberSaveable { mutableStateOf(false) }
    val pager = rememberPagerState { Kind.entries.size + 1 }
    val filter = Kind.entries.getOrNull(pager.currentPage)
    val pictures = filter == null
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var editor by rememberSaveable(stateSaver = entrySaver) { mutableStateOf<Entry?>(null) }
    var saving by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Entry?>(null) }
    val notesState = rememberLazyListState()
    val tasksState = rememberLazyListState()
    val colors = MaterialTheme.colorScheme

    fun transaction(action: suspend () -> Unit) {
        scope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                Toast.makeText(context, "Couldn’t access notes. Check your storage and try again.", Toast.LENGTH_LONG).show()
            } finally { saving = false }
        }
    }
    fun closeSearch() { searching = false; query = "" }
    LaunchedEffect(notebook) {
        transaction {
            if ((context as? MainActivity)?.intent?.hasExtra("task")!=true) return@transaction
            notebook.load()
            val launch = (context as? MainActivity)?.intent
            val id = launch?.getLongExtra("task",0L)
            if (id!=null && id>0) {
                launch.removeExtra("task")
                editor=notebook.entries.value.firstOrNull { it.id==id && it.kind==Kind.TASK }
            }
        }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        transaction {
            notebook.load()
            if (Alerts.enabled(context)) notebook.entries.value.filter { it.due>0 && !it.done && (!it.fired || it.repeatDays>0) }
                .forEach { Alerts.sync(context,it) }
        }
        onPauseOrDispose {}
    }
    if (manage) ManageLabels(labels,{ manage=false }) { old,name ->
        manage=false
        noteLabel="All"
        taskLabel="All"
        transaction { notebook.label(old,name) }
    }

    if (editor != null) {
        Editor(editor!!, saving, onBack = { editor = null }, onSave = { entry ->
            if (!saving) {
                saving = true
                transaction {
                    val savedId = notebook.save(entry)
                    if (entry.kind==Kind.NOTE) notebook.activate(savedId)
                    if (entry.kind == Kind.NOTE) noteLabel="All" else taskLabel="All"
                    editor = null
                    pager.scrollToPage(entry.kind.ordinal)
                    closeSearch()
                    (if (entry.kind == Kind.NOTE) notesState else tasksState).scrollToItem(0)
                }
            }
        }, delete = { remove = it })
    } else {
        BackHandler(enabled = searching) { closeSearch() }
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            val showAdd = !searching && !(pictures && createAlbum)
            // Let the paper reach the screen edge. Only the last row and button need clearance.
            val bottomInset = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
            val listBottom = bottomInset + if (showAdd) 96.dp else 16.dp
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).enterPage(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    AnimatedContent(searching, transitionSpec = {
                        val direction = if (targetState) 1 else -1
                        (fadeIn(tween(165)) + slideInVertically(spring(.8f, 410f)) { direction * it / 4 }) togetherWith
                            (fadeOut(tween(120)) + slideOutVertically(tween(140)) { -direction * it / 5 })
                    }, label = "Search header") { showSearch ->
                    if (showSearch) {
                        val focus = remember { FocusRequester() }
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                            .focusRequester(focus), singleLine = true, placeholder = { Text(if (pictures) "Search folders" else if (filter == Kind.NOTE) "Search notes" else "Search to-dos") },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = { IconButton({ closeSearch() }) { Icon(Icons.Outlined.Close, "Close search") } },
                            shape = RoundedCornerShape(20.dp))
                        LaunchedEffect(Unit) { focus.requestFocus() }
                    } else DashboardHeader({ if (pictures) { album=null; createAlbum=false }; searching = true }, settings)
                    }
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                        val counts = remember(items) { Kind.entries.map { kind -> items.count { it.kind == kind } } }
                        Segments(listOf("Notes", "To-dos", "Pictures"), pager.currentPage, counts + folders.size,
                            pagePosition = { pager.currentPage + pager.currentPageOffsetFraction }) { index ->
                            scope.launch {
                                pager.animateScrollToPage(index, animationSpec = spring(.83f, 370f))
                            }
                        }
                    }
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth().testTag("notebook-pages"),
                        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = spring(.83f, 370f)),
                        pageSpacing = 8.dp, verticalAlignment = Alignment.Top) { page ->
                        val pageLayer = Modifier.fillMaxSize().graphicsLayer {
                            val distance = kotlin.math.abs(pager.getOffsetDistanceInPages(page))
                            val travel = motionStep(distance, 0f, 1f)
                            alpha = 1f - .42f * travel
                            translationY = 10.dp.toPx() * travel
                            scaleX = 1f - .025f * travel
                            scaleY = scaleX
                        }
                        if (page == Kind.entries.size) {
                            Box(pageLayer.sketchbook()) {
                                PictureLibrary(notebook, query, album, { album=it; if(it!=null) notebook.selectFolder(it); closeSearch() },
                                    createAlbum, { createAlbum=false }, pictures, listBottom)
                            }
                            return@HorizontalPager
                        }
                        val kind = Kind.entries[page]
                        val listState = if (kind == Kind.NOTE) notesState else tasksState
                        val selectedLabel = if (kind == Kind.NOTE) noteLabel else taskLabel
                        val selected = remember(items, kind, query, selectedLabel, now) {
                            val matches = items.filter { e ->
                                val time = e.snooze.takeIf { it>0 } ?: e.due
                                e.kind==kind && (e.text.contains(query.trim(),true) ||
                                    e.parts.any { it.caption.contains(query.trim(),true) }) && when(selectedLabel) {
                                    "All" -> true
                                    "Upcoming" -> !e.done && time>now
                                    "Overdue" -> !e.done && time in 1..now
                                    else -> e.category==selectedLabel
                                }
                            }
                            if (selectedLabel in listOf("Upcoming","Overdue")) matches.sortedBy { it.snooze.takeIf { t -> t>0 } ?: it.due }
                            else matches
                        }
                        // The paper stays stationary behind the moving list.
                        Column(pageLayer.sketchbook(fadeStart = 0.dp)) {
                            Row(Modifier.padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    val times = if (kind == Kind.TASK) listOf("Upcoming", "Overdue") else emptyList()
                                    Pills(listOf("All") + times + labels, selectedLabel) { value ->
                                        if (kind == Kind.TASK) taskLabel = value else noteLabel = value
                                        scope.launch { listState.scrollToItem(0) }
                                    }
                                }
                                HeaderAction({ manage = true }) { Icon(Icons.Outlined.Edit, "Manage categories") }
                            }
                            LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("entries-${kind.name}").fadeBelowCategories(listState),
                                state = listState, contentPadding = PaddingValues(bottom = listBottom)) {
                                if (selected.isEmpty()) {
                                    item {
                                        Column(Modifier.fillMaxWidth().padding(top = 88.dp, bottom = 30.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally) {
                                            PaperStack()
                                            Spacer(Modifier.height(16.dp))
                                            val title = when {
                                                query.isNotBlank() || selectedLabel!="All" -> "No matches"
                                                kind == Kind.NOTE -> "No notes yet"
                                                else -> "No to-dos yet"
                                            }
                                            Text(title, fontFamily = Handwriting, fontSize = 28.sp, lineHeight = 34.sp)
                                            Spacer(Modifier.height(8.dp))
                                            Text(when {
                                                query.isNotBlank() || selectedLabel!="All" -> "Try another word or filter."
                                                kind == Kind.TASK -> "Add a to-do or say “Add a task”."
                                                else -> "Write a note or say “Take a note”."
                                            }, color = colors.onSurfaceVariant, textAlign = TextAlign.Center,
                                                fontSize = 15.sp, lineHeight = 22.sp)
                                        }
                                    }
                                }
                                val zone = ZoneId.systemDefault()
                                val today = LocalDate.now(zone)
                                val groups = selected.groupBy {
                                    val date = Instant.ofEpochMilli(it.created).atZone(zone).toLocalDate()
                                    when {
                                        selectedLabel in listOf("Upcoming","Overdue") -> "Reminders"
                                        it.done -> "Completed"
                                        date == today -> "Today"
                                        date == today.minusDays(1) -> "Yesterday"
                                        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                                    }
                                }
                                groups.forEach { (day, entries) ->
                                    item {
                                        Row(Modifier.fillMaxWidth().padding(start = 21.dp, end = 21.dp, top = 17.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.weight(1f)) {
                                                Text(day, Modifier.pencilUnderline().padding(bottom = 3.dp),
                                                    fontFamily = Handwriting, fontSize = 27.sp, lineHeight = 32.sp)
                                            }
                                            if (day == "Today" || day == "Yesterday") {
                                                val date = if (day == "Today") today else today.minusDays(1)
                                                Text(date.format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                                                    color = colors.onSurfaceVariant, fontSize = 13.sp)
                                            }
                                        }
                                    }
                                    items(entries, key = { it.id }) { entry ->
                                        EntryCard(entry, now, Modifier.animateItem(placementSpec = spring(dampingRatio = .79f, stiffness = 300f)), edit = { editor = entry }, toggle = {
                                            transaction { notebook.save(entry.toggle()) }
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
                if (showAdd) Box(Modifier.align(Alignment.BottomCenter).widthIn(max=680.dp).fillMaxWidth()
                    .padding(end=20.dp, bottom=bottomInset+18.dp), contentAlignment=Alignment.CenterEnd) {
                    DashboardAdd(filter) {
                        if (filter == null) { album=null; createAlbum=true }
                        else editor = Entry(kind=filter)
                    }
                }
            }
        }
    }
    remove?.let { item ->
        AlertDialog(onDismissRequest = { remove = null },
            title = { Text("Delete this " + item.kind.label.lowercase() + "?") },
            text = { Text(item.text, maxLines = 3, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton({
                    remove = null
                    transaction { notebook.delete(item); editor = null }
                }) { Text("Delete", color = colors.error) }
            }, dismissButton = { TextButton({ remove = null }) { Text("Keep") } })
    }
}

// Mask just the scrolling layer so the paper shows through the upper edge.
private fun Modifier.fadeBelowCategories(state: LazyListState) = graphicsLayer {
    compositingStrategy = if (state.canScrollBackward) CompositingStrategy.Offscreen else CompositingStrategy.Auto
}.drawWithCache {
    val height = minOf(36.dp.toPx(), size.height * .25f)
    val mask = Brush.verticalGradient(
        0f to Color.Black, .03f to Color.Black, .35f to Color.Black.copy(alpha = .72f),
        .75f to Color.Black.copy(alpha = .13f), 1f to Color.Transparent,
        endY = height.coerceAtLeast(1f)
    )
    onDrawWithContent {
        drawContent()
        if (state.canScrollBackward && height > 0f) {
            val strength = if (state.firstVisibleItemIndex > 0) 1f
                else motionStep(state.firstVisibleItemScrollOffset.toFloat(), 0f, height)
            drawRect(mask, size = Size(size.width, height), alpha = strength, blendMode = BlendMode.DstOut)
        }
    }
}

@Composable
private fun EntryCard(entry: Entry, now: Long, modifier: Modifier, edit: () -> Unit, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val task = entry.kind == Kind.TASK
    val ink by animateColorAsState(if (entry.done) colors.onSurfaceVariant else colors.onSurface,
        tween(190), label = "Task text")
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 9.dp).pressSpring(.975f).clip(RoundedCornerShape(20.dp))
        .background(colors.surface.copy(alpha = .91f))
        .border(.8.dp, colors.onSurface.copy(alpha = .13f), RoundedCornerShape(20.dp))
        .clickable(onClickLabel = "Edit", onClick = edit)
        .padding(start = if (task) 7.dp else 19.dp, end = 18.dp, top = 12.dp, bottom = 13.dp)) {
        if (task) TaskCheck(entry.done, toggle)
        Column(Modifier.weight(1f).padding(top = 6.dp, start = if (task) 3.dp else 0.dp, bottom = 4.dp)) {
            val context = androidx.compose.ui.platform.LocalContext.current
            Text(remember(entry.text,entry.formatting,task,context) {
                val body = formattedNote(entry.text,entry.formatting)
                if (task) body else body.withWebLinks(webLinks(entry.text),context::openWebLink)
            },
                fontFamily = Handwriting, fontSize = 22.sp, letterSpacing = 0.sp, lineHeight = 28.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                color = ink,
                textDecoration = if (entry.done) TextDecoration.LineThrough else TextDecoration.None)
            Spacer(Modifier.height(10.dp))
            val time = Instant.ofEpochMilli(entry.created).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
            val images = entry.parts.count { it.image }
            val stamp = if (entry.due>0 && !entry.done) reminderLabel(entry.snooze.takeIf { it>0 } ?: entry.due) else time
            val status = if (!entry.done && entry.due>0 && maxOf(entry.snooze,entry.due)<=now) "Overdue" else null
            Row(verticalAlignment = Alignment.CenterVertically) {
                val tag = status ?: entry.category.takeUnless { it == Categories.OTHER }
                if (tag != null) {
                    Text(tag, Modifier.widthIn(max = 104.dp).background(colors.surfaceContainer, CircleShape)
                        .padding(horizontal = 9.dp, vertical = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurface, fontWeight = FontWeight.Medium, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                }
                if (images > 0) {
                    Text(if (images == 1) "Screenshot" else "$images screenshots", fontSize = 12.sp,
                        color = colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stamp, color = colors.onSurfaceVariant, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TaskCheck(done: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val progress by animateFloatAsState(if (done) 1f else 0f, spring(.61f, 405f), label = "complete")
    Box(Modifier.size(48.dp).pressSpring(.88f).clip(CircleShape)
        .semantics { contentDescription = "Completed" }
        .toggleable(value = done, role = Role.Checkbox, onValueChange = { toggle() }),
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).border(1.6.dp, colors.outline, CircleShape))
        Box(Modifier.size(25.dp).graphicsLayer {
            scaleX = progress.coerceAtLeast(0f)
            scaleY = scaleX
            alpha = (progress * 2).coerceIn(0f, 1f)
        }.background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Check, null, Modifier.size(17.dp).drawWithContent {
                val revealed = motionStep(progress,.28f,1f)
                clipRect(right=size.width*revealed) {
                    this@drawWithContent.drawContent()
                }
            }, tint = colors.onPrimary)
        }
    }
}
