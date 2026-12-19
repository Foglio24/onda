package com.onda.seaglass.audio

import com.onda.seaglass.core.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import org.json.JSONObject

/**
 * Keeps what the sound processing reads ([SoundParameters]) in step with Settings and the output, as the
 * iPhone's SoundSettings. Windows doesn't tell Java Sound what kind of device the default output is, so:
 * the crossfeed is for headphones unless the chosen output says it is loudspeakers; "Correzione cuffie"
 * follows the model recognized in the chosen output's name, or the one chosen for it in "Modello cuffie"
 * (Windows's default output can only have one chosen). The Mac's Loudness dinamica and the car mode stay
 * out, as on a Mac.
 */
object SoundSettings {
    /** The key "Modello cuffie" remembers a choice under when the output is Windows's default. */
    const val DEFAULT_OUTPUT = "default"
    /** Recognized from the name (nothing stored for the output). */
    const val AUTOMATIC = "auto"
    /** No correction for this output. */
    const val NO_CORRECTION = "none"

    private val _profile = MutableStateFlow<HeadphoneProfile?>(null)
    /** The model the correction is for: chosen for the output, or recognized from its name. */
    val profile: StateFlow<HeadphoneProfile?> = _profile
    private val _choice = MutableStateFlow(AUTOMATIC)
    /** What is chosen for the output in use: [AUTOMATIC], [NO_CORRECTION] or a model's id. */
    val choice: StateFlow<String> = _choice

    private var started = false

    fun start() {
        if (started) return
        started = true
        combine(Prefs.crossfeed.state, Prefs.headphoneCorrection.state, Prefs.restoreTreble.state, Prefs.nightMode.state, Prefs.outputDevice.state) { _, _, _, _, _ -> }
            .onEach { apply() }
            .launchIn(CoroutineScope(Dispatchers.Default))
        apply()
    }

    /** The output's name as Settings has it, null for Windows's default. */
    val output: String? get() = Prefs.outputDevice.value

    /** The model recognized from the output's name (none for Windows's default, whose name says nothing). */
    val recognized: HeadphoneProfile? get() = output?.let { HeadphoneProfile.match(it) }

    fun choose(choice: String) {
        val models = chosenModels()
        val key = output ?: DEFAULT_OUTPUT
        if (choice == AUTOMATIC) models.remove(key) else models.put(key, choice)
        Prefs.store.set("audio.headphoneModels", models)
        apply()
    }

    /** A name that reads as loudspeakers or a screen, in Windows's languages: no crossfeed there. */
    fun looksLikeSpeakers(name: String): Boolean {
        val folded = name.lowercase()
        return SPEAKER_WORDS.any { folded.contains(it) }
    }

    private val SPEAKER_WORDS = listOf(
        "speaker", "altoparlant", "lautsprecher", "haut-parleur", "altavoces", "alto-falante", "динамик", "hoparlör",
        "扬声器", "揚聲器", "スピーカー", "مكبر", "hdmi", "displayport",
    )

    @Synchronized
    private fun apply() {
        val name = output
        val models = chosenModels()
        val chosen = models.optString(name ?: DEFAULT_OUTPUT).takeIf { it.isNotEmpty() } ?: AUTOMATIC
        val resolved = when (chosen) {
            AUTOMATIC -> recognized
            NO_CORRECTION -> null
            // A model no longer in the list (renamed in a later version): recognized by name again.
            else -> HeadphoneProfile.profile(chosen) ?: recognized
        }
        _choice.value = chosen
        _profile.value = resolved
        SoundParameters.update {
            it.copy(
                crossfeed = Prefs.crossfeed.value,
                plainHeadphones = name == null || !looksLikeSpeakers(name),
                nightMode = Prefs.nightMode.value,
                restoreTreble = Prefs.restoreTreble.value,
                headphoneCorrection = Prefs.headphoneCorrection.value,
                correction = resolved,
            )
        }
    }

    private fun chosenModels(): JSONObject = (Prefs.store.json("audio.headphoneModels") as? JSONObject)
        ?.let { JSONObject(it.toString()) } ?: JSONObject()
}
