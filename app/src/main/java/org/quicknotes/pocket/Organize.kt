package org.quicknotes.pocket

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import java.time.*
import java.time.format.DateTimeFormatter

fun reminderLabel(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MMM d · h:mm a"))

@Composable
fun Pills(options: List<String>, selected: String, choose: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=10.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        options.forEach { title ->
            val active = title == selected
            val fill by androidx.compose.animation.animateColorAsState(
                if (active) colors.primary else colors.surface, label="Filter fill")
            val ink by androidx.compose.animation.animateColorAsState(
                if (active) colors.onPrimary else colors.onSurfaceVariant, label="Filter text")
            Text(title, Modifier.pressSpring(.96f).clip(CircleShape).background(fill)
                .border(.7.dp, colors.outlineVariant.copy(alpha = if (active) 0f else .65f), CircleShape)
                .clickable { choose(title) }.padding(horizontal=15.dp,vertical=9.dp),
                color=ink, fontSize=13.sp, fontWeight=androidx.compose.ui.text.font.FontWeight.Medium)
        }
    }
}

@Composable
fun ManageLabels(labels: List<String>, close: () -> Unit, save: (String?,String) -> Unit) {
    var old by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    val unique = name.trim().isNotEmpty() && (labels + listOf("All","Auto","Upcoming","Overdue","New")).none {
        it != old && it.equals(name.trim(),true)
    }
    AlertDialog(onDismissRequest=close,title={ Text(if (deleting) "Remove category?" else "Categories") },
        text={
            Column {
                if (deleting) Text("Entries in $old will stay in your library.")
                else {
                    Pills(listOf("New")+labels.dropLast(1), old ?: "New") {
                        old = it.takeUnless { v -> v=="New" }
                        name = old.orEmpty()
                    }
                    OutlinedTextField(name,{ name=it.take(28) },singleLine=true,label={Text("Category name")})
                    if (old!=null) TextButton({ deleting=true }) { Text("Remove category") }
                }
            }
        },confirmButton={ TextButton({ save(old,if (deleting) "" else name.trim()) },enabled=unique || deleting) {
            Text(if (deleting) "Remove" else if (old==null) "Create" else "Rename")
        } },dismissButton={ TextButton(close) { Text("Cancel") } })
}

@Composable
fun AlertAccess() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Alerts.enabled(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted=it
        if (it) (context.applicationContext as QuickNotes).notebook.entries.value
            .filter { e -> e.due>0 && !e.done }.forEach { e -> Alerts.sync(context,e) }
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        granted = Alerts.enabled(context)
        onPauseOrDispose {}
    }
    if (!granted) TextButton({
        if (android.os.Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        else context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.packageName))
    }) { Text("Enable notifications") }
    if (!Alerts.exact(context)) TextButton({
        val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())
        runCatching { context.startActivity(intent) }
    }) { Text("Allow precise timing · otherwise alerts may be late") }
}

@Composable
fun ReminderOptions(due:Long, repeat:Int, alarm:Boolean, update:(Long,Int,Boolean)->Unit) {
    val context = LocalContext.current
    val date = if (due==0L) ZonedDateTime.now().plusHours(1) else Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault())
    Column {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton({
                DatePickerDialog(context,{ _,y,m,d ->
                    TimePickerDialog(context,{ _,h,min ->
                        val value = LocalDateTime.of(y,m+1,d,h,min).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                        if (value > System.currentTimeMillis()) update(value,repeat,alarm)
                        else android.widget.Toast.makeText(context,"Choose a future time",android.widget.Toast.LENGTH_SHORT).show()
                    },date.hour,date.minute,false).show()
                },date.year,date.monthValue-1,date.dayOfMonth).show()
            }) { Text(if (due==0L) "+ Set reminder" else reminderLabel(due)) }
            if (due!=0L) TextButton({ update(0L,0,false) }) { Text("Remove") }
        }
        if (due!=0L) {
            val choices = mapOf("Once" to 0,"Daily" to 1,"Weekly" to 7)
            Pills(choices.keys.toList(),choices.entries.first { it.value==repeat }.key) { update(due,choices.getValue(it),alarm) }
            Pills(listOf("Notification","Alarm sound"), if (alarm) "Alarm sound" else "Notification") {
                update(due,repeat,it=="Alarm sound")
            }
            AlertAccess()
        }
    }
}
