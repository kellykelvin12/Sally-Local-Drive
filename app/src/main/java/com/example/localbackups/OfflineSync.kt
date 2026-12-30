package com.example.localbackups

import android.app.job.*
import android.content.*
import android.os.PersistableBundle
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

class OfflineSync:JobService() {
    private val jobs=mutableMapOf<Int,Job>()
    override fun onStopJob(p:JobParameters):Boolean {
        jobs.remove(p.jobId)?.cancel()
        return true
    }
    override fun onStartJob(p:JobParameters):Boolean {
        val f=File(p.extras.getString("file")!!)
        if(!f.isFile || !f.canonicalFile.toPathCompat(offlineFolder())) return false
        jobs[p.jobId]=CoroutineScope(Dispatchers.Main).launch {
            try {
                val text=withContext(Dispatchers.IO) { f.readText() }
                Library(applicationContext).studioCall(JSONObject().put("action","sync").put("digest",f.parentFile!!.name)
                    .put("filename",f.name).put("body",text))
                status("Synced "+f.name)
                jobFinished(p,false)
            } catch(e:Exception) {
                if(isActive) {status("Offline edit queued · "+f.name); jobFinished(p,true)}
            } finally {jobs.remove(p.jobId)}
        }
        return true
    }
    private fun File.toPathCompat(base:File)=path.startsWith(base.canonicalPath+File.separator)
    companion object {
        fun schedule(context:Context,file:File) {
            val job=JobInfo.Builder((file.path.hashCode() and 0x3fffffff)+100,ComponentName(context,OfflineSync::class.java))
                .setExtras(PersistableBundle().apply {putString("file",file.absolutePath)})
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build()
            context.getSystemService(JobScheduler::class.java).schedule(job)
            context.status("Offline edit queued · "+file.name)
        }
    }
}
