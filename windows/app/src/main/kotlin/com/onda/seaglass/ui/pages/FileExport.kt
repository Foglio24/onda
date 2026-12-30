package com.onda.seaglass.ui.pages

import com.onda.seaglass.core.tr
import com.onda.seaglass.ui.Nav
import java.io.File
import java.io.IOException

/** Asks where to save a file of playlists with Windows's own Save dialog, in Documents, then writes [content] there. */
fun exportFile(name: String, content: () -> ByteArray) {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, tr("Esporta in un file"), java.awt.FileDialog.SAVE)
    File(System.getProperty("user.home"), "Documents").takeIf { it.isDirectory }?.let { dialog.directory = it.path }
    dialog.file = name
    dialog.isVisible = true
    val chosen = dialog.file ?: return
    val extension = name.substringAfterLast('.')
    val file = File(dialog.directory, chosen).let { if (it.extension.equals(extension, ignoreCase = true)) it else File(it.path + ".$extension") }
    Nav.toast(
        try {
            file.writeBytes(content())
            tr("File salvato.")
        } catch (e: IOException) {
            tr("Impossibile salvare il file.")
        },
    )
}
