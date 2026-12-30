package com.example.localbackups

import android.content.*
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File

fun Context.studio(item:String="",add:Boolean=false) {
    startActivity(Intent(this,StudioActivity::class.java).putExtra("item",item).putExtra("add",add))
}
fun Context.offlineFolder():File {
    val account=settings().getString("account","").orEmpty().ifEmpty { "unpaired" }
    val pin=settings().getString("code","").orEmpty().substringBefore("-")
    return File(filesDir,"offline/$pin/$account")
}
fun Context.localAction(file:File,mime:String,share:Boolean) {
    val uri=FileProvider.getUriForFile(this,packageName+".views",file)
    val intent=if(share) Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri) else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(if(share) Intent.createChooser(intent,"Share copy") else intent)
}
@Composable
fun OfflinePanel(close:()->Unit) {
    val ctx=LocalContext.current
    val folder=ctx.offlineFolder()
    var copies by remember { mutableStateOf(folder.walk().filter { it.isFile && !it.name.endsWith(".partial") }.toList()) }
    var viewing by remember {mutableStateOf<File?>(null)}
    viewing?.let { current ->
        androidx.compose.ui.window.Dialog(onDismissRequest={viewing=null},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){LocalViewer(copies,current){viewing=null}}
        }
        return
    }
    var editing by remember { mutableStateOf<File?>(null) }
    editing?.let { current ->
        var body by remember(current) { mutableStateOf(current.readText()) }
        AlertDialog(onDismissRequest={editing=null},title={Text("Offline edit")},text={
            Column {
                Text("Saves a local copy and queues a new version on your PC.")
                OutlinedTextField(body,{body=it},maxLines=10)
            }
        },confirmButton={TextButton({
            runCatching {
                val tmp=File.createTempFile("edit",".partial",current.parentFile)
                tmp.writeText(body)
                check(tmp.renameTo(current))
                OfflineSync.schedule(ctx,current)
                editing=null
            }.onFailure { android.widget.Toast.makeText(ctx,"Could not save file",1).show() }
        }) {Text("Save")}},dismissButton={TextButton({editing=null}) {Text("Cancel")}})
        return
    }
    AlertDialog(onDismissRequest=close,title={Text("Offline copies")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if(copies.isEmpty()) Text("Open a backed-up file and tap Offline to keep a copy on this device.")
            copies.forEach { f ->
                Text(f.name)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    if(f.extension.lowercase() in setOf("txt","md","csv") && f.length()<200000)
                        TextButton({editing=f}) {Text("Edit")}
                    TextButton({ctx.localAction(f,android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*",true)}) {Text("Share")}
                    TextButton({viewing=f}) { Text("Open") }
                    TextButton({if(f.delete()) copies=copies-f}) { Text("Remove offline copy") }
                }
                HorizontalDivider()
            }
        }
    },confirmButton={TextButton(close) {Text("Done")}})
}
