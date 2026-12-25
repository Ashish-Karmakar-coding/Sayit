package org.quicknotes.pocket

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.launch

internal fun reminderHour(hour: Int, pm: Boolean) = hour % 12 + if (pm) 12 else 0

@Composable
internal fun ReminderPicker(due: Long, close: () -> Unit, apply: (Long) -> Unit) {
    val zone = ZoneId.systemDefault()
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            kotlinx.coroutines.delay(60000L - System.currentTimeMillis() % 60000L)
            value = System.currentTimeMillis()
        }
    }
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val initial = rememberSaveable {
        if (due > 0L) Instant.ofEpochMilli(due).atZone(zone)
        else ZonedDateTime.now(zone).plusHours(1).withSecond(0).withNano(0)
    }
    var date by rememberSaveable { mutableStateOf(maxOf(today, initial.toLocalDate())) }
    val monthZero = YearMonth.from(today)
    val months = rememberPagerState(initialPage = ChronoUnit.MONTHS.between(monthZero, YearMonth.from(date)).toInt()) { 12000 }
    val scope = rememberCoroutineScope()
    val hours = rememberLazyListState(12 * 500 + initial.hour % 12)
    val minutes = rememberLazyListState(60 * 500 + initial.minute)
    val period = rememberLazyListState(initial.hour / 12)
    // Recompose the preview only when a new row crosses the selection band.
    val hour by remember { derivedStateOf { reminderHour(hours.centerIndex() % 12, period.centerIndex() == 1) } }
    val minute by remember { derivedStateOf { minutes.centerIndex() % 60 } }
    val local = date.atTime(hour, minute)
    val target = local.atZone(zone)
    val moving = hours.isScrollInProgress || minutes.isScrollInProgress || period.isScrollInProgress
    val invalid = target.toLocalDateTime() != local || target.toInstant().toEpochMilli() <= now
    val colors = MaterialTheme.colorScheme
    fun go(page: Int) {
        scope.launch { months.animateScrollToPage(page.coerceIn(0,months.pageCount-1),
            animationSpec = spring(.86f,330f)) }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max=440.dp).fillMaxWidth().enterPage().testTag("reminder-picker"),
                shape = RoundedCornerShape(32.dp), color = colors.surface) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(start=5.dp)) {
                            Text("Reminder", fontWeight=FontWeight.Bold, fontSize=24.sp, letterSpacing=(-.7).sp)
                            Text(target.format(DateTimeFormatter.ofPattern("EEE, MMM d  ·  h:mm a", Locale.ENGLISH)),
                                color=colors.onSurfaceVariant,fontSize=14.sp)
                        }
                        IconButton(close,Modifier.pressSpring().background(colors.surfaceContainer,CircleShape)) {
                            Icon(Icons.Outlined.Close,"Close reminder picker",Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(15.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        listOf(0L to "Today",1L to "Tomorrow",7L to "In a week").forEach { (offset,label) ->
                            val day = today.plusDays(offset)
                            val active = date==day
                            val fill by animateColorAsState(if (active) colors.primary else colors.surfaceContainer, label="Quick date")
                            val ink by animateColorAsState(if (active) colors.onPrimary else colors.onSurface, label="Date label")
                            Box(Modifier.weight(1f).pressSpring(.95f).clip(CircleShape).background(fill)
                                .clickable { date=day; go(ChronoUnit.MONTHS.between(monthZero,YearMonth.from(day)).toInt()) }
                                .heightIn(min=40.dp),contentAlignment=Alignment.Center) {
                                Text(label,fontSize=13.sp,color=ink,fontWeight=FontWeight.Medium)
                            }
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        val page = months.currentPage
                        AnimatedContent(page,Modifier.weight(1f).padding(start=6.dp),transitionSpec={
                            val offset=if (targetState>initialState) 1 else -1
                            (slideInHorizontally { offset*it/8 } + fadeIn()) togetherWith
                                (slideOutHorizontally { -offset*it/8 } + fadeOut())
                        }, label="Month") {
                            Text(monthZero.plusMonths(it.toLong()).format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.ENGLISH)),
                                fontSize=17.sp, fontWeight=FontWeight.SemiBold)
                        }
                        IconButton({ go(page-1) },Modifier.pressSpring(),enabled=page>0) {
                            Icon(Icons.Outlined.KeyboardArrowLeft,"Previous month")
                        }
                        IconButton({ go(page+1) },Modifier.pressSpring(),enabled=page<months.pageCount-1) {
                            Icon(Icons.Outlined.KeyboardArrowRight,"Next month")
                        }
                    }
                    Row {
                        listOf("M","T","W","T","F","S","S").forEach {
                            Box(Modifier.weight(1f).height(24.dp),contentAlignment=Alignment.Center) {
                                Text(it,color=colors.onSurfaceVariant,fontSize=12.sp,fontWeight=FontWeight.Medium)
                            }
                        }
                    }
                    HorizontalPager(months,Modifier.fillMaxWidth().testTag("calendar"),pageSpacing=12.dp) { page ->
                        MonthGrid(monthZero.plusMonths(page.toLong()),today,date) { date=it }
                    }
                    HorizontalDivider(color=colors.outlineVariant,thickness=.6.dp)
                    Box(Modifier.fillMaxWidth().padding(vertical=10.dp), contentAlignment=Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(44.dp).background(colors.surfaceContainer,RoundedCornerShape(15.dp)))
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center) {
                            Wheel("Hours",hours,12000) { (it%12).let { h -> if (h==0) "12" else h.toString() } }
                            Text(":",fontWeight=FontWeight.SemiBold,fontSize=24.sp)
                            Wheel("Minutes",minutes,60000) { (it%60).toString().padStart(2,'0') }
                            Wheel("Period",period,2) { if (it==0) "AM" else "PM" }
                        }
                    }
                    if (invalid && !moving) Text("Choose a future time",color=colors.onSurfaceVariant,
                        fontSize=13.sp,modifier=Modifier.align(Alignment.CenterHorizontally).padding(bottom=8.dp))
                    Button({
                        val time=target.toInstant().toEpochMilli()
                        if (time>System.currentTimeMillis()) apply(time)
                    }, Modifier.fillMaxWidth().heightIn(min=52.dp).pressSpring(.97f),enabled=!moving && !invalid) {
                        Text("Set reminder",fontSize=16.sp,fontWeight=FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthGrid(month: YearMonth, today: LocalDate, selected: LocalDate, choose: (LocalDate)->Unit) {
    val colors=MaterialTheme.colorScheme
    val start=month.atDay(1).dayOfWeek.value-1
    Column {
        repeat(6) { row ->
            Row {
                repeat(7) { col ->
                    val number=row*7+col-start+1
                    Box(Modifier.weight(1f).height(39.dp),contentAlignment=Alignment.Center) {
                        if (number in 1..month.lengthOfMonth()) {
                            val date=month.atDay(number)
                            val active=selected==date
                            val scale by animateFloatAsState(if (active) 1f else 0f,
                                spring(.63f,420f),label="Selected date")
                            val ink by animateColorAsState(when {
                                active -> colors.onPrimary
                                date<today -> colors.onSurface.copy(alpha=.28f)
                                else -> colors.onSurface
                            },tween(130),label="Day number")
                            Box(Modifier.fillMaxSize().pressSpring().semantics {
                                contentDescription=date.toString()
                                this.selected=active
                            }.clip(CircleShape).clickable(enabled=date>=today) { choose(date) },
                                contentAlignment=Alignment.Center) {
                                Box(Modifier.size(36.dp).graphicsLayer {
                                    scaleX=scale.coerceAtLeast(0f)
                                    scaleY=scaleX
                                }.background(colors.primary,CircleShape))
                                Text(number.toString(),color=ink,fontSize=15.sp,
                                    fontWeight=if (active || date==today) FontWeight.Bold else FontWeight.Normal)
                                if (date==today && !active) Box(Modifier.align(Alignment.BottomCenter)
                                    .padding(bottom=3.dp).size(4.dp).background(colors.primary,CircleShape))
                            }
                        }
                    }
                }
            }
        }
    }
}

// One row of padding above and below places the first visible item at the center.
private fun LazyListState.centerIndex(): Int {
    val size=layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return firstVisibleItemIndex
    return firstVisibleItemIndex + if (firstVisibleItemScrollOffset * 2 >= size) 1 else 0
}

@Composable
private fun RowScope.Wheel(name:String,state:LazyListState,count:Int,label:(Int)->String) {
    val haptic=LocalHapticFeedback.current
    val scope=rememberCoroutineScope()
    val center by remember(state) { derivedStateOf { state.centerIndex().coerceIn(0,count-1) } }
    LaunchedEffect(center) {
        if (state.isScrollInProgress) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    LazyColumn(Modifier.weight(1f).height(132.dp).testTag(name).semantics {
        contentDescription=name
        stateDescription=label(center)
    },state=state,contentPadding=PaddingValues(vertical=44.dp),
        flingBehavior=rememberSnapFlingBehavior(state)) {
        items(count) { index ->
            Box(Modifier.fillMaxWidth().height(44.dp).graphicsLayer {
                val rowHeight=44.dp.toPx()
                val delta=index-state.firstVisibleItemIndex-state.firstVisibleItemScrollOffset/rowHeight
                val distance=abs(delta).coerceAtMost(1.5f)
                rotationX=delta * -27f
                cameraDistance=14f*density
                alpha=(1f-.68f*distance).coerceIn(0f,1f)
                scaleX=1f-.18f*distance
                scaleY=scaleX
            }.clickable { scope.launch { state.animateScrollToItem(index) } },
                contentAlignment=Alignment.Center) {
                Text(label(index),fontSize=if (count==2) 19.sp else 25.sp,
                    fontWeight=FontWeight.SemiBold,letterSpacing=(-.4).sp)
            }
        }
    }
}
