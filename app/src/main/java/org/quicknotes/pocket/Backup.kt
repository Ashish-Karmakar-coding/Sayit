package org.quicknotes.pocket

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class Album(val id:Long, val name:String, val pictures:List<Long>)

internal const val PHOTO_LIMIT = 32 * 1024 * 1024

// Keep the original file intact while keeping each row below the Android cursor limit.
internal fun SQLiteDatabase.insertPicture(album:Long, created:Long, data:ByteArray):Long {
    val id=insertOrThrow("pictures",null,ContentValues().apply {
        put("album",album)
        put("created",created)
    })
    val block=512*1024
    for (offset in data.indices step block) {
        insertOrThrow("chunks",null,ContentValues().apply {
            put("picture",id)
            put("pos",offset)
            put("data",data.copyOfRange(offset,minOf(data.size,offset+block)))
        })
    }
    return id
}

internal fun SQLiteDatabase.photoBytes(id:Long):ByteArray {
    val out=ByteArrayOutputStream()
    rawQuery("SELECT data FROM chunks WHERE picture=? ORDER BY pos",arrayOf(id.toString())).use { c ->
        while(c.moveToNext()) out.write(c.getBlob(0))
    }
    return out.toByteArray()
}

/** Portable logical snapshot. No raw SQL, file paths or account credentials in the file. */
internal object Backup {
    private const val MAGIC="QuickNotes/2"
    private const val LEGACY="QuickNotes/1"
    private const val TEXT_LIMIT=1024*1024
    private fun DataOutputStream.bytes(value:ByteArray) {
        writeInt(value.size)
        write(value)
    }
    private fun DataOutputStream.text(value:String) = bytes(value.toByteArray().also { require(it.size<=TEXT_LIMIT) })
    private fun DataInputStream.bytes(limit:Int):ByteArray {
        val length=readInt()
        require(length in 0..limit)
        return ByteArray(length).also { readFully(it) }
    }
    private fun DataInputStream.text()=bytes(TEXT_LIMIT).toString(Charsets.UTF_8)

    fun write(db:SQLiteDatabase,output:OutputStream) {
        DataOutputStream(BufferedOutputStream(GZIPOutputStream(output))).use { out ->
            out.writeUTF(MAGIC)
            db.rawQuery("SELECT name,model FROM labels",null).use { c ->
                while(c.moveToNext()) {
                    out.writeBoolean(true)
                    out.text(c.getString(0))
                    out.text(c.getString(1).orEmpty())
                }
            }
            out.writeBoolean(false)
            db.rawQuery("SELECT id,kind,body,category,done,created,manual,due,period,alarm,fired,snooze,formatting FROM entries ORDER BY id",null).use { c ->
                while(c.moveToNext()) {
                    out.writeBoolean(true)
                    for(i in 1..3) out.text(c.getString(i))
                    for(i in 4..11) out.writeLong(c.getLong(i))
                    out.text(c.getString(12))
                    db.rawQuery("SELECT caption,image FROM parts WHERE owner=? ORDER BY pos,id",arrayOf(c.getString(0))).use { p ->
                        while(p.moveToNext()) {
                            out.writeBoolean(true)
                            out.text(p.getString(0))
                            out.bytes(if(p.isNull(1)) byteArrayOf() else p.getBlob(1))
                        }
                    }
                    out.writeBoolean(false)
                }
            }
            out.writeBoolean(false)
            db.rawQuery("SELECT id,name FROM albums ORDER BY id",null).use { a ->
                while(a.moveToNext()) {
                    out.writeBoolean(true)
                    out.text(a.getString(1))
                    db.rawQuery("SELECT id,created FROM pictures WHERE album=? ORDER BY id",arrayOf(a.getString(0))).use { p ->
                        while(p.moveToNext()) {
                            out.writeBoolean(true)
                            out.writeLong(p.getLong(1))
                            out.bytes(db.photoBytes(p.getLong(0)))
                        }
                    }
                    out.writeBoolean(false)
                }
            }
            out.writeBoolean(false)
            out.writeUTF(MAGIC)
        }
    }

    // Runs inside Notebook.change so a bad record or gzip CRC rolls back the whole import.
    fun read(db:SQLiteDatabase,input:InputStream):Set<Long> {
        val inserted=mutableSetOf<Long>()
        DataInputStream(BufferedInputStream(GZIPInputStream(input))).use { data ->
            val version=data.readUTF()
            require(version==MAGIC || version==LEGACY)
            val empty = android.database.DatabaseUtils.longForQuery(db,
                "SELECT (SELECT count(*) FROM entries)+(SELECT count(*) FROM albums)",null)==0L
            val labels=mutableListOf<Pair<String,String>>()
            while(data.readBoolean()) {
                require(labels.size<10000)
                val name=data.text()
                val model=data.text()
                require(name.isNotBlank() && name.length<=64 && (model.isEmpty() || model in Categories.defaults))
                labels.add(name to model)
            }
            val pristine=empty && android.database.DatabaseUtils.longForQuery(db,
                "SELECT count(*) FROM labels WHERE model IS NULL OR name<>model",null)==0L
            if(pristine) db.delete("labels",null,null)
            for((name,model) in labels) db.execSQL(
                "INSERT OR IGNORE INTO labels(name,model) VALUES(?,CASE WHEN EXISTS(SELECT 1 FROM labels WHERE model=?) THEN NULL ELSE NULLIF(?,'') END)",
                arrayOf(name,model,model))
            while(data.readBoolean()) {
                val kind=Kind.valueOf(data.text())
                val body=data.text()
                val category=data.text()
                require(body.isNotBlank())
                val values=ContentValues().apply {
                    put("kind",kind.name)
                    put("body",body)
                    put("category",category)
                    for(key in listOf("done","created","manual","due","period","alarm","fired","snooze")) {
                        val value=data.readLong()
                        require(when(key) {
                            "period" -> value==0L || value==1L || value==7L
                            "created","due","snooze" -> value in 0L..253402300799999L
                            else -> value in 0L..1L
                        })
                        put(key,value)
                    }
                }
                val formatting=if(version==MAGIC) data.text() else ""
                require(validFormatting(body,formatting) && (kind==Kind.NOTE || formatting.isEmpty()))
                values.put("formatting",formatting)
                val existing=db.rawQuery("SELECT id FROM entries WHERE kind=? AND created=? AND body=? LIMIT 1",
                    arrayOf(kind.name,values.getAsString("created"),body)).use { if(it.moveToFirst()) it.getLong(0) else null }
                val id=existing ?: db.insertOrThrow("entries",null,values).also { inserted.add(it) }
                if(existing!=null && formatting.isNotEmpty()) db.execSQL(
                    "UPDATE entries SET formatting=? WHERE id=? AND formatting=''",arrayOf<Any>(formatting,id))
                // Match each existing attachment once. A newer backup can extend a collection.
                val unmatched=mutableSetOf<Long>()
                var pos=0
                if(existing!=null) db.rawQuery("SELECT id,pos FROM parts WHERE owner=?",arrayOf(id.toString())).use { c ->
                    while(c.moveToNext()) {
                        unmatched.add(c.getLong(0))
                        pos=maxOf(pos,c.getInt(1)+1)
                    }
                }
                while(data.readBoolean()) {
                    val caption=data.text()
                    val image=data.bytes(950000)
                    val match=unmatched.firstOrNull { part ->
                        db.rawQuery("SELECT caption,image FROM parts WHERE id=?",arrayOf(part.toString())).use { p ->
                            p.moveToFirst() && p.getString(0)==caption &&
                                (if(p.isNull(1)) image.isEmpty() else image.contentEquals(p.getBlob(1)))
                        }
                    }
                    if(match!=null) { unmatched.remove(match); continue }
                    db.insertOrThrow("parts",null,ContentValues().apply {
                        put("owner",id)
                        put("caption",caption)
                        put("pos",pos++)
                        if(image.isNotEmpty()) put("image",image)
                    })
                }
            }
            while(data.readBoolean()) {
                val name=data.text()
                require(name.isNotBlank() && name.length<=64)
                db.execSQL("INSERT OR IGNORE INTO albums(name) VALUES(?)",arrayOf(name))
                val album=android.database.DatabaseUtils.longForQuery(db,"SELECT id FROM albums WHERE name=?",arrayOf(name))
                while(data.readBoolean()) {
                    val created=data.readLong()
                    val image=data.bytes(PHOTO_LIMIT)
                    require(image.isNotEmpty())
                    val exists=db.rawQuery("SELECT id FROM pictures WHERE album=? AND created=?",
                        arrayOf(album.toString(),created.toString())).use { c ->
                        var found=false
                        while(c.moveToNext() && !found) found=db.photoBytes(c.getLong(0)).contentEquals(image)
                        found
                    }
                    if(!exists) db.insertPicture(album,created,image)
                }
            }
            require(data.readUTF()==version && data.read()==-1)
        }
        return inserted
    }
}
