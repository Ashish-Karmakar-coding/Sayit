package org.quicknotes.pocket

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

@Composable
private fun FolderIcon(modifier:Modifier) {
    val tint=MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val r=CornerRadius(size.width*.08f)
        drawRoundRect(tint,Offset(0f,size.height*.16f),Size(size.width*.47f,size.height*.48f),r)
        drawRoundRect(tint,Offset(0f,size.height*.28f),Size(size.width,size.height*.57f),r)
    }
}

private val decoding = Semaphore(2)

private fun Context.readPicture(uri: Uri):ByteArray {
    val buffer=ByteArrayOutputStream()
    checkNotNull(contentResolver.openInputStream(uri)).use { input ->
        val block=ByteArray(65536)
        while(true) {
            val n=input.read(block)
            if(n<0) break
            require(buffer.size()+n<=PHOTO_LIMIT)
            buffer.write(block,0,n)
        }
    }
    val bytes=buffer.toByteArray()
    val info=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    BitmapFactory.decodeByteArray(bytes,0,bytes.size,info)
    require(info.outWidth>0 && info.outHeight>0)
    return bytes
}

@Composable
private fun Photo(book: Notebook, id: Long, modifier: Modifier, large:Boolean=false, source:Long?=null) {
    val image by produceState<ImageBitmap?>(null,id,source,large) {
        value=withContext(Dispatchers.IO) {
            decoding.withPermit {
                try {
                    val bytes=if(source==null) book.picture(id) else book.attachment(source,id) ?: return@withPermit null
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder,info,_ ->
                        val longest=maxOf(info.size.width,info.size.height)
                        val target=if(large) 2048 else 420
                        decoder.setTargetSampleSize(maxOf(1,longest/target))
                    }.asImageBitmap()
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { null }
            }
        }
    }
    val bitmap=image
    if(bitmap==null) Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer))
    else {
        val reveal=remember(bitmap) { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(bitmap) { reveal.animateTo(1f,androidx.compose.animation.core.tween(210)) }
        Image(bitmap,if (source==null) "Picture" else "Note screenshot", modifier.graphicsLayer {
            alpha=reveal.value
            scaleX=.965f+.035f*reveal.value
            scaleY=scaleX
        },contentScale=if(large) ContentScale.Fit else ContentScale.Crop)
    }
}

@Composable
internal fun PictureLibrary(book: Notebook, query: String, selected: Long?, open:(Long?)->Unit,
                            create:Boolean, onCloseCreate:()->Unit, active:Boolean) {
    val folders by book.folders.collectAsState()
    val entries by book.entries.collectAsState()
    val album=folders.find { it.id==selected }
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val colors=MaterialTheme.colorScheme
    var title by rememberSaveable { mutableStateOf("") }
    var viewer by rememberSaveable { mutableStateOf<Long?>(null) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var destination by rememberSaveable { mutableLongStateOf(0L) }
    fun message(s:String)=Toast.makeText(context,s,Toast.LENGTH_SHORT).show()
    fun runAction(action:suspend ()->Unit) {
        if(busy) return
        busy=true
        scope.launch {
            try { action() }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { message("Couldn’t save changes. Check the folder name and storage.") }
            finally { busy=false }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if(uris.isNotEmpty()) runAction {
            var saved=0
            for(uri in uris) {
                try {
                    val data=withContext(Dispatchers.IO) { context.readPicture(uri) }
                    book.addPhoto(destination,data)
                    saved++
                } catch(e:CancellationException) { throw e }
                catch(_:Exception) { /* Report skipped images after the batch. */ }
            }
            message(if(saved==uris.size) "Added $saved to Pictures" else "Added $saved of ${uris.size}. Use readable images up to 32 MB.")
        }
    }
    BackHandler(active && album!=null) { open(null) }
    if(create) {
        BackHandler(active) { onCloseCreate() }
        Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(24.dp))
            .background(colors.surface).padding(18.dp)) {
            OutlinedTextField(title,{ title=it.take(64) },Modifier.fillMaxWidth(),singleLine=true,
                label={ Text("Folder name") },shape=RoundedCornerShape(16.dp))
            Row(Modifier.fillMaxWidth().padding(top=12.dp),horizontalArrangement=Arrangement.End) {
                TextButton(onCloseCreate,enabled=!busy) { Text("Cancel") }
                Button({
                    runAction {
                        val id=book.createAlbum(title.trim())
                        title=""
                        onCloseCreate()
                        open(id)
                    }
                },enabled=!busy && title.isNotBlank() && folders.none { it.name.equals(title.trim(),true) }) { Text("Create") }
            }
        }
        return
    }
    if(album==null) {
        val matching=folders.filter { it.name.contains(query.trim(),true) }
        if(matching.isEmpty()) Column(Modifier.fillMaxWidth().padding(top=70.dp),
            horizontalAlignment=Alignment.CenterHorizontally) {
            FolderIcon(Modifier.size(60.dp))
            Spacer(Modifier.height(14.dp))
            Text(if(folders.isEmpty()) "No folders yet" else "No matches",fontSize=21.sp,fontWeight=FontWeight.SemiBold)
            if(folders.isEmpty()) Text("Keep photos and screenshots together.",Modifier.padding(top=6.dp),
                color=colors.onSurfaceVariant,fontSize=14.sp)
        } else LazyVerticalGrid(GridCells.Adaptive(142.dp),contentPadding=PaddingValues(16.dp),
            horizontalArrangement=Arrangement.spacedBy(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            items(matching,key={ it.id }) { folder ->
                Column(Modifier.animateItem().pressSpring(.96f).clip(RoundedCornerShape(20.dp))
                    .background(colors.surface).clickable { open(folder.id) }.padding(10.dp)) {
                    val cover=folder.pictures.firstOrNull()
                    val tile=Modifier.fillMaxWidth().aspectRatio(1.32f).clip(RoundedCornerShape(14.dp))
                    if(cover!=null) Photo(book,cover,tile)
                    else Box(tile.background(colors.surfaceContainer),contentAlignment=Alignment.Center) {
                        FolderIcon(Modifier.size(38.dp))
                    }
                    Text(folder.name,Modifier.padding(start=4.dp,top=10.dp),maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.SemiBold)
                    Text(if(folder.pictures.size==1) "1 picture" else "${folder.pictures.size} pictures",
                        Modifier.padding(start=4.dp,bottom=4.dp),color=colors.onSurfaceVariant,fontSize=13.sp)
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().enterPage().padding(horizontal=14.dp)) {
        Row(Modifier.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
            HeaderAction({open(null)}) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,"All folders") }
            Text(album.name,Modifier.weight(1f).padding(horizontal=8.dp),maxLines=1,overflow=TextOverflow.Ellipsis,
                fontWeight=FontWeight.SemiBold,fontSize=21.sp)
            if(album.pictures.isEmpty()) IconButton({ deleting=true },enabled=!busy) { Icon(Icons.Outlined.Delete,"Delete folder") }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button({
                destination=album.id
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },Modifier.weight(1f).pressSpring(),enabled=!busy,contentPadding=PaddingValues(8.dp)) { Text("Add photos") }
            FilledTonalButton({ choosing=true },Modifier.weight(1f).pressSpring(),enabled=!busy,contentPadding=PaddingValues(8.dp)) { Text("From notes") }
        }
        if(busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top=10.dp))
        LazyVerticalGrid(GridCells.Fixed(3),contentPadding=PaddingValues(vertical=14.dp),
            horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            items(album.pictures,key={it}) { id ->
                Photo(book,id,Modifier.aspectRatio(1f).pressSpring().clip(RoundedCornerShape(12.dp)).clickable { viewer=id })
            }
        }
    }
    if(choosing) {
        val shots=entries.flatMap { e -> e.parts.filter { it.image }.map { e to it } }
        AlertDialog(onDismissRequest={choosing=false},title={Text("Copy from notes")},text={
            if(shots.isEmpty()) Text("Screenshots attached to your notes will appear here.")
            else LazyVerticalGrid(GridCells.Fixed(2),Modifier.heightIn(max=420.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                items(shots,key={it.second.id}) { (note,part) ->
                    Column(Modifier.clickable(enabled=!busy) {
                        runAction {
                            book.addPhoto(album.id,checkNotNull(book.attachment(note.id,part.id)))
                            choosing=false
                        }
                    }) {
                        Photo(book,part.id,Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)),source=note.id)
                        Text(part.caption.ifBlank { note.text },Modifier.padding(vertical=8.dp),maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        },confirmButton={TextButton({choosing=false}) { Text("Close") }})
    }
    viewer?.let { id ->
        Dialog(onDismissRequest={viewer=null},properties=DialogProperties(usePlatformDefaultWidth=false)) {
            Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
                Photo(book,id,Modifier.weight(1f).fillMaxWidth(),large=true)
                Row(Modifier.fillMaxWidth().padding(16.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                    TextButton({ viewer=null }) { Text("Close",color=Color.White) }
                    TextButton({ deleting=true }) { Text("Remove",color=Color.White) }
                }
            }
        }
    }
    if(deleting) AlertDialog(onDismissRequest={deleting=false},
        title={ Text(if(viewer==null) "Delete empty folder?" else "Remove picture?") },
        text={ Text("Only the copy in Quick Notes will be removed.") },
        confirmButton={TextButton({
            runAction {
                val id=viewer
                if(id==null) { book.removeAlbum(album.id); open(null) }
                else { book.removePhoto(id); viewer=null }
                deleting=false
            }
        }) { Text("Remove") }},dismissButton={TextButton({deleting=false}) { Text("Cancel") }})
}
