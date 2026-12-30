package com.example.localbackups

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest

private val checks=kotlinx.coroutines.sync.Semaphore(2)
private suspend fun matchesBackup(file:File,index:Map<Long,Set<String>>):Boolean {
    val size=file.length()
    val candidates=index[size] ?: return false
    val stamp=file.lastModified()
    checks.acquire()
    try {
        val md=MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf=ByteArray(131072)
            while(true) {
                currentCoroutineContext().ensureActive()
                val n=input.read(buf)
                if(n<0)break
                md.update(buf,0,n)
            }
        }
        check(file.length()==size && file.lastModified()==stamp)
        val digest=md.digest().hex()
        return digest in candidates || digest.take(24) in candidates
    } finally {checks.release()}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PhoneFiles(lib:Library) {
    val ctx=LocalContext.current
    var refresh by remember {mutableIntStateOf(0)}
    val permission=rememberLauncherForActivityResult(RequestPermission()){refresh++}
    val manage=rememberLauncherForActivityResult(StartActivityForResult()){refresh++}
    val granted=remember(refresh){
        if(Build.VERSION.SDK_INT>=30)Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)==0
    }
    val roots=remember(refresh){
        if(Build.VERSION.SDK_INT>=30) ctx.getSystemService(android.os.storage.StorageManager::class.java).storageVolumes.mapNotNull {it.directory}
        else listOf(Environment.getExternalStorageDirectory())
    }
    var path by rememberSaveable {mutableStateOf("")}
    var selected by remember {mutableStateOf<File?>(null)}
    val picked=remember(path){mutableStateMapOf<File,Boolean>()}
    var picking by remember(path){mutableStateOf(false)}
    var confirm by remember {mutableStateOf(false)}
    var working by remember {mutableStateOf(false)}
    var feedback by remember(path){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val inTrash=File(path).name==".SallyPhoneTrash"
    fun toggle(f:File) {
        picking=true
        if(picked.remove(f)==null)picked[f]=true
    }
    fun process(destination:Uri?=null) {
        val batch=picked.keys.toList()
        working=true
        scope.launch {
            var count=0
            try {
                withContext(Dispatchers.IO) {
                    for(source in batch){
                        ensureActive()
                        check(source.isFile && source.canonicalPath==source.absolutePath)
                        if(destination!=null){
                            val docs=android.provider.DocumentsContract.buildDocumentUriUsingTree(destination,android.provider.DocumentsContract.getTreeDocumentId(destination))
                            val mime=android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(source.extension.lowercase()) ?: "application/octet-stream"
                            val outUri=checkNotNull(android.provider.DocumentsContract.createDocument(ctx.contentResolver,docs,mime,source.name))
                            source.inputStream().use { input ->
                                checkNotNull(ctx.contentResolver.openOutputStream(outUri)).use {out->check(input.copyTo(out)==source.length())}
                            }
                        }else {
                            val targetDir=if(inTrash)checkNotNull(source.parentFile?.parentFile) else File(source.parentFile,".SallyPhoneTrash")
                            check(targetDir.canonicalPath==targetDir.absolutePath)
                            check(targetDir.isDirectory || targetDir.mkdir())
                            val target=File(targetDir,source.name)
                            check(!target.exists() && source.renameTo(target))
                        }
                        count++
                    }
                }
                feedback="Completed $count files"
            } catch(e:Exception){ feedback="Completed $count of ${batch.size}. Check permissions, space or name conflicts." }
            finally {working=false;picking=false;picked.clear();refresh++}
        }
    }
    val copyTo=rememberLauncherForActivityResult(OpenDocumentTree()){if(it!=null)process(it)}
    if(working) AlertDialog(onDismissRequest={},title={Text("Processing files")},text={LinearProgressIndicator()},confirmButton={})
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Move ${picked.size} phone files to Trash?")},
        text={Text("This moves local originals. PC backups stay unchanged. To recover them, open Phone Trash in this same folder.")},
        confirmButton={TextButton({confirm=false;process()}){Text("Move to Trash")}},dismissButton={TextButton({confirm=false}){Text("Cancel")}})
    var files by remember {mutableStateOf<List<File>>(emptyList())}
    var error by remember {mutableStateOf("")}
    var query by rememberSaveable {mutableStateOf("")}
    var status by remember {mutableStateOf("")}
    var inventory by remember {mutableStateOf<Map<Long,Set<String>>?>(null)}
    var filter by remember {mutableStateOf("All")}
    LaunchedEffect(refresh,granted) {
        if(!granted)return@LaunchedEffect
        inventory=null
        status="Checking PC backups…"
        try {
            inventory=lib.inventory()
            status="✓ Backed up   ·   ○ Not backed up   ·   ? Unknown"
        } catch(e:Exception){ensureActive();status="Status unknown. Connect to the updated receiver and refresh."}
    }
    LaunchedEffect(path,refresh,granted) {
        files=emptyList()
        error=""
        if(!granted)return@LaunchedEffect
        try {
            files=withContext(Dispatchers.IO){
                if(path.isEmpty())roots else File(path).listFiles()?.filterNot {it.name==".SallyPhoneTrash"}?.sortedWith(compareBy<File>({!it.isDirectory},{it.name.lowercase()})) ?: error("Android restricted this folder.")
            }
        } catch(e:Exception){ensureActive();error="This folder is unavailable or restricted by Android."}
    }
    fun up(){
        query=""
        path=if(roots.any{it.path==path})"" else File(path).parent.orEmpty()
    }
    BackHandler(path.isNotEmpty() && selected==null){if(picking){picked.clear();picking=false}else up()}
    val visible=remember(files,query,filter){
        files.filter { f-> f.name.contains(query,true) && (f.isDirectory || filter=="All" ||
            (filter=="Media" && f.extension.lowercase() in setOf("jpg","jpeg","png","heic","gif","webp","mp4","mkv","3gp","webm","mov","m4v"))) }
    }
    val listState=rememberLazyListState()
    LaunchedEffect(path,query,filter){listState.scrollToItem(0)}
    selected?.let { file ->
        LocalViewer(visible.filter {it.isFile},file){selected=null}
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Phone",Modifier.weight(1f),style=MaterialTheme.typography.headlineMedium)
            TextButton({refresh++}){Text("Refresh")}
        }
        if(!granted) {
            Text("To browse shared storage and check backup status, allow file access. Private app data stays restricted. Only folders chosen in Backup are uploaded.")
            Button({
                if(Build.VERSION.SDK_INT>=30) {
                    runCatching { manage.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+ctx.packageName))) }
                        .onFailure { manage.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                } else permission.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }){Text("Allow file access")}
            return@Column
        }
        Text(status,style=MaterialTheme.typography.bodySmall)
        if(path.isNotEmpty()){
            TextButton({up()}){Text("‹ Back  ·  "+path)}
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,label={Text("Search this folder")})
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(!picking){
                    TextButton({picking=true}){Text("Select")}
                    if(!inTrash && File(path,".SallyPhoneTrash").isDirectory)TextButton({path=File(path,".SallyPhoneTrash").path;query=""}){Text("Phone Trash")}
                } else {
                    TextButton({picked.clear();picking=false}){Text("Cancel (${picked.size})")}
                    TextButton({visible.filter { it.isFile }.forEach {picked[it]=true}}){Text("All files")}
                    if(inTrash)Button({process()},enabled=picked.isNotEmpty()){Text("Recover")}
                    else {
                        Button({copyTo.launch(null)},enabled=picked.isNotEmpty()){Text("Copy")}
                        TextButton({confirm=true},enabled=picked.isNotEmpty()){Text("Delete",color=MaterialTheme.colorScheme.error)}
                    }
                }
            }
            if(feedback.isNotEmpty())Text(feedback)
            if(!picking)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                for(name in listOf("All","Media"))FilterChip(filter==name,{filter=name},{Text(name)})
            }
        }
        if(error.isNotEmpty())Text(error)
        else if(visible.isEmpty())Text("No accessible files here.")
        LazyColumn(state=listState) {
            items(visible,key={it.path}) { f ->
                val folder=f.isDirectory
                var result by remember(f,inventory,refresh){mutableStateOf(if(inventory==null)"Unknown" else "Checking")}
                LaunchedEffect(f,inventory,refresh){
                    val index=inventory ?: return@LaunchedEffect
                    if(!folder)result=try {
                        if(withContext(Dispatchers.IO){matchesBackup(f,index)})"Backed up" else "Not backed up"
                    } catch(e:Exception){ensureActive();"Unknown"}
                }
                Row(Modifier.fillMaxWidth().combinedClickable(onLongClick={if(!folder)toggle(f)},onClick={
                    if(picking){if(!folder)toggle(f)} else if(folder){query="";path=f.path}else selected=f
                }).padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if(path.isEmpty() && f==Environment.getExternalStorageDirectory())"Internal storage" else f.name)
                        if(!folder) Text(Formatter.formatFileSize(ctx,f.length())+" · "+result,style=MaterialTheme.typography.bodySmall)
                    }
                    if(picking && !folder) Checkbox(f in picked,{toggle(f)})
                    else if(folder)Text("›",style=MaterialTheme.typography.titleLarge)
                    else if(result=="Backed up") {
                        val accent=MaterialTheme.colorScheme.primary
                        val tick=MaterialTheme.colorScheme.onPrimary
                        Canvas(Modifier.size(24.dp)){
                            drawCircle(accent)
                            fun pt(x:Float,y:Float)=androidx.compose.ui.geometry.Offset(size.width*x,size.height*y)
                            drawLine(tick,pt(.24f,.51f),pt(.43f,.70f),size.width*.10f)
                            drawLine(tick,pt(.40f,.70f),pt(.77f,.32f),size.width*.10f)
                        }
                    } else Text(when(result){"Checking"->"…";"Unknown"->"?";else->"○"})
                }
                HorizontalDivider()
            }
        }
    }
}
