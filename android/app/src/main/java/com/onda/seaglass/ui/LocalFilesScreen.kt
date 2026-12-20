package com.onda.seaglass.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.core.tr
import com.onda.seaglass.data.LocalMusic

/**
 * "File locali", as on the iPhone: the music on the phone, played from where it is. It asks for the
 * permission to read it first; once refused for good, the button opens the app's page in Android's
 * settings, where it can be given.
 */
@Composable
fun LocalFilesScreen() {
    val context = LocalContext.current
    val tracks by LocalMusic.tracks.collectAsStateWithLifecycle()
    val state by LocalMusic.state.collectAsStateWithLifecycle()
    // Refused once from here: the next tap opens Android's settings (it may not ask again).
    var refused by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        refused = !granted
        LocalMusic.refresh()
    }
    // Given or taken away in Android's settings meanwhile: seen when the page shows again.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { LocalMusic.refresh() }

    val (emptyTitle, emptyDetail) = when (state) {
        LocalMusic.State.NEEDS_PERMISSION -> tr("Nessun file locale") to
            tr("Consenti a Seaglass di leggere la musica del telefono: i brani restano dove sono e Seaglass li riproduce da lì, senza copiarli.")
        LocalMusic.State.LOADING -> tr("Lettura della musica del telefono…") to ""
        LocalMusic.State.READY -> tr("Nessun brano trovato") to
            tr("Copia la tua musica sul telefono, ad esempio nella cartella Music: appare qui da sola.")
    }
    TrackListPage(
        tr("File locali"), tracks, emptyTitle, emptyDetail, downloadable = false, icon = Icons.Rounded.LibraryMusic,
        emptyAction = if (state == LocalMusic.State.NEEDS_PERMISSION) {
            {
                PillButton(
                    if (refused) tr("Apri le impostazioni") else tr("Consenti l'accesso alla musica"), Icons.Rounded.LibraryMusic,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), filled = true,
                ) {
                    if (refused) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                            )
                        }
                    } else {
                        ask.launch(LocalMusic.permission)
                    }
                }
            }
        } else null,
    )
}
