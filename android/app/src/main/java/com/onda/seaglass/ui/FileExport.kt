package com.onda.seaglass.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import com.onda.seaglass.core.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** Asks where to save a file of playlists with the system's own page, then writes it there: its name, then what it holds. */
@Composable
fun rememberFileExport(type: String): (String, () -> ByteArray) -> Unit {
    val app = LocalApp.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val content = remember { arrayOfNulls<ByteArray>(1) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
        val bytes = content[0]
        content[0] = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = bytes != null && withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
                } catch (e: IOException) {
                    false
                } catch (e: SecurityException) {
                    false
                }
            }
            app.toast(if (saved) tr("File salvato.") else tr("Impossibile salvare il file."))
        }
    }
    return { name, make ->
        content[0] = make()
        // No app that can save a file: nothing to ask.
        runCatching { save.launch(name) }.onFailure { app.toast(tr("Impossibile salvare il file.")) }
    }
}
