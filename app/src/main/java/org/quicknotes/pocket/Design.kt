package org.quicknotes.pocket

import androidx.compose.animation.core.*
import androidx.compose.animation.animateContentSize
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
import kotlinx.coroutines.launch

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
    val tint = if (dark) Color(0xFF202020) else Color.White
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
internal fun DashboardMic(start: () -> Unit) {
    Box(Modifier.size(60.dp).pressSpring(.91f).shadow(4.dp, CircleShape)
        .background(MaterialTheme.colorScheme.primary, CircleShape)
        .clickable(role = Role.Button, onClick = start), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_mic), "Start voice capture", Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun Orb(diameter: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(diameter).padding(5.dp)
        .shadow(4.dp, CircleShape)
        .background(MaterialTheme.colorScheme.primary, CircleShape),
        contentAlignment = Alignment.Center) { content() }
}

/** Observe the initial pass without consuming events from clicks or scrolling. */
@Composable
internal fun Modifier.pressSpring(pressedScale: Float = .92f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f,
        if (pressed) tween(95) else spring(dampingRatio = .62f, stiffness = 420f),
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
                    scaleX = .65f + .29f * travel - abs(raw - progress)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
    LaunchedEffect(progress) { progress.animateTo(1f, spring(dampingRatio = .84f, stiffness = 310f)) }
    return graphicsLayer {
        alpha = (progress.value * 1.8f).coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 16.dp.toPx()
        scaleX = .99f + .01f * progress.value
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
private fun Modifier.islandReveal(pop: State<Float>, spread: State<Float>) =
    graphicsLayer {
        val scale = pop.value.coerceAtLeast(0f)
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(.5f, (49.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.5f))
        translationY = (1f - pop.value) * 32.dp.toPx()
    }.drawWithCache {
        val mask = Path()
        onDrawWithContent {
            val p = spread.value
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
private fun Modifier.islandControl(side: Float, spread: State<Float>): Modifier {
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -side else side
    return graphicsLayer {
        translationX = direction * (1f - spread.value) * 92.dp.toPx()
        val t = ((spread.value - .60f) / .40f).coerceIn(0f, 1f)
        val reveal = t * t * (3f - 2f * t)
        alpha = (reveal * 1.25f).coerceAtMost(1f)
        scaleX = .55f + .45f * reveal
        scaleY = scaleX
    }
}

@Composable
fun CaptureScreen(state: CaptureState, cancel: () -> Unit, done: () -> Unit,
                  onExpanded: () -> Unit = {},
                  closing: Boolean = false, onDismissed: () -> Unit = {},
                  onMotion: (Float, Float) -> Unit = { _, _ -> }) {
    val dark = isSystemInDarkTheme()
    val foreground = if (dark) Color.White else Ink
    val listening = state.phase == Phase.LISTENING
    val consent = state.phase == Phase.CONSENT
    val error = state.phase == Phase.ERROR
    val busy = state.phase in listOf(Phase.PREPARING, Phase.DECODING, Phase.SAVING)
    val saved = state.phase == Phase.SAVED
    val entrance = remember { Animatable(0f) }
    val spread = remember { Animatable(0f) }
    val motion by rememberUpdatedState(onMotion)
    val expanded by rememberUpdatedState(onExpanded)
    val dismissed by rememberUpdatedState(onDismissed)
    // Both tracks run on the Compose frame clock. Changing direction cancels
    // the previous track, keeping the exact values reached on the last frame.
    LaunchedEffect(closing) {
        if (closing) {
            val foldMs = (315 * spread.value).roundToInt()
            if (foldMs > 0) {
                spread.animateTo(0f, tween(foldMs, easing = CubicBezierEasing(.36f, 0f, .18f, 1f))) { motion(entrance.value, value) }
            }
            val start = entrance.value
            if (start > 0f) {
                entrance.animateTo(0f, keyframes {
                    durationMillis = 255
                    start at 0 using FastOutSlowInEasing
                    (start * 1.055f) at 76 using CubicBezierEasing(.42f, 0f, .46f, 1f)
                    0f at 255
                }) { motion(value, spread.value) }
            }
            dismissed()
        } else {
            // Overlap the circle's spring with the horizontal reveal. Keep
            // the rebound inside the window so its rounded ends never clip.
            launch { entrance.animateTo(1f, spring(dampingRatio = .56f, stiffness = 435f)) { motion(value, spread.value) } }
            val settle = CubicBezierEasing(.36f, 0f, .4f, 1f)
            spread.animateTo(1f, keyframes {
                durationMillis = 810
                0f at 0
                0f at 155 using CubicBezierEasing(.32f, 0f, .28f, 1f)
                1f at 435 using settle
                .919f at 555 using settle
                1f at 672 using settle
                .991f at 748 using settle
                1f at 810
            }) { motion(entrance.value, value) }
            expanded()
        }
    }
    val opening by remember { derivedStateOf { spread.value < .60f } }
    val pulse by animateFloatAsState(when {
        saved -> 1.12f
        state.hearing && listening -> 1.08f
        busy -> .84f
        else -> 1f
    }, spring(.62f, 335f), label = "mic response")
    val resize = if (consent || error) Modifier else Modifier.animateContentSize(spring(.87f, 460f))
    Glass(Modifier.widthIn(max = 560.dp).fillMaxWidth().islandReveal(entrance.asState(), spread.asState()).then(resize)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(78.dp), contentAlignment = Alignment.Center) {
                if (listening || busy || state.phase == Phase.PROMPT) {
                    ListeningWave(state.hearing, spread)
                }
                Orb(66.dp, Modifier.graphicsLayer {
                    scaleX = 1f + (pulse - 1f) * spread.value
                    scaleY = scaleX
                }.semantics {
                    contentDescription = state.title.ifBlank { "Listening" }
                    liveRegion = LiveRegionMode.Polite
                }) {
                    when {
                        saved -> Icon(Icons.Outlined.Check, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        busy && !opening -> CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                        else -> Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                if (!opening && !consent && !error && !saved && state.phase != Phase.SAVING) {
                    IconButton(cancel, Modifier.align(Alignment.CenterStart).islandControl(1f, spread.asState()).pressSpring(.82f)
                        .background(foreground.copy(alpha = .08f), CircleShape)) {
                        Icon(Icons.Outlined.Close, "Cancel", tint = foreground)
                    }
                    if (listening) {
                        IconButton(done, Modifier.align(Alignment.CenterEnd).islandControl(-1f, spread.asState()).pressSpring(.82f)
                            .background(foreground.copy(alpha = .08f), CircleShape)) {
                            Icon(Icons.Outlined.Check, "Done speaking", tint = foreground)
                        }
                    }
                }
            }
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
                        contentPadding = PaddingValues(8.dp)) { Text("Allow & capture") }
                }
            } else if (state.showQuestion && !state.hearing) {
                Text(state.title, Modifier.padding(bottom = 8.dp), fontSize = 16.sp, fontWeight = FontWeight.Medium,
                    color = foreground, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun ListeningWave(hearing: Boolean, spread: Animatable<Float, AnimationVector1D>) {
    val loop = rememberInfiniteTransition(label = "sound")
    val phase by loop.animateFloat(0f, 2f * PI.toFloat(),
        infiniteRepeatable(tween(2150, easing = LinearEasing)), label = "wave")
    val strength by animateFloatAsState(if (hearing) 1f else .54f, spring(.62f, 310f), label = "voice")
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 48.dp).height(60.dp).graphicsLayer {
        alpha = ((spread.value - .38f) / .62f).coerceIn(0f, 1f)
        scaleX = .45f + spread.value * .55f
    }) {
        val gap = 38.dp.toPx()
        val span = center.x - gap
        val bars = (span / 5.dp.toPx()).toInt()
        val t = phase
        repeat(bars.coerceAtLeast(0)) { i ->
            val u = (i + .5f) / bars
            val envelope = sin(PI.toFloat() * u)
            val beat = .54f + .27f * sin(t * 2 - u * 11) + .19f * cos(t * 3 + u * 21)
            val h = .4.dp.toPx() + center.y * .88f * strength * envelope * beat
            val distance = gap + span * u
            for (side in -1..1 step 2) {
                val x = center.x + side * distance
                drawLine(color, Offset(x, center.y - h), Offset(x, center.y + h),
                    2.5.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}
