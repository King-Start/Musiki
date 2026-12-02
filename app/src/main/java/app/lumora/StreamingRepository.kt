package app.lumora

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.agon.innertube.NewPipeExtractor
import com.agon.innertube.YouTube
import com.agon.innertube.models.AlbumItem
import com.agon.innertube.models.ArtistItem
import com.agon.innertube.models.EpisodeItem
import com.agon.innertube.models.PlaylistItem
import com.agon.innertube.models.PodcastItem
import com.agon.innertube.models.SongItem
import com.agon.innertube.models.WatchEndpoint
import com.agon.innertube.models.YTItem
import com.agon.innertube.models.YouTubeClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

data class FeedChip(val title: String, val params: String)
data class FeedSection(val title: String, val songs: List<Song>)
data class StreamingFeed(val chips: List<FeedChip>, val sections: List<FeedSection>) {
    val songs: List<Song> get() = sections.flatMap { it.songs }.distinctBy { it.videoId }
}

data class BrowseHit(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val thumbnail: String?,
    val song: Song? = null,
    val browseParams: String? = null
)

class StreamingRepository {
    suspend fun featured(): List<Song> = withContext(Dispatchers.IO) {
        try {
            val home = YouTube.home().getOrNull()?.sections
                ?.flatMap { section -> section.items.filterIsInstance<SongItem>() }
                ?.map { it.toLumoraSong() }
                ?.distinctBy { it.videoId }
                ?.take(40)
                .orEmpty()
            home.ifEmpty { search("popular songs") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to load YouTube Music home")
            emptyList()
        }
    }

    suspend fun homeFeed(params: String? = null): StreamingFeed = withContext(Dispatchers.IO) {
        try {
            val page = YouTube.home(params = params).getOrNull() ?: return@withContext StreamingFeed(emptyList(), emptyList())
            val chips = page.chips.orEmpty().mapNotNull { chip ->
                chip.endpoint?.params?.let { FeedChip(chip.title, it) }
            }
            val sections = page.sections.mapNotNull { section ->
                val tracks = section.items.filterIsInstance<SongItem>()
                    .map { it.toLumoraSong() }
                    .distinctBy { it.videoId }
                if (tracks.isEmpty()) null else FeedSection(section.title, tracks)
            }
            StreamingFeed(chips, sections)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed to load streaming home feed")
            StreamingFeed(emptyList(), emptyList())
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

    suspend fun moodGenres(): List<BrowseHit> = withContext(Dispatchers.IO) {
        try {
            YouTube.moodAndGenres().getOrNull().orEmpty().flatMap { group ->
                group.items.map { item ->
                    BrowseHit(
                        id = item.endpoint.browseId,
                        kind = "Genre",
                        title = item.title,
                        subtitle = group.title,
                        thumbnail = null,
                        browseParams = item.endpoint.params
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Unable to load mood and genre categories")
            emptyList()
        }
    }

    suspend fun searchCatalog(query: String, category: String): List<BrowseHit> = withContext(Dispatchers.IO) {
        try {
            val items: List<YTItem> = when (category) {
                "Lagu" -> YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()?.items.orEmpty()
                "Album" -> YouTube.search(query, YouTube.SearchFilter.FILTER_ALBUM).getOrNull()?.items.orEmpty()
                "Artis" -> YouTube.search(query, YouTube.SearchFilter.FILTER_ARTIST).getOrNull()?.items.orEmpty()
                "Playlist" -> {
                    val featured = YouTube.search(query, YouTube.SearchFilter.FILTER_FEATURED_PLAYLIST).getOrNull()?.items.orEmpty()
                    val community = YouTube.search(query, YouTube.SearchFilter.FILTER_COMMUNITY_PLAYLIST).getOrNull()?.items.orEmpty()
                    featured + community
                }
                "Podcast" -> YouTube.search(query, YouTube.SearchFilter.FILTER_PODCAST).getOrNull()?.items.orEmpty()
                else -> YouTube.searchSummary(query).getOrNull()?.summaries?.flatMap { it.items }.orEmpty()
            }
            items.mapNotNull { it.toBrowseHit() }.distinctBy { "${it.kind}:${it.id}" }.take(60)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Typed YouTube Music search failed for $category")
            emptyList()
        }
    }

    suspend fun openBrowseHit(hit: BrowseHit): List<Song> = withContext(Dispatchers.IO) {
        try {
            when (hit.kind) {
                "Lagu" -> listOfNotNull(hit.song)
                "Album" -> YouTube.album(hit.id).getOrNull()?.songs.orEmpty().map { it.toLumoraSong() }
                "Artis" -> YouTube.artist(hit.id).getOrNull()?.sections.orEmpty()
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .map { it.toLumoraSong() }
                "Playlist" -> YouTube.playlist(hit.id).getOrNull()?.songs.orEmpty().map { it.toLumoraSong() }
                "Podcast" -> YouTube.podcast(hit.id).getOrNull()?.episodes.orEmpty().map { it.asSongItem().toLumoraSong() }
                "Genre" -> YouTube.browse(hit.id, hit.browseParams).getOrNull()?.items.orEmpty()
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .map { it.toLumoraSong() }
                "Chart" -> YouTube.getChartsPage().getOrNull()?.sections.orEmpty()
                    .flatMap { it.items.filterIsInstance<SongItem>() }
                    .map { it.toLumoraSong() }
                else -> emptyList()
            }.distinctBy { it.videoId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Unable to open ${hit.kind} ${hit.id}")
            emptyList()
        }
    }

    suspend fun lyrics(videoId: String): String? = withContext(Dispatchers.IO) {
        try {
            val endpoint = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()?.lyricsEndpoint ?: return@withContext null
            YouTube.lyrics(endpoint).getOrNull()?.takeIf { it.isNotBlank() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Lyrics unavailable for $videoId")
            null
        }
    }

    suspend fun related(videoId: String): List<Song> = withContext(Dispatchers.IO) {
        try {
            val endpoint = YouTube.next(WatchEndpoint(videoId = videoId)).getOrNull()?.relatedEndpoint ?: return@withContext emptyList()
            YouTube.related(endpoint).getOrNull()?.songs.orEmpty().map { it.toLumoraSong() }.distinctBy { it.videoId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Related songs unavailable for $videoId")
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

    private fun YTItem.toBrowseHit(): BrowseHit? = when (this) {
        is SongItem -> {
            val song = toLumoraSong()
            BrowseHit(id, "Lagu", title, song.artist, thumbnail, song)
        }
        is EpisodeItem -> {
            val song = asSongItem().toLumoraSong()
            BrowseHit(id, "Podcast", title, author?.name.orEmpty(), thumbnail, song)
        }
        is AlbumItem -> BrowseHit(browseId, "Album", title, artists.orEmpty().joinToString(", ") { it.name }, thumbnail)
        is ArtistItem -> BrowseHit(id, "Artis", title, "Artis", thumbnail)
        is PlaylistItem -> BrowseHit(id.removePrefix("VL"), "Playlist", title, author?.name.orEmpty(), thumbnail)
        is PodcastItem -> BrowseHit(id, "Podcast", title, author?.name.orEmpty(), thumbnail)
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
    val queueSnapshot: List<Song> get() = queue.toList()
    val queueIndex: Int get() = index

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

    fun playQueueAt(position: Int) {
        if (position in queue.indices) {
            index = position
            playCurrent()
        }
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
