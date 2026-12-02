package app.lumora

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.*

class MediaListener : NotificationListenerService()

object Ext {
    var on by mutableStateOf(false); var perm by mutableStateOf(true); var playing by mutableStateOf(false)
    var title by mutableStateOf(""); var artist by mutableStateOf(""); var app by mutableStateOf("")
    var art by mutableStateOf<Bitmap?>(null); var artHue by mutableStateOf<Float?>(null)
    var ctl: MediaController? = null
    var log by mutableStateOf(listOf<String>()); private var last = ""
    fun load() { log = (St.sp.getString("xlog", "") ?: "").split("\n").filter { it.split("|", limit = 4).size == 4 } }
    fun add(a: String, t: String, ar: String) {
        val k = "$a|$t|$ar"; if (k == last) return; last = k
        val cl = { s: String -> s.replace("|", " ").replace("\n", " ") }
        log = (listOf("${System.currentTimeMillis()}|${cl(a)}|${cl(t)}|${cl(ar)}") + log).take(300)
        St.sp.edit().putString("xlog", log.joinToString("\n")).apply()
    }
}

fun pollExt(c: Context) {
    try {
        val msm = c.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val all = msm.getActiveSessions(ComponentName(c, MediaListener::class.java)).filter { it.packageName != c.packageName }
        Ext.perm = true
        val onlyYt = St.sp.getBoolean("onlyyt", true)
        val f = all.filter { !onlyYt || it.packageName.contains("youtube") }
        val s = f.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: f.firstOrNull()
        if (s == null) { Ext.on = false; Ext.playing = false; return }
        val m = s.metadata
        val t = m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val a = m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val b = m?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (b !== Ext.art) {
            Ext.art = b
            Ext.artHue = b?.let { val px = Bitmap.createScaledBitmap(it, 1, 1, true).getPixel(0, 0); val hsv = FloatArray(3); android.graphics.Color.colorToHSV(px, hsv); hsv[0] }
        }
        Ext.ctl = s; Ext.title = t; Ext.artist = a; Ext.playing = s.playbackState?.state == PlaybackState.STATE_PLAYING
        Ext.app = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(s.packageName, 0)).toString() } catch (e: Exception) { s.packageName }
        Ext.on = t.isNotBlank()
        if (Ext.on && Ext.playing) Ext.add(Ext.app, t, a)
    } catch (e: SecurityException) { Ext.perm = false; Ext.on = false } catch (e: Exception) {}
}

object Yt {
    var title by mutableStateOf(""); var artist by mutableStateOf(""); var art by mutableStateOf(""); var playing by mutableStateOf(false)
    var pending by mutableStateOf<String?>(null)
    var wv: WebView? = null
    fun js(s: String) { wv?.evaluateJavascript(s, null) }
    fun toggle() = js("(function(){var v=document.querySelector('video');if(v){v.paused?v.play():v.pause()}})()")
    fun next() = js("(function(){var n=document.querySelector('.next-button');if(n)n.click()})()")
    fun prev() = js("(function(){var n=document.querySelector('.previous-button');if(n)n.click()})()")
}

class YtBridge {
    @JavascriptInterface fun meta(t: String, a: String, art: String, p: Boolean) {
        Handler(Looper.getMainLooper()).post { Yt.title = t; Yt.artist = a; Yt.art = art; Yt.playing = p; if (p && t.isNotBlank()) Ext.add("YouTube Music", t, a) }
    }
}

const val YT_JS = "(function(){if(window._lm)return;window._lm=setInterval(function(){try{var m=navigator.mediaSession.metadata;var v=document.querySelector('video');if(!m||!v)return;var r=m.artwork&&m.artwork.length?m.artwork[m.artwork.length-1].src:'';LumoraBridge.meta(m.title||'',m.artist||'',r,!v.paused)}catch(e){}},1000)})();"

@android.annotation.SuppressLint("SetJavaScriptEnabled")
fun makeYt(c: Context): WebView = WebView(c).apply {
    settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
    settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")
    CookieManager.getInstance().setAcceptCookie(true); CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    addJavascriptInterface(YtBridge(), "LumoraBridge")
    webViewClient = object : WebViewClient() { override fun onPageFinished(view: WebView?, url: String?) { if (url?.contains("music.youtube.com") == true) view?.evaluateJavascript(YT_JS, null) } }
    Yt.wv = this
    loadUrl("https://music.youtube.com")
}

@Composable fun YtHost(active: Boolean, wv: WebView) = AndroidView({ wv },
    Modifier.then(if (active) Modifier.fillMaxSize().statusBarsPadding().padding(bottom = 160.dp) else Modifier.size(1.dp)).alpha(if (active) 1f else 0f))

@Composable fun ExtCard(open: () -> Unit) {
    val ext = Ext.on && Ext.title.isNotBlank(); val yt = !ext && Yt.title.isNotBlank()
    if (!ext && !yt) return
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).glass(26.dp).clickable(onClick = open).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(St.ac(0), St.ac(1))))) {
            if (ext) Ext.art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            else if (Yt.art.isNotBlank()) AsyncImage(Yt.art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Sub(if (ext) "Terdeteksi di ${Ext.app}" else "YouTube Music")
            Text(if (ext) Ext.title else Yt.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold); Sub(if (ext) Ext.artist else Yt.artist)
        }
        IconButton({ if (ext) Ext.ctl?.transportControls?.skipToPrevious() else Yt.prev() }) { Icon(Icons.Rounded.SkipPrevious, null) }
        IconButton({ if (ext) { if (Ext.playing) Ext.ctl?.transportControls?.pause() else Ext.ctl?.transportControls?.play() } else Yt.toggle() }) { Icon(if (if (ext) Ext.playing else Yt.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null) }
        IconButton({ if (ext) Ext.ctl?.transportControls?.skipToNext() else Yt.next() }) { Icon(Icons.Rounded.SkipNext, null) }
    }
}

@Composable fun ExtScreen(back: () -> Unit) {
    val c = LocalContext.current; val df = SimpleDateFormat("d MMM HH:mm", Locale("id"))
    Top("Terdeteksi dari YouTube", back)
    Grp { Item(Icons.Rounded.Lock, "Izin akses notifikasi", if (Ext.perm) "Aktif" else "Belum aktif, ketuk untuk memberi izin") { c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    Spacer(Modifier.height(12.dp))
    if (Ext.on && Ext.title.isNotBlank()) Column(Modifier.fillMaxWidth().glass().padding(16.dp)) {
        Text(Ext.title, fontWeight = FontWeight.Bold); Sub(Ext.artist + " • " + Ext.app)
        Row { IconButton({ Ext.ctl?.transportControls?.skipToPrevious() }) { Icon(Icons.Rounded.SkipPrevious, null) }
            IconButton({ if (Ext.playing) Ext.ctl?.transportControls?.pause() else Ext.ctl?.transportControls?.play() }) { Icon(if (Ext.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null) }
            IconButton({ Ext.ctl?.transportControls?.skipToNext() }) { Icon(Icons.Rounded.SkipNext, null) } }
    } else Sub("Belum ada musik terdeteksi. Putar lagu di YouTube Music, lalu kembali ke sini.")
    Sec("Paling sering")
    Ext.log.groupingBy { val p = it.split("|", limit = 4); p[2] + " — " + p[3] }.eachCount().entries.sortedByDescending { it.value }.take(5).forEach { e -> Row(Modifier.padding(8.dp)) { Text(e.key, Modifier.weight(1f), maxLines = 1); Text("${e.value}x") } }
    Sec("Riwayat terdeteksi")
    Ext.log.take(60).forEach { line -> val p = line.split("|", limit = 4)
        Row(Modifier.fillMaxWidth().clickable { Yt.pending = "https://music.youtube.com/search?q=" + Uri.encode(p[2] + " " + p[3]) }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(p[2], maxLines = 1, overflow = TextOverflow.Ellipsis); Sub(p[3] + " • " + p[1] + " • " + df.format(Date(p[0].toLongOrNull() ?: 0L))) }; Icon(Icons.Rounded.PlayArrow, null) } }
    if (Ext.log.isEmpty()) Sub("Belum ada riwayat")
}

@Composable fun YtSet(back: () -> Unit) {
    val c = LocalContext.current
    Top("YouTube dan deteksi", back)
    Grp { TgP("det", "Deteksi musik dari aplikasi lain", "Baca lagu yang sedang diputar di YouTube Music, YouTube, dan lainnya", true); TgP("onlyyt", "Hanya YouTube dan YouTube Music", "", true); TgP("artc", "Warna tema dari sampul lagu terdeteksi", "", true) }
    Hd("AKSES"); Grp { Item(Icons.Rounded.Lock, "Izin akses notifikasi", if (Ext.perm) "Aktif" else "Belum diberikan, ketuk untuk membuka pengaturan") { c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    Hd("AKUN YOUTUBE MUSIC"); Grp { Item(Icons.Rounded.Delete, "Keluar dari YouTube Music", "Hapus cookie dan data login di tab YouTube") { CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData(); Yt.wv?.loadUrl("https://music.youtube.com") } }
}

@Composable fun QueueScreen(back: () -> Unit) {
    val p = App.pl; var ver by remember { mutableIntStateOf(0) }
    Top("Antrean", back)
    key(ver) {
        for (i in 0 until p.mediaItemCount) { val m = p.getMediaItemAt(i)
            Row(Modifier.fillMaxWidth().clickable { p.seekTo(i, 0); p.play() }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}. ${m.mediaMetadata.title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (p.currentMediaItemIndex == i) FontWeight.Bold else FontWeight.Normal)
                IconButton({ p.removeMediaItem(i); ver++ }) { Icon(Icons.Rounded.Close, null) } } }
        if (p.mediaItemCount == 0) Sub("Antrean kosong")
    }
}

@Composable fun FloatBtn(ic: androidx.compose.ui.graphics.vector.ImageVector, f: () -> Unit) = Box(Modifier.size(52.dp).glass(26.dp).clickable(onClick = f), contentAlignment = Alignment.Center) { Icon(ic, null) }
