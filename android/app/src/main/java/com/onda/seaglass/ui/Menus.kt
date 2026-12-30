package com.onda.seaglass.ui

import androidx.compose.material.icons.rounded.Info
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.Downloads
import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.Library
import com.onda.seaglass.data.PodcastEpisode
import com.onda.seaglass.data.PodcastLibrary
import com.onda.seaglass.model.Track
import com.onda.seaglass.playback.PlayerController

/** Every action on a song, as the iPhone app's "···" menu. */
@Composable
fun TrackMenu(
    track: Track,
    playlistId: String?,
    playlistIndex: Int?,
    onDismiss: () -> Unit,
    onShare: (Track) -> Unit,
    onArtist: (Track) -> Unit,
    /** The player's own items (the sleep timer, the equalizer…), under the song's; given the menu's dismiss. */
    extra: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    if (track.isPodcastEpisode) {
        rememberEpisode(track)?.let { EpisodeMenu(it, onDismiss, onShare, extra = extra) }
        return
    }
    val app = LocalApp.current
    val liked by Library.liked.collectAsStateWithLifecycle()
    val isLiked = liked.any { it.videoId == track.videoId }
    val downloads by Downloads.items.collectAsStateWithLifecycle()
    val download = downloads[track.videoId]
    SongSheet(track, onDismiss) {
        fun act(action: () -> Unit): () -> Unit = {
            action()
            onDismiss()
        }
        MenuItem(Icons.AutoMirrored.Rounded.PlaylistPlay, tr("Riproduci dopo"), act {
            PlayerController.playNext(track)
            app.toast(tr("In coda"))
        })
        MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, tr("Aggiungi in coda"), act {
            PlayerController.addToQueue(track)
            app.toast(tr("Aggiunto alla coda"))
        })
        // The phone's own songs aren't on YouTube: no radio, download, artist page, details or link.
        val youTube = !com.onda.seaglass.data.LocalMusic.isLocal(track.videoId)
        if (youTube) MenuItem(Icons.Rounded.Radio, tr("Avvia radio"), act { PlayerController.playRadio(track) })
        MenuItem(
            if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            tr(if (isLiked) "Togli dai preferiti" else "Aggiungi ai preferiti"),
            act {
                Library.toggleLike(track)
                if (!isLiked) app.toast(tr("Aggiunto ai preferiti"))
            },
        )
        MenuItem(Icons.AutoMirrored.Rounded.PlaylistAdd, tr("Aggiungi a playlist…"), act { app.addToPlaylist(track) })
        if (youTube) {
            when {
                download?.isComplete == true -> MenuItem(Icons.Rounded.DeleteOutline, tr("Rimuovi download"), act { Downloads.remove(track) })
                download?.isActive == true -> MenuItem(Icons.Rounded.Close, tr("Annulla download"), act { Downloads.remove(track) })
                else -> MenuItem(Icons.Rounded.Download, tr("Scarica"), act { Downloads.download(listOf(track)) })
            }
            MenuItem(Icons.Rounded.Person, tr("Vai all'artista"), act { onArtist(track) })
            val artist = track.primaryArtist
            if (artist.isNotBlank()) {
                val hidden = HiddenArtists.isHidden(artist)
                MenuItem(
                    if (hidden) Icons.Rounded.RecordVoiceOver else Icons.Rounded.VoiceOverOff,
                    if (hidden) tr("Consigliami di nuovo %@", artist) else tr("Non consigliarmi più %@", artist),
                    act {
                        if (hidden) HiddenArtists.show(artist) else HiddenArtists.hide(artist)
                        app.toast(if (hidden) tr("%@ può tornare in radio e consigli.", artist) else tr("%@ non comparirà più in radio e consigli.", artist))
                    },
                )
            }
            track.albumId?.let { albumId -> MenuItem(Icons.Rounded.Album, tr("Vai all'album"), act { app.open("album/$albumId") }) }
            MenuItem(Icons.Rounded.Info, tr("Informazioni sul brano"), act { SongInfo.open(app, track) })
            MenuItem(Icons.Rounded.Share, tr("Condividi"), act { onShare(track) })
        }
        if (playlistId != null && playlistIndex != null) {
            MenuItem(Icons.Rounded.Delete, tr("Rimuovi"), act { Library.removeTrack(playlistIndex, playlistId) }, Destructive)
        }
        if (extra != null) {
            HorizontalDivider(color = LocalPalette.current.separator)
            extra(onDismiss)
        }
    }
}

/** The sheet of a song's menu: its cover and name over the [items]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SongSheet(track: Track, onDismiss: () -> Unit, items: @Composable ColumnScope.() -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = DialogColor.copy(alpha = 0.97f),
        dragHandle = null,
    ) {
        // (It scrolls: on its side a phone hasn't the height for every item.)
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 8.dp)) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(track.mediumArtwork, Modifier.size(56.dp), RoundedCornerShape(8.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(track.subtitle, color = Secondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = LocalPalette.current.separator)
            items()
        }
    }
}

/** An episode's menu: the queue, played or not, its podcast ([linksShow]: not on that page itself), the download and the link. */
@Composable
internal fun EpisodeMenu(
    episode: PodcastEpisode,
    onDismiss: () -> Unit,
    onShare: (Track) -> Unit,
    linksShow: Boolean = true,
    /** The player's own items, as in [TrackMenu]. */
    extra: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
) {
    val app = LocalApp.current
    val library by PodcastLibrary.state.collectAsStateWithLifecycle()
    val download = Downloads.items.collectAsStateWithLifecycle().value[episode.videoId]
    val track = episode.track.copy(duration = library.progress[episode.videoId]?.length)
    SongSheet(track, onDismiss) {
        fun act(action: () -> Unit): () -> Unit = {
            action()
            onDismiss()
        }
        // Not for the one in the player.
        if (extra == null) {
            MenuItem(Icons.Rounded.PlayArrow, tr(if (library.startTime(episode.videoId) != null) "Continua" else "Riproduci"), act { PlayerController.playEpisode(episode) })
        }
        MenuItem(Icons.AutoMirrored.Rounded.PlaylistPlay, tr("Riproduci dopo"), act {
            PodcastLibrary.played(episode)
            PlayerController.playNext(track)
            app.toast(tr("In coda"))
        })
        MenuItem(Icons.AutoMirrored.Rounded.QueueMusic, tr("Aggiungi in coda"), act {
            PodcastLibrary.played(episode)
            PlayerController.addToQueue(track)
            app.toast(tr("Aggiunto alla coda"))
        })
        val finished = library.isFinished(episode.videoId)
        MenuItem(
            if (finished) Icons.Rounded.RadioButtonUnchecked else Icons.Rounded.CheckCircleOutline,
            tr(if (finished) "Segna come non riprodotta" else "Segna come riprodotta"),
            act { PodcastLibrary.setFinished(episode.videoId, !finished) },
        )
        episode.showId?.takeIf { linksShow && it.isNotEmpty() }?.let { show ->
            MenuItem(Icons.Rounded.Mic, tr("Vai al podcast"), act { app.open("podcast/$show") })
        }
        when {
            download?.isComplete == true -> MenuItem(Icons.Rounded.DeleteOutline, tr("Rimuovi download"), act { Downloads.remove(track) })
            download?.isActive == true -> MenuItem(Icons.Rounded.Close, tr("Annulla download"), act { Downloads.remove(track) })
            else -> MenuItem(Icons.Rounded.Download, tr("Scarica"), act { Downloads.download(listOf(track)) })
        }
        MenuItem(Icons.Rounded.Share, tr("Condividi"), act { onShare(track) })
        if (extra != null) {
            HorizontalDivider(color = LocalPalette.current.separator)
            extra(onDismiss)
        }
    }
}

/** Shares the song's link through the system's share sheet. */
fun shareTrack(context: android.content.Context, track: Track) {
    shareText(context, "${track.title} – ${track.artist}\n${track.shareUrl}")
}

/** Shares a text through the system's share sheet. */
fun shareText(context: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, text)
    context.startActivity(android.content.Intent.createChooser(send, tr("Condividi")))
}

/** The song's artist page, looked up by name when the song doesn't say which. */
suspend fun openArtist(app: AppActions, track: Track) {
    val id = track.artistId ?: runCatching { com.onda.seaglass.data.InnerTube.artistId(track.primaryArtist) }.getOrNull()
    if (id != null) app.open("artist/$id") else app.toast(tr("Artista non disponibile"))
}

@Composable
internal fun MenuItem(icon: ImageVector, title: String, onClick: () -> Unit, tint: Color = Ink) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint.copy(alpha = 0.9f))
        Spacer(Modifier.width(18.dp))
        Text(title, color = tint, fontSize = 16.sp)
    }
}

/** "Aggiungi a playlist": tick the playlists the song belongs in, or make a new one. */
@Composable
fun PlaylistPicker(track: Track, onDismiss: () -> Unit) {
    val playlists by Library.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(playlists.isEmpty()) }
    if (creating) {
        NameDialog(tr("Nuova playlist"), "", tr("Crea"), onDismiss = onDismiss) { name ->
            Library.createPlaylist(name, listOf(track))
            onDismiss()
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        title = { Text(tr("Aggiungi a playlist")) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = LocalAccent.current)
                        Spacer(Modifier.width(14.dp))
                        Text(tr("Nuova playlist"), color = LocalAccent.current, fontSize = 16.sp)
                    }
                }
                items(playlists, key = { it.id }) { playlist ->
                    val contains = playlist.tracks.any { it.videoId == track.videoId }
                    Row(
                        Modifier.fillMaxWidth().clickable { Library.toggle(track, playlist.id) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(playlist.tracks.firstOrNull()?.mediumArtwork, Modifier.size(40.dp), RoundedCornerShape(6.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(playlist.name, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (contains) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(tr("Fine")) } },
    )
}

/** Asks for a name (new playlist, rename) or a link (import). */
@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    label: String = tr("Nome"),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DialogColor,
        title = { Text(title) },
        text = {
            OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true)
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Annulla")) } },
    )
}
