package org.quicknotes.pocket

import androidx.compose.animation.core.*
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.*
import androidx.compose.animation.Crossfade

private val Ink = Color(0xFF0B0B0B)
private val Snow = Color(0xFFF8F8F8)

@Composable
fun NotesTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) Snow else Ink
    val page = if (dark) Ink else Snow
    val card = if (dark) Color(0xFF191919) else Color.White
    val layer = if (dark) Color(0xFF292929) else Color(0xFFEAEAEA)
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = text, onPrimary = page, inversePrimary = page,
        primaryContainer = layer, onPrimaryContainer = text, surfaceTint = Color.Transparent,
        secondary = text, onSecondary = page, secondaryContainer = layer, onSecondaryContainer = text,
        tertiary = text, onTertiary = page, tertiaryContainer = layer, onTertiaryContainer = text,
        error = text, onError = page, errorContainer = layer, onErrorContainer = text,
        inverseSurface = text, inverseOnSurface = page, surfaceBright = card, surfaceDim = layer,
        background = page, onBackground = text, surface = card, onSurface = text,
        surfaceContainerLowest = page, surfaceContainerLow = card, surfaceContainer = layer,
        surfaceContainerHigh = card, surfaceContainerHighest = layer, surfaceVariant = layer,
        onSurfaceVariant = if (dark) Color(0xFFBBBBBB) else Color(0xFF606060),
        outline = if (dark) Color(0xFF999999) else Color(0xFF767676),
        outlineVariant = if (dark) Color(0xFF404040) else Color(0xFFDEDEDE)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun WaveMark(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        listOf(.24f, .65f, 1f, .48f, .2f).forEachIndexed { i, scale ->
            val x = size.width * (.08f + i * .21f)
            val h = size.height * .42f * scale
            drawLine(color, Offset(x, center.y - h), Offset(x, center.y + h), size.width * .124f, StrokeCap.Round)
        }
    }
}

@Composable
private fun Glass(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(42.dp)
    // Motion changes only geometry. Keep the same material even without compositor blur.
    val tint = if (dark) Color(0xFF161719) else Snow
    Box(modifier.clip(shape).background(tint.copy(alpha = .72f)), content = content)
}

@Composable
internal fun DashboardHeader(search: () -> Unit, settings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(35.dp).background(colors.primary, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) { WaveMark(Modifier.size(20.dp), colors.onPrimary) }
        Spacer(Modifier.width(10.dp))
        Text("Quick Notes", Modifier.weight(1f), fontSize = 26.sp, lineHeight = 30.sp,
            letterSpacing = (-1).sp, fontWeight = FontWeight.Bold)
        HeaderAction(search) { Icon(Icons.Outlined.Search, "Search", Modifier.size(21.dp)) }
        HeaderAction(settings) { Icon(Icons.Outlined.Settings, "Settings and shortcuts", Modifier.size(21.dp)) }
    }
}

@Composable
internal fun HeaderAction(action: () -> Unit, icon: @Composable () -> Unit) {
    IconButton(action, Modifier.pressSpring(.94f)) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
            contentAlignment = Alignment.Center) { icon() }
    }
}

@Composable
internal fun DashboardAdd(kind: Kind?, create: () -> Unit) {
    val label = when (kind) {
        Kind.NOTE -> "New note"
        Kind.TASK -> "New to-do"
        null -> "New folder"
    }
    Box(Modifier.size(60.dp).pressSpring(.91f).shadow(4.dp, CircleShape)
        .clip(CircleShape).background(MaterialTheme.colorScheme.primary)
        .clickable(role = Role.Button, onClick = create), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Add, label, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun Orb(diameter: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(diameter).padding(7.dp)
        .shadow(3.dp, CircleShape)
        .background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center) { content() }
}

/** Observe the initial pass without consuming events from clicks or scrolling. */
@Composable
internal fun Modifier.pressSpring(pressedScale: Float = .92f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f,
        if (pressed) tween(90, easing = LinearOutSlowInEasing) else spring(dampingRatio = .68f, stiffness = 510f),
        label = "touch rebound")
    return graphicsLayer { scaleX = scale; scaleY = scale }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            pressed = true
            try { waitForUpOrCancellation(pass = PointerEventPass.Initial) }
            finally { pressed = false }
        }
    }
}

@Composable
internal fun Segments(labels: List<String>, selectedIndex: Int, counts: List<Int> = emptyList(),
                      pagePosition: (() -> Float)? = null, select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(if (pagePosition == null) selectedIndex.toFloat() else 0f,
        spring(dampingRatio = .76f, stiffness = 295f), label = "selection")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cellWidth = maxWidth / labels.size
        val showCounts = counts.size == labels.size && counts.any { it > 0 } && maxWidth > (if (labels.size==3) 342.dp else 285.dp) &&
            androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomStart) {
            HorizontalDivider(color = colors.outlineVariant, thickness = .7.dp)
            Box(Modifier.height(3.dp).fillMaxWidth(1f / labels.size)
                .graphicsLayer {
                    val raw = pagePosition?.invoke() ?: position
                    val progress = raw.coerceIn(0f, labels.lastIndex.toFloat())
                    val travel = abs(sin(PI.toFloat() * progress))
                    translationX = progress * cellWidth.toPx()
                    scaleX = .62f + .34f * travel * travel - abs(raw - progress)
                    scaleY = 1f - .18f * travel
                }
                .background(colors.primary, CircleShape))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, title ->
                val active = selectedIndex == index
                val tint by animateColorAsState(if (active) colors.onSurface else colors.onSurfaceVariant,
                    tween(170), label = "label")
                Box(Modifier.weight(1f).heightIn(min = 51.dp).pressSpring(.965f)
                    .clip(RoundedCornerShape(14.dp)).semantics { selected = active }
                    .clickable(role = Role.Tab) { select(index) }.padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center) {
                    Row(Modifier.graphicsLayer {
                        val distance = abs((pagePosition?.invoke() ?: position) - index).coerceAtMost(1f)
                        val focus = 1f - distance * distance * (3f - 2f * distance)
                        scaleX = .965f + .035f * focus
                        scaleY = scaleX
                        translationY = -1.dp.toPx() * focus
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 16.sp, letterSpacing = (-.3).sp, fontWeight = FontWeight.SemiBold,
                            color = tint, textAlign = TextAlign.Center)
                        if (showCounts) {
                            Spacer(Modifier.width(7.dp))
                            Text(counts[index].toString(), Modifier.background(colors.surfaceContainer, CircleShape)
                                .padding(horizontal = 7.dp, vertical = 2.dp), color = tint,
                                fontWeight = FontWeight.Medium, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PaperStack() {
    val ink = MaterialTheme.colorScheme.primary
    val paper = MaterialTheme.colorScheme.background
    Canvas(Modifier.size(108.dp, 84.dp)) {
        scale(size.width / 132, size.height / 102, pivot = Offset.Zero) {
            val corner = CornerRadius(13f)
            rotate(-16f, Offset(60f,55f)) {
                drawRoundRect(ink, Offset(27f,15f), Size(61f,73f), corner)
            }
            rotate(10f, Offset(75f,50f)) {
                drawRoundRect(paper,
                    Offset(45f,10f), Size(62f,74f), corner)
                drawRoundRect(ink, Offset(45f,10f), Size(62f,74f), corner, style = Stroke(2f))
                repeat(3) {
                    val y = 29f + 10f * it
                    drawLine(ink, Offset(59f,y), Offset(if (it == 2) 79f else 93f, y), 3f, StrokeCap.Round)
                }
            }
            drawCircle(ink, 16f, Offset(99f,77f))
            drawPath(Path().apply { moveTo(92f,77f); lineTo(97f,82f); lineTo(106f,72f) }, paper,
                style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Animate the layer only, so the underlying window and touch layout stay stable. */
@Composable
internal fun Modifier.enterPage(): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, spring(dampingRatio = .74f, stiffness = 335f)) }
    return graphicsLayer {
        alpha = (progress.value * 1.8f).coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 22.dp.toPx()
        scaleX = .978f + .022f * progress.value
        scaleY = scaleX
    }
}

// The native shadow and Compose clip must describe the same silhouette.
internal fun islandBounds(size: Size, density: Float, progress: Float, pop: Float = 1f): RoundRect {
    val diameter = minOf(70f * density, size.minDimension)
    val mid = minOf(size.height / 2f, 49f * density)
    val remaining = 1f - progress
    val dx = (size.width - diameter) * remaining / 2f
    val top = (mid - diameter / 2f) * remaining
    val bottom = size.height - (size.height - mid - diameter / 2f) * remaining
    val radius = diameter / 2f * remaining + 42f * density * progress
    val x = size.width / 2f
    val y = mid + (1f - pop) * 32f * density
    val halfWidth = (x - dx) * pop
    return RoundRect(Rect(x - halfWidth, y + (top - mid) * pop,
        x + halfWidth, y + (bottom - mid) * pop), CornerRadius(radius * pop))
}

// Reveal the glass from the centre without stretching the glyph or resizing
// the Android window on each frame. The controls travel with the ends.
private fun Modifier.islandReveal(pop: FloatState, spread: FloatState) =
    graphicsLayer {
        val scale = pop.floatValue.coerceAtLeast(0f)
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(.5f, (49.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.5f))
        translationY = (1f - pop.floatValue) * 32.dp.toPx()
    }.drawWithCache {
        val mask = Path()
        onDrawWithContent {
            val p = spread.floatValue
            if (p >= 1f) {
                drawContent()
            } else {
                mask.reset()
                mask.addRoundRect(islandBounds(size, density, p))
                clipPath(mask) { this@onDrawWithContent.drawContent() }
            }
        }
    }

@Composable
private fun Modifier.islandControl(side: Float, spread: FloatState): Modifier {
    // Place before compositing alpha so the touch region and the faded
    // layer both follow the button, including on software renderers.
    return offset {
        IntOffset((side * (1f - spread.floatValue) * 92.dp.toPx()).roundToInt(), 0)
    }.graphicsLayer {
        val t = ((spread.floatValue - .60f) / .40f).coerceIn(0f, 1f)
        val reveal = t * t * (3f - 2f * t)
        alpha = (reveal * 1.25f).coerceAtMost(1f)
        scaleX = .55f + .45f * reveal
        scaleY = scaleX
    }
}

// Quintic easing stops both velocity and acceleration at the joins. Evaluate
// the second half by symmetry to avoid floating point jitter near the endpoint.
internal fun motionStep(time:Float, start:Float, end:Float):Float {
    val u=((time-start)/(end-start)).coerceIn(0f,1f)
    val x = minOf(u,1f-u)
    val amount = x*x*x*(10f+x*(-15f+6f*x))
    return if (u <= .5f) amount else 1f-amount
}

internal fun islandSpread(ms:Float):Float = when {
    ms < 452f -> motionStep(ms,134f,452f)
    ms < 572f -> 1f-.058f*motionStep(ms,452f,572f)
    else -> .942f+.058f*motionStep(ms,572f,726f)
}

@Composable
fun CaptureScreen(state: CaptureState, cancel: () -> Unit, done: () -> Unit,
                  modifier: Modifier = Modifier,
                  level: () -> Float = { 0f },
                  onExpanded: () -> Unit = {},
                  closing: Boolean = false, onDismissed: () -> Unit = {},
                  onMotion: (Float, Float) -> Unit = { _, _ -> }) {
    val dark = isSystemInDarkTheme()
    val foreground = if (dark) Color.White else Ink
    val listening = state.phase == Phase.LISTENING
    val review = state.phase == Phase.REVIEW
    val consent = state.phase == Phase.CONSENT || review
    val error = state.phase == Phase.ERROR
    val busy = state.phase == Phase.PREPARING || state.phase == Phase.DECODING || state.phase == Phase.SAVING
    val saved = state.phase == Phase.SAVED
    val entrance = remember { mutableFloatStateOf(0f) }
    val spread = remember { mutableFloatStateOf(0f) }
    val motion by rememberUpdatedState(onMotion)
    val expanded by rememberUpdatedState(onExpanded)
    val dismissed by rememberUpdatedState(onDismissed)
    // One frame clock drives the glass, its shadow and both controls. On a
    // mid-expansion cancel, fold from the last rendered size without snapping.
    LaunchedEffect(closing) {
        val initialPop = entrance.floatValue
        val initialWidth = spread.floatValue
        val fold = 322f * initialWidth
        val duration = if (closing) (fold + 218f * initialPop).roundToInt().coerceAtLeast(1) else 735
        animate(0f, duration.toFloat(), animationSpec = tween(duration, easing = LinearEasing)) { ms, _ ->
            if (closing) {
                spread.floatValue = initialWidth * (1f - motionStep(ms, 0f, fold.coerceAtLeast(1f)))
                val lift = .032f * initialWidth * motionStep(ms, fold * .68f, fold + 22f)
                entrance.floatValue = initialPop * (1f + lift) *
                    (1f - motionStep(ms, fold + 22f * initialPop, duration.toFloat()))
            } else {
                entrance.floatValue = when {
                    ms < 182f -> 1.068f * motionStep(ms,0f,182f)
                    ms < 326f -> 1.068f - .081f * motionStep(ms,182f,326f)
                    else -> .987f + .013f * motionStep(ms,326f,448f)
                }
                spread.floatValue = islandSpread(ms)
            }
            motion(entrance.floatValue, spread.floatValue)
        }
        if (closing) dismissed() else expanded()
    }
    val opening by remember { derivedStateOf { spread.floatValue < .60f } }
    // Leave the microphone and glass at rest between turns. The waveform and
    // crossfading glyph already communicate speech, transcription and success.
    Column(modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.Bottom,
        horizontalAlignment = Alignment.CenterHorizontally) {
        // Reserve the island first. Only the message scrolls in a short window.
        if (state.showMessage) {
            val rise = remember { Animatable(0f) }
            LaunchedEffect(rise) { rise.animateTo(1f, spring(.88f, 315f)) }
            Column(Modifier.weight(1f, fill = false).padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("voice-message").graphicsLayer {
                    translationY = (1f - rise.value) * 6.dp.toPx()
                    alpha = (.65f + .35f * rise.value).coerceAtMost(1f) *
                        (if (closing) spread.floatValue.coerceIn(0f, 1f) else 1f)
                }
                .clip(RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp))
                .background(if (dark) Color(0xFF252525) else Snow)
                .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (consent || error) {
                    Text(state.title, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold,
                        color = foreground, textAlign = TextAlign.Center)
                    Text(state.detail, Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        fontSize = 15.sp, color = foreground, textAlign = TextAlign.Center)
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(cancel, Modifier.weight(1f).pressSpring().heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = foreground.copy(alpha = .09f), contentColor = foreground),
                            contentPadding = PaddingValues(8.dp)) { Text(if (error) "Close" else "Cancel") }
                        if (consent) Button(done, Modifier.weight(1.6f).pressSpring().heightIn(min = 48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = foreground, contentColor = if (dark) Ink else Snow),
                            contentPadding = PaddingValues(8.dp)) { Text(if (review) "Apply" else "Allow & capture") }
                    }
                } else {
                    Text(state.title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium,
                        color = foreground, textAlign = TextAlign.Center)
                }
            }
        }
        Glass(Modifier.fillMaxWidth().testTag("voice-island").islandReveal(entrance, spread)) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).height(78.dp), contentAlignment = Alignment.Center) {
                VoiceSignal(state.hearing && listening, busy, listening || busy || state.phase == Phase.PROMPT, spread, level)
                Orb(66.dp, Modifier.semantics {
                    contentDescription = state.title.ifBlank { "Listening" }
                    liveRegion = LiveRegionMode.Polite
                }) {
                    val glyph = when {
                        saved -> Phase.SAVED
                        busy && !opening -> Phase.DECODING
                        else -> Phase.LISTENING
                    }
                    Crossfade(glyph, animationSpec = tween(190), label = "Mic status") { status ->
                        Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                            when (status) {
                                Phase.SAVED -> Icon(Icons.Outlined.Check, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                Phase.DECODING -> CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                                else -> Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                }
                if (!opening && !consent && !error && !saved && state.phase != Phase.SAVING) {
                    // Move the entire touch target, outside Material's internal bounds.
                    Box(Modifier.align(Alignment.CenterStart).islandControl(1f, spread)) {
                        IslandButton(false, cancel)
                    }
                    if (listening) {
                        Box(Modifier.align(Alignment.CenterEnd).islandControl(-1f, spread)) {
                            IslandButton(true, done)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandButton(accept: Boolean, action: () -> Unit) {
    val ink = MaterialTheme.colorScheme.primary
    IconButton(action, Modifier.size(48.dp).pressSpring(.93f)
        .semantics { contentDescription = if (accept) "Done speaking" else "Cancel" }) {
        Canvas(Modifier.size(39.dp)) {
            drawCircle(ink.copy(alpha = if (accept) .115f else .06f))
            val r = 6.dp.toPx()
            fun line(x: Float, y: Float, endX: Float, endY: Float) =
                drawLine(ink, center + Offset(r*x,r*y), center + Offset(r*endX,r*endY),
                    1.85.dp.toPx(), StrokeCap.Round)
            if (accept) {
                line(-1.12f,0f,-.32f,.77f)
                line(-.32f,.77f,1.14f,-.78f)
            } else {
                line(-.84f,-.84f,.84f,.84f)
                line(-.84f,.84f,.84f,-.84f)
            }
        }
    }
}

// Use periodic curves so the last frame of each loop meets the first without a jump.
@Composable
private fun VoiceSignal(hearing: Boolean, busy: Boolean, visible: Boolean,
                        spread: FloatState, level: () -> Float) {
    val cycle = rememberInfiniteTransition(label = "Voice signal")
    val phase by cycle.animateFloat(0f, 2f * PI.toFloat(),
        infiniteRepeatable(tween(3200,easing = LinearEasing)), label = "Signal phase")
    val energy by animateFloatAsState(if (hearing) .53f else .32f, spring(.9f,180f),label="Speech")
    val opacity by animateFloatAsState(if (visible) 1f else 0f,tween(220),label="Signal visibility")
    val processing by animateFloatAsState(if (busy) 1f else 0f,tween(240),label="Processing")
    val ink = MaterialTheme.colorScheme.primary
    val path = remember { Path() }
    Canvas(Modifier.fillMaxWidth().height(78.dp)) {
        val reveal = motionStep(spread.floatValue,.40f,1f).coerceIn(0f,1f)
        if (reveal == 0f) return@Canvas
        val t = phase
        val amplitude = (energy + level() * .55f).coerceAtMost(1f)
        val radius = 32.dp.toPx()
        val ring = Stroke(1.35.dp.toPx(),cap=StrokeCap.Round)
        drawCircle(ink.copy(alpha=.14f*reveal),radius,style=Stroke(.8.dp.toPx()))
        val sweep = 32f + 72f * amplitude + 28f * processing
        val start = 90f + 10f*sin(t) - sweep/2
        repeat(2) { side ->
            drawArc(ink.copy(alpha=.85f*reveal),start+180f*side,sweep,false,
                center-Offset(radius,radius),Size(radius*2,radius*2),style=ring)
        }

        val gap = 39.dp.toPx()
        val span = center.x - gap - 52.dp.toPx()
        val alpha = reveal * opacity
        if (span < 8.dp.toPx() || alpha <= 0f) return@Canvas
        val steps = (span / 1.5.dp.toPx()).toInt().coerceIn(24,120)
        val height = 24.dp.toPx() * amplitude
        val tau = 2f * PI.toFloat()
        // Mirror the same path about the mic. Only its opacity and drawn width change
        // during the reveal, independent of the island and control measurements.
        for (strand in 0..4) {
            path.reset()
            val offset = strand * .53f
            for (i in 0..steps) {
                val u = i.toFloat() / steps
                val envelope = sin(PI.toFloat()*u)
                val wave = .77f*sin(tau*1.45f*u - 2*t + offset) +
                    .23f*sin(tau*2.6f*u + t + offset)
                val x = center.x + gap + span*u*reveal
                val y = center.y + height * envelope * wave
                if (i == 0) path.moveTo(x,y) else path.lineTo(x,y)
            }
            val stroke = Stroke((if (strand == 0) 1.75.dp else .9.dp).toPx(),cap=StrokeCap.Round)
            val color = ink.copy(alpha=alpha * when(strand) { 0 -> .95f; 4 -> .55f; else -> .24f })
            drawPath(path,color,style=stroke)
            scale(-1f,1f,center) { drawPath(path,color,style=stroke) }
        }
    }
}
