package com.example.localbackups

import android.os.Bundle
import android.content.*
import android.net.Uri
import android.provider.OpenableColumns
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.localbackups.ui.theme.LocalBackupsTheme
import kotlinx.coroutines.*
import org.json.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

class StudioActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            LocalBackupsTheme(darkTheme=when(settings().getString("appearance","System")) {
                "Light"->false
                "Dark"->true
                else->isSystemInDarkTheme()
            }) { Studio(intent.getStringExtra("item").orEmpty(),intent.getBooleanExtra("add",false)) {finish()} }
        }
    }
}
private fun JSONObject.objects(key:String):List<JSONObject> {
    val a=optJSONArray(key) ?: return emptyList()
    return List(a.length()){a.getJSONObject(it)}
}
private fun JSONObject.file()=Remote(getString("id"),getLong("size"),getLong("date"),getString("kind"),getString("mime"),getString("path"),emptyMap(),optString("tags"),optString("album"),optBoolean("favorite"))
private fun request(action:String,vararg pairs:Pair<String,Any>)=JSONObject().apply {
    put("action",action)
    for((k,v) in pairs) put(k,v)
}
private fun String.day(ms:Long)=SimpleDateFormat(this,Locale.getDefault()).format(Date(ms))
@Composable
private fun Rail(body:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp),content=body)
}
@Composable
private fun Field(name:String,value:String,change:(String)->Unit) {
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),label={Text(name)},maxLines=6)
}
@Composable
private fun Studio(initial:String,add:Boolean,close:()->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var team by rememberSaveable {mutableStateOf(false)}
    val lib=remember(team){Library(ctx.applicationContext,team)}
    var id by rememberSaveable {mutableStateOf(initial)}
    var tab by rememberSaveable {mutableStateOf(if(add) "Add" else "Recent")}
    var query by rememberSaveable {mutableStateOf("")}
    var search by rememberSaveable {mutableStateOf("")}
    var sequence by remember {mutableIntStateOf(0)}
    var message by remember {mutableStateOf("")}
    var saving by remember {mutableStateOf(false)}
    var loading by remember {mutableStateOf(false)}
    var result by remember {mutableStateOf(JSONObject())}
    val selected=remember(team){mutableStateListOf<String>()}
    var order by remember(team){mutableStateOf<List<String>>(emptyList())}
    val detail=id.isNotEmpty()
    val operation=when {
        detail->"details"
        tab=="Links" || tab=="Rules"->"tools"
        tab=="Members"->"family"
        else->"list"
    }
    LaunchedEffect(team,id,operation,search,sequence) {
        loading=true
        result=JSONObject()
        try { result=lib.studioCall(request(operation,"key" to id,"q" to search)) }
        catch(e:Exception) {ensureActive();message=e.message ?: "Check your PC connection"}
        finally {loading=false}
    }
    fun submit(f:JSONObject,upload:File?=null) {
        if(saving) return
        saving=true
        message="Working…"
        scope.launch {
            try {
                val response=lib.studioCall(f,upload){value->message=value}
                message=response.optString("message","Saved")
                if(response.has("answer")) {
                    message=response.getString("answer")
                    return@launch
                }
                when(f.optString("action")) {
                    "share"->{tab="Links";id=""}
                    "rule","remove_rule"->{tab="Rules";id=""}
                    "autorecap","upload","scan","new"->tab="Recent"
                    "hide","restore","trash"->id=""
                }
                if(response.optString("item").isNotEmpty())id=response.getString("item")
                selected.clear()
                sequence++
            } catch(e:Exception){message=e.message ?: "Could not save"}
            finally {saving=false;upload?.delete()}
        }
    }
    fun back() {
        when {
            detail->id=""
            selected.isNotEmpty()->selected.clear()
            tab!="Recent"->tab="Recent"
            else->close()
        }
    }
    BackHandler {if(!saving)back()}
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton({back()},enabled=!saving){Text("‹ Back")}
                Text("Studio",Modifier.weight(1f),style=MaterialTheme.typography.headlineSmall)
                TextButton({message="";sequence++},enabled=!saving){Text("Refresh")}
            }
            if(detail && id in order){
                val i=order.indexOf(id)
                Rail {
                    TextButton({id=order[i-1];message=""},enabled=!saving && i>0){Text("‹ Previous")}
                    Text("${i+1} / ${order.size}")
                    TextButton({id=order[i+1];message=""},enabled=!saving && i<order.lastIndex){Text("Next ›")}
                }
            }
            if(!detail) {
                Rail {
                    listOf("My drive","Family drive").forEachIndexed { n,title->
                        FilterChip(team==(n==1),{team=n==1;message="";tab="Recent";query="";search=""},{Text(title)},enabled=!saving)
                    }
                    TextButton({tab="Members"}) {Text("Members")}
                }
                Rail {
                    listOf("Recent","Add","Photos","Favorites","Albums","Documents","Places","Stacks","Memories","Recap","Links","Rules","Archive").forEach { title->
                        FilterChip(tab==title,{tab=title},{Text(title)},enabled=!saving)
                    }
                }
            }
            if(saving||loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotEmpty()) SelectionContainer {
                Text(message,Modifier.fillMaxWidth().heightIn(max=140.dp).verticalScroll(rememberScrollState()).padding(vertical=6.dp),color=MaterialTheme.colorScheme.primary)
            }
            if(loading) return@Column
            val row=result.optJSONObject("row")
            val send:(JSONObject)->Unit={submit(it)}
            when {
                detail && row!=null -> key(id) { StudioFile(lib,row,result,send,{id=it}) }
                detail -> Text("Open the item again or refresh.")
                tab=="Add" -> AddPanel({f,file->submit(f,file)},{message=it})
                tab=="Links" || tab=="Rules" || tab=="Members" -> ToolsPanel(tab,result,send)
                else -> {
                    val rows=remember(result){result.objects("rows")}
                    val now=System.currentTimeMillis()
                    var year by rememberSaveable {mutableStateOf("yyyy".day(now))}
                    val list=remember(rows,tab,year) {
                        val stacks=rows.groupingBy { it.optString("stack") }.eachCount()
                        rows.filter { x->
                            x.optBoolean("hidden")== (tab=="Archive") && when(tab) {
                                "Photos"->x.file().media
                                "Favorites"->x.file().favorite
                                "Albums"->x.file().album.isNotEmpty()
                                "Places"->x.optString("place").isNotEmpty()
                                "Documents"->x.file().kind=="Documents"
                                "Stacks"->x.optString("stack").isNotEmpty() && (stacks[x.optString("stack")] ?: 0)>1
                                "Memories"->x.file().media && "MM".day(x.file().date)=="MM".day(now)
                                "Recap"->x.file().media && "yyyy".day(x.file().date)==year
                                else->true
                            }
                        }.sortedBy { if(tab=="Stacks") it.optString("stack") else if(tab=="Albums") it.optString("album") else "" }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        OutlinedTextField(query,{query=it},Modifier.weight(1f),placeholder={Text("Find people, files or text")},singleLine=true)
                        TextButton({search=query}) {Text("Find")}
                    }
                    if(tab=="Recap") {
                        Field("Year",year){year=it.take(4)}
                        Button({submit(request("autorecap","year" to year))},enabled=!saving && year.length==4){Text("Create automatic year in review")}
                    }
                    Text(""+list.size+" items · "+Formatter.formatFileSize(ctx,result.optLong("free"))+" free · "+result.optString("state"),style=MaterialTheme.typography.labelMedium)
                    var actions by remember {mutableStateOf(false)}
                    if(selected.isNotEmpty()) {
                        Rail {
                            Button({actions=!actions}) {Text(if(actions)"Hide actions" else "Actions ("+selected.size+")")}
                            TextButton({selected.clear();selected.addAll(list.map {it.getString("id")})}){Text("Select all")}
                            TextButton({selected.clear();actions=false}){Text("Clear")}
                        }
                        if(actions) Box(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState())) {
                            BulkActions(selected,team,tab=="Archive",send)
                        }
                    }
                    key(tab,query,team) {
                        LazyColumn(Modifier.weight(1f)) {
                            items(list,key={it.getString("id")}) {data->
                                val file=data.file()
                                Row(Modifier.fillMaxWidth().clickable(enabled=!saving){if(selected.isNotEmpty()){if(!selected.remove(file.id))selected.add(file.id)}else{order=list.map {it.getString("id")};id=file.id;message=""}}.padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Box(Modifier.size(62.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer),contentAlignment=Alignment.Center) {
                                        if(file.media) Picture(lib,file,false) else Text(file.name.substringAfterLast('.',"File").take(6))
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                                        Text((if(file.favorite)"★ " else "")+file.name,maxLines=1,overflow=TextOverflow.Ellipsis)
                                        Text(file.album.ifBlank {file.folder}+" · "+"MMM d, yyyy".day(file.date),style=MaterialTheme.typography.bodySmall,maxLines=1)
                                        if(tab=="Places") Text(data.optString("place"),style=MaterialTheme.typography.bodySmall)
                                    }
                                    Checkbox(file.id in selected,{if(it)selected.add(file.id) else selected.remove(file.id)})
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
private fun BulkActions(ids:List<String>,team:Boolean,hidden:Boolean,send:(JSONObject)->Unit) {
    var album by remember {mutableStateOf("")}
    var folder by remember {mutableStateOf("")}
    var confirming by remember {mutableStateOf(false)}
    var role by remember {mutableStateOf("view")}
    var scope by remember {mutableStateOf("selected")}
    var days by remember {mutableStateOf("7")}
    fun perform(action:String) {
        send(request(action,"key" to JSONArray(ids.toList()),"album" to album,"folder" to folder,"permission" to role,"scope" to scope,"days" to days))
    }
    Column {
        Rail {
            listOf("favorite","unfavorite",if(hidden)"restore" else "hide","collage","animation","highlight").forEach { a->
                OutlinedButton({perform(a)}) {Text(when(a){"hide"->"Archive";"restore"->"Unarchive";else->a.replaceFirstChar {it.uppercase()}})}
            }
        }
        if(!team) TextButton({confirming=true}) { Text("Delete selected",color=MaterialTheme.colorScheme.error) }
        if(confirming)ConfirmTrash(ids.size,{confirming=false},{confirming=false;perform("trash")})
        if(!team) TextButton({perform("to_team")}) {Text("Copy to shared family drive")}
        Field("Album",album){album=it}
        TextButton({perform("album")}){Text("Assign album")}
        Field("Folder / subfolder",folder){folder=it}
        TextButton({perform("duplicate")}){Text("Copy into folder")}
        Text("Share a local link",style=MaterialTheme.typography.titleMedium)
        Rail { listOf("selected","folder","album").forEach {FilterChip(scope==it,{scope=it},{Text(it)})} }
        Rail { listOf("view","comment","edit").forEach {FilterChip(role==it,{role=it},{Text(it)})} }
        Field("Expires in days",days){days=it}
        Text("Anyone with this link can download. Live folders and albums include future additions.",style=MaterialTheme.typography.bodySmall)
        Button({perform("share")}) {Text("Create link")}
    }
}
@Composable
private fun AddPanel(send:(JSONObject,File?)->Unit,notice:(String)->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var folder by rememberSaveable {mutableStateOf("Uploads")}
    var name by rememberSaveable {mutableStateOf("")}
    var body by rememberSaveable {mutableStateOf("")}
    var saver by rememberSaveable {mutableStateOf(false)}
    var scan by rememberSaveable {mutableStateOf(false)}
    val dir=File(ctx.cacheDir,"views/camera").apply {mkdirs()}
    val capture=File(dir,"Scan.jpg")
    val camera=rememberLauncherForActivityResult(TakePicture()) {ok->
        if(ok)send(request("scan","filename" to "Scan.jpg","folder" to folder),capture)
    }
    val pick=rememberLauncherForActivityResult(OpenDocument()) {uri->
        if(uri!=null)scope.launch {
            try {
                val file=withContext(Dispatchers.IO) {
                    val temp=File.createTempFile("upload",null,ctx.cacheDir)
                    try {
                        checkNotNull(ctx.contentResolver.openInputStream(uri)).use { input->temp.outputStream().use { out->
                            val buffer=ByteArray(131072)
                            var count=0L
                            while(true) {
                                val n=input.read(buffer)
                                if(n<0)break
                                count+=n
                                check(count<=150L*1024*1024) {"Use Backup for files over 150 MB"}
                                out.write(buffer,0,n)
                            }
                        }}
                        temp
                    } catch(e:Exception) {temp.delete();throw e}
                }
                val filename=ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst())it.getString(0) else null } ?: "Upload"
                val form=request(if(scan)"scan" else "upload","filename" to filename,"folder" to folder)
                if(saver)form.put("saver","1")
                send(form,file)
            } catch(e:Exception) {notice(e.message ?: "Cannot read file")}
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Field("Destination folder",folder){folder=it}
        Rail {
            OutlinedButton({send(request("folder","folder" to folder),null)}) {Text("Create folder")}
            Button({scan=false;pick.launch(arrayOf("*/*"))}){Text("Upload file")}
        }
        Rail {Checkbox(saver,{saver=it});Text("Storage saver for photos")}
        Text("Scan to PDF",style=MaterialTheme.typography.titleLarge)
        Rail {
            Button({runCatching {camera.launch(FileProvider.getUriForFile(ctx,ctx.packageName+".views",capture))}.onFailure {notice("No camera available")}}){Text("Camera")}
            OutlinedButton({scan=true;pick.launch(arrayOf("image/*"))}){Text("Choose photo")}
        }
        Field("Note name",name){name=it}
        Field("Note text",body){body=it}
        Button({send(request("new","folder" to folder,"name" to name,"body" to body),null)},enabled=body.isNotBlank()) {Text("Save note")}
    }
}
@Composable
private fun ToolsPanel(tab:String,data:JSONObject,send:(JSONObject)->Unit) {
    val ctx=LocalContext.current
    var term by remember {mutableStateOf("")}
    var album by remember {mutableStateOf("")}
    Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(tab,style=MaterialTheme.typography.titleLarge)
        if(tab=="Links") {
            data.objects("links").forEach { v->
                val token=v.getString("token")
                val url="https://"+(ctx.driveHost() ?: ctx.settings().getString("ip",""))+":8766/s/"+token
                Text(v.getString("title")+" · "+v.getString("permission")+" · "+"MMM d, yyyy".day(v.getLong("expires")*1000))
                Rail {
                    TextButton({ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"Share link"))}) {Text("Share")}
                    TextButton({ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Feed",url+"/feed.json"))}) {Text("Copy feed")}
                    TextButton({send(request("revoke","token" to token))}){Text("Revoke")}
                }
            }
            if(data.objects("links").isEmpty()) Text("Select items and choose Actions to create a link.")
        } else if(tab=="Rules") {
            Text("Assign matching files to an album automatically.")
            Field("Phrase",term){term=it}
            Field("Album",album){album=it}
            Button({send(request("rule","album" to album,"term" to term))}) {Text("Add rule")}
            val rules=data.optJSONArray("rules") ?: JSONArray()
            repeat(rules.length()){ i->
                val row=rules.getJSONArray(i)
                Text(row.getString(1)+" → "+row.getString(2))
                TextButton({send(request("remove_rule","rule" to row.getInt(0)))}) {Text("Stop rule")}
            }
        } else {
            Text("Signed in as "+data.optString("name"))
            data.objects("users").forEach { v->
                Text(v.getString("name")+" · "+(if(v.getInt("owner")==1)"Owner" else "Family member")+(if(v.getInt("enabled")==0)" · Disabled" else ""))
            }
            Text("Manage accounts from Family on the PC. Backups always go to your personal drive.")
        }
    }
}
@Composable
private fun StudioFile(lib:Library,row:JSONObject,data:JSONObject,send:(JSONObject)->Unit,open:(String)->Unit) {
    val file=row.file()
    var video by remember {mutableStateOf<Uri?>(null)}
    val playMedia=rememberPlay(lib,file){video=it}
    video?.let { uri ->
        androidx.compose.ui.window.Dialog(onDismissRequest={video=null},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){Column(Modifier.safeDrawingPadding()){
                TextButton({video=null}){Text("‹ Back")}
                NativePreview(File(file.name),uri)
            }}
        }
    }
    var preview by remember {mutableStateOf<File?>(null)}
    var fetching by remember {mutableStateOf(false)}
    preview?.let { local ->
        androidx.compose.ui.window.Dialog(onDismissRequest={preview=null},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){LocalViewer(listOf(local),local){preview=null}}
        }
    }
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember {mutableStateOf("")}
    var edit by remember {mutableStateOf(false)}
    var text by remember {mutableStateOf(if(data.isNull("text")) "" else data.optString("text"))}
    var tags by remember {mutableStateOf(row.optString("tags"))}
    var comment by remember {mutableStateOf("")}
    val save=rememberLauncherForActivityResult(CreateDocument(file.mime)) {uri->
        if(uri!=null) scope.launch {
            try {
                val copy=lib.download(file){status="Downloading "+(it*100).toInt()+"%"}
                withContext(Dispatchers.IO) {
                    copy.inputStream().use {input->checkNotNull(ctx.contentResolver.openOutputStream(uri)).use {out->input.copyTo(out)}}
                }
                status="Restored"
            } catch(e:Exception){status=e.message ?: "Restore failed"}
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom=30.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(file.name,style=MaterialTheme.typography.titleLarge)
        Text(file.folder+" · "+Formatter.formatFileSize(ctx,file.size))
        if(file.media) Box(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(16.dp))) { Picture(lib,file,true) }
        Rail {
            OutlinedButton({
                if(file.kind in listOf("Videos","Audio")){playMedia();return@OutlinedButton}
                fetching=true
                scope.launch {
                    try {
                        preview=lib.download(file){status="Downloading "+(it*100).toInt()+"%"}
                        status=""
                    } catch(e:Exception){status=e.message ?: "Unable to open file"}
                    finally {fetching=false}
                }
            },enabled=!fetching){Text("Open")}
            Button({save.launch(file.name)}) {Text("Restore")}
            OutlinedButton({edit=!edit}){Text("Organize / share")}
        }
        if(status!="")Text(status)
        if(edit) BulkActions(listOf(file.id),lib.team,row.optBoolean("hidden"),send)
        if(file.kind=="Photos") {
            PhotoTools(file.id,send)
            var pet by remember {mutableStateOf("")}
            Field("Pet name for this example",pet){pet=it}
            TextButton({send(request("pet","key" to file.id,"pet" to pet))}) {Text("Save pet example")}
            Text("Use a photo of one animal. Similarity matches can confuse different pets.",style=MaterialTheme.typography.bodySmall)
        }
        if(!lib.team) {
            var cloud by remember {mutableStateOf(false)}
            var prompt by remember {mutableStateOf("")}
            TextButton({cloud=!cloud}) {Text("External tools · owner only")}
            if(cloud) {
                Text("These actions send data outside your PC. Gemini receives the photo preview or text and prompt. Google receives the document. Zapier receives file metadata.")
                Field("Question or editing instruction",prompt){prompt=it}
                Rail {
                    for((k,label) in listOf("ask" to "Ask Gemini","lookup" to "Web lookup","generate" to "Generate edited copy","google" to "Export to Google","pull" to "Import Google edits","zapier" to "Send to Zapier")) {
                        if(k!="generate" || file.kind=="Photos") OutlinedButton({send(request(k,"key" to file.id,"prompt" to prompt))}) {Text(label)}
                    }
                }
            }
        }
        if(file.kind=="Videos")Timeline(file,lib,send)
        if(!data.isNull("text")) {
            var version by remember {mutableIntStateOf(-1)}
            var dirty by remember {mutableStateOf(false)}
            var conflict by remember {mutableStateOf<JSONObject?>(null)}
            var draftStatus by remember {mutableStateOf("Connecting to shared draft…")}
            LaunchedEffect(file.id) {
                while(isActive) {
                    if(conflict==null) try {
                        val body=text
                        val saving=dirty && version>=0
                        val packet=request("draft","key" to file.id)
                        if(saving)packet.put("body",body).put("version",version)
                        val reply=lib.studioCall(packet)
                        val next=reply.getInt("version")
                        if(reply.getBoolean("conflict") || (saving && text!=body && reply.getString("body")!=body) || (!saving && dirty && next!=version)) {
                            conflict=reply
                            draftStatus="Draft changed elsewhere. Save a separate version or load their edit."
                        } else {
                            if(text==body && (saving || !dirty)) {text=reply.getString("body");dirty=false}
                            version=next
                            draftStatus="Shared draft "+version+" · "+reply.optString("author")
                        }
                    } catch(e:Exception) {draftStatus="Waiting for PC…"}
                    delay(2500)
                }
            }
            Field("Edit document",text){text=it;dirty=true}
            Text(draftStatus)
            conflict?.let {v->TextButton({text=v.getString("body");version=v.getInt("version");dirty=false;conflict=null}) {Text("Load their edit")}}
            Button({send(request("write","key" to file.id,"body" to text))}){Text("Save version")}
        }
        val office=data.optJSONArray("office") ?: JSONArray()
        if(office.length()>0) {
            val changes=remember {mutableStateMapOf<String,String>()}
            var page by remember {mutableIntStateOf(0)}
            for(i in page*8 until minOf(page*8+8,office.length())) {
                val part=office.getJSONArray(i)
                val k=part.getString(0)
                Field(part.getString(1),changes[k] ?: part.getString(2)){changes[k]=it}
            }
            Rail {
                TextButton({page--},enabled=page>0){Text("Previous")}
                TextButton({page++},enabled=(page+1)*8<office.length()){Text("Next")}
                Button({
                    val values=request("office","key" to file.id)
                    changes.forEach { (k,v)->values.put(k,v) }
                    send(values)
                }) {Text("Save version")}
            }
        }
        HorizontalDivider()
        Text("Details",style=MaterialTheme.typography.titleLarge)
        Field("Tags",tags){tags=it}
        TextButton({send(request("tags","key" to file.id,"tags" to tags))}) {Text("Save tags")}
        SelectionContainer {
            Column {
                listOf(row.optString("place"),data.optString("objects"),data.optString("summary"),data.optString("content")).filter {it.isNotBlank()}.forEach {Text(it)}
            }
        }
        Text("Versions",style=MaterialTheme.typography.titleMedium)
        data.objects("versions").forEach {v->TextButton({open(v.getString("id"))}) {Text(v.getString("path"))} }
        Text("Comments",style=MaterialTheme.typography.titleMedium)
        val comments=data.optJSONArray("notes") ?: JSONArray()
        repeat(comments.length()){i->
            val c=comments.getJSONArray(i)
            Text(c.getString(0)+" · "+c.getString(1))
        }
        Field("Comment",comment){comment=it}
        Button({send(request("comment","body" to comment,"key" to file.id))},enabled=comment.isNotBlank()) {Text("Post")}
    }
}
@Composable
private fun PhotoTools(id:String,send:(JSONObject)->Unit) {
    var expand by remember {mutableStateOf(false)}
    var cmd by remember {mutableStateOf("")}
    val values=remember {mutableStateMapOf<String,Float>()}
    val options=remember {mutableStateListOf<String>()}
    OutlinedButton({expand=!expand}) {Text(if(expand)"Close editor" else "Edit photo")}
    if(!expand)return
    Field("Bright, vivid, rotate, square, sharpen…",cmd){cmd=it}
    Rail { listOf("turn","square","mono","sharp","remix","small","erase","crop").forEach {k->
        FilterChip(k in options,{if(k in options)options.remove(k) else options.add(k)},{Text(k)})
    }}
    val rect=options.contains("erase") || options.contains("crop")
    for(k in listOf("brightness","contrast","color") + if(rect)listOf("x","y","w","h") else emptyList()) {
        val percent=k.length==1
        val v=values[k] ?: if(percent)25f else 1f
        Text(k+" · "+(v*100).toInt()/100f+(if(percent)"%" else ""))
        Slider(v,{values[k]=it},valueRange=if(percent)0f..100f else 0.1f..2f)
    }
    Button({
        val params=request("photo","key" to id,"instruction" to cmd)
        options.forEach {params.put(it,"1")}
        values.forEach { (k,v)->params.put(k,v.toString()) }
        send(params)
    }){Text("Save edited copy")}
}
@Composable
private fun Timeline(file:Remote,lib:Library,send:(JSONObject)->Unit) {
    var local by remember {mutableStateOf<Uri?>(null)}
    var duration by remember {mutableFloatStateOf(0f)}
    var span by remember {mutableStateOf(0f..1f)}
    var player by remember {mutableStateOf<android.widget.VideoView?>(null)}
    var mute by remember {mutableStateOf(false)}
    val play=rememberPlay(lib,file){local=it}
    if(local==null) {
        Button(play){Text("Play and trim")}
    } else {
        androidx.compose.ui.viewinterop.AndroidView(factory={ context->
            android.widget.VideoView(context).apply {
                player=this
                setOnPreparedListener {duration=it.duration/1000f;span=0f..duration;start()}
                setMediaController(android.widget.MediaController(context).also {it.setAnchorView(this)})
                setVideoURI(local!!)
            }
        },modifier=Modifier.fillMaxWidth().height(240.dp),onRelease={it.stopPlayback()},update={})
        if(duration>0) {
            Text("Trim · "+span.start.toInt()+"s – "+span.endInclusive.toInt()+"s")
            RangeSlider(value=span,onValueChange={span=it},valueRange=0f..duration,onValueChangeFinished={player?.seekTo((span.start*1000).toInt())})
            Rail {
                Checkbox(mute,{mute=it});Text("Mute")
                Button({send(request("trim","key" to file.id,"start" to span.start.toString(),"end" to span.endInclusive.toString(),"mute" to mute.toString()))},enabled=span.endInclusive>span.start) {Text("Save clip")}
            }
        }
    }
}
