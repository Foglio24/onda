package com.onda.seaglass.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.ui.graphics.Color
import com.onda.seaglass.core.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray

/** The theme colours of the iPhone app's "Colore del tema". */
enum class Accent(val key: String, val color: Color) {
    PINK("pink", Color(1f, 0.31f, 0.6f)),
    RED("red", Color(0.96f, 0.23f, 0.25f)),
    ORANGE("orange", Color(1f, 0.58f, 0f)),
    YELLOW("yellow", Color(1f, 0.8f, 0.1f)),
    LIGHT_GREEN("lightGreen", Color(0.45f, 0.86f, 0.36f)),
    DARK_GREEN("darkGreen", Color(0.12f, 0.55f, 0.28f)),
    MINT("mint", Color(0f, 0.78f, 0.75f)),
    LIGHT_BLUE("lightBlue", Color(0.35f, 0.76f, 1f)),
    BLUE("blue", Color(0f, 0.48f, 1f)),
    INDIGO("indigo", Color(0.35f, 0.34f, 0.84f)),
    PURPLE("purple", Color(0.69f, 0.32f, 0.87f));

    val title: String
        get() = when (this) {
            PINK -> tr("Rosa")
            RED -> tr("Rosso")
            ORANGE -> tr("Arancione")
            YELLOW -> tr("Giallo")
            LIGHT_GREEN -> tr("Verde chiaro")
            DARK_GREEN -> tr("Verde scuro")
            MINT -> tr("Menta")
            LIGHT_BLUE -> tr("Azzurro")
            BLUE -> tr("Blu")
            INDIGO -> tr("Indaco")
            PURPLE -> tr("Viola")
        }
}

/**
 * How the whole app looks (Impostazioni › Aspetto › Stile dell'interfaccia), as on the iPhone. Seaglass:
 * glass and the theme's colour. Classico: flat and black (or white), in green, laid out as the most common
 * streaming apps (Home, Cerca and La tua libreria along the bottom, the mini player above them, Settings in
 * the profile menu). Material You: Android’s dynamic colors and tonal surfaces. Its saved key remains "onda".
 */
enum class InterfaceStyle(val key: String) {
    SEAGLASS("seaglass"), CLASSIC("classic"), ONDA("onda");

    /** Classico and Material You share the flat layout; only how they draw it differs. */
    val isFlat: Boolean get() = this != SEAGLASS

    val title: String
        get() = when (this) {
            SEAGLASS -> tr("Seaglass")
            CLASSIC -> tr("Classico")
            ONDA -> tr("Material You")
        }
}

/** Light or dark, for the whole app: as the device (the default), or always one of the two. */
enum class AppearanceMode(val key: String) {
    AUTOMATIC("automatic"), LIGHT("light"), DARK("dark");

    val title: String
        get() = when (this) {
            AUTOMATIC -> tr("Automatica")
            LIGHT -> tr("Chiara")
            DARK -> tr("Scura")
        }
}

/**
 * "Livello del volume" (Impostazioni › Audio), as on the iPhone and as Spotify's volume level: how loud
 * "Volume uniforme" plays the songs. Those louder than the level come down to it (YouTube's -14 LUFS when
 * normal); quieter ones stay as they are, since raising them could clip.
 */
enum class VolumeLevel(val key: String, private val offset: Double) {
    LOUD("loud", 3.0), NORMAL("normal", 0.0), QUIET("quiet", -5.0);

    val title: String
        get() = when (this) {
            LOUD -> tr("Volume forte")
            NORMAL -> tr("Volume normale")
            QUIET -> tr("Volume basso")
        }

    /**
     * The volume for a song [decibels] louder than YouTube's reference (at most 20 dB counted). A song
     * YouTube didn't measure counts as being at the reference: "Volume basso" lowers it too.
     */
    fun gain(decibels: Double?): Float {
        val over = lowering(decibels)
        return if (over <= 0.1) 1f else Math.pow(10.0, -over / 20).toFloat()
    }

    /** How many decibels that is, for the song's details (0: left as it is). */
    fun lowering(decibels: Double?): Double = maxOf(0.0, minOf(decibels ?: 0.0, 20.0) - offset)
}

/** The iPhone app's audio qualities (Impostazioni → Audio). */
enum class AudioQuality(val key: String) {
    /** The best YouTube has: Dolby or AAC 256 kbps when offered, otherwise Opus ~160 kbps. */
    MAX("max"),
    /** AAC 128 kbps. */
    HIGH("high"),
    /** Opus ~70 kbps. */
    MEDIUM("medium"),
    /** HE-AAC 48 kbps. */
    LOW("low");

    val title: String
        get() = when (this) {
            MAX -> tr("Massima · Opus 160 kbps")
            HIGH -> tr("Alta · AAC 128 kbps")
            MEDIUM -> tr("Media · Opus 70 kbps")
            LOW -> tr("Risparmio · AAC 48 kbps")
        }

    companion object {
        fun of(key: String?, default: AudioQuality) = entries.firstOrNull { it.key == key } ?: default
    }
}

/**
 * How far AutoMix may change the next song's speed (its pitch kept) to put its beats on the playing
 * song's: 4, 8 or 12 %, as the iPhone's "Variazione di tempo", under the same key and values.
 */
enum class AutoMixTempoBend(val key: String, val maxRateChange: Double) {
    GENTLE("gentle", 0.04),
    NORMAL("normal", 0.08),
    WIDE("wide", 0.12);

    val title: String
        get() = when (this) {
            GENTLE -> tr("Delicata")
            NORMAL -> tr("Normale")
            WIDE -> tr("Ampia")
        }
}

/**
 * "Durata del mix": the most bars AutoMix takes for a mix on the beat, as on the iPhone. Here "Breve" is
 * the default, so AutoMix keeps mixing as it did before there was a choice.
 */
enum class AutoMixLength(val key: String, val maxBars: Int) {
    SHORT("short", 8),
    NORMAL("normal", 16),
    LONG("long", 32);

    val title: String
        get() = when (this) {
            SHORT -> tr("Breve")
            NORMAL -> tr("Normale")
            LONG -> tr("Lunga")
        }
}

/** What happens between songs (Riproduzione → transitions), as on the iPhone. */
enum class SongTransition(val key: String) {
    /** Like the iPhone's: matched beats, or a blend or fade suited to the two songs. */
    AUTOMIX("autoMix"),
    /** The same overlap every time, of [Prefs.crossfadeSeconds]. */
    CROSSFADE("crossfade"),
    OFF("off");

    val title: String
        get() = when (this) {
            // A beta feature, as on the iPhone ("Beta" is one of the shared translations).
            AUTOMIX -> "${tr("AutoMix")} · ${tr("Beta")}"
            CROSSFADE -> tr("Dissolvenza incrociata")
            OFF -> tr("Nessuna")
        }

    companion object {
        /**
         * The transitions that play: AutoMix is Premium, as on the iPhone (`TransitionRules.playing`), and without it the
         * same songs crossfade. The player and the settings both read it, so that they can't say two different things.
         */
        fun playing(chosen: SongTransition, autoMixUnlocked: Boolean, partyOn: Boolean = false): SongTransition = when {
            // Modalità serata always mixes, whatever is chosen: it's AutoMix's, so Premium's too.
            partyOn && autoMixUnlocked -> AUTOMIX
            chosen == AUTOMIX && !autoMixUnlocked -> CROSSFADE
            else -> chosen
        }
    }
}

/** The speeds a podcast's episodes can play at, as on the iPhone. */
val EPISODE_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

/** The app's settings, kept in SharedPreferences and observable from Compose. */
object Prefs {
    /** Null only in the JVM checks, which run without Android. */
    private var prefs: SharedPreferences? = null
    private var memoryVisitor: String? = null

    /** A boolean setting: its current value as a flow, and how to change it. */
    class Flag internal constructor(private val key: String, private val default: Boolean) {
        private val state = MutableStateFlow(default)
        val flow: StateFlow<Boolean> = state
        val value: Boolean get() = state.value
        internal fun load(prefs: SharedPreferences) { state.value = prefs.getBoolean(key, default) }
        fun set(on: Boolean) {
            state.value = on
            prefs?.edit()?.putBoolean(key, on)?.apply()
        }
    }

    /** A setting stored as text (an enum's key). */
    class Choice<T> internal constructor(private val key: String, private val default: T, private val decode: (String?) -> T, private val encode: (T) -> String) {
        private val state = MutableStateFlow(default)
        val flow: StateFlow<T> = state
        val value: T get() = state.value
        internal fun load(prefs: SharedPreferences) { state.value = decode(prefs.getString(key, null)) }
        fun set(value: T) {
            state.value = value
            prefs?.edit()?.putString(key, encode(value))?.apply()
        }
    }

    private fun quality(key: String, default: AudioQuality) =
        Choice(key, default, { AudioQuality.of(it, default) }, { it.key })

    val accentChoice = Choice("theme.accent", Accent.PINK, { k -> Accent.entries.firstOrNull { it.key == k } ?: Accent.PINK }, { it.key })
    val accent: StateFlow<Accent> get() = accentChoice.flow

    /** The look of the app, under the iPhone's keys. Unknown values (a newer version's) read as the default. */
    val interfaceStyle = Choice("theme.style", InterfaceStyle.SEAGLASS, { k -> InterfaceStyle.entries.firstOrNull { it.key == k } ?: InterfaceStyle.SEAGLASS }, { it.key })
    val appearanceMode = Choice("theme.mode", AppearanceMode.AUTOMATIC, { k -> AppearanceMode.entries.firstOrNull { it.key == k } ?: AppearanceMode.AUTOMATIC }, { it.key })

    /** "Colori dalla copertina": the background takes the colour of the song playing. */
    val artworkColorsFlag = Flag("theme.dynamicColors", true)
    val artworkColors: StateFlow<Boolean> get() = artworkColorsFlag.flow

    /** "Radio automatica": similar songs follow when the queue runs out. */
    val autoRadioFlag = Flag("radio.auto", true)
    val autoRadio: StateFlow<Boolean> get() = autoRadioFlag.flow

    val skipLongMixesFlag = Flag("radio.skipLongMixes", true)
    val skipLongMixes: StateFlow<Boolean> get() = skipLongMixesFlag.flow

    val wifiQuality = quality("audio.quality.wifi", AudioQuality.MAX)
    val cellularQuality = quality("audio.quality.cellular", AudioQuality.HIGH)
    val downloadQuality = quality("audio.quality.download", AudioQuality.MAX)

    /** "Dolby quando disponibile". */
    val preferDolby = Flag("audio.preferDolby", true)
    /** "Volume uniforme": every song at YouTube's reference loudness. */
    val normalizeVolume = Flag("audio.normalizeVolume", true)
    val volumeLevel = Choice("audio.volumeLevel", VolumeLevel.NORMAL, { k -> VolumeLevel.entries.firstOrNull { it.key == k } ?: VolumeLevel.NORMAL }, { it.key })
    /** Bit-perfect output to a USB DAC (Android 14 and later). */
    val bitPerfect = Flag("audio.bitPerfect", false)

    val transition = Choice("playback.transition", SongTransition.AUTOMIX, { k -> SongTransition.entries.firstOrNull { it.key == k } ?: SongTransition.AUTOMIX }, { it.key })
    /** "Variazione di tempo" for AutoMix's beat-matched mixes. */
    /** What a new version of the app does: install itself (the default) or only say it's out. */
    val updateMode = Choice("updates.mode", Updates.Mode.INSTALL, { k -> Updates.Mode.entries.firstOrNull { it.key == k } ?: Updates.Mode.INSTALL }, { it.key })

    val autoMixTempoBend = Choice("automix.tempoBend", AutoMixTempoBend.NORMAL, { k -> AutoMixTempoBend.entries.firstOrNull { it.key == k } ?: AutoMixTempoBend.NORMAL }, { it.key })
    private val crossfadeState = MutableStateFlow(6f)
    /** Seconds of overlap with "Dissolvenza incrociata". */
    val crossfadeSeconds: StateFlow<Float> = crossfadeState

    private val tempoState = MutableStateFlow(0.0)
    /** "Tempo": the songs' tempo change set (0: their own), under the iPhone's key; see [PlaybackTempo]. */
    val tempo: StateFlow<Double> = tempoState
    private val tempoLimitState = MutableStateFlow(com.onda.seaglass.playback.PlaybackTempo.DEFAULT_LIMIT)
    /** How far the tempo fader goes either way ("Intervallo"). */
    val tempoLimit: StateFlow<Double> = tempoLimitState
    /** "Blocca tonalità": the voice keeps its pitch at any tempo. */
    val keyLock = Flag("playback.keyLock", true)

    /** "Traduci i testi": the language lyrics are translated into ("" = the app's language). */
    val translationTarget = Choice("lyrics.translationTarget", "", { it ?: "" }, { it })

    /** "Segna il mix sulla barra": where the transition will happen, on the player's bar as it nears. */
    val transitionMark = Flag("player.transitionMark", true)

    /** "Durata del mix". */
    val autoMixLength = Choice("automix.length", AutoMixLength.SHORT, { k -> AutoMixLength.entries.firstOrNull { it.key == k } ?: AutoMixLength.SHORT }, { it.key })
    /** "Passaggio dei bassi" in the mixes on the beat. */
    val autoMixBass = Flag("automix.lab.bass", true)
    /** Modalità serata (see [PartyMode]), under the iPhone's keys. */
    val partyOn = Flag("party.on", false)
    val partyAutomatic = Flag("party.automatic", true)
    val partyReorder = Flag("party.reorder", true)
    val partyHours = Choice("party.hours", 2, { saved -> saved?.toIntOrNull()?.takeIf { it in PartyMode.HOURS } ?: 2 }, { it.toString() })
    val partyPhase = Choice("party.phase", PartyPhase.FLOOR, { k -> PartyPhase.entries.firstOrNull { it.key == k } ?: PartyPhase.FLOOR }, { it.key })
    /** When the evening started (milliseconds since 1970). */
    val partyStart = Choice("party.start", 0L, { it?.toLongOrNull() ?: 0L }, { it.toString() })
    val party: PartyMode.Settings
        get() = PartyMode.Settings(partyOn.value, partyAutomatic.value, partyHours.value, partyPhase.value, partyReorder.value, partyStart.value)
    /** "Pausa quando il volume è a zero". */
    val pauseAtZeroVolume = Flag("playback.pauseAtZeroVolume", false)
    /** "Ferma la musica quando chiudi l'app". */
    val stopWhenClosed = Flag("playback.stopWhenClosed", true)

    /** When the account's welcome screen was last shown, or the user last signed out (0: never). See `AccountWelcome`. */
    val accountWelcomeShown = Choice("account.welcomeShown", 0L, { it?.toLongOrNull() ?: 0L }, { it.toString() })
    /** The user's playlist played last, for "Ultima playlist" on the Home screen's widget and in the car. */
    val lastPlaylist = Choice("playback.lastPlaylist", "", { it ?: "" }, { it })
    internal val lastOpenedPlaylists = Choice(
        "home.playlistOpened", emptyList<String>(),
        { text -> runCatching { JSONArray(text ?: "[]").let { ids -> List(ids.length(), ids::getString) } }.getOrDefault(emptyList()) },
        { JSONArray(it).toString() },
    )
    /** The name typed last to listen together with others. */
    val roomName = Choice("room.name", "", { it ?: "" }, { it })
    /** "Apri una stanza all'avvio" (see `RoomAtLaunch`): off until the user turns it on. */
    val roomAtLaunch = Flag("room.atLaunch", false)
    /** "Dispositivi vicini" in "Ascolta insieme": off until the user turns it on. */
    val roomNearby = Flag("room.nearby", false)
    /** "Mischia persistente": a shuffled queue starts over in a new order instead of ending. */
    val persistentShuffle = Flag("playback.persistentShuffle", false)
    /** "Salva i brani che ascolti": downloaded on Wi-Fi once really listened to. */
    val saveWhatPlays = Flag("downloads.saveWhatPlays", false)
    /** "Nuove uscite": a notification when an artist the user listens to has a new record out. */
    val newReleases = Flag("notifications.newReleases", false)
    /** The speed podcast episodes play at, from half to twice (the songs have their own, [tempo]). */
    val episodeSpeed = Choice("podcasts.speed", 1f, { saved -> saved?.toFloatOrNull()?.takeIf { it in EPISODE_SPEEDS } ?: 1f }, { it.toString() })

    /** "Vibrazione a tempo": the phone's own vibration that follows the music (Android 12 and later, some phones). */
    val musicHaptics = Flag("playback.musicHaptics", false)
    /** "Effetti audio del telefono": the phone's equalizer and effects may work on Seaglass's sound. */
    val systemEffects = Flag("audio.systemEffects", false)

    /** "Fonte dei testi": where lyrics come from (see [Lyrics]). */
    val lyricsSource = Choice("lyrics.source", LyricsSource.AUTO, { k -> LyricsSource.entries.firstOrNull { it.key == k } ?: LyricsSource.AUTO }, { it.key })
    /** "Testo in lettere latine": under each line in another alphabet, how it sounds (see [LyricsRomanizer]). */
    val latinLyrics = Flag("lyrics.latin", false)
    /** "Scarica anche i testi": lyrics are kept with the downloaded songs. */
    val saveLyrics = Flag("lyrics.saveWithDownloads", true)
    /** The version of the lyrics picked for a song ("Fonte del testo"), by video ID: the last [MOST_LYRICS_CHOICES]. */
    private val lyricsChoices = LinkedHashMap<String, String>()
    private const val MOST_LYRICS_CHOICES = 500

    fun lyricsChoice(videoId: String): String? = synchronized(lyricsChoices) { lyricsChoices[videoId] }

    fun setLyricsChoice(videoId: String, version: String?) {
        val text = synchronized(lyricsChoices) {
            lyricsChoices.remove(videoId)
            if (version != null) lyricsChoices[videoId] = version
            while (lyricsChoices.size > MOST_LYRICS_CHOICES) lyricsChoices.remove(lyricsChoices.keys.first())
            lyricsChoices.entries.joinToString("\n") { "${it.key}\t${it.value}" }
        }
        prefs?.edit()?.putString("lyrics.choices", text)?.apply()
    }

    private fun loadLyricsChoices(text: String?) = synchronized(lyricsChoices) {
        lyricsChoices.clear()
        text.orEmpty().lines().map { it.split('\t') }.filter { it.size == 2 }.forEach { (id, version) -> lyricsChoices[id] = version }
    }

    /** "Anteprima nel player": the line being sung and the next under the player's cover. */
    val lyricsInPlayer = Flag("lyrics.inPlayer", false)

    /** The library as covers in a grid (the default) or as a list, in Seaglass's style and in Classico. */
    val libraryGrid = Flag("library.grid", true)
    /** "Tieni sincronizzate con Spotify", in the import from the account. */
    val spotifyKeepInSync = Flag("spotify.keepInSync", true)

    const val LONG_MIX_THRESHOLD = 15 * 60.0

    fun init(context: Context) {
        val prefs = context.getSharedPreferences("seaglass", Context.MODE_PRIVATE)
        this.prefs = prefs
        listOf(artworkColorsFlag, autoRadioFlag, skipLongMixesFlag, preferDolby, normalizeVolume, bitPerfect, lyricsInPlayer, transitionMark, keyLock, libraryGrid, spotifyKeepInSync, saveLyrics, latinLyrics, autoMixBass,
            pauseAtZeroVolume, stopWhenClosed, persistentShuffle, saveWhatPlays, newReleases, musicHaptics, systemEffects, roomNearby, roomAtLaunch, partyOn, partyAutomatic, partyReorder).forEach { it.load(prefs) }
        listOf(accentChoice, interfaceStyle, appearanceMode, wifiQuality, cellularQuality, downloadQuality, transition, autoMixTempoBend, translationTarget, updateMode, volumeLevel, lyricsSource, autoMixLength, accountWelcomeShown, lastPlaylist, lastOpenedPlaylists, roomName, episodeSpeed, partyHours, partyPhase, partyStart).forEach { it.load(prefs) }
        loadLyricsChoices(prefs.getString("lyrics.choices", null))
        LyricsDelays.load(prefs.getString("lyrics.delays", null)) { prefs.edit().putString("lyrics.delays", it).apply() }
        HiddenArtists.load(prefs.getString("recommendations.hiddenArtists", null)) { prefs.edit().putString("recommendations.hiddenArtists", it).apply() }
        ImportPace.shared.remember(prefs.getString("import.pace", null)) { prefs.edit().putString("import.pace", it).apply() }
        crossfadeState.value = prefs.getFloat("playback.crossfade", 6f)
        tempoLimitState.value = com.onda.seaglass.playback.PlaybackTempo.limitOf(prefs.getFloat("playback.tempoRange", 0f).toDouble())
        tempoState.value = com.onda.seaglass.playback.PlaybackTempo.snapped(prefs.getFloat("playback.tempo", 0f).toDouble(), tempoLimitState.value)
    }

    /** The songs' tempo, snapped as the fader's detents and kept within the range. */
    fun setTempo(value: Double) {
        val snapped = com.onda.seaglass.playback.PlaybackTempo.snapped(value, tempoLimitState.value)
        tempoState.value = snapped
        prefs?.edit()?.putFloat("playback.tempo", snapped.toFloat())?.apply()
    }

    /** The fader's range; a tempo beyond the new one comes back within it. */
    fun setTempoLimit(limit: Double) {
        tempoLimitState.value = com.onda.seaglass.playback.PlaybackTempo.limitOf(limit)
        prefs?.edit()?.putFloat("playback.tempoRange", tempoLimitState.value.toFloat())?.apply()
        setTempo(tempoState.value)
    }

    var visitorData: String?
        get() = prefs?.getString("youtube.visitorData", null) ?: memoryVisitor
        set(value) {
            memoryVisitor = value
            prefs?.edit()?.putString("youtube.visitorData", value)?.apply()
        }

    fun setAccent(accent: Accent) = accentChoice.set(accent)
    fun setArtworkColors(on: Boolean) = artworkColorsFlag.set(on)
    fun setAutoRadio(on: Boolean) = autoRadioFlag.set(on)
    fun setSkipLongMixes(on: Boolean) = skipLongMixesFlag.set(on)

    fun setCrossfadeSeconds(seconds: Float) {
        crossfadeState.value = seconds
        prefs?.edit()?.putFloat("playback.crossfade", seconds)?.apply()
    }

    /** Where playback was, to offer "Riprendi da dove eri" after the app was closed. */
    var resumeState: String?
        get() = prefs?.getString("player.resume", null)
        set(value) {
            prefs?.edit()?.putString("player.resume", value)?.apply()
        }
}
