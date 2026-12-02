package app.lumora

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.agon.innertube.NewPipeExtractor
import com.agon.innertube.YouTube
import com.agon.innertube.models.SongItem
import com.agon.innertube.models.WatchEndpoint
import com.agon.innertube.models.YouTubeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

class StreamingRepository {
    suspend fun featured(): List<Song> = withContext(Dispatchers.IO) {
        try {
            val home = YouTube.home().getOrNull()?.sections
                ?.flatMap { section -> section.items.filterIsInstance<SongItem>() }
                ?.map { it.toLumoraSong() }
                ?.distinctBy { it.videoId }
                ?.take(30)
                .orEmpty()
            home.ifEmpty { search("popular songs") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to load YouTube Music home")
            emptyList()
        }
    }

    suspend fun search(query: String): List<Song> = withContext(Dispatchers.IO) {
        try {
            YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items
                ?.filterIsInstance<SongItem>()
                ?.map { it.toLumoraSong() }
                ?.distinctBy { it.videoId }
                .orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "YouTube Music search failed")
            emptyList()
        }
    }

    suspend fun streamUrl(videoId: String): String = withContext(Dispatchers.IO) {
        val androidUrl = tryClient(videoId, YouTubeClient.ANDROID_NO_SDK)
        if (androidUrl.isNotBlank()) return@withContext androidUrl

        val tvUrl = tryClient(videoId, YouTubeClient.TVHTML5_SIMPLY_EMBEDDED_PLAYER)
        if (tvUrl.isNotBlank()) return@withContext tvUrl

        try {
            val streams = NewPipeExtractor.newPipePlayer(videoId)
            val preferred = listOf(251, 140, 250, 249, 139)
            for (itag in preferred) {
                streams.firstOrNull { it.first == itag && it.second.isNotBlank() }?.let { return@withContext it.second }
            }
            streams.firstOrNull { it.second.isNotBlank() }?.second.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "YouTube stream extraction failed for $videoId")
            ""
        }
    }

    private suspend fun tryClient(videoId: String, client: YouTubeClient): String {
        return try {
            val response = YouTube.player(videoId, client = client).getOrNull() ?: return ""
            val formats = buildList {
                addAll(response.streamingData?.adaptiveFormats.orEmpty())
                addAll(response.streamingData?.formats.orEmpty())
            }
            val audio = formats.filter { it.mimeType.startsWith("audio/") && it.url != null }
                .ifEmpty { formats.filter { it.url != null } }
            audio.maxByOrNull { it.bitrate }?.url.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "YouTube player client ${client.clientName} failed")
            ""
        }
    }

    private fun SongItem.toLumoraSong() = Song(
        id = id.hashCode().toLong(),
        title = title,
        artist = artists.joinToString(", ") { it.name },
        album = album?.name.orEmpty(),
        dur = ((duration ?: 0) * 1000L),
        videoId = id,
        artUrl = thumbnail.orEmpty()
    )
}

object OnlinePlayback {
    private val repository = StreamingRepository()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var request: Job? = null
    private var queue: List<Song> = emptyList()
    private var index = -1
    var currentSong by mutableStateOf<Song?>(null)
        private set
    var isResolving by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    fun reportPlaybackError(message: String?) {
        isResolving = false
        errorMessage = message?.takeIf { it.isNotBlank() } ?: "Pemutaran stream gagal. Coba lagu lain."
    }

    fun play(tracks: List<Song>, startIndex: Int) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        queue = tracks
        index = startIndex
        currentSong = tracks[startIndex]
        playCurrent()
    }

    private fun playCurrent() {
        val song = queue.getOrNull(index) ?: return
        currentSong = song
        isResolving = true
        errorMessage = null
        St.cache(song)
        request?.cancel()
        request = scope.launch {
            val url = repository.streamUrl(song.videoId)
            if (url.isBlank()) {
                isResolving = false
                errorMessage = "Stream untuk lagu ini tidak tersedia. Coba lagu lain atau cari ulang."
                Timber.w("No playable stream returned for ${song.videoId}")
                return@launch
            }
            val item = MediaItem.Builder()
                .setMediaId(song.id.toString())
                .setUri(url)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(song.title)
                        .setArtist(song.artist)
                        .setArtworkUri(song.artUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                        .build()
                )
                .build()
            App.pl.setMediaItem(item)
            App.pl.prepare()
            App.pl.play()
            isResolving = false
        }
    }

    fun next() {
        if (queue.isEmpty()) return
        when {
            App.pl.repeatMode == Player.REPEAT_MODE_ONE -> playCurrent()
            App.pl.shuffleModeEnabled && queue.size > 1 -> {
                index = (queue.indices.filterNot { it == index }.randomOrNull() ?: index)
                playCurrent()
            }
            index < queue.lastIndex -> { index++; playCurrent() }
            App.pl.repeatMode == Player.REPEAT_MODE_ALL -> { index = 0; playCurrent() }
            else -> App.pl.pause()
        }
    }

    fun previous() {
        if (App.pl.currentPosition > 3_000) {
            App.pl.seekTo(0)
            return
        }
        if (index > 0) index-- else if (App.pl.repeatMode == Player.REPEAT_MODE_ALL && queue.isNotEmpty()) index = queue.lastIndex
        playCurrent()
    }
}
