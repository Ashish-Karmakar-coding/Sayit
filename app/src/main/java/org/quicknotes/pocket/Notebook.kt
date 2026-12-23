package org.quicknotes.pocket

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

open class QuickNotes : Application() {
    val notebook by lazy { Notebook(this) }
    open val speech: SpeechInput by lazy { OfflineSpeech(this) }
    open suspend fun screenshot(activity: CaptureActivity): ByteArray =
        VolumeButtonService.current?.captureScreen(activity)
            ?: throw ScreenFailure("Service disconnected", "Turn on Quick Notes volume buttons in Accessibility.")
    val preferences by lazy { getSharedPreferences("preferences", MODE_PRIVATE) }
}

data class Entry(
    val id: Long = 0,
    val kind: Kind = Kind.NOTE,
    val text: String = "",
    val done: Boolean = false,
    val created: Long = System.currentTimeMillis(),
    val hasImage: Boolean = false
)

class Notebook(context: Context) : SQLiteOpenHelper(context, "quick-notes.db", null, 2) {
    private val mutex = Mutex()
    private val list = MutableStateFlow<List<Entry>>(emptyList())
    val entries = list.asStateFlow()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE entries (
            id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL,
            body TEXT NOT NULL, done INTEGER NOT NULL, created INTEGER NOT NULL, image BLOB
        )""")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE entries ADD COLUMN image BLOB")
    }

    suspend fun attachment(id: Long): ByteArray? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT image FROM entries WHERE id=?", arrayOf(id.toString())).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getBlob(0) else null
        }
    }

    private fun refresh() {
        list.value = readableDatabase.rawQuery(
            "SELECT id, kind, body, done, created, image IS NOT NULL FROM entries ORDER BY done, created DESC, id DESC", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Entry(c.getLong(0), Kind.valueOf(c.getString(1)), c.getString(2), c.getInt(3) == 1, c.getLong(4), c.getInt(5) != 0)
                )
            }
        }
    }

    private suspend fun change(block: () -> Unit) = withContext(Dispatchers.IO) {
        mutex.withLock {
            block()
            refresh()
        }
    }

    suspend fun load() = change {}
    suspend fun save(entry: Entry, image: ByteArray? = null) = change {
        require(entry.text.isNotBlank())
        val values = ContentValues().apply {
            put("kind", entry.kind.name)
            put("body", entry.text.trim())
            put("done", entry.kind == Kind.TASK && entry.done)
            put("created", entry.created)
            if (image != null) put("image", image)
        }
        if (entry.id == 0L) writableDatabase.insertOrThrow("entries", null, values)
        else check(writableDatabase.update("entries", values, "id=?", arrayOf(entry.id.toString())) == 1)
    }

    suspend fun delete(entry: Entry) = change {
        writableDatabase.delete("entries", "id=?", arrayOf(entry.id.toString()))
    }
}
