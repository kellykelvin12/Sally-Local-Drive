package com.example.localbackups

import android.net.Uri
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document as Doc
import kotlinx.coroutines.*

suspend fun Library.restoreBatch(tree:Uri,files:List<Remote>,progress:(String)->Unit):Int = withContext(Dispatchers.IO) {
    val resolver=context.contentResolver
    val folders=mutableMapOf("" to Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree)))
    fun directory(path:String):Uri {
        var parent=folders.getValue("")
        var key=""
        for(part in path.split('/').filter { it.isNotBlank() }) {
            require(part!="." && part!=".." && '\\' !in part)
            key+="/"+part
            parent=folders.getOrPut(key) {
                val children=Docs.buildChildDocumentsUriUsingTree(tree,Docs.getDocumentId(parent))
                val existing=resolver.query(children,arrayOf(Doc.COLUMN_DOCUMENT_ID,Doc.COLUMN_DISPLAY_NAME,Doc.COLUMN_MIME_TYPE),null,null,null)?.use { rows ->
                    while(rows.moveToNext()) {
                        if(rows.getString(1)==part && rows.getString(2)==Doc.MIME_TYPE_DIR)
                            return@use Docs.buildDocumentUriUsingTree(tree,rows.getString(0))
                    }
                    null
                }
                existing ?: checkNotNull(Docs.createDocument(resolver,parent,Doc.MIME_TYPE_DIR,part))
            }
        }
        return parent
    }
    var success=0
    for((index,file) in files.withIndex()) {
        ensureActive()
        progress("Restoring "+(index+1)+" of "+files.size+" · "+file.name)
        try {
            val parent=directory(file.folder)
            val local=download(file) {}
            try {
                val uri=checkNotNull(Docs.createDocument(resolver,parent,file.mime,file.name))
                try {
                    local.inputStream().use { input ->
                        checkNotNull(resolver.openOutputStream(uri,"w")).use { out ->
                            check(input.copyTo(out,131072)==file.size)
                        }
                    }
                    success++
                } catch(e:Exception) {
                    runCatching { Docs.deleteDocument(resolver,uri) }
                    throw e
                }
            } finally { local.delete() }
        } catch(e:Exception) {
            ensureActive()
            if(e is java.net.ConnectException || e is java.net.SocketTimeoutException) break
        }
    }
    success
}
