package com.example.localbackups

import android.content.Context
import android.net.*
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocket
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun Context.driveHost():String? {
    val cm=getSystemService(ConnectivityManager::class.java)
    val net=cm.getNetworkCapabilities(cm.activeNetwork) ?: return null
    val prefs=settings()
    val remote=prefs.getString("away","").orEmpty()
    val vpn=net.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    val wifi=net.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
        !net.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
    return selectRoute(prefs.getString("ip",null),remote,wifi,vpn,prefs.getBoolean("cell",false))
}

internal fun Context.requireDriveHost()=driveHost() ?: error("Use home Wi-Fi or check Away from home in Settings.")

@Composable
fun AwaySettings() {
    val ctx=LocalContext.current
    val prefs=ctx.settings()
    val scope=rememberCoroutineScope()
    var ip by remember { mutableStateOf(prefs.getString("away","").orEmpty()) }
    var enabled by remember { mutableStateOf(ip.isNotBlank()) }
    var cell by remember { mutableStateOf(prefs.getBoolean("cell",false)) }
    var note by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Text("Away from home",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Switch(enabled,{enabled=it;note=""
                    if(!it) {cell=false;prefs.edit().remove("away").remove("cell").apply()}
                })
            }
            if(!enabled) Text("Home Wi-Fi only. Remote access is optional.")
            else {
                Text("Pair at home first. Install Tailscale on the PC and phone, sign in to the same private network and connect both. Keep the PC awake. While connected, the app uses the VPN address.")
                TextButton({
                    runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,Uri.parse("https://tailscale.com/docs/how-to/quickstart"))) }
                }) {Text("Tailscale setup guide")}
                OutlinedTextField(ip,{ip=it.trim();note=""},label={Text("PC Tailscale IPv4 · 100.x.x.x")},singleLine=true)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(cell,{cell=it;note=""})
                    Text("Allow mobile data for files and automatic backups")
                }
                Text("Large transfers may incur data charges. Save changes below. Switching off remote access clears saved settings immediately.")
                Button({
                    prefs.edit().putString("away",ip).putBoolean("cell",cell).apply()
                    note="Saved. Checking connection…"
                    scope.launch {
                        note=try {
                            withContext(Dispatchers.IO) {
                                check(ctx.driveHost()==ip)
                                val code=prefs.getString("code","")!!.split("-")
                                check(code.size==2)
                                (pinned(code.first()).createSocket() as SSLSocket).use { s ->
                                    s.soTimeout=8000
                                    s.connect(InetSocketAddress(ip,8765),8000)
                                    s.startHandshake()
                                    s.outputStream.write((code.last()+"\n").toByteArray())
                                    check(s.inputStream.bufferedReader().readLine()=="OK")
                                }
                            }
                            "Connected to your paired PC over VPN"
                        } catch(e:Exception) {"Saved. Check pairing, VPN, data permission and PC address."}
                    }
                },enabled=tailIP(ip)) {Text("Save and test connection")}
                if(note.isNotBlank())Text(note)
            }
        }
    }
}
