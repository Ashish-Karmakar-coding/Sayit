package org.quicknotes.pocket

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

open class QuickNotes : Application() {
    internal val planner by lazy { LocalPlanner(this) }
    internal open val agent: CommandPlanner get() = planner
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) planner.unload()
    }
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
    val hasImage: Boolean = false,
    val category: String = "",
    val manual: Boolean = false,
    val due: Long = 0,
    val repeatDays: Int = 0,
    val alarm: Boolean = false,
    val fired: Boolean = false,
    val snooze: Long = 0,
    val parts: List<Part> = emptyList(),
    val formatting: String = ""
) : java.io.Serializable

data class Part(val id: Long, val caption: String, val image: Boolean) : java.io.Serializable

class Notebook(private val context: Context) : SQLiteOpenHelper(context, "quick-notes.db", null, 5) {
    private val mutex = Mutex()
    private val list = MutableStateFlow<List<Entry>>(emptyList())
    val entries = list.asStateFlow()

    val folders = MutableStateFlow<List<Album>>(emptyList())
    val categories = MutableStateFlow<List<String>>(emptyList())
    private val prefs = context.getSharedPreferences("collection", Context.MODE_PRIVATE)
    fun selectFolder(id:Long, now:Long=System.currentTimeMillis()) {
        prefs.edit { putLong("folder",id); putLong("folderTime",now) }
    }
    fun recentFolder(now:Long=System.currentTimeMillis()):Album? {
        if(now-prefs.getLong("folderTime",0) !in 0L until 1800000L) return null
        return folders.value.find { it.id==prefs.getLong("folder",0) }
    }
    fun activate(id: Long, now: Long = System.currentTimeMillis()) {
        prefs.edit { putLong("active", id); putLong("time", now) }
    }
    fun active(now: Long = System.currentTimeMillis()): Entry? {
        if (now - prefs.getLong("time", 0) !in 0L until 1800000L) return null
        return entries.value.find { it.kind == Kind.NOTE && it.id == prefs.getLong("active", 0) }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE entries (
            id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL,
            body TEXT NOT NULL, done INTEGER NOT NULL, created INTEGER NOT NULL, image BLOB
        )""")
        onUpgrade(db, 2, 5)
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) db.execSQL("ALTER TABLE entries ADD COLUMN image BLOB")
        if (old < 3) {
            db.execSQL("ALTER TABLE entries ADD COLUMN category TEXT NOT NULL DEFAULT ''")
            for (name in listOf("manual","due","period","alarm","fired","snooze"))
                db.execSQL("ALTER TABLE entries ADD COLUMN $name INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE labels (name TEXT PRIMARY KEY COLLATE NOCASE, model TEXT)")
            Categories.defaults.forEach { db.execSQL("INSERT INTO labels VALUES (?,?)", arrayOf(it,it)) }
            db.execSQL("CREATE TABLE parts (id INTEGER PRIMARY KEY AUTOINCREMENT, owner INTEGER NOT NULL, caption TEXT NOT NULL, image BLOB, pos INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX parts_owner ON parts(owner,pos)")
            db.execSQL("INSERT INTO parts(owner,caption,image,pos) SELECT id,'',image,0 FROM entries WHERE image IS NOT NULL")
            db.execSQL("UPDATE entries SET image=NULL WHERE image IS NOT NULL")
        }
        if (old < 4) {
            db.execSQL("CREATE TABLE albums (id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT UNIQUE COLLATE NOCASE NOT NULL)")
            db.execSQL("CREATE TABLE pictures (id INTEGER PRIMARY KEY AUTOINCREMENT,album INTEGER NOT NULL,created INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX pictures_album ON pictures(album)")
            db.execSQL("CREATE TABLE chunks (picture INTEGER NOT NULL,pos INTEGER NOT NULL,data BLOB NOT NULL,PRIMARY KEY(picture,pos))")
        }
        if (old < 5) db.execSQL("ALTER TABLE entries ADD COLUMN formatting TEXT NOT NULL DEFAULT ''")
    }

    suspend fun attachment(id: Long, part: Long? = null): ByteArray? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery("SELECT image FROM parts WHERE owner=? AND image IS NOT NULL AND ( ?='0' OR id=?) ORDER BY pos LIMIT 1", arrayOf(id.toString(), (part ?: 0).toString(), (part ?: 0).toString())).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getBlob(0) else null
        }
    }

    private fun refresh() {
        val db = readableDatabase
        val photos = mutableMapOf<Long,MutableList<Long>>()
        db.rawQuery("SELECT album,id FROM pictures ORDER BY id DESC",null).use { c ->
            while (c.moveToNext()) photos.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getLong(1))
        }
        folders.value = db.rawQuery("SELECT id,name FROM albums ORDER BY name",null).use { c ->
            buildList {
                while (c.moveToNext()) add(Album(c.getLong(0),c.getString(1),photos[c.getLong(0)].orEmpty()))
            }
        }
        val labels = linkedMapOf<String,String>()
        db.rawQuery("SELECT name, model FROM labels ORDER BY name", null).use { c ->
            while (c.moveToNext()) labels[c.getString(1) ?: "#"+c.getString(0)] = c.getString(0)
        }
        categories.value = labels.values.toList() + Categories.OTHER
        val parts = mutableMapOf<Long, MutableList<Part>>()
        db.rawQuery("SELECT owner,id,caption,image IS NOT NULL FROM parts ORDER BY owner,pos,id", null).use { c ->
            while (c.moveToNext()) parts.getOrPut(c.getLong(0)) { mutableListOf() }
                .add(Part(c.getLong(1), c.getString(2), c.getInt(3) != 0))
        }
        list.value = db.rawQuery("SELECT id,kind,body,done,created,category,manual,due,period,alarm,fired,snooze,formatting FROM entries ORDER BY done,created DESC,id DESC",null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val children = parts[c.getLong(0)].orEmpty()
                    val category = c.getString(5).ifEmpty {
                        labels[Categories.predict(c.getString(2) + " " + children.joinToString(" ") { it.caption })] ?: Categories.OTHER
                    }
                    add(Entry(c.getLong(0), Kind.valueOf(c.getString(1)), c.getString(2), c.getInt(3)==1,
                        c.getLong(4), children.any { it.image }, category, c.getInt(6)==1, c.getLong(7),
                        c.getInt(8), c.getInt(9)==1, c.getInt(10)==1, c.getLong(11), children, c.getString(12)))
                }
            }
        }
    }

    private suspend fun <T> change(block: () -> T): T = withContext(Dispatchers.IO) {
        mutex.withLock {
            val result = writableDatabase.transaction { block() }
            refresh()
            result
        }
    }
    suspend fun createAlbum(name: String): Long = change {
        require(name.isNotBlank() && name.length <= 64)
        writableDatabase.insertOrThrow("albums",null,ContentValues().apply { put("name",name.trim()) })
    }

    internal suspend fun renameAlbum(old: Album, name: String) = change {
        require(name.isNotBlank() && name.length <= 64)
        check(writableDatabase.update("albums",ContentValues().apply { put("name",name) },
            "id=? AND name=?",arrayOf(old.id.toString(),old.name)) == 1)
    }

    suspend fun removeAlbum(id: Long) = change {
        check(writableDatabase.delete("albums","id=? AND NOT EXISTS(SELECT 1 FROM pictures WHERE album=albums.id)",
            arrayOf(id.toString()))==1)
    }

    suspend fun addPhoto(album: Long, data: ByteArray) = change {
        savePicture(album,data)
    }

    // Called only after successful capture. Never recreate a deleted target by ID.
    internal suspend fun saveScreenshot(target:Album?, createName:String?, data:ByteArray):String {
        val result=change {
            val folder=target ?: run {
                val name=requireNotNull(createName)
                require(name.isNotBlank() && name.length<=64)
                folders.value.find { it.name.equals(name,true) } ?: Album(
                    writableDatabase.insertOrThrow("albums",null,ContentValues().apply { put("name",name) }),
                    name,emptyList())
            }
            savePicture(folder.id,data)
            folder
        }
        selectFolder(result.id)
        return result.name
    }

    private fun savePicture(album:Long,data:ByteArray):Long {
        require(data.size in 1..PHOTO_LIMIT)
        val db = writableDatabase
        require(android.database.DatabaseUtils.longForQuery(db,"SELECT COUNT(*) FROM albums WHERE id=?",arrayOf(album.toString()))==1L)
        return db.insertPicture(album,System.currentTimeMillis(),data)
    }

    suspend fun removePhoto(id: Long) = change {
        writableDatabase.delete("chunks","picture=?",arrayOf(id.toString()))
        writableDatabase.delete("pictures","id=?",arrayOf(id.toString()))
    }

    suspend fun picture(id: Long) = withContext(Dispatchers.IO) { readableDatabase.photoBytes(id) }

    suspend fun exportBackup(output: java.io.OutputStream) = withContext(Dispatchers.IO) {
        mutex.withLock { Backup.write(readableDatabase,output) }
    }

    suspend fun importBackup(input: java.io.InputStream) = change {
        Backup.read(writableDatabase,input)
    }.also { ids ->
        entries.value.filter { it.id in ids && it.due>0 && !it.done }.forEach { Alerts.sync(context,it) }
    }

    suspend fun load() = change {}
    suspend fun label(old: String?, name: String) = change {
        require(old != Categories.OTHER && !name.equals(Categories.OTHER,true))
        if (old == null) writableDatabase.execSQL("INSERT INTO labels(name) VALUES(?)", arrayOf(name))
        else {
            if (name.isEmpty()) writableDatabase.execSQL("DELETE FROM labels WHERE name=?",arrayOf(old))
            else writableDatabase.execSQL("UPDATE labels SET name=? WHERE name=?", arrayOf(name,old))
            writableDatabase.execSQL("UPDATE entries SET category=? WHERE category=?",arrayOf(name.ifEmpty { Categories.OTHER },old))
        }
    }

    suspend fun save(entry: Entry, image: ByteArray? = null, caption: String = "", expected: Entry? = null): Long = change {
        if (expected != null) check(expected.id == entry.id && expected in entries.value)
        require(entry.text.isNotBlank())
        val task = entry.kind == Kind.TASK
        val values = ContentValues().apply {
            put("kind", entry.kind.name)
            put("body", entry.text.trim())
            val marks = entry.formatting
            require(validFormatting(entry.text,marks))
            put("formatting", if (task || marks.isEmpty()) "" else marks.substring(
                entry.text.indexOfFirst { !it.isWhitespace() },entry.text.indexOfLast { !it.isWhitespace() }+1).trimPlain())
            put("done", task && entry.done)
            put("created", entry.created)
            put("manual",entry.manual)
            put("category",if (entry.manual) entry.category else "")
            put("due",if (task) entry.due else 0L)
            put("period",if (task) entry.repeatDays else 0)
            put("alarm",task && entry.alarm)
            put("fired",task && entry.fired && !entry.done)
            put("snooze",if (task && !entry.done) entry.snooze else 0L)
        }
        val db = writableDatabase
        val id = if (entry.id == 0L) db.insertOrThrow("entries",null,values) else {
            check(db.update("entries",values,"id=?",arrayOf(entry.id.toString()))==1)
            entry.parts.forEachIndexed { i,p ->
                db.execSQL("UPDATE parts SET pos=?,caption=? WHERE id=? AND owner=?",arrayOf<Any>(i,p.caption,p.id,entry.id))
            }
            entry.id
        }
        if (image != null) insertPart(id,caption,image)
        id
    }.also { id ->
        val saved = entries.value.firstOrNull { it.id == id }
        if (saved != null && (saved.kind==Kind.TASK || entry.due>0)) Alerts.sync(context,saved)
    }

    private fun insertPart(id: Long, caption: String, image: ByteArray?) {
        writableDatabase.execSQL("INSERT INTO parts(owner,caption,image,pos) VALUES(?,?,?,(SELECT COALESCE(MAX(pos),-1)+1 FROM parts WHERE owner=?))",
            arrayOf<Any?>(id,caption,image,id))
    }

    suspend fun append(id: Long, caption: String, image: ByteArray? = null) = change {
        require(entries.value.any { it.id == id && it.kind == Kind.NOTE })
        require(image != null || caption.isNotBlank())
        insertPart(id,caption,image)
        activate(id)
    }

    suspend fun delete(entry: Entry) {
        change {
            writableDatabase.delete("parts","owner=?",arrayOf(entry.id.toString()))
            writableDatabase.delete("entries","id=?",arrayOf(entry.id.toString()))
        }
        Alerts.cancel(context,entry.id)
    }
}
