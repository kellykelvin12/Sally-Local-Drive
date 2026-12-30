package com.example.localbackups

import android.app.job.*
import android.content.*
import android.net.Uri
import android.os.*
import kotlinx.coroutines.*
import javax.net.ssl.SSLSocket
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.localbackups.ui.theme.LocalBackupsTheme

class MainActivity:ComponentActivity() {
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        val prefs = settings()
        val jobs = getSystemService(JobScheduler::class.java)
        if(!prefs.contains("account") && prefs.contains("code")) {
            jobs.cancel(1);jobs.cancel(2)
            prefs.edit().remove("code").apply()
            status("Pair again using a six-character code from your account.")
        }
        setContent {
            var mode by remember { mutableStateOf(prefs.getString("appearance","System")!!) }
            LocalBackupsTheme(darkTheme=when(mode) { "Dark" -> true; "Light" -> false; else -> isSystemInDarkTheme() }) {
                var ip by remember { mutableStateOf(prefs.getString("ip","")!!) }
                var code by remember { mutableStateOf("") }
                var account by remember { mutableStateOf(prefs.getString("account","")!!) }
                var checkPin by remember { mutableStateOf("") }
                var pairing by remember { mutableStateOf(false) }
                val scope=rememberCoroutineScope()
                var folders by remember { mutableStateOf(prefs.getStringSet("folders",emptySet())!!.toSet()) }
                var active by remember { mutableStateOf(jobs.getPendingJob(1)!=null) }
                var info by remember { mutableStateOf(prefs.getString("status","Ready to set up")!!) }
                DisposableEffect(Unit) {
                    val listener = SharedPreferences.OnSharedPreferenceChangeListener { p,_ -> info=p.getString("status","")!! }
                    prefs.registerOnSharedPreferenceChangeListener(listener)
                    onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
                }
                val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { u ->
                    if(u!=null) {
                        contentResolver.takePersistableUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        folders = folders + u.toString()
                        prefs.edit().putStringSet("folders",folders).apply()
                    }
                }

                fun start() {

                    status("Queued • waiting for an allowed connection")
                    fun job(id:Int) = JobInfo.Builder(id,ComponentName(this@MainActivity,BackupJob::class.java))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    jobs.schedule(job(1).setPeriodic(6*60*60*1000L).setPersisted(true).build())
                    jobs.schedule(job(2).setOverrideDeadline(0).build())
                    active=true
                }
                fun pair(pin:String="") {
                    val address=ip
                    val entered=code
                    pairing=true
                    scope.launch {
                        try {
                            val result=withContext(Dispatchers.IO) {
                                var found=""
                                try {
                                    (pinned(pin) {found=it}.createSocket() as SSLSocket).use { socket ->
                                        socket.soTimeout=12000
                                        socket.connect(java.net.InetSocketAddress(address,8765),8000)
                                        socket.startHandshake()
                                        check(pin.isNotEmpty() && pin==found)
                                        socket.outputStream.write(("PAIR "+entered+"\n").toByteArray())
                                        JSONObject(socket.inputStream.bufferedReader().readLine() ?: error("Update the PC receiver."))
                                    }
                                } catch(e:Exception) {
                                    if(pin.isBlank() && found.length==64) JSONObject().put("verify",found) else throw e
                                }
                            }
                            if(result.has("verify")) checkPin=result.getString("verify")
                            else {
                                check(!result.has("error")) {result.optString("error")}
                                val token=result.getString("token")
                                check(token.matches(Regex("[a-f0-9]{64}")))
                                val user=result.getString("name")
                                if(prefs.contains("lastAccount") && prefs.getString("lastAccount","")!=pin+":"+user) folders=emptySet()
                                check(user.matches(Regex("[a-z0-9][a-z0-9_-]{1,30}")))
                                account=user
                                prefs.edit().putString("account",account).putString("lastAccount",pin+":"+user).putString("ip",address)
                                    .putString("code",pin+"-"+token).putStringSet("folders",folders).apply()
                                code=""
                                status("Paired as "+account+". Open Gallery or choose folders to back up.")
                            }
                        } catch(e:Exception) {status(e.message ?: "Could not pair. Check the PC address.")}
                        finally {pairing=false}
                    }
                }
                val permission = rememberLauncherForActivityResult(RequestPermission()) {
                    if(it) pair() else status("Allow local network access to reach your PC.")
                }
                if(checkPin.isNotEmpty()) AlertDialog(onDismissRequest={checkPin=""},title={Text("Confirm this PC")},text={
                    Column {
                        Text(checkPin.take(8).uppercase(),style=MaterialTheme.typography.headlineMedium)
                        Text("Confirm only if these characters match the PC check displayed beside your account.")
                    }
                },confirmButton={TextButton({val p=checkPin;checkPin="";pair(p)}) {Text("Matches")}},
                    dismissButton={TextButton({checkPin=""}) {Text("Cancel")}})
                Surface(Modifier.fillMaxSize()) {
                    LibraryShell(mode,{mode=it; prefs.edit().putString("appearance",it).apply()}) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        Brand()
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(18.dp)) {
                                Text(if(active) "Automatic backups on" else "Backups off",style=MaterialTheme.typography.titleMedium)
                                info.substringBefore("% ·").toIntOrNull()?.let { pct ->
                                    LinearProgressIndicator(progress={pct/100f},modifier=Modifier.fillMaxWidth().padding(vertical=8.dp))
                                }
                                Text(info)
                            }
                        }
                        Text("Your PC",style=MaterialTheme.typography.titleLarge)
                        if(account.isBlank()) {
                            Text("Owner: click New code on Windows. Family members: sign in with your own account at the PC’s HTTPS address, then choose Family → New pairing code. Each phone needs its own code.")
                            OutlinedTextField(ip,{ip=it.trim()},Modifier.fillMaxWidth(),enabled=!pairing,label={Text("PC IPv4 address")},singleLine=true)
                            OutlinedTextField(code,{code=it.trim().uppercase().take(6)},Modifier.fillMaxWidth(),enabled=!pairing,label={Text("6-character code")},singleLine=true)
                            Button({
                                if(Build.VERSION.SDK_INT>=37) permission.launch("android.permission.ACCESS_LOCAL_NETWORK") else pair()
                            },Modifier.fillMaxWidth(),enabled=!pairing && android.util.Patterns.IP_ADDRESS.matcher(ip).matches() && code.length==6) {Text(if(pairing) "Connecting…" else "Pair device")}
                        } else {
                            Text("Signed in as "+account+"  ·  "+ip)
                            if(!active) TextButton({
                                account=""
                                prefs.edit().remove("code").remove("account").apply()
                                status("Pair this device to continue.")
                            }) {Text("Switch account or PC")}
                        }
                        Text("Phone folders",style=MaterialTheme.typography.titleLarge)
                        folders.forEach { s ->
                            Row {
                                Text(Uri.parse(s).lastPathSegment.orEmpty(),Modifier.weight(1f))
                                if(!active) TextButton(onClick={
                                    folders=folders-s
                                    prefs.edit().putStringSet("folders",folders).apply()
                                    contentResolver.releasePersistableUriPermission(Uri.parse(s),Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }) { Text("Remove") }
                            }
                        }
                        if(!active) OutlinedButton(onClick={picker.launch(null)}) { Text("+ Add folder") }
                        Text("Copies all files and subfolders on allowed networks about every 6 hours. Deleting a phone file leaves its PC copy intact.")
                        Button(onClick={start()},modifier=Modifier.fillMaxWidth(),enabled=folders.isNotEmpty() && account.isNotBlank()) {
                            Text(if(active) "Back up now" else "Enable and back up now")
                        }
                        if(active) TextButton(onClick={jobs.cancel(1);jobs.cancel(2);active=false;status("Paused")}) { Text("Pause and edit settings") }
                    }
                    }
                }
            }
        }
    }
}


