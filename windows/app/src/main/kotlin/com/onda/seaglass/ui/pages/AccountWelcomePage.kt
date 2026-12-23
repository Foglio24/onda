package com.onda.seaglass.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onda.seaglass.account.Account
import com.onda.seaglass.core.tr
import com.onda.seaglass.ui.LocalPalette
import com.onda.seaglass.ui.PanelBackground
import com.onda.seaglass.ui.Style
import com.onda.seaglass.ui.WindowBackground
import com.onda.seaglass.ui.glass

/**
 * Invites whoever has no account to make one, as on the iPhone and Android: what it gives, "Crea account",
 * "Accedi" and "Più tardi" (Esc too). Over the whole window when [Account.welcome] says so; it closes once
 * signed in, and the library on the computer is merged with the account's. Side by side, as a window is
 * wider than it is tall.
 */
@Composable
fun AccountWelcomePage(onClose: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        // The window under it takes no clicks.
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        WindowBackground()
        PanelBackground()
        Row(
            Modifier.widthIn(max = 980.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(40.dp),
            horizontalArrangement = Arrangement.spacedBy(56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val logo = remember { BitmapPainter(useResource("icon.png", ::loadImageBitmap)) }
                Image(logo, null, Modifier.size(92.dp))
                Text(tr("Crea il tuo account Seaglass"), color = palette.text, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(tr("È gratis e facoltativo: Seaglass funziona anche senza."), color = palette.secondary, fontSize = 15.sp, textAlign = TextAlign.Center)
                Actions(onClose)
            }
            Advantages(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Advantages(modifier: Modifier) {
    val palette = LocalPalette.current
    val trialDays by Account.trialDays.collectAsState()
    val premiumEnabled by Account.premiumEnabled.collectAsState()
    val shape = RoundedCornerShape(palette.style.corner(8.dp, 24.dp))
    Column(
        modifier.then(if (palette.style == Style.SEAGLASS) Modifier.glass(shape) else Modifier.clip(shape).background(palette.card)).padding(28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Advantage(Icons.Rounded.LibraryMusic, tr("La tua libreria al sicuro"), tr("Preferiti, playlist e cronologia restano salvati, anche se cambi dispositivo."))
        Advantage(Icons.Rounded.Devices, tr("Uguale dappertutto"), tr("La stessa libreria su iPhone, iPad, Mac, Android e Windows."))
        if (premiumEnabled && trialDays > 0) {
            Advantage(Icons.Rounded.WorkspacePremium, tr("Premium gratis per %lld giorni", trialDays), tr("Lo provi quando vuoi: nessuna carta, nessun rinnovo."))
        }
    }
}

@Composable
private fun Advantage(icon: ImageVector, title: String, text: String) {
    val palette = LocalPalette.current
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, null, tint = palette.accent, modifier = Modifier.size(30.dp))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(text, color = palette.secondary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun Actions(onClose: () -> Unit) {
    val palette = LocalPalette.current
    val waiting by Account.waiting.collectAsState()
    val error by Account.error.collectAsState()
    val capsule = RoundedCornerShape(50)
    Column(
        Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The buttons stay on while the browser is open: the page may have been closed without signing in.
        Box(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(capsule).background(palette.accent).clickable { Account.signIn(newAccount = true) }.padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(tr("Crea account"), color = palette.onAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Box(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(capsule).background(palette.cardHover).border(1.dp, palette.separator, capsule)
                .clickable { Account.signIn() }.padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(tr("Accedi"), color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
        Text(tr("Più tardi"), color = palette.secondary, fontSize = 14.sp, modifier = Modifier.clip(capsule).clickable(onClick = onClose).padding(horizontal = 18.dp, vertical = 8.dp))
        if (waiting) Text(tr("Completa l'accesso nel browser: Seaglass si aggiorna da solo."), color = palette.secondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp, textAlign = TextAlign.Center) }
        Text(
            tr("Informativa sulla privacy"), color = palette.secondary, fontSize = 12.sp, textDecoration = TextDecoration.Underline,
            modifier = Modifier.clip(capsule).clickable { Account.openPrivacyNotice() }.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}
