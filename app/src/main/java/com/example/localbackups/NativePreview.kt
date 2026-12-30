package com.example.localbackups

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import java.io.File

@Composable
fun NavigationStrip(index:Int,count:Int,back:()->Unit,move:(Int)->Unit,enabled:Boolean=true) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
        TextButton(back,enabled=enabled){Text("‹ Back")}
        if(index>=0 && count>1) {
            TextButton({move(index-1)},enabled=enabled && index>0){Text("‹ Prev")}
            Text("${index+1} / $count",style=MaterialTheme.typography.labelMedium)
            TextButton({move(index+1)},enabled=enabled && index<count-1){Text("Next ›")}
        }
    }
}

private fun readPicture(f:File):Bitmap {
    val o=BitmapFactory.Options().apply {inJustDecodeBounds=true}
    BitmapFactory.decodeFile(f.path,o)
    o.inJustDecodeBounds=false
    o.inSampleSize=1
    while(maxOf(o.outWidth,o.outHeight)/o.inSampleSize>2560)o.inSampleSize*=2
    return if(android.os.Build.VERSION.SDK_INT>=28)
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)){d,_,_->d.setTargetSampleSize(o.inSampleSize)}
    else checkNotNull(BitmapFactory.decodeFile(f.path,o))
}

@Composable
fun NativePreview(file:File,source:android.net.Uri?=null) = key(file.path,source) {
    val ext=file.extension.lowercase()
    var error by remember {mutableStateOf("")}
    var page by remember {mutableIntStateOf(0)}
    var pages by remember {mutableIntStateOf(0)}
    var bitmap by remember {mutableStateOf<Bitmap?>(null)}
    var text by remember {mutableStateOf<String?>(null)}
    val audio=ext in listOf("aac","m4a","mp3","wav","ogg","opus","flac","amr")
    val media=source!=null || audio || ext in listOf("mp4","3gp","webm","mov","mkv","avi","m4v","ts")
    if(!media) LaunchedEffect(page) {
        bitmap=null
        try {
            withContext(Dispatchers.IO) {
                when(ext) {
                    "jpg","jpeg","png","gif","bmp","webp","heic","heif","avif" -> bitmap=readPicture(file)
                    "pdf" -> PdfRenderer(ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                        pages=pdf.pageCount
                        pdf.openPage(page).use { p ->
                            val scale=2048f/maxOf(p.width,p.height)
                            bitmap=Bitmap.createBitmap((p.width*scale).toInt(),(p.height*scale).toInt(),Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE)
                                p.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                    "txt","md","csv","json","xml","log","html","kt","py","js","css","srt","yaml","ini","java","tsv" -> {
                        val buf=ByteArray(524288)
                        val n=file.inputStream().use {it.read(buf)}.coerceAtLeast(0)
                        text=String(buf,0,n,Charsets.UTF_8)+if(file.length()>n)"\n… Preview truncated" else ""
                    }
                    "zip" -> text=java.util.zip.ZipFile(file).use { archive ->
                        archive.entries().asSequence().take(500).joinToString("\n"){it.name.take(240)}
                    }
                    "docx","pptx","xlsx" -> text=officeText(file)
                    else -> error="No built-in preview for this file type."
                }
            }
        } catch(e:Exception){ensureActive();error="Cannot read this file. It may be protected or unsupported."}
    }
    Column(Modifier.fillMaxSize(),horizontalAlignment=Alignment.CenterHorizontally){
        Box(Modifier.fillMaxWidth().weight(1f),contentAlignment=Alignment.Center) {
            when {
                error.isNotEmpty() -> Text(error,Modifier.padding(16.dp))
                media -> {
                    if(audio)Text("♫  "+file.name,Modifier.padding(16.dp))
                    AndroidView(factory={ctx->VideoView(ctx).apply {
                        setMediaController(MediaController(ctx).also {it.setAnchorView(this)})
                        setOnErrorListener {_,_,_->error="This device cannot play this media format.";true}
                        if(source!=null)setVideoURI(source) else setVideoPath(file.path)
                        start()
                    }},modifier=Modifier.fillMaxSize(),onRelease={it.stopPlayback()},update={})
                }
                bitmap!=null -> key(page) {
                    var zoom by remember {mutableFloatStateOf(1f)}
                    var pos by remember {mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)}
                    val transform=rememberTransformableState {z,pan,_->
                        zoom=(zoom*z).coerceIn(1f,6f)
                        pos=if(zoom==1f)androidx.compose.ui.geometry.Offset.Zero else pos+pan
                    }
                    Image(bitmap!!.asImageBitmap(),file.name,Modifier.fillMaxSize().transformable(transform).graphicsLayer {
                        scaleX=zoom;scaleY=zoom;translationX=pos.x;translationY=pos.y
                    })
                }
                text!=null -> Text(text!!,Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp))
                else -> CircularProgressIndicator()
            }
        }
        if(pages>1) Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton({page--},enabled=page>0){Text("Previous page")}
            Text("${page+1}/$pages")
            TextButton({page++},enabled=page+1<pages){Text("Next page")}
        }
    }
}

@Composable
fun LocalViewer(files:List<File>,initial:File,close:()->Unit) {
    var current by remember(initial){mutableStateOf(initial)}
    BackHandler(onBack=close)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=12.dp)) {
        NavigationStrip(files.indexOf(current),files.size,close,{current=files[it]})
        Text(current.name,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
        NativePreview(current)
    }
}

private fun officeText(file:File):String=java.util.zip.ZipFile(file).use { archive ->
    val body=StringBuilder()
    var remaining=8_000_000L
    val names=archive.entries().asSequence().filter {
        it.name=="word/document.xml" || it.name=="xl/sharedStrings.xml" ||
        it.name.matches(Regex("ppt/slides/slide[0-9]+[.]xml")) || it.name.matches(Regex("xl/worksheets/sheet[0-9]+[.]xml"))
    }.take(80).toList().sortedBy {it.name.filter(Char::isDigit).toIntOrNull() ?: 0}
    for(entry in names) {
        if(entry.size !in 1L..remaining || body.length>180000)break
        remaining-=entry.size
        archive.getInputStream(entry).use { input ->
            val parser=android.util.Xml.newPullParser()
            parser.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_DOCDECL,false)
            parser.setInput(input,null)
            while(parser.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT && body.length<180000) {
                if(parser.eventType==2 && parser.name in listOf("t","v"))body.append(parser.nextText().take(16000)).append(" ")
                else if(parser.eventType==3 && parser.name in listOf("p","row","si"))body.appendLine()
            }
        }
        body.appendLine()
    }
    "Text preview · formatting and formulas may differ\n\n"+body.toString().ifBlank { "No readable text." }
}
