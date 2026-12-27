package org.quicknotes.pocket

import android.app.ActivityManager
import android.os.Debug
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

internal data class RamReading(val app: Long?, val available: Long?, val free: Long?, val total: Long?) {
    // PSS and system statistics are sampled separately. Avoid negative
    // residuals or fabricated values when either sample is unavailable.
    val otherBytes: Long? get() {
        if (total == null || total <= 0 || available == null || available !in 0..total ||
            app == null || app !in 0..(total - available)) return null
        return total - available - app
    }
    val appFraction: Float get() = if (otherBytes != null) app!!.toFloat() / total!! else 0f
    val usedFraction: Float? get() = if (total != null && total > 0 && available != null)
        (1f - available.toFloat() / total).coerceIn(0f,1f) else null
}

internal fun freeRamBytes(line: String?): Long? = line?.takeIf { it.startsWith("MemFree:") }
    ?.substringAfter(':')?.trim()?.removeSuffix("kB")?.trim()?.toLongOrNull()
    ?.takeIf { it >= 0 }?.times(1024L)

private fun readRam(manager: ActivityManager): RamReading {
    // Process PSS includes native allocations and apportions shared memory.
    val app = runCatching { Debug.getPss().takeIf { it > 0 }?.times(1024L) }.getOrNull()
    val info = runCatching { ActivityManager.MemoryInfo().also(manager::getMemoryInfo) }
        .getOrNull()?.takeIf { it.totalMem > 0 }
    // Android 16 exposes reclaimable + free through availMem. Some devices
    // also expose the strictly unused number through the kernel.
    val free = try {
        File("/proc/meminfo").useLines { lines -> freeRamBytes(lines.firstOrNull { it.startsWith("MemFree:") }) }
    } catch (_: IOException) { null } catch (_: SecurityException) { null }
    return RamReading(app,info?.availMem,free,info?.totalMem)
}

internal fun ramSize(bytes: Long?): String = when {
    bytes == null -> "—"
    bytes >= 1_000_000_000L -> String.format(Locale.getDefault(),"%.2f GB",bytes / 1e9)
    else -> "${(bytes / 1e6).roundToInt()} MB"
}

@Composable
internal fun RamCard() {
    val manager = LocalContext.current.getSystemService(ActivityManager::class.java)
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<RamReading?>(null) }
    LifecycleResumeEffect(manager) {
        val job = scope.launch {
            while (isActive) {
                reading = withContext(Dispatchers.IO) { readRam(manager) }
                delay(3000)
            }
        }
        onPauseOrDispose { job.cancel() }
    }
    RamPanel(reading)
}

@Composable
internal fun RamPanel(reading: RamReading?) {
    val colors = MaterialTheme.colorScheme
    val used = reading?.usedFraction
    val fill by animateFloatAsState(used ?: 0f, label = "Phone RAM")
    val appFill by animateFloatAsState(reading?.appFraction ?: 0f, label = "Sayit RAM")
    val otherColor = colors.onSurface.copy(alpha = .48f)
    val availableColor = colors.onSurface.copy(alpha = .16f)
    Column(Modifier.fillMaxWidth().background(colors.surface, RoundedCornerShape(22.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("RAM", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Text(when {
                reading == null -> "Checking…"
                used == null -> "Phone usage unavailable"
                else -> "${(used * 100).roundToInt()}% used on phone"
            }, color = colors.onSurfaceVariant, fontSize = 13.sp)
        }
        Box(Modifier.fillMaxWidth().height(9.dp).clip(CircleShape).background(availableColor)) {
            val usedWidth = fill.coerceIn(0f,1f)
            Box(Modifier.fillMaxHeight().fillMaxWidth(usedWidth).background(otherColor))
            Box(Modifier.fillMaxHeight().fillMaxWidth(appFill.coerceIn(0f,usedWidth)).background(colors.primary))
        }
        RamValue("Sayit usage", reading?.app, colors.primary)
        RamValue("Other apps & Android", reading?.otherBytes, otherColor)
        RamValue("Available on phone", reading?.available, availableColor)
        val details = listOfNotNull(
            reading?.total?.let { ramSize(it) + " total" },
            reading?.free?.let { ramSize(it) + " unused" }
        )
        Text(details.joinToString("  ·  ").ifEmpty { "RAM readings are estimates" },
            fontSize=13.sp,color=colors.onSurfaceVariant)
    }
}

@Composable
private fun RamValue(label: String, bytes: Long?, color: Color) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, Modifier.weight(1f), fontSize=15.sp)
        Text(ramSize(bytes), fontSize=16.sp, fontWeight=FontWeight.SemiBold)
    }
}
