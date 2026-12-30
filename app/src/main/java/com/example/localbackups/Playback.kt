package com.example.localbackups

import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract as Docs
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

internal suspend fun sameBytes(stream:InputStream,expected:Long,id:String):Boolean {
    val digest=MessageDigest.getInstance("SHA-256")
    val buffer=ByteArray(262144)
    var count=0L
    while(true) {
        currentCoroutineContext().ensureActive()
        val n=stream.read(buffer)
        if(n<0)break
        count+=n
        if(count>expected)return false
        digest.update(buffer,0,n)
    }
    val length=if(id.length==129 && id[64]=='.')64 else 24
    return count==expected && id.length>=length && digest.digest().hex().take(length)==id.take(length)
}

internal fun sourceKey(account:String,digest:String)="origin:$account:$digest"

private suspend fun Library.findMedia(item:Remote):Uri?=withContext(Dispatchers.IO) {
    val prefs=context.settings()
    val roots=if(android.os.Build.VERSION.SDK_INT>=30)
        context.getSystemService(android.os.storage.StorageManager::class.java).storageVolumes.mapNotNull {it.directory}
        else listOf(Environment.getExternalStorageDirectory())
    val all=linkedSetOf<Uri>()
    if(!team){
        val account=prefs.getString("lastAccount","").orEmpty()
        prefs.getString(sourceKey(account,item.id.take(64)) ,null)?.let {all.add(Uri.parse(it))}
        for(tree in context.contentResolver.persistedUriPermissions.filter {it.isReadPermission}.map {it.uri}) {
            if(tree.authority!="com.android.externalstorage.documents" || !Docs.isTreeUri(tree)) continue
            val id=Docs.getTreeDocumentId(tree)
            val prefix=id.substringAfter(':',"").trim('/')
            if(prefix.isNotEmpty() && !item.path.startsWith(prefix+"/"))continue
            val docId=id.substringBefore(':')+":"+item.path
            all.add(Docs.buildDocumentUriUsingTree(tree,docId))
        }
        for(root in roots) {
            val f=File(root,item.path)
            if(f.canonicalPath.startsWith(root.canonicalPath+File.separator))all.add(Uri.fromFile(f))
        }
    }
    all.add(Uri.fromFile(File(context.offlineFolder(),item.id.take(24)+"/"+item.name)))
    all.add(Uri.fromFile(File(context.cacheDir,"views/"+item.id.take(24)+"/"+item.name)))
    for(uri in all) {
        try {
            if(uri.scheme=="file" && File(uri.path!!).length()!=item.size)continue
            val valid=context.contentResolver.openInputStream(uri)?.use {sameBytes(it,item.size,item.id)}
            if(valid==true)return@withContext uri
        }catch(e:Exception){ensureActive()}
    }
    null
}

@Composable
fun rememberPlay(lib:Library,file:Remote,onReady:(Uri)->Unit):()->Unit {
    val scope=rememberCoroutineScope()
    var ask by remember(file.id){mutableStateOf(false)}
    var progress by remember(file.id){mutableStateOf("")}
    var task by remember(file.id){mutableStateOf<Job?>(null)}
    fun start(fetch:Boolean) {
        task=scope.launch {
            try {
                progress=if(fetch)"Downloading from PC…" else "Checking for a matching copy on this phone…"
                val uri=if(fetch) Uri.fromFile(lib.download(file){progress="Downloading from PC · ${(it*100).toInt()}%"}) else lib.findMedia(file)
                progress=""
                if(uri==null)ask=true else onReady(uri)
            } catch(e:Exception){ensureActive();progress=e.message ?: "Could not open media"}
        }
    }
    if(progress.isNotEmpty())AlertDialog(onDismissRequest={task?.cancel();progress=""},text={Text(progress)},confirmButton={
        TextButton({task?.cancel();progress=""}){Text("Close")}
    })
    if(ask)AlertDialog(onDismissRequest={ask=false},title={Text("Load from PC?")},
        text={Text("No matching local copy was found. Download "+android.text.format.Formatter.formatFileSize(lib.context,file.size)+" for playback?")},
        confirmButton={TextButton({ask=false;start(true)}){Text("Download and play")}},
        dismissButton={TextButton({ask=false}){Text("Cancel")}})
    return {start(false)}
}
