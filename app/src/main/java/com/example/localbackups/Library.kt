package com.example.localbackups

import android.content.Context
import android.graphics.*
import android.net.*
import android.util.LruCache
import java.io.*
import java.net.InetSocketAddress
import java.security.MessageDigest
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

data class Remote(val id:String,val size:Long,val date:Long,val kind:String,val mime:String,
                  val path:String,val people:Map<String,String>,val keywords:String,val album:String,val favorite:Boolean) {
    val folder get()=path.substringBeforeLast('/',"")
    val name get() = path.substringAfterLast('/')
    val media get() = kind=="Photos" || kind=="Videos"
}

class Library(val context:Context,val team:Boolean=false) {
    private val slots=Semaphore(3)
    private val cache=object:LruCache<String,Bitmap>(16*1024*1024) {
        override fun sizeOf(key:String,value:Bitmap)=value.byteCount
    }
    private fun InputStream.line(max:Int=16384):String {
        val data=ByteArrayOutputStream()
        while(data.size()<max) {
            val n=read()
            check(n>=0) { "Connection closed. Check the code and restart the updated PC receiver." }
            if(n==10) return data.toString("UTF-8")
            data.write(n)
        }
        error("Invalid receiver reply")
    }
    private suspend fun <T> request(op:String,id:String="",name:String="",fields:JSONObject?=null,upload:File?=null,progress:((String)->Unit)?=null,read:suspend (InputStream)->T):T =
        withContext(Dispatchers.IO) {
            val prefs=context.settings()
            val code=prefs.getString("code","")!!.split("-")
            check(code.size==2) { "Set up your PC in Backup first." }
            val host=context.requireDriveHost()
            (pinned(code.first()).createSocket() as SSLSocket).use { socket ->
                socket.soTimeout=if(op=="studio") 180000 else 45000
                socket.connect(InetSocketAddress(host,8765),7000)
                socket.startHandshake()
                val input=socket.inputStream.buffered()
                val out=socket.outputStream
                out.write((code.last()+"\n").toByteArray())
                check(input.line()=="OK") { "Pair your device again" }
                out.write((JSONObject().put("op",op).put("id",id).put("name",name).put("fields",fields).put("team",team).put("bytes",upload?.length() ?: 0L).toString()+"\n").toByteArray())
                upload?.inputStream()?.use { src ->
                    val buffer=ByteArray(131072)
                    val meter=TransferMeter(upload.length())
                    var sent=0L
                    while(true) {
                        val n=src.read(buffer)
                        if(n<0)break
                        check(context.driveHost()==host) { "Connection changed. Retry upload." }
                        out.write(buffer,0,n)
                        sent+=n
                        meter.update(sent,n.toLong(),upload.name)?.let { progress?.invoke(it) }
                    }
                }
                out.flush()
                read(input)
            }
        }
    suspend fun studioCall(fields:JSONObject,upload:File?=null,progress:((String)->Unit)?=null)=request("studio",fields=fields,upload=upload,progress=progress) {
        val reply=JSONObject(it.line(32*1024*1024))
        check(!reply.has("error")) { reply.optString("error") }
        reply
    }
    suspend fun inventory():Map<Long,Set<String>> = request("inventory") { input ->
        val index=mutableMapOf<Long,MutableSet<String>>()
        while(true){
            currentCoroutineContext().ensureActive()
            val row=JSONObject(input.line())
            if(row.optBoolean("end"))break
            index.getOrPut(row.getLong("size")){mutableSetOf()}.add(row.getString("digest"))
        }
        index
    }
    var peopleStatus="People"
    suspend fun mark(file:Remote,op:String,value:String)=request(op,file.id,value) { check(JSONObject(it.line()).getBoolean("ok")) }
    suspend fun label(id:String,name:String)=request("label",id,name) { check(JSONObject(it.line()).getBoolean("ok")) }
    suspend fun face(id:String)=request("face",id) { stream ->
        val n=JSONObject(stream.line()).getInt("size")
        check(n in 1..200000)
        val bytes=ByteArray(n)
        DataInputStream(stream).readFully(bytes)
        BitmapFactory.decodeByteArray(bytes,0,n)
    }
    suspend fun list()=request("list") { stream ->
        val items=mutableListOf<Remote>()
        while(true) {
            currentCoroutineContext().ensureActive()
            val row=JSONObject(stream.line())
            if(row.optBoolean("end")) {
                peopleStatus=row.optString("status","People")
                break
            }
            val faces=row.optJSONObject("people") ?: JSONObject()
            items+=Remote(row.getString("id"),row.getLong("size"),row.getLong("date"),row.getString("kind"),row.getString("mime"),
                row.optString("path",row.getString("id").drop(25)),faces.keys().asSequence().associateWith { faces.getString(it) },row.optString("keywords"),row.optString("album"),row.optBoolean("favorite"))
        }
        items.sortedByDescending { it.date }
    }
    suspend fun image(file:Remote,large:Boolean):Bitmap? {
        val key=file.id
        if(!large) cache.get(key)?.let { return it }
        return slots.withPermit {
            request(if(large) "preview" else "thumb",key) { stream ->
                val count=JSONObject(stream.line()).optInt("size")
                if(count !in 1..12000000) return@request null
                val bytes=ByteArray(count)
                DataInputStream(stream).readFully(bytes)
                BitmapFactory.decodeByteArray(bytes,0,count)?.also { if(!large) cache.put(key,it) }
            }
        }
    }
    suspend fun download(file:Remote,progress:(Float)->Unit):File = downloads.withPermit {
        val dir=File(context.cacheDir,"views/"+file.id.take(24)).apply { mkdirs() }
        val target=File(dir,file.name)
        check(file.name !in listOf(".","..","") && target.canonicalFile.parentFile==dir.canonicalFile)
        if(withContext(Dispatchers.IO){target.isFile && target.length()==file.size && target.inputStream().use {sameBytes(it,file.size,file.id)}})return@withPermit target
        val temp=File(context.cacheDir,"partial-"+MessageDigest.getInstance("SHA-256").digest(file.id.toByteArray()).hex())
        val offset=temp.length().takeIf { it<=file.size } ?: 0L
        val route=context.requireDriveHost()
        request("get",file.id,fields=JSONObject().put("offset",offset)) { stream ->
            val reply=JSONObject(stream.line())
            check(reply.optLong("size",-1)==file.size) { "File changed. Refresh the library." }
            var total=reply.optLong("offset",0)
            check(total==0L || total==offset)
            val hash=MessageDigest.getInstance("SHA-256")
            val buffer=ByteArray(131072)
            if(total>0) temp.inputStream().use { old ->
                while(true) {
                    val n=old.read(buffer)
                    if(n<0)break
                    hash.update(buffer,0,n)
                }
            }
            FileOutputStream(temp,total>0).use { out ->
                while(total<file.size) {
                    currentCoroutineContext().ensureActive()
                    check(context.driveHost()==route) { "Connection changed. Retry to resume." }
                    val n=stream.read(buffer,0,minOf(buffer.size.toLong(),file.size-total).toInt())
                    check(n>0) { "Incomplete download. Retry to resume." }
                    hash.update(buffer,0,n)
                    out.write(buffer,0,n)
                    total+=n
                    progress(total.toFloat()/file.size)
                }
            }
            if(!hash.digest().hex().startsWith(if(file.id.length==129) file.id.take(64) else file.id.take(24))) {
                temp.delete()
                error("Damaged copy. Restore stopped.")
            }
            check(temp.renameTo(target)) { "Could not save preview" }
            target
        }
    }
    private companion object { val downloads=Semaphore(1) }
}
