package com.example.localbackups

import java.util.Date
import java.text.DateFormat
import java.util.Locale

class TransferMeter(private val total:Long) {
    private val start=System.currentTimeMillis()
    private var last=0L
    private var bytes=0L
    fun update(done:Long,chunk:Long,label:String):String? {
        val now=System.currentTimeMillis()
        bytes+=chunk
        if(now-last<550 && done<total)return null
        last=now
        val rate=bytes*1000.0/(now-start).coerceAtLeast(1)
        val remaining=(total-done).coerceAtLeast(0)
        val eta=when {
            remaining==0L -> "Confirming on PC…"
            bytes==0L || now-start<750 -> "Estimating time…"
            else -> {
                val secs=kotlin.math.ceil(remaining/rate).toLong()
                val finish=DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(now+secs*1000))
                val duration=if(secs>=60)"${secs/60} min ${secs%60} s" else "$secs s"
                String.format(Locale.getDefault(),"%.2f MB/s",rate/1000000)+" · ~$duration left · finish $finish"
            }
        }
        val percent=(done*100.0/total.coerceAtLeast(1)).toInt().coerceIn(0,100)
        return "$percent% · $label\n"+String.format(Locale.getDefault(),"%.1f / %.1f MB",done/1e6,total/1e6)+" · $eta"
    }
}
