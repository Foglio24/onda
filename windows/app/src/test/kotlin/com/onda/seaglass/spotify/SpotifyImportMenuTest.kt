package com.onda.seaglass.spotify

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.onda.seaglass.core.tr
import com.onda.seaglass.ui.SeaglassTheme
import com.onda.seaglass.ui.pages.LibraryAddButton
import com.onda.seaglass.ui.pages.SpotifyImportDialog
import kotlin.test.Test
import kotlin.test.assertTrue

/** The import from the Spotify account is in the library's menu, not only inside the links' window. */
@OptIn(ExperimentalTestApi::class)
class SpotifyImportMenuTest {
    @Test
    fun theLibrarysMenuOffersTheSpotifyAccount() = runComposeUiTest {
        setContent { SeaglassTheme { LibraryAddButton(40.dp) {} } }
        onNodeWithContentDescription(tr("Nuova playlist")).performClick()
        waitForIdle()
        assertTrue(onAllNodesWithText(tr("Importa dal tuo account Spotify")).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun itsWindowSaysHowTheSignInWorks() = runComposeUiTest {
        setContent { SeaglassTheme { SpotifyImportDialog {} } }
        onNodeWithText(tr("Accedi a Spotify")).assertExists()
        onNodeWithText(tr("Annulla")).assertExists()
    }
}
