package com.example.localbackups

import android.app.job.*
import android.content.*
import android.net.*
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document as Doc
import java.security.MessageDigest
import java.security.cert.*
import javax.net.ssl.*
import org.json.JSONObject
import java.util.Date
import kotlin.concurrent.thread

fun Context.settings() = getSharedPreferences("local", 0)
fun Context.status(s:String) = settings().edit().putString("status", s).apply()
internal fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

internal fun pinned(pin:String,inspect:((String)->Unit)?=null): SSLSocketFactory {
    val trust = object:X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(c:Array<X509Certificate>, a:String) { throw CertificateException() }
        override fun checkServerTrusted(c:Array<X509Certificate>, a:String) {
            val cert = c.first()
            cert.checkValidity()
            val found=MessageDigest.getInstance("SHA-256").digest(cert.encoded).hex()
            inspect?.invoke(found)
            if (pin.length !in listOf(24,64) || !found.startsWith(pin))
                throw CertificateException("Wrong PC code")
        }
    }
    return SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }.socketFactory
}

class BackupJob: JobService() {
    private var task:Thread? = null
    @Volatile private var socket:SSLSocket? = null
    override fun onStopJob(params:JobParameters):Boolean {
        task?.interrupt()
        val old = socket
        thread { runCatching { old?.close() } }
        return false
    }
    override fun onStartJob(params:JobParameters):Boolean {
        if (task?.isAlive == true) return false
        task = thread {
            try { backup() }
            catch(e:Exception) { status("Stopped • " + (e.message ?: e.javaClass.simpleName).take(130) + " · Check connection, PC and code.") }
            finally { if (!Thread.currentThread().isInterrupted) jobFinished(params,false) }
        }
        return true
    }
    private fun backup() {
        val prefs = settings()
        val host=requireDriveHost()


        val (pin,secret) = prefs.getString("code","")!!.split("-")
        data class Entry(val uri:Uri,val parts:List<String>,val name:String,val bytes:Long)
        val queue=mutableListOf<Entry>()
        status("Counting files and estimating backup size…")
            fun walk(tree:Uri,id:String,parts:List<String>) {
                val children = Docs.buildChildDocumentsUriUsingTree(tree,id)
                val cols = arrayOf(Doc.COLUMN_DOCUMENT_ID,Doc.COLUMN_DISPLAY_NAME,Doc.COLUMN_MIME_TYPE,Doc.COLUMN_SIZE)
                checkNotNull(contentResolver.query(children,cols,null,null,null)).use { rows ->
                    while(rows.moveToNext()) {
                        check(!Thread.currentThread().isInterrupted && driveHost()==host) { "Connection changed" }
                        val child = rows.getString(0)
                        if(rows.getString(2)==Doc.MIME_TYPE_DIR) {
                            if(rows.getString(1)==".SallyPhoneTrash")continue
                            walk(tree,child,parts+rows.getString(1))
                            continue
                        }
                        val uri = Docs.buildDocumentUriUsingTree(tree,child)
                        queue.add(Entry(uri,parts,rows.getString(1),rows.getLong(3).coerceAtLeast(0)))
                    }
                }
            }
            for(s in prefs.getStringSet("folders",emptySet())!!) {
                val tree = Uri.parse(s)
                val root=Docs.getTreeDocumentId(tree)
                val parts=if(tree.authority=="com.android.externalstorage.documents") {
                    root.substringAfter(':').split('/').filter { it.isNotBlank() }
                } else emptyList()
                val folder=if(parts.isEmpty()) {
                    val uri=Docs.buildDocumentUriUsingTree(tree,root)
                    contentResolver.query(uri,arrayOf(Doc.COLUMN_DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst()) it.getString(0) else null
                    } ?: "Phone"
                } else parts.last()
                walk(tree,root,parts.ifEmpty { listOf(folder) })
            }
        status("Connecting to PC…")
        val client = pinned(pin).createSocket() as SSLSocket
        socket = client
        client.use {
            client.soTimeout = 90000
            client.connect(java.net.InetSocketAddress(host,8765),8000)
            client.startHandshake()
            val out = client.outputStream.buffered()
            val input = client.inputStream.bufferedReader()
            fun send(s:String):String {
                out.write((s+"\n").toByteArray())
                out.flush()
                return input.readLine() ?: error("PC closed connection")
            }
            check(send(secret)=="OK")
            var saved = 0
            var skipped = 0
            val buffer = ByteArray(131072)
            val meter=TransferMeter(queue.sumOf {it.bytes})
            var done=0L
            for((index,entry) in queue.withIndex()) {
                        val (uri,parts,name,expected)=entry
                        val label="${index+1}/${queue.size} · $name"
                        meter.update(done,0,"Checking $label")?.let {status(it)}
                        val hash = MessageDigest.getInstance("SHA-256")
                        var size = 0L
                        checkNotNull(contentResolver.openInputStream(uri)).use { file ->
                            while(true) {
                                val n = file.read(buffer)
                                if(n<0) break
                                hash.update(buffer,0,n)
                                size += n
                            }
                        }
                        val digest=hash.digest().hex()
                        val meta = JSONObject().put("resume",true).put("folders",org.json.JSONArray(parts)).put("name",name).put("size",size).put("hash",digest)
                        val answer=send(meta.toString())
                        if(answer=="SKIP") skipped++
                        else {
                            check(answer=="SEND" || answer.startsWith("RESUME ")) {answer}
                            val offset=if(answer=="SEND") 0L else answer.substringAfter(" ").toLong()
                            check(offset in 0..size)
                            checkNotNull(contentResolver.openInputStream(uri)).use { file ->
                                var left=offset
                                while(left>0) {
                                    val skippedBytes=file.skip(left)
                                    if(skippedBytes==0L) { check(file.read()!=-1);left-- } else left-=skippedBytes
                                }
                                var sent=offset
                                while(sent<size) {
                                    check(driveHost()==host && !Thread.currentThread().isInterrupted)
                                    val count=file.read(buffer)
                                    check(count>0 && sent+count<=size)
                                    out.write(buffer,0,count)
                                    sent+=count
                                    meter.update(done+sent,count.toLong(),"Uploading $label")?.let {status(it)}
                                }
                            }
                            out.flush()
                            check(input.readLine()=="OK")
                            saved++
                        }
                        if(uri.authority!="com.android.externalstorage.documents" || name!=meta.getString("name") ||
                            name.substringAfterLast('.').lowercase() in setOf("mp4","mov","mkv","3gp","m4v","webm","avi","aac","wav","m4a","ogg","mp3","flac")){
                            prefs.edit().putString(sourceKey(prefs.getString("lastAccount","").orEmpty(),digest),uri.toString()).apply()
                        }
                        done+=expected
            }
            status("$saved saved, $skipped already on PC\n" + java.text.DateFormat.getDateTimeInstance().format(Date()))
        }
    }
}

