package com.example.localbackups.ui.theme

import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.example.localbackups.settings

val accents=linkedMapOf("Blue" to 217f,"Teal" to 174f,"Green" to 137f,"Violet" to 264f,"Rose" to 340f,"Orange" to 22f)

@Composable
fun LocalBackupsTheme(darkTheme:Boolean=isSystemInDarkTheme(),content:@Composable ()->Unit) {
    val prefs=LocalContext.current.settings()
    var accent by remember {mutableStateOf(prefs.getString("accent","Blue"))}
    DisposableEffect(prefs) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { p,k ->
            if(k=="accent") accent=p.getString(k,"Blue")
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {prefs.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    val colors=remember(accent,darkTheme) {
        val hue=accents[accent] ?: 217f
        fun tone(s:Float,light:Float,dark:Float)=Color.hsl(hue,s,if(darkTheme)dark else light)
        val base=if(darkTheme) darkColorScheme() else lightColorScheme()
        val primary=tone(.80f,if(hue in 120f..180f).28f else .405f,.78f)
        val ink=tone(.43f,.16f,.95f)
        val paper=tone(.32f,.98f,.09f)
        val muted=tone(.24f,.35f,.8f)
        val contrast=tone(.68f,1f,.11f)
        val soft=tone(.55f,.90f,.25f)
        base.copy(primary=primary,onPrimary=contrast,primaryContainer=soft,onPrimaryContainer=ink,
            secondary=primary,onSecondary=contrast,secondaryContainer=soft,onSecondaryContainer=ink,
            tertiary=primary,onTertiary=contrast,tertiaryContainer=soft,onTertiaryContainer=ink,
            surface=paper,onSurface=ink,background=paper,onBackground=ink,surfaceTint=primary,
            surfaceVariant=soft,onSurfaceVariant=muted,surfaceContainerLowest=tone(.3f,1f,.06f),
            surfaceContainerLow=tone(.32f,.96f,.12f),surfaceContainer=tone(.35f,.94f,.15f),
            surfaceContainerHigh=tone(.37f,.92f,.18f),surfaceContainerHighest=tone(.38f,.90f,.21f),
            outline=tone(.22f,.47f,.62f),outlineVariant=tone(.25f,.80f,.35f),
            inverseSurface=ink,inverseOnSurface=paper,inversePrimary=tone(.75f,.79f,.31f))
    }
    MaterialTheme(colorScheme=colors,typography=Typography,content=content)
}
