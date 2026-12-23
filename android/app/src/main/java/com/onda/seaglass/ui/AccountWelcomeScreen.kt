package com.onda.seaglass.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.R
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.tr
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/**
 * Invites whoever has no account to make one, as on the iPhone: what it gives, "Crea account", "Accedi" and
 * "Più tardi" (Back too). Over the whole app when [Account.welcome] says so; it closes once signed in, and
 * the library on the phone is merged with the account's.
 */
@Composable
fun AccountWelcomeScreen(onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val title = tr("Crea il tuo account Seaglass")
    // The card's glass refracts this page, not the ones under it.
    val haze = rememberHazeState()
    CompositionLocalProvider(LocalHazeState provides haze) {
        Box(
            Modifier
                .fillMaxSize()
                // The pages under it take no taps.
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
                .semantics { paneTitle = title },
            contentAlignment = Alignment.Center,
        ) {
            PageBackground(Modifier.hazeSource(haze))
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Less air on most phones, so that everything fits without scrolling; on the small ones the
                // badge gives its place to the text.
                val badge = if (maxHeight < 776.dp) 0.dp else if (maxHeight < 860.dp) 64.dp else 92.dp
                // A phone on its side has no height for both: the buttons go beside the text.
                if (maxHeight < 480.dp) {
                    Row(Modifier.widthIn(max = 820.dp).fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Advantages(title, badge) }
                        Actions(onClose, Modifier.widthIn(max = 280.dp))
                    }
                } else {
                    Column(Modifier.widthIn(max = 480.dp).heightIn(max = 820.dp).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Advantages(title, badge) }
                        Actions(onClose)
                    }
                }
            }
        }
    }
}

@Composable
private fun Advantages(title: String, badge: Dp) {
    val trialDays by Account.trialDays.collectAsStateWithLifecycle()
    val premiumEnabled by Account.premiumEnabled.collectAsStateWithLifecycle()
    val tight = badge < 92.dp
    val air = if (badge > 0.dp) 20.dp else 16.dp
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = if (tight) 8.dp else 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (tight) air - 2.dp else 28.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // The icon's badge without the margin an adaptive icon has around it (204 of its 432 pixels).
            if (badge > 0.dp) Box(Modifier.size(badge), contentAlignment = Alignment.Center) {
                Image(painterResource(R.mipmap.ic_launcher_foreground), null, Modifier.requiredSize(badge * (432f / 204f)))
            }
            Text(title, color = Ink, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
            Text(tr("È gratis e facoltativo: Seaglass funziona anche senza."), color = Secondary, fontSize = 17.sp, textAlign = TextAlign.Center)
        }
        GlassSurface(Modifier.fillMaxWidth(), corner = 24.dp) {
            Column(Modifier.padding(air), verticalArrangement = Arrangement.spacedBy(air)) {
                Advantage(Icons.Rounded.LibraryMusic, tr("La tua libreria al sicuro"), tr("Preferiti, playlist e cronologia restano salvati, anche se cambi dispositivo."))
                Advantage(Icons.Rounded.Devices, tr("Uguale dappertutto"), tr("La stessa libreria su iPhone, iPad, Mac, Android e Windows."))
                if (premiumEnabled && trialDays > 0) {
                    Advantage(Icons.Rounded.WorkspacePremium, tr("Premium gratis per %lld giorni", trialDays), tr("Lo provi quando vuoi: nessuna carta, nessun rinnovo."))
                }
            }
        }
    }
}

@Composable
private fun Advantage(icon: ImageVector, title: String, text: String) {
    Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = LocalAccent.current, modifier = Modifier.size(30.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = Secondary, fontSize = 15.sp)
        }
    }
}

@Composable
private fun Actions(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val waiting by Account.waiting.collectAsStateWithLifecycle()
    val error by Account.error.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    val onAccent = LocalPalette.current.onAccent
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        error?.let { Text(it, color = Destructive, fontSize = 13.sp, textAlign = TextAlign.Center) }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(accent)
                .clickable(enabled = !waiting) { Account.signIn(newAccount = true) }.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (waiting) CircularProgressIndicator(Modifier.size(22.dp), color = onAccent, strokeWidth = 2.dp)
            else Text(tr("Crea account"), color = onAccent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(CircleShape).background(Faint).border(0.5.dp, Ink.copy(alpha = 0.14f), CircleShape)
                .clickable(enabled = !waiting) { Account.signIn() }.padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Accedi"), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Text(
            tr("Più tardi"), color = Secondary, fontSize = 16.sp,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onClose).padding(horizontal = 20.dp, vertical = 12.dp),
        )
        Text(
            tr("Informativa sulla privacy"), color = Secondary, fontSize = 13.sp, textDecoration = TextDecoration.Underline,
            modifier = Modifier.clip(CircleShape).clickable { Account.openPrivacyNotice() }.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
