package com.example.localbackups

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.*
import org.json.*

suspend fun saveOffline(ctx:Context,local:File,item:Remote)=withContext(Dispatchers.IO) {
    val dir=File(ctx.offlineFolder(),item.id.take(24)).apply {mkdirs()}
    val tmp=File.createTempFile("save",".partial",dir)
    try {
        local.inputStream().use { input -> tmp.outputStream().use { out-> check(input.copyTo(out)==item.size) } }
        check(tmp.renameTo(File(dir,item.name)))
    } finally {tmp.delete()}
}

@Composable
fun TrashDialog(lib:Library,close:()->Unit,changed:()->Unit) {
    var rows by remember {mutableStateOf<JSONArray?>(null)}
    var message by remember {mutableStateOf("Loading…")}
    val selected=remember {mutableStateListOf<String>()}
    val scope=rememberCoroutineScope()
    var busy by remember {mutableStateOf(false)}
    LaunchedEffect(Unit) {
        try{
            rows=lib.studioCall(JSONObject().put("action","trashlist")).getJSONArray("rows")
            message=if(rows!!.length()==0)"Trash is empty" else "Choose backups to recover. Existing files stay unchanged."
        }catch(e:Exception){message=e.message ?: "Check the receiver"}
    }
    AlertDialog(onDismissRequest={if(!busy)close()},title={Text("PC Trash")},text={
        Column {
            Text(message)
            androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max=320.dp)) {
                items(rows?.length() ?: 0){i->
                    val entry=rows!!.getJSONObject(i)
                    val token=entry.getString("id")
                    Row(Modifier.fillMaxWidth().clickable(enabled=!busy){if(!selected.remove(token))selected.add(token)}){
                        Checkbox(token in selected,null,Modifier.padding(8.dp))
                        Text(entry.getString("path"))
                    }
                }
            }
        }
    },confirmButton={TextButton({
        busy=true
        scope.launch {
            try {
                lib.studioCall(JSONObject().put("action","recover").put("key",JSONArray(selected.toList())))
                close();changed()
            } catch(e:Exception){message=e.message ?: "Recovery failed"}
            finally {busy=false}
        }
    },enabled=!busy && selected.isNotEmpty()){Text("Recover (${selected.size})")}},dismissButton={TextButton(close,enabled=!busy){Text("Close")}})
}

@Composable
fun ConfirmTrash(count:Int,dismiss:()->Unit,confirm:()->Unit) {
    AlertDialog(onDismissRequest=dismiss,title={Text("Move $count PC backups to Trash?")},
        text={Text("Phone originals and offline copies stay on the device. Automatic backups may upload these files again. Recover them from Trash.")},
        confirmButton={TextButton(confirm){Text("Move to Trash")}},
        dismissButton={TextButton(dismiss){Text("Cancel")}})
}
