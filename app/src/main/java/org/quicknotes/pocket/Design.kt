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

private val Ink = Color(0xFF0A0D14)
private val Snow = Color(0xFFF6F7FA)
private val Ice = Color(0xFFACD5FF)
private val Blue = Color(0xFF1859B6)
private val Navy = Color(0xFF061E57)

@Composable
fun NotesTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val text = if (dark) Snow else Ink
    val page = if (dark) Ink else Snow
    val card = if (dark) Color(0xFF191E29) else Color.White
    val layer = if (dark) Color(0xFF242B38) else Color(0xFFE9ECF1)
    val accent = if (dark) Ice else Blue
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (dark) Ink else Color.White,
        primaryContainer = layer, onPrimaryContainer = text, surfaceTint = accent,
        secondary = accent, secondaryContainer = if (dark) Color(0xFF1D3966) else Color(0xFFDCEAFF),
        onSecondaryContainer = if (dark) Ice else Navy,
        background = page, onBackground = text, surface = card, onSurface = text,
        surfaceContainerLowest = page, surfaceContainerLow = card, surfaceContainer = layer,
        surfaceContainerHigh = card, surfaceContainerHighest = layer, surfaceVariant = layer,
        onSurfaceVariant = if (dark) Color(0xFFB4BFD5) else Color(0xFF545F74),
        outline = if (dark) Color(0xFF8491AE) else Color(0xFF727B8C),
        outlineVariant = if (dark) Color(0xFF3D4254) else Color(0xFFD9DFE9)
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

private val gold = Brush.linearGradient(listOf(Color(0xFFFFE9A6), Color(0xFFF3C55A), Color(0xFFD99A29)))
@Composable
private fun Glass(modifier: Modifier, blurred: Boolean, content: @Composable BoxScope.() -> Unit) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(42.dp)
    // Keep text legible on both a black video and a white document, including
    // in battery saver where Android can switch off compositor blur at runtime.
    val tint = if (dark) Color(0xFF14171E) else Color(0xFFF4F5F8)
    val opacity by animateFloatAsState(if (blurred) .63f else .983f, tween(170), label = "frost")
    Box(modifier.clip(shape).background(tint.copy(alpha = opacity))) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = if (dark) .12f else .32f),
                Color.Transparent, Color(0x179AB9DC))))
            drawRect(Brush.radialGradient(listOf(Color(0x2CFFCF79), Color.Transparent),
                center = Offset(w * .5f, h * .06f), radius = h * .52f))
            drawRect(Brush.radialGradient(listOf(Color(0x279CBFFF), Color.Transparent),
                center = Offset(w * .97f, h * .78f), radius = w * .49f))
        }
        content()
    }
}

@Composable
internal fun DashboardHeader(search: () -> Unit, settings: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("Quick Notes", Modifier.weight(1f), fontSize = 31.sp, lineHeight = 35.sp,
            letterSpacing = (-1.3).sp, fontWeight = FontWeight.Bold)
        IconButton(search, Modifier.pressSpring()) { Icon(Icons.Outlined.Search, "Search") }
        IconButton(settings, Modifier.pressSpring()) { Icon(Icons.Outlined.Settings, "Settings and shortcuts") }
    }
}

@Composable
internal fun GoldMic(start: () -> Unit) {
    Box(Modifier.size(62.dp).pressSpring(.88f).shadow(5.dp, CircleShape)
        .background(gold, CircleShape).border(1.dp, Color(0x70FFF3C9), CircleShape)
        .clickable(role = Role.Button, onClick = start), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_mic), "Start voice capture", Modifier.size(28.dp), tint = Ink)
    }
}

@Composable
private fun Orb(diameter: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.size(diameter).padding(5.dp)
        .shadow(5.dp, CircleShape, ambientColor = Color(0xFF9E6713), spotColor = Color(0xFF8F5D1E))
        .background(gold, CircleShape),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(Brush.radialGradient(listOf(Color(0xAAFFFFFF), Color.Transparent),
                center = Offset(size.width * .34f, 0f), radius = size.width * .65f))
        }
        content()
    }
}

/** Observe the initial pass without consuming events from clicks or scrolling. */
@Composable
internal fun Modifier.pressSpring(pressedScale: Float = .92f): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) pressedScale else 1f,
        if (pressed) tween(85) else spring(dampingRatio = .48f, stiffness = 530f),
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
internal fun Segments(labels: List<String>, selectedIndex: Int, counts: List<Int> = emptyList(), select: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(selectedIndex.toFloat(),
        spring(dampingRatio = .69f, stiffness = 410f), label = "selection")
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(colors.surfaceContainer).padding(4.dp)) {
        val cellWidth = maxWidth / labels.size
        val showCounts = counts.size == labels.size && counts.any { it > 0 } && maxWidth > 285.dp &&
            androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.15f
        Box(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size)
                .offset { IntOffset((position * cellWidth.toPx()).roundToInt(), 0) }
                .shadow(2.dp, RoundedCornerShape(14.dp))
                .background(colors.surface, RoundedCornerShape(14.dp)))
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, title ->
                val active = selectedIndex == index
                val tint by animateColorAsState(if (active) colors.onSurface else colors.onSurfaceVariant,
                    tween(170), label = "label")
                Box(Modifier.weight(1f).heightIn(min = 42.dp).pressSpring()
                    .clip(RoundedCornerShape(14.dp)).semantics { selected = active }
                    .clickable(role = Role.Tab) { select(index) }.padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 14.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint, textAlign = TextAlign.Center)
                        if (showCounts)
                            Text(counts[index].toString(), Modifier.padding(start = 5.dp), color = colors.onSurfaceVariant,
                                fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun PaperStack() {
    Canvas(Modifier.size(108.dp, 84.dp)) {
        scale(size.width / 132, size.height / 102, pivot = Offset.Zero) {
            val corner = CornerRadius(13f)
            rotate(-16f, Offset(60f,55f)) {
                drawRoundRect(Brush.linearGradient(listOf(Blue, Ink)), Offset(27f,15f), Size(61f,73f), corner)
            }
            rotate(10f, Offset(75f,50f)) {
                drawRoundRect(Brush.linearGradient(listOf(Color.White, Color(0xFFB2D6FF))),
                    Offset(45f,10f), Size(62f,74f), corner)
                drawRoundRect(Color.White, Offset(45f,10f), Size(62f,74f), corner, style = Stroke(1f))
                repeat(3) {
                    val y = 29f + 10f * it
                    drawLine(Blue, Offset(59f,y), Offset(if (it == 2) 79f else 93f, y), 3f, StrokeCap.Round)
                }
            }
            drawCircle(Brush.linearGradient(listOf(Color(0xFF6CAEFF), Navy)), 16f, Offset(99f,77f))
            drawPath(Path().apply { moveTo(92f,77f); lineTo(97f,82f); lineTo(106f,72f) }, Color.White,
                style = Stroke(3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Animate the layer only, so the underlying window and touch layout stay stable. */
@Composable
internal fun Modifier.enterPage(): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, spring(dampingRatio = .74f, stiffness = 330f)) }
    return graphicsLayer {
        alpha = (progress.value * 1.8f).coerceIn(0f, 1f)
        translationY = (1f - progress.value) * 32.dp.toPx()
        scaleX = .97f + .03f * progress.value
        scaleY = scaleX
    }
}

// Reveal the glass from the centre without stretching the glyph or resizing
// the Android window on each frame. The controls travel with the ends.
private fun Modifier.islandReveal(pop: State<Float>, spread: State<Float>) =
    graphicsLayer {
        val scale = .24f + pop.value * .76f
        scaleX = scale
        scaleY = scale
        transformOrigin = TransformOrigin(.5f, (49.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.5f))
        translationY = (1f - pop.value) * 32.dp.toPx()
        alpha = (pop.value * 1.36f).coerceIn(0f, 1f)
    }.drawWithCache {
        val mask = Path()
        val diameter = minOf(70.dp.toPx(), size.minDimension)
        onDrawWithContent {
            val p = spread.value
            if (p >= 1f) {
                drawContent()
            } else {
                val dx = (size.width - diameter) * (1f - p) / 2f
                val mid = minOf(size.height / 2f, 49.dp.toPx())
                val top = (mid - diameter / 2f) * (1f - p)
                val bottom = size.height - (size.height - mid - diameter / 2f) * (1f - p)
                val radius = diameter / 2f + (42.dp.toPx() - diameter / 2f) * p
                mask.reset()
                mask.addRoundRect(RoundRect(Rect(dx, top, size.width - dx, bottom), CornerRadius(radius)))
                clipPath(mask) { this@onDrawWithContent.drawContent() }
            }
        }
    }

private fun Modifier.islandControl(side: Float, spread: State<Float>) = offset {
    IntOffset((side * (1f - spread.value) * 92.dp.toPx()).roundToInt(), 0)
}.graphicsLayer {
    val reveal = ((spread.value - .60f) / .40f).coerceIn(0f, 1f)
    alpha = (reveal * 1.35f).coerceAtMost(1f)
    scaleX = .55f + .45f * reveal
    scaleY = scaleX
}

@Composable
fun CaptureScreen(state: CaptureState, cancel: () -> Unit, done: () -> Unit,
                  blurred: Boolean = false, onExpanded: () -> Unit = {},
                  closing: Boolean = false, onDismissed: () -> Unit = {}) {
    val dark = isSystemInDarkTheme()
    val foreground = if (dark) Color.White else Ink
    val listening = state.phase == Phase.LISTENING
    val consent = state.phase == Phase.CONSENT
    val error = state.phase == Phase.ERROR
    val busy = state.phase in listOf(Phase.PREPARING, Phase.DECODING, Phase.SAVING)
    val saved = state.phase == Phase.SAVED
    val entrance = remember { Animatable(0f) }
    val spread = remember { Animatable(0f) }
    val expanded by rememberUpdatedState(onExpanded)
    val dismissed by rememberUpdatedState(onDismissed)
    // Both tracks run on the Compose frame clock. Changing direction cancels
    // the previous track, keeping the exact values reached on the last frame.
    LaunchedEffect(closing) {
        if (closing) {
            val foldMs = (315 * spread.value).roundToInt()
            if (foldMs > 0) {
                spread.animateTo(0f, tween(foldMs, easing = CubicBezierEasing(.36f, 0f, .18f, 1f)))
            }
            val start = entrance.value
            if (start > 0f) {
                entrance.animateTo(0f, keyframes {
                    durationMillis = 235
                    start at 0 using FastOutSlowInEasing
                    (start * 1.075f) at 76 using CubicBezierEasing(.42f, 0f, .46f, 1f)
                    0f at 235
                })
            }
            dismissed()
        } else {
            // Overlap the circle's spring with the horizontal reveal. Keep
            // the rebound inside the window so its rounded ends never clip.
            launch { entrance.animateTo(1f, spring(dampingRatio = .51f, stiffness = 465f)) }
            val settle = CubicBezierEasing(.36f, 0f, .4f, 1f)
            spread.animateTo(1f, keyframes {
                durationMillis = 810
                0f at 0
                0f at 155 using CubicBezierEasing(.3f, 0f, .23f, 1f)
                1f at 412 using settle
                .895f at 535 using settle
                1f at 649 using settle
                .985f at 725 using settle
                1f at 810
            })
            expanded()
        }
    }
    val opening by remember { derivedStateOf { spread.value < .60f } }
    val pulse by animateFloatAsState(when {
        saved -> 1.12f
        state.hearing && listening -> 1.08f
        busy -> .84f
        else -> 1f
    }, spring(.48f, 360f), label = "mic response")
    val resize = if (consent || error) Modifier else Modifier.animateContentSize(spring(.87f, 460f))
    Glass(Modifier.widthIn(max = 560.dp).fillMaxWidth().islandReveal(entrance.asState(), spread.asState()).then(resize), blurred) {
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
                        saved -> Icon(Icons.Outlined.Check, null, Modifier.size(30.dp), tint = Ink)
                        busy && !opening -> CircularProgressIndicator(Modifier.size(24.dp), color = Ink, strokeWidth = 2.dp)
                        else -> Icon(painterResource(R.drawable.ic_mic), null, Modifier.size(26.dp), tint = Ink)
                    }
                }
                if (!opening && !consent && !error && !saved && state.phase != Phase.SAVING) {
                    IconButton(cancel, Modifier.align(Alignment.CenterStart).islandControl(1f, spread.asState()).pressSpring(.82f)
                        .background(foreground.copy(alpha = .08f), CircleShape)) {
                        Icon(Icons.Outlined.Close, "Cancel", tint = foreground)
                    }
                    if (listening) {
                        IconButton(done, Modifier.align(Alignment.CenterEnd).islandControl(-1f, spread.asState()).pressSpring(.82f)
                            .background(foreground, CircleShape)) {
                            Icon(Icons.Outlined.Check, "Done speaking", tint = if (dark) Ink else Snow)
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
        infiniteRepeatable(tween(2150, easing = LinearEasing)), label = "ribbon")
    val strength by animateFloatAsState(if (hearing) 1f else .54f, spring(.62f, 310f), label = "voice")
    val dark = isSystemInDarkTheme()
    val ribbon = remember { Path() }
    val colors = if (dark) listOf(Color(0xFF5CDAFF),Color(0xFFFFE296),Color(0xFFFF907C))
        else listOf(Color(0xFF0B97C9),Color(0xFFDD9318),Color(0xFFE55A48))
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 39.dp).height(78.dp).graphicsLayer {
        alpha = spread.value
        scaleX = .18f + spread.value * .82f
    }) {
        val w = size.width
        val y = center.y
        val t = phase
        val arrival = spread.value
        val energy = strength + (1f - arrival).coerceAtLeast(0f)
        for (i in 0..2) {
            val color = colors[i]
            val x = w * (.5f + .3f * sin(t + i * 2.1f))
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .24f * energy), Color.Transparent),
                Offset(x, y), y * 1.16f), y * 1.16f, Offset(x, y))
            val shine = Brush.horizontalGradient(listOf(Color.Transparent, color, color, Color.Transparent))
            for (j in 0..3) {
                val a = t + i * 2.09f + j * .17f
                val lift = sin(a) * energy * y
                val curl = cos(a + t) * energy * y
                ribbon.reset()
                ribbon.moveTo(0f, y)
                ribbon.cubicTo(w*.17f, y, w*.22f, y - lift, w*.35f, y)
                ribbon.cubicTo(w*.48f, y + lift, w*.52f, y - curl, w*.65f, y)
                ribbon.cubicTo(w*.78f, y + curl, w*.83f, y, w, y)
                drawPath(ribbon, shine, alpha = if (j == 0) .93f else .37f,
                    style = Stroke(if (j == 0) 1.7.dp.toPx() else .9.dp.toPx()))
            }
        }
    }
}
