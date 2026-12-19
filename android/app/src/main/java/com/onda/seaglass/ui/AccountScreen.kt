package com.onda.seaglass.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.onda.seaglass.account.Account
import com.onda.seaglass.account.PremiumFeature
import com.onda.seaglass.core.tr

private val PremiumPurple = Color(0xFFAF52DE)

/** The account's initial in a circle, or a person when signed out (the iPhone's AccountAvatar). */
@Composable
private fun AccountAvatar(name: String?, size: Dp) {
    val accent = LocalAccent.current
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(accent, PremiumPurple))),
        contentAlignment = Alignment.Center,
    ) {
        val initial = name?.trim()?.firstOrNull()?.uppercaseChar()
        if (initial != null) {
            Text(initial.toString(), color = Color.White, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
        } else {
            Icon(Icons.Rounded.Person, null, tint = Color.White, modifier = Modifier.size(size * 0.55f))
        }
    }
}

/** "Premium" in a small gradient capsule. */
@Composable
private fun PremiumBadge() {
    Text(
        tr("Premium"), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Brush.linearGradient(listOf(LocalAccent.current, PremiumPurple)))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** The account at the top of Settings, as on the iPhone: who is signed in, or an invitation to sign in. */
@Composable
fun AccountCard() {
    val app = LocalApp.current
    val signedIn by Account.signedIn.collectAsStateWithLifecycle()
    val details by Account.details.collectAsStateWithLifecycle()
    Group {
        Row(
            Modifier.fillMaxWidth().clickable { app.open("account") }.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatar(details?.name.takeIf { signedIn }, 46.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (signedIn) details?.name ?: tr("Account Seaglass") else tr("Account Seaglass"),
                        fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    )
                    if (signedIn && details?.premium == true) PremiumBadge()
                }
                Text(
                    if (signedIn) details?.email?.takeIf { it.isNotEmpty() } ?: tr("Sincronizza ora") else tr("Accedi per sincronizzare la libreria"),
                    color = Secondary, fontSize = 13.sp, maxLines = 1,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Secondary)
        }
    }
}

/** Settings › Account Seaglass, as on the iPhone (AccountView). */
@Composable
fun AccountScreen() {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val signedIn by Account.signedIn.collectAsStateWithLifecycle()
    LaunchedEffect(signedIn) { if (signedIn) Account.refreshNow() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = top + 52.dp, bottom = LocalBottomPadding.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { if (signedIn) SignedIn() else SignedOut() }
        }
        GlassBackButton(Modifier.padding(top = top + 8.dp, start = 12.dp))
    }
}

@Composable
private fun SignedOut() {
    val waiting by Account.waiting.collectAsStateWithLifecycle()
    val error by Account.error.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AccountAvatar(null, 72.dp)
            Text(tr("Account Seaglass"), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                tr("Accedi per salvare playlist, preferiti, cronologia e preferenze, ritrovarli su tutti i tuoi dispositivi e usare Premium."),
                color = Secondary, fontSize = 15.sp, textAlign = TextAlign.Center,
            )
        }
        Group(footer = error) {
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !waiting) { Account.signIn() }.padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Accedi o crea un account"), Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LocalAccent.current)
                if (waiting) CircularProgressIndicator(Modifier.size(20.dp), color = LocalAccent.current, strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun SignedIn() {
    val details by Account.details.collectAsStateWithLifecycle()
    val sync by Account.sync.collectAsStateWithLifecycle()
    val lastSync by Account.lastSync.collectAsStateWithLifecycle()
    val premiumEnabled by Account.premiumEnabled.collectAsStateWithLifecycle()
    var confirmSignOut by remember { mutableStateOf(false) }
    val premium = details?.premium == true
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AccountAvatar(details?.name, 72.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(details?.name ?: tr("Account Seaglass"), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                if (premium) PremiumBadge()
            }
            details?.email?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Secondary, fontSize = 15.sp) }
        }
        details?.takeIf { it.email.isNotEmpty() }?.let { known ->
            Group {
                ValueRow(tr("Email"), known.email) {}
                if (!known.emailVerified) {
                    Text(
                        tr("Email non confermata"), color = Color(0xFFFF9F0A), fontSize = 13.sp,
                        modifier = Modifier.padding(start = 16.dp, bottom = 10.dp),
                    )
                }
                Divider()
                ValueRow(tr("Piano"), if (premium) tr("Seaglass Premium") else tr("Seaglass Free")) {}
            }
        }
        // As in Spotify's app: Premium is bought on the website, the app only leads there.
        if (premiumEnabled && !premium) {
            Group(footer = tr("Premium sblocca AutoMix (beta), il Mix delle playlist (beta), l'import delle playlist da link, il riconoscimento dei brani, la traduzione dei testi, il karaoke AI e il Tempo.")) {
                Row(
                    Modifier.fillMaxWidth().clickable { Account.openAccountPage(premium = true) }.padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.WorkspacePremium, null, tint = LocalAccent.current, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(tr("Passa a Premium"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = LocalAccent.current)
                }
            }
        }
        val failed = sync as? Account.Sync.Failed
        Group(
            title = tr("Sincronizzazione"),
            footer = failed?.message ?: tr("Playlist, preferiti, cronologia e preferenze di ascolto sono gli stessi su tutti i dispositivi collegati all'account."),
        ) {
            val last = when {
                sync == Account.Sync.Syncing -> tr("In corso…")
                lastSync == null -> tr("Mai")
                else -> DateUtils.getRelativeTimeSpanString(lastSync!!, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
            }
            ValueRow(tr("Ultima sincronizzazione"), last) {}
            Divider()
            Row(
                Modifier.fillMaxWidth().clickable(enabled = sync != Account.Sync.Syncing) { Account.syncNow() }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(tr("Sincronizza ora"), Modifier.weight(1f), fontSize = 16.sp, color = LocalAccent.current)
                if (sync == Account.Sync.Syncing) CircularProgressIndicator(Modifier.size(20.dp), color = LocalAccent.current, strokeWidth = 2.dp)
            }
        }
        Group(footer = tr("Nome, password, abbonamento Premium ed eliminazione dell'account si gestiscono sul sito di Seaglass.")) {
            ValueRow(tr("Gestisci account"), "", tint = LocalAccent.current) { Account.openAccountPage() }
        }
        Group {
            ValueRow(tr("Esci"), "", tint = Color(0xFFFF6B6B)) { confirmSignOut = true }
        }
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            containerColor = Color(0xFF1C1C24),
            title = { Text(tr("Uscire dall'account?")) },
            text = { Text(tr("La libreria resta su questo dispositivo, ma non si sincronizza più.")) },
            confirmButton = {
                TextButton(onClick = { confirmSignOut = false; Account.signOut() }) { Text(tr("Esci"), color = Color(0xFFFF6B6B)) }
            },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text(tr("Annulla")) } },
        )
    }
}

/**
 * What a Premium feature shows without Premium, as on the iPhone (PremiumView): what Premium unlocks
 * and where to get it. It's bought on the account page (Patreon), not in the app.
 */
@Composable
fun PremiumDialog() {
    val feature by Account.premiumPrompt.collectAsStateWithLifecycle()
    val shown = feature ?: return
    val signedIn by Account.signedIn.collectAsStateWithLifecycle()
    val waiting by Account.waiting.collectAsStateWithLifecycle()
    val details by Account.details.collectAsStateWithLifecycle()
    val accent = LocalAccent.current
    // Premium arrived (bought, or confirmed by "Ho già Premium"): the explanation goes.
    LaunchedEffect(details?.premium) { if (details?.premium == true) Account.premiumPrompt.value = null }
    AlertDialog(
        onDismissRequest = { Account.premiumPrompt.value = null },
        containerColor = Color(0xFF1C1C24),
        icon = { Icon(Icons.Rounded.WorkspacePremium, null, tint = accent, modifier = Modifier.size(44.dp)) },
        title = { Text(tr("Seaglass Premium"), fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("%@ fa parte di Premium.", shown.title), fontWeight = FontWeight.SemiBold, color = Secondary)
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PremiumFeature.entries.filter { it.onAndroid }.forEach { item ->
                        Text(
                            item.title, fontSize = 15.sp,
                            fontWeight = if (item == shown) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (item == shown) accent else Color.White,
                        )
                    }
                }
                Text(
                    tr("Premium è l'abbonamento a Seaglass su Patreon: si attiva e si gestisce sul sito di Seaglass e vale su tutti i tuoi dispositivi."),
                    color = Secondary, fontSize = 12.sp,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (signedIn) Account.openAccountPage(premium = true) else Account.signIn()
                },
                enabled = !waiting,
                colors = ButtonDefaults.buttonColors(containerColor = accent),
            ) { Text(if (signedIn) tr("Passa a Premium") else tr("Accedi per usare Premium"), color = Color.White) }
        },
        dismissButton = {
            TextButton(onClick = {
                if (signedIn) Account.refreshNow() else Account.premiumPrompt.value = null
            }) { Text(if (signedIn) tr("Ho già Premium") else tr("Annulla")) }
        },
    )
}
