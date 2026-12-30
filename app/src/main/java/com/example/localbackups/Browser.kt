package com.example.localbackups

import android.content.Intent
import android.graphics.Bitmap
import android.text.format.Formatter
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun LibraryShell(mode:String,onMode:(String)->Unit,setup:@Composable ()->Unit) {
    val ctx=LocalContext.current
    val library=remember { Library(ctx.applicationContext) }
    var page by rememberSaveable { mutableIntStateOf(if(ctx.settings().contains("code")) 0 else 2) }
    var reload by remember { mutableIntStateOf(0) }
    var files by remember { mutableStateOf<List<Remote>?>(null) }
    var error by remember { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    if(offline) OfflinePanel { offline=false }
    val item=files?.find { it.id==selected }
    LaunchedEffect(reload,page>=2) {
        if(page<2) {
            files=null
            error=""
            try { files=library.list() }
            catch(e:Exception) {
                ensureActive()
                error=e.message ?: "PC unavailable"
            }
        }
    }
    if(item!=null) {
        Detail(library,item,{ updated -> files=files?.map { if(it.id==updated.id) updated else it } }) { selected=null }
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Box(Modifier.weight(1f)) {
            if(page==3) DriveSettings(mode,onMode)
            else if(page==2) setup()
            else Column {
                Row(Modifier.fillMaxWidth().padding(18.dp,12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(page==0) "Gallery" else "Files",style=MaterialTheme.typography.headlineLarge)
                        Text(if(page==0) "PC library  /  Timeline" else "PC library  /  Folders",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    }
                    TextButton(onClick={reload++}) { Text("Refresh") }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ctx.studio()}) {Text("Studio")}
                    TextButton({offline=true}) {Text("Offline")}
                    TextButton({ctx.studio(add=true)}) {Text("Scan / add")}
                }
                when {
                    error.isNotEmpty() -> Column(Modifier.padding(20.dp)) {
                        Text("Couldn’t load your library",style=MaterialTheme.typography.titleLarge)
                        Text(error)
                        Text("Check the connection and run the latest receiver on your PC.")
                        Button(onClick={reload++}) { Text("Retry") }
                    }
                    files==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> Browser(library,files!!,page==0) { selected=it.id }
                }
            }
        }
        NavigationBar(windowInsets=WindowInsets(0)) {
            listOf("Gallery","Files","Backup","Settings").forEachIndexed { index,title ->
                NavigationBarItem(selected=page==index,onClick={page=index},label={Text(title)},icon={
                    val c=LocalContentColor.current
                    Canvas(Modifier.size(24.dp)) {
                        val u=size.width/24
                        val stroke=Stroke(u*1.8f)
                        when(index) {
                            0 -> for(x in listOf(3,13)) for(y in listOf(3,13))
                                drawRoundRect(c,Offset(x*u,y*u),Size(8*u,8*u),CornerRadius(2*u),style=stroke)
                            1 -> {
                                drawRoundRect(c,Offset(2*u,6*u),Size(20*u,14*u),CornerRadius(2*u),style=stroke)
                                drawRoundRect(c,Offset(2*u,3*u),Size(9*u,5*u),CornerRadius(2*u))
                            }
                            3 -> {
                                for(y in listOf(5,12,19)) {
                                    drawLine(c,Offset(2*u,y*u),Offset(22*u,y*u),1.8f*u)
                                    drawCircle(c,3*u,Offset((if(y==12) 16 else 8)*u,y*u))
                                }
                            }
                            else -> {
                                drawLine(c,Offset(12*u,17*u),Offset(12*u,3*u),2*u)
                                for(x in listOf(6,18)) drawLine(c,Offset(x*u,9*u),Offset(12*u,3*u),2*u)
                                drawLine(c,Offset(3*u,21*u),Offset(21*u,21*u),2*u)
                            }
                        }
                    }
                })
            }
        }
    }
}

@Composable
private fun Browser(lib:Library,all:List<Remote>,gallery:Boolean,pick:(Remote)->Unit) {
    var query by rememberSaveable(gallery) { mutableStateOf("") }
    var category by rememberSaveable(gallery) { mutableStateOf("All") }
    var path by rememberSaveable(gallery) { mutableStateOf("") }
    var selectedAlbum by rememberSaveable(gallery) { mutableStateOf("") }
    var person by rememberSaveable(gallery) { mutableStateOf("") }
    var editing by remember { mutableStateOf("") }
    val names=remember(all) { mutableStateMapOf<String,String>().apply { all.forEach { putAll(it.people) } } }
    var choosing by remember(gallery) { mutableStateOf(false) }
    val chosen=remember(gallery) { mutableStateMapOf<String,Boolean>() }
    val scope=rememberCoroutineScope()
    var notice by remember { mutableStateOf("") }
    var running by remember { mutableStateOf<Job?>(null) }
    val restore=rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if(uri!=null) {
            val batch=all.filter { it.id in chosen }
            running=scope.launch {
                try {
                    val n=lib.restoreBatch(uri,batch) { notice=it }
                    notice="Restored $n of "+batch.size+if(n<batch.size) ". Check the connection and storage." else " files"
                    if(n==batch.size) { chosen.clear(); choosing=false }
                } finally { running=null }
            }
        }
    }
    if(running!=null) AlertDialog(onDismissRequest={},title={Text("Restoring to phone")},text={Column {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(notice)
    }},confirmButton={TextButton({running?.cancel();notice="Stopped. Completed copies were kept."}) {Text("Stop")}})
    fun toggle(entries:List<Remote>) {
        choosing=true
        val remove=entries.all { it.id in chosen }
        entries.forEach { if(remove) chosen.remove(it.id) else chosen[it.id]=true }
    }
    fun up() { path=path.substringBeforeLast('/',"") }
    BackHandler(choosing || path!="" || person!="" || query!="") {
        when {
            choosing -> { chosen.clear(); choosing=false }
            query!="" -> query=""
            person!="" -> person=""
            else -> up()
        }
    }
    if(editing!="") {
        val id=editing
        var label by remember(id) { mutableStateOf(names[id].orEmpty()) }
        AlertDialog(onDismissRequest={editing=""},title={Text("Who is this?")},text={
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Face(lib,id,100)
                Text("Check the group before naming it. Matches can be wrong.",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(label,{label=it.take(60)},label={Text("Name")},singleLine=true)
            }
        },confirmButton={TextButton({
            scope.launch {
                try { lib.label(id,label); names[id]=label.trim(); editing="" }
                catch(e:Exception) { editing=""; notice="Could not save name. Check your PC." }
            }
        }) { Text("Save") }},dismissButton={TextButton({editing=""}) {Text("Later")}})
    }
    val prefix=if(path=="") "" else "$path/"
    val matches=remember(all,gallery,category,query,person,path,selectedAlbum,names.toMap()) {
        all.filter { f ->
            (if(gallery) f.media else f.path.startsWith(prefix)) &&
            (category=="All" || f.kind==category || (category=="Favorites" && f.favorite) || (category=="Albums" && f.album.isNotEmpty())) &&
            (person=="" || person in f.people) &&
            (category!="Albums" || selectedAlbum=="" || f.album==selectedAlbum) &&
            (f.name.contains(query,true) || f.keywords.contains(query,true) || f.album.contains(query,true) || f.folder.contains(query,true) || f.people.keys.any { names[it]?.contains(query,true)==true })
        }
    }
    val tree=!gallery && query.isBlank() && category=="All"
    val dirs=remember(matches,tree,prefix) {
        if(!tree) emptyMap() else matches.filter { it.folder!=path }.groupBy { it.path.removePrefix(prefix).substringBefore('/') }.toSortedMap()
    }
    val groups=remember(matches,tree,path) {
        val format=SimpleDateFormat("EEE, d MMM yyyy",Locale.getDefault())
        matches.filter { !tree || it.folder==path }.groupBy { format.format(Date(it.date)) }
    }
    Column {
        Row(Modifier.padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
            if(choosing) {
                TextButton({choosing=false;chosen.clear()}) { Text("Cancel") }
                TextButton({toggle(matches)}) {Text(if(matches.all { it.id in chosen }) "Clear" else "All")}
                Spacer(Modifier.weight(1f))
                Button({restore.launch(null)},enabled=chosen.isNotEmpty()) { Text("Restore ("+chosen.size+")") }
            } else {
                OutlinedTextField(query,{query=it},Modifier.weight(1f),placeholder={Text(if(gallery) "People, objects or text" else "Search files or folders")},singleLine=true,shape=RoundedCornerShape(24.dp))
                TextButton({choosing=true;notice=""}) { Text("Select") }
            }
        }
        if(notice!="" && running==null) Text(notice,Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.primary)
        if(!gallery && path!="") TextButton({up()}) {Text("‹  $path",maxLines=1,overflow=TextOverflow.Ellipsis)}
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            val choices=listOf("All","Favorites","Albums","Photos","Videos","Documents","Audio","Other")
            choices.take(if(gallery) 5 else 8).forEach { type ->
                FilterChip(category==type,{category=type},{Text(type)})
            }
        }
        if(category=="Albums") {
            val albums=remember(all) { all.map { it.album }.filter { it.isNotEmpty() }.distinct().sorted() }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilterChip(selectedAlbum=="",{selectedAlbum=""},{Text("All albums")})
                albums.forEach { name -> FilterChip(selectedAlbum==name,{selectedAlbum=name},{Text(name)}) }
            }
        }
        if(gallery && !choosing && query=="" && category!="Albums") {
            if(person!="") Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton({person=""}) {Text("‹  All people")}
                TextButton({editing=person}) {Text(names[person].orEmpty().ifBlank { "Who is this?" }+"  ·  Edit")}
            } else if(names.isNotEmpty()) {
                androidx.compose.foundation.lazy.LazyRow(contentPadding=PaddingValues(horizontal=12.dp)) {
                    val ids=names.keys.sortedBy { names[it].orEmpty().ifEmpty { "~" } }
                    items(ids.size) { index ->
                        val id=ids[index]
                        Column(Modifier.width(92.dp).clickable {
                            person=id
                            category="All"
                            if(names[id].isNullOrBlank()) editing=id
                        },horizontalAlignment=Alignment.CenterHorizontally) {
                            Face(lib,id,56)
                            Text(names[id].orEmpty().ifBlank { "Who is this?" },style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                    }
                }
            } else Text(if(lib.peopleStatus=="People") "No faces found yet" else lib.peopleStatus,Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.bodySmall)
        }
        if(matches.isEmpty()) Text(if(all.isEmpty()) "No backups yet" else "No matching files",Modifier.padding(20.dp))
        key(category,query,gallery,path,person,selectedAlbum) {
            LazyVerticalGrid(if(gallery) GridCells.Adaptive(108.dp) else GridCells.Fixed(1),
                horizontalArrangement=Arrangement.spacedBy(3.dp),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                dirs.forEach { (folder,children) ->
                    item(key="dir/"+folder) {
                        Row(Modifier.fillMaxWidth().clickable { path=prefix+folder }.padding(horizontal=16.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center) {
                                val blue=MaterialTheme.colorScheme.primary
                                Canvas(Modifier.size(28.dp)) {
                                    drawRoundRect(blue,size=Size(size.width*.5f,size.height*.45f),topLeft=Offset(0f,size.height*.13f),cornerRadius=CornerRadius(6f))
                                    drawRoundRect(blue,size=Size(size.width,size.height*.64f),topLeft=Offset(0f,size.height*.26f),cornerRadius=CornerRadius(7f))
                                }
                            }
                            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                Text(folder,maxLines=1,overflow=TextOverflow.Ellipsis)
                                Text(""+children.size+" files",style=MaterialTheme.typography.bodySmall)
                            }
                            Checkbox(children.all { it.id in chosen },{toggle(children)})
                        }
                    }
                }
                groups.forEach { (day,entries) ->
                    item(span={GridItemSpan(maxLineSpan)}) {
                        Text(day,Modifier.padding(16.dp,12.dp),style=MaterialTheme.typography.titleSmall)
                    }
                    items(entries,key={it.id}) { f ->
                        val click=Modifier.combinedClickable(onClick={if(choosing) toggle(listOf(f)) else pick(f)},onLongClick={toggle(listOf(f))})
                        if(gallery) Box(Modifier.aspectRatio(1f).then(click)) {
                            Picture(lib,f,false)
                            if(f.kind=="Videos") Text("▶ Video",Modifier.align(Alignment.BottomStart).padding(5.dp).background(Color.Black.copy(.65f),RoundedCornerShape(6.dp)).padding(4.dp),color=Color.White,style=MaterialTheme.typography.labelSmall)
                            if(choosing) Checkbox(f.id in chosen,{toggle(listOf(f))},Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp).background(Color.White.copy(.9f),androidx.compose.foundation.shape.CircleShape))
                        } else Row(Modifier.fillMaxWidth().then(click).padding(16.dp,8.dp),verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),contentAlignment=Alignment.Center) {
                                if(f.media) Picture(lib,f,false) else Text(f.name.substringAfterLast('.',"FILE").uppercase().take(5),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Column(Modifier.weight(1f).padding(horizontal=12.dp)) {
                                Text(f.name,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text(Formatter.formatFileSize(lib.context,f.size)+"  ·  "+f.folder.ifEmpty { "PC" },maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                            }
                            if(choosing) Checkbox(f.id in chosen,{toggle(listOf(f))}) else Text("›",style=MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Face(lib:Library,id:String,side:Int) {
    var image by remember(id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(id) { image=runCatching { lib.face(id) }.getOrNull() }
    Box(Modifier.size(side.dp).clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.primaryContainer)) {
        image?.let { Image(it.asImageBitmap(),"Face group",Modifier.fillMaxSize(),contentScale=ContentScale.Crop) }
    }
}


@Composable
internal fun Picture(lib:Library,file:Remote,large:Boolean,original:Bitmap?=null) {
    var bitmap by remember(file,large) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(file,large) { mutableStateOf(true) }
    LaunchedEffect(file,large) {
        bitmap=runCatching { lib.image(file,large) }.getOrNull()
        loading=false
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
        val b=original ?: bitmap
        if(b!=null) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            val zoom=rememberTransformableState { z,p,_ ->
                scale=(scale*z).coerceIn(1f,5f)
                offset=if(scale==1f) Offset.Zero else offset+p
            }
            Image(b.asImageBitmap(),file.name,if(large) Modifier.fillMaxSize().graphicsLayer(scaleX=scale,scaleY=scale,translationX=offset.x,translationY=offset.y).transformable(zoom) else Modifier.fillMaxSize(),contentScale=if(large) ContentScale.Fit else ContentScale.Crop)
        } else if(loading) CircularProgressIndicator(Modifier.size(22.dp))
        else Text(if(large) "Use Open to view the original" else file.name,Modifier.padding(8.dp),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Detail(lib:Library,file:Remote,update:(Remote)->Unit,close:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var message by rememberSaveable { mutableStateOf("") }
    var pending by rememberSaveable { mutableStateOf("") }
    BackHandler { if(!busy) close() }
    val save=rememberLauncherForActivityResult(CreateDocument(file.mime)) { uri ->
        if(uri==null) message="Restore cancelled"
        else scope.launch {
            busy=true
            message="Saving to your phone…"
            try {
                withContext(Dispatchers.IO) {
                    java.io.File(pending).inputStream().use { input ->
                        checkNotNull(context.contentResolver.openOutputStream(uri,"w")).use { out ->
                            check(input.copyTo(out,131072)==file.size)
                        }
                    }
                }
                message="Restored "+file.name
            } catch(e:Exception) { message="Save failed. Check storage and retry." }
            finally { busy=false }
        }
    }
    var playing by remember { mutableStateOf<java.io.File?>(null) }
    var full by remember { mutableStateOf<Bitmap?>(null) }
    var external by remember { mutableStateOf(false) }
    var albumDialog by remember { mutableStateOf(false) }
    fun mark(op:String,v:String) {
        scope.launch {
            try {
                lib.mark(file,op,v)
                update(if(op=="star") file.copy(favorite=v=="true") else file.copy(album=v))
                message="Saved"
            } catch(e:Exception) { message="Could not update the PC library" }
        }
    }
    if(albumDialog) {
        var album by remember { mutableStateOf(file.album) }
        AlertDialog(onDismissRequest={albumDialog=false},title={Text("Album")},text={
            OutlinedTextField(album,{album=it.take(80)},label={Text("Album name")},singleLine=true)
        },confirmButton={TextButton({mark("album",album.trim());albumDialog=false}) {Text("Save")}},
        dismissButton={TextButton({albumDialog=false}) {Text("Cancel")}})
    }
    fun fetch(restore:Boolean,extra:String="") {
        busy=true
        progress=0f
        message="Downloading original…"
        scope.launch {
            try {
                val local=lib.download(file) { progress=it }
                message=""
                if(extra=="Share") context.localAction(local,file.mime,true)
                else if(extra=="Offline") {
                    withContext(Dispatchers.IO) {
                        val dir=java.io.File(context.offlineFolder(),file.id.take(24)).apply {mkdirs()}
                        val tmp=java.io.File.createTempFile("save",".partial",dir)
                        try {
                            local.inputStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
                            check(tmp.renameTo(java.io.File(dir,file.name)))
                        } finally { tmp.delete() }
                    }
                    message="Available in Offline"
                } else if(restore) {
                    pending=local.absolutePath
                    save.launch(file.name)
                } else if(file.kind=="Videos" && !external) {
                    playing=local
                    external=true
                } else if(file.kind=="Photos" && !external) {
                    full=withContext(Dispatchers.IO) {
                        val opts=android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds=true }
                        android.graphics.BitmapFactory.decodeFile(local.path,opts)
                        opts.inJustDecodeBounds=false
                        opts.inSampleSize=1
                        while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>4096) opts.inSampleSize*=2
                        if(android.os.Build.VERSION.SDK_INT>=28) {
                            android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(local)) { decoder,_,_ ->
                                decoder.setTargetSampleSize(opts.inSampleSize)
                            }
                        } else android.graphics.BitmapFactory.decodeFile(local.path,opts)
                    }
                    external=true
                    message=if(full==null) "Try another viewer" else "Original opened"
                } else {
                    val uri=FileProvider.getUriForFile(context,context.packageName+".views",local)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,file.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            } catch(e:android.content.ActivityNotFoundException) { message="No viewer installed. Use Restore to save a copy." }
            catch(e:Exception) { message=e.message ?: "Download failed" }
            finally { busy=false }
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton({context.studio(file.id)},enabled=!busy) {Text("Edit in Studio")}
            TextButton({mark("star",(!file.favorite).toString())},enabled=!busy) {Text(if(file.favorite) "★ Saved" else "☆ Favorite")}
        }
        TextButton(onClick=close,enabled=!busy) { Text("‹  Back to library") }
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            if(playing!=null) {
                androidx.compose.ui.viewinterop.AndroidView(factory={ context ->
                    android.widget.VideoView(context).apply {
                        setMediaController(android.widget.MediaController(context).also { it.setAnchorView(this) })
                        setOnErrorListener { _,_,_ ->
                            playing=null
                            external=true
                            message="Try another video player"
                            true
                        }
                        setVideoPath(playing!!.path)
                        start()
                    }
                },modifier=Modifier.fillMaxSize(),onRelease={it.stopPlayback()},update={})
            } else if(file.media) Picture(lib,file,true,full) else Text(file.name.substringAfterLast('.', "FILE").uppercase().take(8),style=MaterialTheme.typography.headlineLarge)
        }
        Text(file.name,style=MaterialTheme.typography.titleLarge,maxLines=2,overflow=TextOverflow.Ellipsis)
        Text(Formatter.formatFileSize(context,file.size)+"  ·  Date "+java.text.DateFormat.getDateInstance().format(Date(file.date)))
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({albumDialog=true},enabled=!busy) {Text(file.album.ifEmpty {"+ Album"})}
            TextButton({fetch(false,"Offline")},enabled=!busy) {Text("Offline")}
            TextButton({fetch(false,"Share")},enabled=!busy) {Text("Share copy")}
        }
        if(busy) LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
        if(message.isNotBlank()) Text(message,maxLines=3)
        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedButton({fetch(false)},Modifier.weight(1f),enabled=!busy) { Text(if(external) "Open with" else if(file.kind=="Videos") "Play" else "Open") }
            Button({fetch(true)},Modifier.weight(1f),enabled=!busy) { Text("Restore") }
        }
    }
}




