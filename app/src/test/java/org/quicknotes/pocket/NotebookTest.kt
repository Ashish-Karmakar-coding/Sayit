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
