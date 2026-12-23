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
