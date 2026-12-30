package com.example.localbackups

internal fun tailIP(ip:String):Boolean {
    val parts=ip.split(".")
    return parts.size==4 && parts.all { (it.toIntOrNull() ?: -1) in 0..255 && it.toInt().toString()==it } &&
        parts[0]=="100" && parts[1].toInt() in 64..127
}

internal fun selectRoute(home:String?,away:String,wifi:Boolean,vpn:Boolean,allowMobile:Boolean):String? {
    if(vpn && tailIP(away) && (wifi || allowMobile)) return away
    return home.takeIf { wifi }
}
