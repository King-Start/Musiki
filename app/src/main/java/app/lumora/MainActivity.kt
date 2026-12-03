package app.lumora

import android.Manifest
import android.app.Application
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.Equalizer as Eq
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

private object Ui {
    private val dark get() = St.mode == 2
    val background get() = if (dark) Color(0xFF101114) else Color(0xFFF4F5F8)
    val surface get() = if (dark) Color(0xFF1C1D21) else Color.White
    val tile get() = if (dark) Color(0xFF292A2F) else Color(0xFFE9EBF0)
    val text get() = if (dark) Color(0xFFF5F5F7) else Color(0xFF17181C)
    val secondary get() = if (dark) Color(0xFFB3B5BC) else Color(0xFF62656D)
    val line get() = if (dark) Color(0xFF37383E) else Color(0xFFE4E5E9)
    val active get() = if (dark) Color(0xFFF5F5F7) else Color(0xFF17181C)
    val onActive get() = if (dark) Color(0xFF17181C) else Color.White
    val accent get() = Color(0xFF9B83E8)
}

class App : Application() {
    companion object { lateinit var pl: ExoPlayer }
    override fun onCreate() {
        super.onCreate()
        pl = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
    }
}

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    override fun onCreate() {
        super.onCreate()
        session = MediaSession.Builder(this, App.pl).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session
    override fun onDestroy() {
        session?.release()
        super.onDestroy()
    }
}

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        St.init(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        setContent { Lumora() }
    }
}

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val dur: Long,
    val videoId: String,
    val artUrl: String
)
data class LocalPlaylist(val id: String = UUID.randomUUID().toString(), val name: String, val songIds: List<String> = emptyList())

private var eqObj: Eq? = null

object St {
    lateinit var sp: android.content.SharedPreferences
    var mode by mutableIntStateOf(0)
    var likes by mutableStateOf(setOf<String>())
    var hist by mutableStateOf(listOf<String>())
    var playlists by mutableStateOf(listOf<LocalPlaylist>())
    var cachedTracks by mutableStateOf(listOf<Song>())
    var sleepAt by mutableLongStateOf(0L)

    fun init(context: Context) {
        sp = context.getSharedPreferences("l", Context.MODE_PRIVATE)
        mode = sp.getInt("mode", 0)
        likes = sp.getStringSet("likes", emptySet())?.toSet().orEmpty()
        hist = sp.getString("hist", "").orEmpty().split(",").filter { it.isNotEmpty() }
        playlists = runCatching {
            val data = JSONArray(sp.getString("playlists", "[]"))
            List(data.length()) { i ->
                val item = data.getJSONObject(i)
                val ids = item.optJSONArray("songs") ?: JSONArray()
                LocalPlaylist(
                    item.optString("id", UUID.randomUUID().toString()),
                    item.optString("name", "Playlist"),
                    List(ids.length()) { j -> ids.optString(j) }
                )
            }
        }.getOrDefault(emptyList())
        cachedTracks = runCatching {
            val data = JSONArray(sp.getString("cached_tracks", "[]"))
            List(data.length()) { i -> songFromJson(data.getJSONObject(i)) }
        }.getOrDefault(emptyList())
    }

    fun save() {
        val savedPlaylists = JSONArray().apply {
            playlists.forEach { playlist ->
                put(JSONObject().put("id", playlist.id).put("name", playlist.name).put("songs", JSONArray(playlist.songIds)))
            }
        }
        val savedTracks = JSONArray().apply { cachedTracks.forEach { put(songToJson(it)) } }
        sp.edit()
            .putInt("mode", mode)
            .putStringSet("likes", likes)
            .putString("hist", hist.joinToString(","))
            .putString("playlists", savedPlaylists.toString())
            .putString("cached_tracks", savedTracks.toString())
            .apply()
    }

    fun record(id: String) {
        hist = (listOf(id) + hist.filterNot { it == id }).take(300)
        save()
    }
    fun cache(song: Song) {
        cachedTracks = (listOf(song) + cachedTracks.filterNot { it.id == song.id }).take(500)
        save()
    }
    fun like(song: Song) {
        val id = song.id.toString()
        likes = if (id in likes) likes - id else likes + id
        cache(song)
    }
    fun createPlaylist(name: String) {
        playlists = playlists + LocalPlaylist(name = name.trim())
        save()
    }
    fun addToPlaylist(playlistId: String, song: Song) {
        cache(song)
        val id = song.id.toString()
        playlists = playlists.map { playlist ->
            if (playlist.id == playlistId && id !in playlist.songIds) playlist.copy(songIds = playlist.songIds + id) else playlist
        }
        save()
    }
    fun deletePlaylist(playlistId: String) {
        playlists = playlists.filterNot { it.id == playlistId }
        save()
    }
    private fun songToJson(song: Song) = JSONObject()
        .put("id", song.id).put("title", song.title).put("artist", song.artist)
        .put("album", song.album).put("dur", song.dur).put("videoId", song.videoId).put("artUrl", song.artUrl)
    private fun songFromJson(item: JSONObject) = Song(
        item.optLong("id"), item.optString("title"), item.optString("artist"),
        item.optString("album"), item.optLong("dur"), item.optString("videoId"), item.optString("artUrl")
    )
}

private class PlaybackUi {
    var playing by mutableStateOf(false)
    var mediaId by mutableStateOf("")
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(1L)
}

@Composable
private fun rememberPlaybackUi(): PlaybackUi {
    val state = remember { PlaybackUi() }
    DisposableEffect(Unit) {
        val player = App.pl
        fun sync() {
            state.playing = player.isPlaying
            state.mediaId = player.currentMediaItem?.mediaId.orEmpty()
            state.shuffle = player.shuffleModeEnabled
            state.repeat = player.repeatMode
            state.duration = player.duration.coerceAtLeast(1L)
            state.position = player.currentPosition
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = sync()
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                mediaItem?.mediaId?.let(St::record)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) OnlinePlayback.next()
            }
            override fun onPlayerError(error: PlaybackException) {
                OnlinePlayback.reportPlaybackError(error.message)
            }
        }
        player.addListener(listener)
        sync()
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            if (App.pl.isPlaying) state.position = App.pl.currentPosition
            delay(if (App.pl.isPlaying) 500 else 1_500)
        }
    }
    return state
}

private fun playSongs(list: List<Song>, index: Int) = OnlinePlayback.play(list, index)
private fun formatTime(ms: Long): String = "%d:%02d".format(ms / 60_000, (ms / 1_000) % 60)

@Composable
private fun Cover(song: Song?, modifier: Modifier = Modifier, radius: Dp = 14.dp) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(Ui.tile), contentAlignment = Alignment.Center) {
        if (song?.artUrl?.isNotBlank() == true) {
            AsyncImage(
                model = song.artUrl,
                contentDescription = song.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Ui.secondary, modifier = Modifier.size(30.dp))
        }
    }
}

@Composable
private fun PageTitle(title: String, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ui.text, modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ui.text, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = { onAction?.invoke() }, contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text(action, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun FilterPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        Modifier.padding(end = 8.dp).clip(shape)
            .background(if (selected) Ui.active else Ui.surface)
            .border(if (selected) 0.dp else 1.dp, if (selected) Ui.active else Ui.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = if (selected) Ui.onActive else Ui.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TrackCard(song: Song, onClick: () -> Unit, width: Dp = 142.dp) {
    Column(Modifier.width(width).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Cover(song, Modifier.fillMaxSize(), 16.dp)
            Box(
                Modifier.align(Alignment.BottomEnd).padding(8.dp).size(38.dp).shadow(4.dp, CircleShape)
                    .clip(CircleShape).background(Color(0xEE17181C)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "Putar ${song.title}", tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        Text(song.title, modifier = Modifier.padding(top = 7.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 12.sp)
    }
}

@Composable
private fun TrackRow(song: Song, onClick: () -> Unit, onLike: () -> Unit = { St.like(song) }) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Cover(song, Modifier.size(52.dp), 10.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                buildString {
                    append(song.artist)
                    if (song.dur > 0) append(" · ${formatTime(song.dur)}")
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 12.sp
            )
        }
        IconButton(onClick = onLike, modifier = Modifier.size(42.dp)) {
            Icon(
                if (song.id.toString() in St.likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = if (song.id.toString() in St.likes) "Hapus dari disukai" else "Sukai",
                tint = if (song.id.toString() in St.likes) Color(0xFFDB3156) else Ui.text,
                modifier = Modifier.size(21.dp)
            )
        }
        Icon(Icons.Rounded.MoreVert, contentDescription = "Opsi", tint = Ui.secondary, modifier = Modifier.padding(horizontal = 2.dp).size(20.dp))
    }
}

@Composable
private fun SongRail(title: String, songs: List<Song>, onPlay: (List<Song>, Int) -> Unit, action: String? = null) {
    if (songs.isEmpty()) return
    SectionHeader(title, action)
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(end = 4.dp)
    ) {
        itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
            TrackCard(song, { onPlay(songs, index) })
        }
    }
}

@Composable
private fun SongGrid(songs: List<Song>, onPlay: (List<Song>, Int) -> Unit) {
    songs.take(9).chunked(3).forEachIndexed { rowIndex, rowSongs ->
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            rowSongs.forEach { song ->
                val index = songs.indexOf(song)
                Column(Modifier.weight(1f).clickable { onPlay(songs, index) }) {
                    Cover(song, Modifier.fillMaxWidth().aspectRatio(1f), 14.dp)
                    Text(song.title, modifier = Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 11.sp)
                }
            }
            repeat(3 - rowSongs.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun HomeScreen(
    songs: List<Song>,
    feedSections: List<FeedSection>,
    feedChips: List<FeedChip>,
    loading: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onSearch: () -> Unit,
    onChipSelected: (FeedChip) -> Unit
) {
    var mood by remember(feedChips) { mutableStateOf(feedChips.firstOrNull()?.title ?: "Santai") }
    val listState = rememberLazyListState()
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when {
        hour < 11 -> "Selamat pagi"
        hour < 15 -> "Selamat siang"
        hour < 18 -> "Selamat sore"
        else -> "Selamat malam"
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 180.dp)
    ) {
        item(key = "home-header") {
            PageTitle("Beranda") { IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "Cari", tint = Ui.text) } }
            Text(greeting, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Ui.text, modifier = Modifier.padding(start = 2.dp, top = 2.dp, bottom = 14.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                val chips = feedChips.ifEmpty { listOf("Santai", "Perjalanan", "Energik", "Tidur", "Fokus", "Semangat").map { FeedChip(it, "") } }
                chips.forEach { chip ->
                    FilterPill(chip.title, mood == chip.title) {
                        mood = chip.title
                        if (chip.params.isNotBlank()) onChipSelected(chip)
                    }
                }
            }
        }
        if (songs.isEmpty()) {
            item(key = "home-empty") {
                Box(Modifier.fillMaxWidth().padding(top = 36.dp), contentAlignment = Alignment.Center) {
                    Text(if (loading) "Memuat katalog musik…" else "Katalog belum tersedia. Periksa koneksi internet dan coba lagi.", color = Ui.secondary)
                }
            }
        } else {
            item(key = "home-featured") {
                SectionHeader("Andalanmu")
                SongGrid(songs, onPlay)
            }
            val catalogSections = feedSections.filter { it.songs.isNotEmpty() }
            itemsIndexed(catalogSections, key = { index, section -> "feed:${section.title}:$index" }) { _, section ->
                SongRail(section.title, section.songs, onPlay, "Lihat semua")
            }
            val mixTracks = songs.take(6)
            if (mixTracks.isNotEmpty()) {
                item(key = "home-mixes") {
                    SectionHeader("Mix untukmu", "Lihat semua")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        itemsIndexed(mixTracks, key = { _, song -> "mix:${song.videoId}" }) { index, song ->
                            Column(Modifier.width(126.dp).clickable { onPlay(mixTracks, index) }) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                                    Cover(song, Modifier.fillMaxSize(), 18.dp)
                                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(48.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))))
                                    Text("Lumora Mix", Modifier.align(Alignment.BottomStart).padding(9.dp), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                            }
                        }
                    }
                }
            }
            item(key = "home-new-releases") { SongRail("Rilis baru", songs.take(12), onPlay, "Lihat semua") }
            item(key = "home-favorites") { SongRail("Favorit untuk diputar lagi", songs.drop(4).ifEmpty { songs }.take(12), onPlay, "Putar semua") }
            val dailyTracks = songs.drop(8).ifEmpty { songs }.take(12)
            item(key = "home-daily-header") { SectionHeader("Lagu untukmu", "Putar semua") }
            itemsIndexed(dailyTracks, key = { _, song -> "daily:${song.videoId}" }) { index, song ->
                TrackRow(song, { onPlay(dailyTracks, index) })
            }
            item(key = "home-popular") { SongRail("Pilihan populer", songs.reversed().take(12), onPlay) }
        }
    }
}

@Composable
private fun BrowseRow(hit: BrowseHit, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(54.dp).clip(if (hit.kind == "Artis") CircleShape else RoundedCornerShape(10.dp)).background(Ui.tile), contentAlignment = Alignment.Center) {
            if (!hit.thumbnail.isNullOrBlank()) AsyncImage(hit.thumbnail, contentDescription = hit.title, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Rounded.MusicNote, null, tint = Ui.secondary)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(listOf(hit.kind, hit.subtitle).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = "Buka ${hit.title}", tint = Ui.secondary)
    }
}

@Composable
private fun SearchScreen(
    onPlay: (List<Song>, Int) -> Unit,
    searchOnline: suspend (String, String) -> List<BrowseHit>,
    moodGenres: List<BrowseHit>,
    onOpenHit: (BrowseHit) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<BrowseHit>()) }
    var loading by remember { mutableStateOf(false) }
    var filter by remember { mutableIntStateOf(0) }
    val categories = listOf("Semua", "Lagu", "Artis", "Album", "Playlist", "Podcast")
    val category = categories[filter]
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            query = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
        }
    }

    LaunchedEffect(query, category) {
        val term = query.trim()
        if (term.length < 2) {
            results = emptyList()
            loading = false
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        results = searchOnline(term, category)
        loading = false
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp)) {
        PageTitle("Cari")
        Row(
            Modifier.fillMaxWidth().clip(CircleShape).background(Ui.surface).border(1.dp, Ui.line, CircleShape).padding(horizontal = 15.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = Ui.secondary)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Cari lagu, album, atau artis", color = Ui.secondary, fontSize = 15.sp)
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Ui.text, fontSize = 15.sp)
                )
            }
            if (query.isNotEmpty()) IconButton(onClick = { query = "" }, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian", tint = Ui.secondary, modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = {
                runCatching {
                    voiceLauncher.launch(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ucapkan lagu, album, atau artis")
                    )
                }
            }, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Mic, contentDescription = "Cari dengan suara", tint = Ui.text, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            categories.forEachIndexed { index, label -> FilterPill(label, filter == index) { filter = index } }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(bottom = 160.dp)) {
            if (query.trim().length < 2) {
                item(key = "search-explore") {
                    SectionHeader("Chart populer")
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFF4C42A8), Color(0xFFDB557D))))
                                .clickable { onOpenHit(BrowseHit("FEmusic_charts", "Chart", "Chart musik", "Lagu populer", null)) }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.CenterStart
                        ) { Text("Chart musik · lihat lagu populer", color = Color.White, fontWeight = FontWeight.SemiBold) }
                    }
                    SectionHeader("Mood & genre")
                    val actualCategories = moodGenres.take(24)
                    val browseItems = actualCategories.chunked(2)
                    if (actualCategories.isNotEmpty()) browseItems.forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { categoryItem ->
                                Box(
                                    Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(12.dp)).background(Ui.surface)
                                        .clickable { onOpenHit(categoryItem) }.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    Column {
                                        Text(categoryItem.title, color = Ui.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(categoryItem.subtitle, color = Ui.secondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    else listOf("Pop", "Dangdut", "Hip-hop", "Rock", "Indie", "Santai", "Semangat", "Galau", "Akustik", "K-Pop", "Jazz", "Fokus").chunked(2).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { genre ->
                                Box(Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(12.dp)).background(Ui.surface).clickable { query = genre }.padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                                    Text(genre, color = Ui.text, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                    Text("Cari katalog musik streaming", color = Ui.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 14.dp))
                }
            } else {
                val playable = results.mapNotNull { it.song }
                item(key = "search-results-header") {
                    SectionHeader(if (loading) "Mencari…" else "Hasil · $category", if (playable.isNotEmpty()) "Putar semua" else null) {
                        if (playable.isNotEmpty()) onPlay(playable, 0)
                    }
                    if (loading && results.isEmpty()) Text("Mencari di katalog streaming…", color = Ui.secondary)
                    else if (!loading && results.isEmpty()) Text("Tidak ada hasil. Coba kata kunci lain.", color = Ui.secondary)
                }
                items(results, key = { hit -> "${hit.kind}:${hit.id}" }) { hit ->
                    BrowseRow(hit) {
                        val song = hit.song
                        if (song != null) {
                            val index = playable.indexOfFirst { it.videoId == song.videoId }.coerceAtLeast(0)
                            onPlay(playable, index)
                        } else onOpenHit(hit)
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogDetailScreen(
    hit: BrowseHit,
    songs: List<Song>,
    loading: Boolean,
    onPlay: (List<Song>, Int) -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 165.dp)
    ) {
        item(key = "catalog-header:${hit.kind}:${hit.id}") {
            PageTitle(hit.kind) { IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Ui.text) } }
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(210.dp).clip(if (hit.kind == "Artis") CircleShape else RoundedCornerShape(18.dp)).background(Ui.tile), contentAlignment = Alignment.Center) {
                    if (!hit.thumbnail.isNullOrBlank()) AsyncImage(hit.thumbnail, hit.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Rounded.MusicNote, null, tint = Ui.secondary, modifier = Modifier.size(52.dp))
                }
            }
            Text(hit.title, color = Ui.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(hit.kind, hit.subtitle).filter { it.isNotBlank() }.joinToString(" · "), color = Ui.secondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 15.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { if (songs.isNotEmpty()) onPlay(songs, 0) }, enabled = songs.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = Ui.active)) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Ui.onActive); Text("Putar", color = Ui.onActive)
                }
                OutlinedButton(onClick = { if (songs.isNotEmpty()) onPlay(songs.shuffled(), 0) }, enabled = songs.isNotEmpty()) {
                    Icon(Icons.Rounded.Shuffle, null, tint = Ui.text); Text("Acak", color = Ui.text)
                }
            }
            SectionHeader(if (songs.isEmpty()) "Lagu" else "Lagu · ${songs.size}")
            when {
                loading -> Text("Memuat katalog streaming…", color = Ui.secondary)
                songs.isEmpty() -> Text("Daftar lagu belum tersedia untuk item ini.", color = Ui.secondary)
            }
        }
        itemsIndexed(songs, key = { _, song -> song.videoId }) { index, song ->
            TrackRow(song, { onPlay(songs, index) })
        }
    }
}

@Composable
private fun PlaylistCard(playlist: LocalPlaylist, count: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(62.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF7755C8), Color(0xFFE66A97)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.QueueMusic, contentDescription = null, tint = Color.White, modifier = Modifier.size(30.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(playlist.name, color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Playlist · $count lagu", color = Ui.secondary, fontSize = 12.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Ui.secondary)
    }
}

@Composable
private fun LibraryScreen(
    songs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit,
    onCreatePlaylist: () -> Unit,
    onOpenPlaylist: (LocalPlaylist) -> Unit,
    onOpenHistory: () -> Unit
) {
    var selected by remember { mutableIntStateOf(0) }
    val tabs = listOf("Semua", "Playlist", "Lagu", "Album", "Artis")
    val liked = songs.filter { it.id.toString() in St.likes }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp)) {
        PageTitle("Pustaka") {
            IconButton(onClick = onCreatePlaylist) { Icon(Icons.Rounded.Add, "Playlist baru", tint = Ui.text) }
            IconButton(onClick = onOpenHistory) { Icon(Icons.Rounded.History, "Riwayat", tint = Ui.text) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
            tabs.forEachIndexed { index, label -> FilterPill(label, selected == index) { selected = index } }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(bottom = 158.dp)) {
            when (selected) {
                0 -> {
                    item(key = "library-collections") {
                        SectionHeader("Koleksi")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CollectionTile("Lagu disukai", "${St.likes.size} lagu", Icons.Rounded.Favorite, Modifier.weight(1f)) {
                                if (liked.isNotEmpty()) onPlay(liked, 0)
                            }
                            CollectionTile("Baru diputar", "Riwayat streaming", Icons.Rounded.History, Modifier.weight(1f), onOpenHistory)
                        }
                        SectionHeader("Playlist", "Baru")
                        if (St.playlists.isEmpty()) Text("Playlist yang kamu buat akan muncul di sini.", color = Ui.secondary, fontSize = 13.sp)
                    }
                    items(St.playlists, key = { playlist -> playlist.id }) { playlist ->
                        PlaylistCard(playlist, playlist.songIds.size) { onOpenPlaylist(playlist) }
                    }
                    if (St.cachedTracks.isNotEmpty()) {
                        item(key = "library-cached-header") { SectionHeader("Lagu streaming tersimpan") }
                        val cached = St.cachedTracks.take(12)
                        itemsIndexed(cached, key = { _, song -> "cached:${song.videoId}" }) { index, song -> TrackRow(song, { onPlay(cached, index) }) }
                    }
                }
                1 -> {
                    item(key = "library-playlist-action") {
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = onCreatePlaylist) { Icon(Icons.Rounded.Add, null, tint = Ui.text); Text("Playlist baru", color = Ui.text) }
                        }
                        if (St.playlists.isEmpty()) Text("Buat playlist untuk menyimpan lagu streaming.", color = Ui.secondary)
                    }
                    items(St.playlists, key = { playlist -> playlist.id }) { playlist -> PlaylistCard(playlist, playlist.songIds.size) { onOpenPlaylist(playlist) } }
                }
                2 -> {
                    val list = St.cachedTracks.distinctBy { it.id }
                    if (list.isEmpty()) item(key = "library-tracks-empty") { Text("Lagu streaming yang pernah diputar atau disukai akan muncul di sini.", color = Ui.secondary) }
                    itemsIndexed(list, key = { _, song -> song.videoId }) { index, song -> TrackRow(song, { onPlay(list, index) }) }
                }
                3, 4 -> {
                    val groups = if (selected == 3) songs.filter { it.album.isNotBlank() }.groupBy { it.album } else songs.groupBy { it.artist }
                    if (groups.isEmpty()) item(key = "library-groups-empty") { Text("Belum ada data untuk ditampilkan.", color = Ui.secondary) }
                    items(groups.entries.toList(), key = { entry -> "${selected}:${entry.key}" }) { entry ->
                        val name = entry.key
                        val tracks = entry.value
                        Row(Modifier.fillMaxWidth().clickable { onPlay(tracks, 0) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(tracks.firstOrNull(), Modifier.size(54.dp), if (selected == 4) 27.dp else 10.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(name, color = Ui.text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${tracks.size} lagu", color = Ui.secondary, fontSize = 12.sp)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = Ui.secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollectionTile(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).background(Ui.surface).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Icon(icon, contentDescription = null, tint = Ui.text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, color = Ui.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        Text(subtitle, color = Ui.secondary, fontSize = 11.sp)
    }
}

@Composable
private fun ProfileScreen(onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp).padding(bottom = 170.dp)) {
        PageTitle("Kamu")
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0xFF7355C8)), contentAlignment = Alignment.Center) {
                Text("L", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text("Lumora", color = Ui.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Musik streaming untukmu", color = Ui.secondary, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        ProfileGroup {
            ProfileRow(Icons.Rounded.History, "Riwayat", "Lagu streaming yang baru diputar") { onOpen("hist") }
            ProfileRow(Icons.Rounded.BarChart, "Statistik & recap", "Ringkasan kebiasaan mendengarkan") { onOpen("stat") }
        }
        Spacer(Modifier.height(12.dp))
        ProfileGroup {
            ProfileRow(Icons.Rounded.Equalizer, "Ekualiser", "Sesuaikan karakter suara") { onOpen("eq") }
            ProfileRow(Icons.Rounded.Palette, "Tampilan", "Tema dan warna aplikasi") { onOpen("look") }
            ProfileRow(Icons.Rounded.Bedtime, "Pemutaran", "Timer tidur dan kecepatan") { onOpen("pb") }
        }
        Spacer(Modifier.height(12.dp))
        ProfileGroup {
            ProfileRow(Icons.Rounded.Info, "Tentang Lumora", "Versi 1.2") { onOpen("abt") }
        }
    }
}

@Composable
private fun ProfileGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ui.surface), content = content)
}

@Composable
private fun ProfileRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Ui.text, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, color = Ui.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Ui.secondary, fontSize = 11.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Ui.secondary)
    }
}

@Composable
private fun DetailScreen(
    route: String,
    songs: List<Song>,
    onPlay: (List<Song>, Int) -> Unit,
    onBack: () -> Unit
) {
    val isPlaylist = route.startsWith("playlist:")
    val playlist = if (isPlaylist) St.playlists.find { it.id == route.removePrefix("playlist:") } else null
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 165.dp)
    ) {
        item(key = "detail-title:$route") {
            PageTitle(if (playlist != null) playlist.name else when (route) {
                "hist" -> "Riwayat"
                "stat" -> "Statistik & recap"
                "eq" -> "Ekualiser"
                "look" -> "Tampilan"
                "pb" -> "Pemutaran"
                else -> "Tentang Lumora"
            }) {
                IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Kembali", tint = Ui.text) }
            }
        }
        when {
            isPlaylist -> {
                val tracks = playlist?.songIds?.mapNotNull { id -> songs.find { it.id.toString() == id } }.orEmpty()
                item(key = "playlist-controls") {
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { if (tracks.isNotEmpty()) onPlay(tracks, 0) }, colors = ButtonDefaults.buttonColors(containerColor = Ui.active)) {
                            Icon(Icons.Rounded.PlayArrow, null); Text("Putar")
                        }
                        OutlinedButton(onClick = { if (tracks.isNotEmpty()) onPlay(tracks.shuffled(), 0) }) {
                            Icon(Icons.Rounded.Shuffle, null); Text("Acak")
                        }
                        IconButton(onClick = { playlist?.let { St.deletePlaylist(it.id); onBack() } }) { Icon(Icons.Rounded.Delete, "Hapus playlist", tint = Ui.text) }
                    }
                    if (tracks.isEmpty()) Text("Playlist ini belum memiliki lagu streaming yang tersimpan.", color = Ui.secondary)
                }
                itemsIndexed(tracks, key = { _, song -> song.videoId }) { index, song -> TrackRow(song, { onPlay(tracks, index) }) }
            }
            route == "hist" -> {
                val recent = St.hist.mapNotNull { id -> songs.find { it.id.toString() == id } }.distinctBy { it.id }
                if (recent.isEmpty()) item(key = "history-empty") { Text("Lagu streaming yang kamu putar akan muncul di sini.", color = Ui.secondary) }
                itemsIndexed(recent, key = { _, song -> song.videoId }) { index, song -> TrackRow(song, { onPlay(recent, index) }) }
            }
            route == "stat" -> {
                item(key = "detail-statistics") {
                    ProfileGroup {
                        StatisticRow("Total putaran", St.hist.size.toString())
                        StatisticRow("Lagu disukai", St.likes.size.toString())
                        StatisticRow("Playlist", St.playlists.size.toString())
                    }
                    SectionHeader("Sering diputar")
                    val counts = St.hist.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
                    counts.take(10).forEach { item ->
                        songs.find { it.id.toString() == item.key }?.let { song ->
                            TrackRow(song, { onPlay(songs, songs.indexOf(song)) })
                        }
                    }
                }
            }
            route == "eq" -> {
                item(key = "detail-equalizer") {
                    val eq = eqObj
                    if (eq == null) Text("Ekualiser perangkat belum tersedia.", color = Ui.secondary)
                    else {
                        var enabled by remember { mutableStateOf(eq.enabled) }
                        SettingToggle("Aktifkan ekualiser", "Menggunakan efek audio yang tersedia di perangkat", enabled) { enabled = it; eq.enabled = it }
                        val range = eq.bandLevelRange
                        for (band in 0 until eq.numberOfBands) key(band) {
                            var level by remember { mutableFloatStateOf(eq.getBandLevel(band.toShort()).toFloat()) }
                            Text("${eq.getCenterFreq(band.toShort()) / 1000} Hz", color = Ui.text, modifier = Modifier.padding(top = 12.dp))
                            Slider(level, { level = it; eq.setBandLevel(band.toShort(), it.toInt().toShort()) }, valueRange = range[0].toFloat()..range[1].toFloat())
                        }
                        SectionHeader("Preset")
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            for (index in 0 until eq.numberOfPresets) FilterPill(eq.getPresetName(index.toShort()), false) {
                                eq.usePreset(index.toShort()); enabled = true; eq.enabled = true
                            }
                        }
                    }
                }
            }
            route == "look" -> {
                item(key = "detail-look") {
                    SectionHeader("Tema")
                    listOf("Terang", "Gelap").forEachIndexed { index, label ->
                        Row(Modifier.fillMaxWidth().clickable { St.mode = if (index == 0) 1 else 2; St.save() }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label, Modifier.weight(1f), color = Ui.text)
                            RadioButton(selected = St.mode == if (index == 0) 1 else 2, onClick = { St.mode = if (index == 0) 1 else 2; St.save() })
                        }
                    }
                    Text("Tampilan terang mengikuti desain referensi.", color = Ui.secondary, fontSize = 12.sp)
                }
            }
            route == "pb" -> {
                item(key = "detail-playback") {
                    SectionHeader("Timer tidur")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        listOf(0, 15, 30, 60).forEach { minutes ->
                            FilterPill(if (minutes == 0) "Mati" else "$minutes menit", minutes == 0 && St.sleepAt == 0L) {
                                St.sleepAt = if (minutes == 0) 0L else System.currentTimeMillis() + minutes * 60_000L
                            }
                        }
                    }
                    SectionHeader("Kecepatan playback")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        listOf(.75f, 1f, 1.25f, 1.5f).forEach { speed ->
                            FilterPill("${speed}x", false) { App.pl.setPlaybackSpeed(speed) }
                        }
                    }
                }
            }
            else -> item(key = "detail-about") {
                Text("Lumora adalah aplikasi musik streaming dan playlist. Cari lagu, putar melalui internet, lalu simpan favorit atau playlist pribadi.", color = Ui.secondary)
            }
        }
    }
}

@Composable
private fun StatisticRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Ui.text)
        Text(value, color = Ui.secondary, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Ui.text, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Ui.secondary, fontSize = 12.sp)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun MiniPlayer(song: Song, ui: PlaybackUi, onOpen: () -> Unit) {
    val fraction = if (ui.duration > 0) (ui.position.toFloat() / ui.duration).coerceIn(0f, 1f) else 0f
    Column(
        Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
            .background(Ui.surface).clickable(onClick = onOpen)
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Ui.line)) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Ui.text))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(song, Modifier.size(43.dp), 9.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(if (OnlinePlayback.isResolving) "Menghubungkan…" else song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Ui.secondary, fontSize = 11.sp)
            }
            IconButton(onClick = { St.like(song) }, modifier = Modifier.size(40.dp)) {
                Icon(if (song.id.toString() in St.likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Sukai", tint = if (song.id.toString() in St.likes) Color(0xFFDB3156) else Ui.text, modifier = Modifier.size(21.dp))
            }
            IconButton(onClick = { if (ui.playing) App.pl.pause() else App.pl.play() }, modifier = Modifier.size(42.dp)) {
                Icon(if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ui.playing) "Jeda" else "Putar", tint = Ui.text, modifier = Modifier.size(27.dp))
            }
            IconButton(onClick = { OnlinePlayback.next() }, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.SkipNext, "Berikutnya", tint = Ui.text, modifier = Modifier.size(23.dp))
            }
        }
    }
}

@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        Icons.Rounded.Home to "Beranda",
        Icons.Rounded.Search to "Cari",
        Icons.Rounded.LibraryMusic to "Pustaka",
        Icons.Rounded.Person to "Kamu"
    )
    Row(
        Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp)).background(Ui.surface).padding(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEachIndexed { index, item ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if (selected == index) Ui.tile else Color.Transparent)
                    .clickable { onSelect(index) }.padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(item.first, contentDescription = item.second, tint = Ui.text, modifier = Modifier.size(23.dp))
                Text(item.second, color = Ui.text, fontSize = 10.sp, fontWeight = if (selected == index) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun FullPlayer(
    song: Song?,
    ui: PlaybackUi,
    onClose: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onShowQueue: () -> Unit,
    onShowLyrics: () -> Unit
) {
    val track = song
    Column(
        Modifier.fillMaxSize().background(Ui.background).statusBarsPadding().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Tutup", tint = Ui.text) }
            Text("Sedang diputar", Modifier.weight(1f), color = Ui.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onShowLyrics, enabled = track != null) { Icon(Icons.Rounded.Description, "Lirik", tint = Ui.text) }
            IconButton(onClick = onShowQueue) { Icon(Icons.Rounded.QueueMusic, "Antrean", tint = Ui.text) }
            IconButton(onClick = onAddToPlaylist) { Icon(Icons.Rounded.PlaylistAdd, "Tambahkan ke playlist", tint = Ui.text) }
        }
        Spacer(Modifier.weight(0.4f))
        Cover(track, Modifier.fillMaxWidth().aspectRatio(1f), 22.dp)
        Spacer(Modifier.height(28.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track?.title.orEmpty(), color = Ui.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track?.artist.orEmpty(), color = Ui.secondary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { track?.let { St.like(it) } }) {
                Icon(
                    if (track != null && track.id.toString() in St.likes) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Sukai", tint = if (track != null && track.id.toString() in St.likes) Color(0xFFDB3156) else Ui.text
                )
            }
        }
        OnlinePlayback.errorMessage?.let { Text(it, color = Color(0xFFB00020), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(18.dp))
        val duration = ui.duration.coerceAtLeast(1L)
        Slider(
            value = ui.position.toFloat().coerceIn(0f, duration.toFloat()),
            onValueChange = { App.pl.seekTo(it.toLong()) },
            valueRange = 0f..duration.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Ui.text, activeTrackColor = Ui.text, inactiveTrackColor = Color(0xFFD3D5DA))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(ui.position), color = Ui.secondary, fontSize = 11.sp)
            Text(formatTime(ui.duration), color = Ui.secondary, fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { App.pl.shuffleModeEnabled = !ui.shuffle }) {
                Icon(Icons.Rounded.Shuffle, "Acak", tint = if (ui.shuffle) Ui.accent else Ui.text)
            }
            IconButton(onClick = { OnlinePlayback.previous() }) { Icon(Icons.Rounded.SkipPrevious, "Sebelumnya", tint = Ui.text, modifier = Modifier.size(32.dp)) }
            Box(Modifier.size(68.dp).clip(CircleShape).background(Ui.active).clickable { if (ui.playing) App.pl.pause() else App.pl.play() }, contentAlignment = Alignment.Center) {
                Icon(if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ui.playing) "Jeda" else "Putar", tint = Ui.onActive, modifier = Modifier.size(34.dp))
            }
            IconButton(onClick = { OnlinePlayback.next() }) { Icon(Icons.Rounded.SkipNext, "Berikutnya", tint = Ui.text, modifier = Modifier.size(32.dp)) }
            IconButton(onClick = { App.pl.repeatMode = (ui.repeat + 1) % 3 }) {
                Icon(if (ui.repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Ulangi", tint = if (ui.repeat == Player.REPEAT_MODE_OFF) Ui.text else Ui.accent)
            }
        }
        Spacer(Modifier.weight(0.6f))
    }
}

@Composable
private fun CreatePlaylistDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Playlist baru") },
        text = { TextField(name, { name = it }, singleLine = true, placeholder = { Text("Nama playlist") }) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onCreate(name) }, enabled = name.isNotBlank()) { Text("Buat") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal") } }
    )
}

@Composable
private fun PlaylistPickerDialog(song: Song, onDismiss: () -> Unit, onChoose: (String) -> Unit, onCreate: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tambahkan ke playlist") },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                if (St.playlists.isEmpty()) Text("Kamu belum punya playlist.")
                St.playlists.forEach { playlist ->
                    TextButton(onClick = { onChoose(playlist.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${playlist.songIds.size} lagu")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onCreate) { Text("Playlist baru") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
private fun QueueDialog(queue: List<Song>, currentIndex: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Antrean · ${queue.size}") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (queue.isEmpty()) Text("Antrean masih kosong.", color = Ui.secondary)
                queue.forEachIndexed { index, song ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (index == currentIndex) Ui.tile else Color.Transparent)
                            .clickable { onSelect(index) }.padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Cover(song, Modifier.size(42.dp), 8.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(song.title, color = Ui.text, fontSize = 13.sp, fontWeight = if (index == currentIndex) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = Ui.secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (index == currentIndex) Icon(Icons.Rounded.Equalizer, "Sedang diputar", tint = Ui.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
private fun LyricsDialog(song: Song, lyrics: String?, loading: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lirik · ${song.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        loading -> "Memuat lirik…"
                        lyrics.isNullOrBlank() -> "Lirik tidak tersedia untuk lagu ini."
                        else -> lyrics
                    },
                    color = Ui.text,
                    lineHeight = 22.sp
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Tutup") } }
    )
}

@Composable
fun Lumora() {
    val dark = St.mode == 2
    val bg = if (dark) Color(0xFF101114) else Ui.background
    val fg = if (dark) Color(0xFFF5F5F7) else Ui.text
    val surface = if (dark) Color(0xFF1C1D21) else Ui.surface
    val repository = remember { StreamingRepository() }
    var songs by remember { mutableStateOf(emptyList<Song>()) }
    var feed by remember { mutableStateOf(StreamingFeed(emptyList(), emptyList())) }
    var moodGenres by remember { mutableStateOf(emptyList<BrowseHit>()) }
    var feedParams by remember { mutableStateOf<String?>(null) }
    var loadingFeed by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<String?>(null) }
    var catalogHit by remember { mutableStateOf<BrowseHit?>(null) }
    var catalogSongs by remember { mutableStateOf(emptyList<Song>()) }
    var catalogLoading by remember { mutableStateOf(false) }
    var fullPlayer by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var lyricsSong by remember { mutableStateOf<Song?>(null) }
    var lyricsText by remember { mutableStateOf<String?>(null) }
    var lyricsLoading by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var playlistPickSong by remember { mutableStateOf<Song?>(null) }
    var addAfterCreate by remember { mutableStateOf<Song?>(null) }
    val playerUi = rememberPlaybackUi()

    LaunchedEffect(feedParams) {
        loadingFeed = true
        feed = repository.homeFeed(feedParams)
        songs = feed.songs.ifEmpty { repository.featured() }
        loadingFeed = false
    }
    LaunchedEffect(Unit) {
        try { eqObj = Eq(0, App.pl.audioSessionId) } catch (_: Exception) { }
        moodGenres = repository.moodGenres()
    }
    LaunchedEffect(catalogHit?.kind, catalogHit?.id) {
        val hit = catalogHit ?: return@LaunchedEffect
        catalogLoading = true
        catalogSongs = repository.openBrowseHit(hit)
        catalogLoading = false
    }
    LaunchedEffect(lyricsSong?.videoId) {
        val track = lyricsSong ?: return@LaunchedEffect
        lyricsLoading = true
        lyricsText = repository.lyrics(track.videoId)
        lyricsLoading = false
    }
    LaunchedEffect(St.sleepAt) {
        if (St.sleepAt > 0L) {
            delay((St.sleepAt - System.currentTimeMillis()).coerceAtLeast(0L))
            if (St.sleepAt > 0L) {
                App.pl.pause()
                St.sleepAt = 0L
            }
        }
    }

    val librarySongs = (songs + St.cachedTracks).distinctBy { it.id }
    val currentSong = OnlinePlayback.currentSong ?: librarySongs.find { it.id.toString() == playerUi.mediaId }
    BackHandler(fullPlayer || detail != null || catalogHit != null) {
        when {
            fullPlayer -> fullPlayer = false
            catalogHit != null -> catalogHit = null
            else -> detail = null
        }
    }

    MaterialTheme(colorScheme = if (dark) darkColorScheme(background = bg, surface = surface, onBackground = fg, onSurface = fg) else lightColorScheme(background = bg, surface = surface, onBackground = fg, onSurface = fg)) {
        Surface(Modifier.fillMaxSize(), color = bg) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when {
                            catalogHit != null -> CatalogDetailScreen(catalogHit!!, catalogSongs, catalogLoading, ::playSongs) { catalogHit = null }
                            detail != null -> DetailScreen(detail!!, librarySongs, ::playSongs) { detail = null }
                            tab == 0 -> HomeScreen(
                                songs = songs,
                                feedSections = feed.sections,
                                feedChips = feed.chips,
                                loading = loadingFeed,
                                onPlay = ::playSongs,
                                onSearch = { tab = 1 },
                                onChipSelected = { chip -> feedParams = chip.params }
                            )
                            tab == 1 -> SearchScreen(
                                onPlay = ::playSongs,
                                searchOnline = { query, category -> repository.searchCatalog(query, category) },
                                moodGenres = moodGenres,
                                onOpenHit = { hit -> detail = null; catalogSongs = emptyList(); catalogHit = hit }
                            )
                            tab == 2 -> LibraryScreen(
                                librarySongs,
                                ::playSongs,
                                { addAfterCreate = null; showCreatePlaylist = true },
                                { playlist -> detail = "playlist:${playlist.id}" },
                                { detail = "hist" }
                            )
                            else -> ProfileScreen { detail = it }
                        }
                    }
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 10.dp, vertical = 6.dp)) {
                        currentSong?.let {
                            MiniPlayer(it, playerUi) { fullPlayer = true }
                            Spacer(Modifier.height(7.dp))
                        }
                        BottomBar(tab) { tab = it; detail = null }
                    }
                }
                if (fullPlayer) {
                    FullPlayer(
                        currentSong,
                        playerUi,
                        { fullPlayer = false },
                        { playlistPickSong = currentSong },
                        { showQueue = true },
                        { currentSong?.let { lyricsSong = it; lyricsText = null } }
                    )
                }
            }
            if (showCreatePlaylist) CreatePlaylistDialog(
                onDismiss = { showCreatePlaylist = false; addAfterCreate = null },
                onCreate = { name ->
                    St.createPlaylist(name)
                    addAfterCreate?.let { song -> St.playlists.lastOrNull()?.let { St.addToPlaylist(it.id, song) } }
                    addAfterCreate = null
                    showCreatePlaylist = false
                }
            )
            playlistPickSong?.let { song ->
                PlaylistPickerDialog(
                    song = song,
                    onDismiss = { playlistPickSong = null },
                    onChoose = { playlistId -> St.addToPlaylist(playlistId, song); playlistPickSong = null },
                    onCreate = { addAfterCreate = song; playlistPickSong = null; showCreatePlaylist = true }
                )
            }
            if (showQueue) QueueDialog(
                queue = OnlinePlayback.queueSnapshot,
                currentIndex = OnlinePlayback.queueIndex,
                onDismiss = { showQueue = false },
                onSelect = { index -> OnlinePlayback.playQueueAt(index); showQueue = false }
            )
            lyricsSong?.let { song -> LyricsDialog(song, lyricsText, lyricsLoading) { lyricsSong = null } }
        }
    }
}
