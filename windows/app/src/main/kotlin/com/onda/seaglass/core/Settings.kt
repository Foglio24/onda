package com.onda.seaglass.core

import com.onda.seaglass.data.HiddenArtists
import com.onda.seaglass.data.ImportPace
import com.onda.seaglass.data.LyricsDelays
import com.onda.seaglass.data.PartyMode
import com.onda.seaglass.data.PartyPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A JSON file of settings (%APPDATA%\Seaglass\settings.json): what UserDefaults is on the iPhone
 * and SharedPreferences on Android. Writes go to a temporary file first and replace the old one,
 * so a crash or power cut never leaves half a file. Keys are kept as earlier versions wrote them.
 */
class JsonStore(private val file: File) {
    private val values: JSONObject = runCatching { JSONObject(file.readText()) }.getOrElse { JSONObject() }

    @Synchronized fun string(key: String): String? = values.optString(key).takeIf { values.has(key) && !values.isNull(key) }
    @Synchronized fun boolean(key: String, default: Boolean) = if (values.has(key)) values.optBoolean(key, default) else default
    @Synchronized fun double(key: String, default: Double) = if (values.has(key)) values.optDouble(key, default) else default
    @Synchronized fun int(key: String, default: Int) = if (values.has(key)) values.optInt(key, default) else default
    @Synchronized fun json(key: String): Any? = if (values.has(key)) values.opt(key) else null

    @Synchronized
    fun set(key: String, value: Any?) {
        if (value == null) values.remove(key) else values.put(key, value)
        save()
    }

    private fun save() {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeText(values.toString(1))
        try {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/** The app's settings, each as a flow the interface follows. */
object Prefs {
    /** What keeps its own list in the settings, as text: the hidden artists and each song's lyrics delay. */
    fun loadLists() {
        HiddenArtists.load(store.string("recommendations.hiddenArtists")) { store.set("recommendations.hiddenArtists", it) }
        LyricsDelays.load(store.string("lyrics.delays")) { store.set("lyrics.delays", it) }
        // Not kept (an antivirus holding the file), an import goes on all the same.
        ImportPace.shared.remember(store.string("import.pace")) { runCatching { store.set("import.pace", it) } }
    }

    val store: JsonStore by lazy { JsonStore(File(Paths.data, "settings.json")) }

    class Setting<T>(private val key: String, default: T, private val read: (JsonStore, String, T) -> T) {
        private val flow by lazy { MutableStateFlow(read(store, key, default)) }
        val state: StateFlow<T> get() = flow
        var value: T
            get() = flow.value
            set(new) {
                flow.value = new
                store.set(key, new)
            }
    }

    private fun bool(key: String, default: Boolean) = Setting(key, default) { s, k, d -> s.boolean(k, d) }
    private fun double(key: String, default: Double) = Setting(key, default) { s, k, d -> s.double(k, d) }
    private fun int(key: String, default: Int) = Setting(key, default) { s, k, d -> s.int(k, d) }
    private fun text(key: String, default: String?) = Setting(key, default) { s, k, d -> s.string(k) ?: d }

    /** null: Windows's language. */
    val language = text("app.language", null)
    /** "Modalità": "system" (as Windows, "Automatica" on the iPhone), "dark" or "light". */
    val theme = Setting("app.theme", "system") { s, k, d -> s.string(k) ?: d }
    /**
     * "Stile dell'interfaccia": "seaglass", "classic" or "onda", as the iPhone app's Aspetto. Earlier
     * versions never wrote it (their window was the classic one), so the default keeps that look.
     */
    val style = Setting("app.style", "classic") { s, k, d -> s.string(k) ?: d }
    /** "Colori dalla copertina": the pages and the window take the colours of a cover. */
    val coverColors = bool("app.coverColors", true)
    /** The library's playlists as covers in a grid, or in a list. */
    val libraryGrid = bool("library.grid", true)
    /** "Tieni sincronizzate con Spotify", in the import from the account. */
    val spotifyKeepInSync = bool("spotify.keepInSync", true)
    val accent = Setting("app.accent", "pink") { s, k, d -> s.string(k) ?: d }

    val volume = double("player.volume", 0.8)
    val shuffle = bool("player.shuffle", false)
    /** "off", "all" or "one". */
    val repeat = Setting("player.repeat", "off") { s, k, d -> s.string(k) ?: d }
    /** "Volume uniforme": songs brought to the same loudness, as on the iPhone. */
    val normalizeVolume = bool("audio.normalize", true)
    /**
     * "Livello del volume", as on the iPhone and Spotify: "loud" (-11 LUFS), "normal" (-14 LUFS, as
     * YouTube) or "quiet" (-19 LUFS). Only used with "Volume uniforme" on.
     */
    val volumeLevel = Setting("audio.volumeLevel", "normal") { s, k, d -> s.string(k) ?: d }
    /** "max", "high", "medium", "low": as the iPhone app's streaming quality. */
    val quality = Setting("audio.quality", "max") { s, k, d -> s.string(k) ?: d }
    /** "none", "crossfade", "automix". */
    val transition = Setting("audio.transition", "crossfade") { s, k, d -> s.string(k) ?: d }
    val crossfadeSeconds = double("audio.crossfade", 6.0)

    // AutoMix's options, as the iPhone and Mac app's Playback settings (same defaults).
    /** "Mix dal vivo": on, the options below shape the mixes; off, AutoMix plans as before them. */
    val liveMix = bool("automix.live", true)
    /** "automatic", "blend", "cut" or "fade". */
    val mixStyle = Setting("automix.style", "automatic") { s, k, d -> s.string(k) ?: d }
    /** The mix's longest length: 0 short (8 bars), 1 normal (16), 2 long (32). */
    val mixLength = int("automix.length", 1)
    /** How far the two songs' tempos may be apart for a mix on the beat: "gentle" 4 %, "normal" 8 %, "wide" 12 %. */
    val tempoBend = Setting("automix.tempoBend", "normal") { s, k, d -> s.string(k) ?: d }
    /** Bass, mids, highs and filters pass from one song to the other; off, only the volumes change. */
    val autoEqualiser = bool("automix.eq", true)
    /** An album's songs played in order are left as the album has them, not mixed. */
    val keepAlbum = bool("automix.keepAlbum", true)
    /** What Next does while AutoMix is on: "cut", "quick" or "onBeat". */
    val skipMix = Setting("automix.skip", "cut") { s, k, d -> s.string(k) ?: d }
    // Mix Lab.
    val labBass = bool("automix.lab.bass", true)
    val labBeatFade = bool("automix.lab.beatFade", false)
    val labEnergy = bool("automix.lab.energy", false)
    /** Modalità serata (see [PartyMode]), under the iPhone's keys. */
    val partyOn = bool("party.on", false)
    val partyAutomatic = bool("party.automatic", true)
    val partyReorder = bool("party.reorder", true)
    val partyHours = Setting("party.hours", 2) { s, k, d -> s.int(k, d).takeIf { it in PartyMode.HOURS } ?: d }
    /** [PartyPhase]'s key. */
    val partyPhase = Setting("party.phase", PartyPhase.FLOOR.key) { s, k, d -> s.string(k)?.takeIf { key -> PartyPhase.entries.any { it.key == key } } ?: d }
    /** When the evening started (milliseconds since 1970). */
    val partyStart = double("party.start", 0.0)
    val party: PartyMode.Settings
        get() = PartyMode.Settings(
            partyOn.value, partyAutomatic.value, partyHours.value, PartyPhase.entries.firstOrNull { it.key == partyPhase.value } ?: PartyPhase.FLOOR,
            partyReorder.value, partyStart.value.toLong(),
        )
    /** The progress bar shows where the mix will happen. */
    val transitionMark = bool("player.transitionMark", true)
    /** When the queue ends, play on with songs like the last one. */
    val autoRadio = bool("player.autoRadio", true)
    /** The output device's name, null for Windows's default. */
    val outputDevice = text("audio.device", null)
    // Seaglass's own sound (Settings › Audio › Suono), with the iPhone's keys.
    val crossfeed = bool("audio.crossfeed", false)
    val headphoneCorrection = bool("audio.headphoneCorrection", false)
    val restoreTreble = bool("audio.restoreTreble", false)
    val nightMode = bool("audio.nightMode", false)

    /** Tempo's key lock, as on the iPhone: on, voices keep their pitch at any tempo; off, as a turntable. */
    val tempoKeyLock = bool("tempo.keyLock", true)
    /** How far Tempo's fader goes either way: 0.08, 0.15, 0.25 or 0.5 (as the iPhone's). */
    val tempoRange = double("tempo.range", 0.15)
    /** The speeds a podcast's episodes can play at, as on the iPhone, and the one chosen (the songs' tempo is apart). */
    val episodeSpeeds = listOf(0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0)
    val episodeSpeed = Setting("podcasts.speed", 1.0) { s, k, d -> s.double(k, d).takeIf { it in episodeSpeeds } ?: d }
    /** Panel widths, as the user dragged them (the library on the left, the panel on the right). */
    val leftPanelWidth = double("ui.leftWidth", 300.0)
    val rightPanelWidth = double("ui.rightWidth", 340.0)
    /** The name the others see in "Ascolta insieme"; empty until one is typed. */
    val roomName = Setting("room.name", "") { s, k, d -> s.string(k) ?: d }
    /** "Dispositivi vicini" in "Ascolta insieme": off until the user turns it on. */
    val roomNearby = bool("room.nearby", false)
    /** The right panel ("now", "queue", "lyrics" or "none"), as it was left. */
    val rightPanel = Setting("ui.rightPanel", "now") { s, k, d -> s.string(k) ?: d }

    /** "Fonte dei testi": "auto" (LRCLIB, then YouTube Music), "lrclib" or "youtube". */
    val lyricsSource = Setting("lyrics.source", "auto") { s, k, d -> s.string(k) ?: d }
    /** "Scarica anche i testi": lyrics are kept with the downloaded songs. */
    val saveLyrics = bool("lyrics.saveWithDownloads", true)
    /** "Pausa quando il volume è a zero". */
    val pauseAtZeroVolume = bool("playback.pauseAtZeroVolume", false)
    /** "Mischia persistente": a shuffled queue starts over in a new order instead of ending. */
    val persistentShuffle = bool("playback.persistentShuffle", false)
    /** "Salva i brani che ascolti": downloaded once really listened to. */
    val saveWhatPlays = bool("downloads.saveWhatPlays", false)
    /** "Nuove uscite", and when the artists' pages were last looked at (milliseconds). */
    val newReleases = bool("notifications.newReleases", false)
    val newReleasesChecked = double("notifications.newReleasesChecked", 0.0)
    /** When the account's welcome screen was last shown, or the user last signed out (milliseconds; 0: never). See `AccountWelcome`. */
    val accountWelcomeShown = double("account.welcomeShown", 0.0)

    /** The versions of the lyrics picked ("Fonte del testo"), "video ID <tab> version" a line, the last [MOST_LYRICS_CHOICES]. */
    private val lyricsChoices = Setting("lyrics.choices", "") { s, k, d -> s.string(k) ?: d }
    private const val MOST_LYRICS_CHOICES = 500

    private fun choices() = lyricsChoices.value.lines().map { it.split('\t') }.filter { it.size == 2 }

    fun lyricsChoice(videoId: String): String? = choices().firstOrNull { it[0] == videoId }?.get(1)

    @Synchronized fun setLyricsChoice(videoId: String, version: String?) {
        val others = choices().filter { it[0] != videoId }
        val all = if (version == null) others else others + listOf(listOf(videoId, version))
        lyricsChoices.value = all.takeLast(MOST_LYRICS_CHOICES).joinToString("\n") { "${it[0]}\t${it[1]}" }
    }

    /** "Testo in lettere latine". */
    val latinLyrics = bool("lyrics.latin", false)
    val lyricsTranslate = bool("lyrics.translate", false)
    /** The language lyrics are translated into; empty for the app's. */
    val translationTarget = Setting("lyrics.translationTarget", "") { s, k, d -> s.string(k) ?: d }
    /** Keep playing in the notification area when the window is closed (as the Mac app does). */
    val keepPlayingInTray = bool("app.tray", true)
    val startWithWindows = bool("app.autostart", false)
    val autoUpdate = bool("app.autoUpdate", true)

    val sleepMinutes = int("player.sleep", 0)
    /** Leave out hour-long compilations uploaded as songs, as on the iPhone. */
    val skipLongMixes = bool("catalog.skipLongMixes", true)
    const val LONG_MIX_THRESHOLD = 20 * 60.0

    /** YouTube's visitor ID: the same one serves every song, so it is kept between launches. */
    var visitorData: String?
        get() = store.string("youtube.visitorData")
        set(value) = store.set("youtube.visitorData", value)
}
