package org.quicknotes.pocket

import android.content.Intent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NotebookTest {
    @Test fun writesPersistAndCompletedTasksSortLast() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val first = Notebook(app)
        first.save(Entry(kind = Kind.TASK, text = "buy tea", created = 200))
        first.save(Entry(text = "  first idea  ", created = 100))
        val task = first.entries.value.first()
        assertEquals("buy tea", task.text)
        first.save(task.copy(done = true))
        first.close()
        val reopened = Notebook(app)
        reopened.load()
        val (note, completed) = reopened.entries.value
        assertEquals("first idea", note.text)
        assertTrue(completed.done)
        reopened.save(completed.copy(text = "edited", kind = Kind.NOTE))
        assertFalse(reopened.entries.value.first().done)
        reopened.delete(note)
        assertEquals("edited", reopened.entries.value.single().text)
        reopened.close()
    }

    @Test fun upgradeKeepsOldNotesAndAttachmentsSurviveEdits() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        app.openOrCreateDatabase("quick-notes.db", 0, null).use { db ->
            db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY, kind TEXT, body TEXT, done INTEGER, created INTEGER)")
            db.execSQL("INSERT INTO entries VALUES (1,'NOTE','original',0,1)")
            db.version = 1
        }
        val book = Notebook(app)
        book.load()
        assertEquals("original", book.entries.value.single().text)
        val bytes = byteArrayOf(1,2,3)
        book.save(Entry(text = "caption"), bytes)
        val entry = book.entries.value.first()
        assertTrue(entry.hasImage)
        book.save(entry.copy(text = "changed"))
        assertArrayEquals(bytes, book.attachment(entry.id))
        book.delete(entry)
        assertNull(book.attachment(entry.id))
        assertFalse(book.entries.value.single().hasImage)
        book.close()
    }

    @Test fun migrateV2CollectOrderAndDelete() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        app.openOrCreateDatabase("quick-notes.db",0,null).use { db ->
            db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY,kind TEXT,body TEXT,done INTEGER,created INTEGER,image BLOB)")
            db.execSQL("INSERT INTO entries VALUES (7,'NOTE','Python',0,3,X'010203')")
            db.execSQL("INSERT INTO entries VALUES (8,'TASK','old',1,4,NULL)")
            db.version=2
        }
        val book=Notebook(app)
        book.load()
        assertTrue(book.entries.value.last().done)
        assertArrayEquals(byteArrayOf(1,2,3),book.attachment(7))
        book.append(7,"Loops",byteArrayOf(4,5))
        book.append(7,"Review lecture")
        val note=book.entries.value.first()
        assertEquals(3,note.parts.size)
        assertEquals("Study",note.category)
        book.activate(7,100)
        assertEquals(7L,book.active(101)?.id)
        assertNull(book.active(1800100))
        book.label(null,"Languages")
        book.save(note.copy(parts=note.parts.reversed(),manual=true,category="Languages"))
        book.label("Languages","Coding")
        assertEquals("Coding",book.entries.value.first().category)
        assertEquals("Review lecture",book.entries.value.first().parts.first().caption)
        book.label("Coding","")
        assertEquals(Categories.OTHER,book.entries.value.first().category)
        book.delete(note)
        assertNull(book.attachment(7))
        book.close()
    }

    @Test fun reminderDeliveryActionsAndRestore() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as QuickNotes
        val receiver=ReminderReceiver()
        val component=android.content.ComponentName(app,ReminderReceiver::class.java)
        assertFalse(app.packageManager.getReceiverInfo(component,0).exported)
        org.robolectric.Shadows.shadowOf(app as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val am=org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AlarmManager::class.java))
        val book=app.notebook
        val due=System.currentTimeMillis()-500
        val id=book.save(Entry(text="Call mom",kind=Kind.TASK,due=due))
        assertTrue(am.scheduledAlarms.isNotEmpty())
        Alerts.cancel(app,id)
        receiver.handle(app,Intent(Intent.ACTION_BOOT_COMPLETED))
        assertTrue(am.scheduledAlarms.isNotEmpty())
        fun event(action:String) = Intent(action,android.net.Uri.parse("quicknotes://task/$id")).putExtra("time",due)
        receiver.handle(app,event("fire"))
        val notifications=app.getSystemService(android.app.NotificationManager::class.java)
        assertEquals(2, notifications.activeNotifications.single().notification.actions.size)
        assertTrue(book.entries.value.single().fired)
        receiver.handle(app,event("snooze"))
        assertTrue(book.entries.value.single().snooze>due)
        receiver.handle(app,event("complete"))
        assertTrue(book.entries.value.single().done)
        assertTrue(am.scheduledAlarms.isEmpty())
        val daily=Entry(kind=Kind.TASK,text="repeat",due=due,repeatDays=1,fired=true)
        assertTrue(daily.nextAlert()>due)
        assertFalse(daily.toggle().done)
    }

    @Test fun voiceFolderIsAtomicAndExpires() = runBlocking {
        val book=Notebook(RuntimeEnvironment.getApplication())
        assertTrue(runCatching { book.saveScreenshot(null,"Trips",byteArrayOf()) }.isFailure)
        book.load()
        assertTrue(book.folders.value.isEmpty())
        book.saveScreenshot(null,"Trips",byteArrayOf(1))
        assertEquals("Trips",book.saveScreenshot(null,"trips",byteArrayOf(2)))
        val album=book.folders.value.single()
        assertEquals(2,album.pictures.size)
        assertEquals(album,book.recentFolder())
        book.selectFolder(album.id,1000L)
        assertEquals(null,book.recentFolder(1801000L))
        book.close()
    }

    @Test fun backupRoundTripAndAtomicRollback() = runBlocking {
        val context=RuntimeEnvironment.getApplication()
        val book=Notebook(context)
        val original=ByteArray(2100000).also { java.util.Random(9).nextBytes(it) }
        val album=book.createAlbum("Invoices")
        book.addPhoto(album,original)
        book.label(null,"Design")
        val note=book.save(Entry(text=" Layout ",formatting="ABBCDEFA",manual=true,category="Design"),byteArrayOf(1,2,3))
        book.append(note,"second",byteArrayOf(4,5))
        val due=System.currentTimeMillis()+3600000
        book.save(Entry(kind=Kind.TASK,text="Review",due=due,repeatDays=7,alarm=true))
        val out=java.io.ByteArrayOutputStream()
        book.exportBackup(out)
        val bytes=out.toByteArray()
        book.entries.value.forEach { book.delete(it) }
        book.removePhoto(book.folders.value.single().pictures.single())
        book.removeAlbum(album)
        book.label("Design","")
        book.save(Entry(text="Keep local"))
        val broken=bytes.copyOf(bytes.size-6)
        assertTrue(runCatching { book.importBackup(broken.inputStream()) }.isFailure)
        book.load()
        assertEquals("Keep local",book.entries.value.single().text)
        assertTrue(book.folders.value.isEmpty())
        assertEquals(2,book.importBackup(bytes.inputStream()).size)
        assertEquals(0,book.importBackup(bytes.inputStream()).size)
        val restored=book.entries.value.single { it.text=="Layout" }
        assertEquals("Design",restored.category)
        assertEquals("BBCDEF",restored.formatting)
        assertEquals("second",restored.parts.last().caption)
        assertArrayEquals(byteArrayOf(4,5),book.attachment(restored.id,restored.parts.last().id))
        assertArrayEquals(original,book.picture(book.folders.value.single().pictures.single()))
        val task=book.entries.value.single { it.kind==Kind.TASK }
        assertTrue(task.due==due && task.repeatDays==7 && task.alarm)
        assertEquals(3,book.entries.value.size)
        book.append(restored.id,"new screenshot",byteArrayOf(9))
        val newer=java.io.ByteArrayOutputStream().also { book.exportBackup(it) }.toByteArray()
        book.delete(restored)
        book.importBackup(bytes.inputStream())
        repeat(2) { book.importBackup(newer.inputStream()) }
        assertEquals(3,book.entries.value.single { it.text=="Layout" }.parts.size)
        book.close()
    }

    @Test fun readsLegacyPlainTextBackup() = runBlocking {
        val output=java.io.ByteArrayOutputStream()
        java.io.DataOutputStream(java.util.zip.GZIPOutputStream(output)).use { out ->
            out.writeUTF("QuickNotes/1")
            out.writeBoolean(false)
            out.writeBoolean(true)
            for(text in listOf("NOTE","Existing note","")) {
                out.writeInt(text.length)
                out.writeBytes(text)
            }
            repeat(8) { out.writeLong(0) }
            repeat(3) { out.writeBoolean(false) }
            out.writeUTF("QuickNotes/1")
        }
        val book=Notebook(RuntimeEnvironment.getApplication())
        book.importBackup(output.toByteArray().inputStream())
        assertEquals("Existing note",book.entries.value.single().text)
        assertEquals("",book.entries.value.single().formatting)
        book.close()
    }

    @Test fun systemShortcutIsRegisteredAndNoNetworkPermission() {
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        val shortcut = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_ACCESSIBILITY_SHORTCUT_TARGET)
            .setPackage(app.packageName)
        val info = pm.queryIntentActivities(shortcut, android.content.pm.PackageManager.GET_META_DATA).single().activityInfo
        assertTrue(info.targetActivity.endsWith(".CaptureActivity"))
        assertTrue(info.metaData.containsKey("android.accessibilityshortcut.target"))
        assertEquals("android.permission.MANAGE_ACCESSIBILITY", info.permission)
        assertEquals(android.content.pm.PackageManager.PERMISSION_DENIED,
            pm.checkPermission(android.Manifest.permission.INTERNET, app.packageName))
    }
}
