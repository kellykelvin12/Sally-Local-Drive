package com.example.localbackups

import android.content.Intent
import androidx.compose.ui.graphics.Color
import com.example.localbackups.ui.theme.accents
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

@Composable
fun Brand() {
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        Image(painterResource(R.drawable.drive_mark),"Sally Local Drive",Modifier.size(74.dp).clip(CircleShape))
        Column {
            Text("Sally Local Drive",style=MaterialTheme.typography.headlineSmall)
            Text("Developed by Sally Enterprises",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
fun DriveSettings(mode:String,onMode:(String)->Unit) {
    val ctx=LocalContext.current
    val raw=remember { ctx.resources.openRawResource(R.raw.sally_details).bufferedReader().use { it.readText() }.replace("\r","") }
    val defaults=raw.substringAfter("OPTIONAL DONATIONS").substringBefore("CONTACT AND SUPPORT").trim()
    val support=raw.substringAfter("CONTACT AND SUPPORT").trim()
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Brand()
        HorizontalDivider()
        Text("Appearance",style=MaterialTheme.typography.titleLarge)
        var color by remember { mutableStateOf(ctx.settings().getString("accent","Blue")) }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("System","Light","Dark").forEach { name ->
                FilterChip(mode==name,{onMode(name)},{Text(name)},Modifier.weight(1f))
            }
        }
        Text("Accent color",style=MaterialTheme.typography.titleMedium)
        Column {
            accents.entries.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    pair.forEach { (name,hue) ->
                        FilterChip(color==name,{
                            color=name
                            ctx.settings().edit().putString("accent",name).apply()
                        },{Text(name)},Modifier.weight(1f),leadingIcon={
                            Box(Modifier.size(18.dp).clip(CircleShape).background(Color.hsl(hue,.78f,.48f)))
                        },trailingIcon=if(color==name) {{Text("✓")}} else null)
                    }
                }
            }
        }
        AwaySettings()
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Support Sally Local Drive",style=MaterialTheme.typography.titleMedium)
                Text("Free to use. Donations are optional.")
                Button({open=!open}) {Text(if(open) "Hide donation options" else "Donate via M-PESA or PayPal")}
                if(open) {
                    SelectionContainer { Text(defaults) }
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.sally),"Sally Enterprises",Modifier.size(68.dp).clip(CircleShape))
            Text("Developer & support",style=MaterialTheme.typography.titleLarge)
        }
        SelectionContainer { Text("Sally Enterprises\n@sally_enterprises\n0796566434  ·  +254796566434") }
        val email=support.lineSequence().first { it.startsWith("Email") }.substringAfter("Email").trim()
        val urls=Regex("""https://\S+""").findAll(support).map { it.value }.toList()
        val links=listOf("WhatsApp","Telegram","Instagram","Website & free download").zip(urls)+Pair(email,"mailto:"+email)
        links.forEach { (title,url) ->
            OutlinedButton({
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url))) }.onFailure {
                    android.widget.Toast.makeText(ctx,url,android.widget.Toast.LENGTH_LONG).show()
                }
            },Modifier.fillMaxWidth()) {Text(title)}
        }
    }
}


