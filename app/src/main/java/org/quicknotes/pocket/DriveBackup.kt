package org.quicknotes.pocket

import android.app.Application
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Keep transfers alive across rotations. No Google token or document URI is persisted.
class BackupTransfer(application:Application):AndroidViewModel(application) {
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set

    fun transfer(uri: Uri, restore: Boolean) {
        if (busy || uri.scheme!="content") return
        busy=true
        status=if (restore) "Reading backup…" else "Preparing backup…"
        viewModelScope.launch {
            val app=getApplication<QuickNotes>()
            val resolver=app.contentResolver
            try {
                status=withContext(Dispatchers.IO) {
                    // Keep the database unlocked while a cloud provider streams the file.
                    val temp=File.createTempFile("notebook-", ".tmp", app.cacheDir)
                    try {
                        if (restore) {
                            checkNotNull(resolver.openInputStream(uri)).use { input ->
                                temp.outputStream().use { out ->
                                    val buffer=ByteArray(65536)
                                    var remaining=temp.usableSpace-32L*1024*1024
                                    while(true) {
                                        ensureActive()
                                        val count=input.read(buffer)
                                        if(count<0) break
                                        remaining-=count
                                        require(remaining>=0)
                                        out.write(buffer,0,count)
                                    }
                                }
                            }
                            val count=temp.inputStream().use { app.notebook.importBackup(it) }.size
                            "Restored folders and pictures. Added $count new notes and to-dos."
                        } else {
                            temp.outputStream().use { app.notebook.exportBackup(it) }
                            checkNotNull(resolver.openOutputStream(uri,"w")).use { out ->
                                temp.inputStream().use { input -> input.copyTo(out) }
                            }
                            "Backup written. If you chose Drive, check its upload status in Drive."
                        }
                    } finally { temp.delete() }
                }
            } catch (e:CancellationException) { throw e }
            catch (_:Exception) {
                status=if(restore) "Couldn’t restore. Choose a valid Quick Notes backup and check free space."
                    else "Backup incomplete. Check storage and Drive access, then try again."
            } finally { busy=false }
        }
    }
}

@Composable
fun DriveBackup(close:()->Unit) {
    val host=LocalActivity.current as? MainActivity ?: return
    val transfer=remember(host) { ViewModelProvider(host)[BackupTransfer::class.java] }
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let { document -> transfer.transfer(document,false) }
    }
    val open=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { pending=it }
    AlertDialog(onDismissRequest=close,title={Text("Backup & restore")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("Save your notes, to-dos, reminders, categories and pictures in one file.")
            Text("Choose Drive in the file picker, then select your Google account and a private folder. You can also save on this phone.",
                color=MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Backups are manual. The file is not password protected and may include photo location data.",
                style=MaterialTheme.typography.bodySmall)
            if(transfer.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(transfer.status.isNotBlank()) Text(transfer.status,style=MaterialTheme.typography.bodyMedium)
            Button({
                val stamp=LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))
                create.launch("Quick-Notes-$stamp.qnotes")
            },Modifier.fillMaxWidth().pressSpring(),enabled=!transfer.busy) { Text("Back up to Drive or Files") }
            FilledTonalButton({ open.launch(arrayOf("*/*")) },Modifier.fillMaxWidth().pressSpring(),enabled=!transfer.busy) {
                Text("Restore from file")
            }
        }
    },confirmButton={TextButton(close) { Text("Close") }})
    pending?.let { uri ->
        AlertDialog(onDismissRequest={pending=null},title={Text("Merge this backup?")},text={
            Text("Use only a file you trust. Existing notes stay on this phone. New entries and pictures will be added, and restored reminders may send alerts.")
        },confirmButton={TextButton({pending=null;transfer.transfer(uri,true)}) { Text("Restore") }},
            dismissButton={TextButton({pending=null}) { Text("Cancel") }})
    }
}
