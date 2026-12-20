package com.onda.seaglass.playback

import android.app.UiModeManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.database.ContentObserver
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.util.Locale

/** The headphones playing now: [id] stays the same for the same pair (the key of the model chosen for it). */
data class HeadphonePort(val id: String, val name: String)

/** The car the sound plays in: through Android Auto, or a Bluetooth device taken for a car. */
data class CarPort(val id: String, val name: String, val isAndroidAuto: Boolean)

/**
 * Where the music plays when it isn't the phone's own speaker: the device's name, whether it is wired
 * (whose name is the phone's own), and whether it is headphones rather than a speaker.
 */
data class AudioOutput(val name: String, val wired: Boolean, val headphones: Boolean)

/**
 * Keeps what the audio thread reads ([SoundParameters]) in step with Impostazioni › Audio › Suono, the music
 * volume (for Loudness dinamica) and where the sound goes, as the iPhone's `SoundSettings`: the crossfeed and
 * "Correzione cuffie" are for headphones; "Modalità auto" comes on in a car (Android Auto, or a Bluetooth
 * device taken for one, which then isn't headphones). The preferences use the iPhone's keys.
 */
object SoundSettings {
    const val AUTOMATIC = "auto"
    const val NO_CORRECTION = "none"

    private const val LOUDNESS = "audio.loudnessCompensation"
    private const val CROSSFEED = "audio.crossfeed"
    private const val NIGHT = "audio.nightMode"
    private const val TREBLE = "audio.restoreTreble"
    private const val CORRECTION = "audio.headphoneCorrection"
    private const val MODELS = "audio.headphoneModels"
    private const val CAR_MODE = "audio.carMode"
    private const val CAR_SEAT = "audio.carSeat"
    private const val ROAD_NOISE = "audio.roadNoise"
    private const val CAR_DEVICES = "audio.carDevices"

    /** The switches as Settings shows them. */
    data class Switches(
        val loudness: Boolean = false,
        val crossfeed: Boolean = false,
        val nightMode: Boolean = false,
        val restoreTreble: Boolean = false,
        val headphoneCorrection: Boolean = false,
        val carMode: Boolean = false,
        val carSeat: CarSeat = CarSeat.LEFT,
        val roadNoise: Boolean = true,
    )

    /** Where the sound goes now, for Settings. */
    data class Route(
        val headphones: HeadphonePort? = null,
        /** The Bluetooth device in use, car or not (Settings can say whether it is a car). */
        val bluetooth: HeadphonePort? = null,
        val car: CarPort? = null,
        /** The model the correction is for: chosen for these headphones, or recognized from their name. */
        val profile: HeadphoneProfile? = null,
        /** What is chosen for them: [AUTOMATIC], [NO_CORRECTION] or a model's id. */
        val choice: String = AUTOMATIC,
        /** Where the music plays, for the classic player's output button; null on the phone's speaker. */
        val output: AudioOutput? = null,
    )

    private var prefs: SharedPreferences? = null
    private var audio: AudioManager? = null
    private var uiMode: UiModeManager? = null
    private val main = Handler(Looper.getMainLooper())

    private val _switches = MutableStateFlow(Switches())
    val switches: StateFlow<Switches> = _switches
    private val _route = MutableStateFlow(Route())
    val route: StateFlow<Route> = _route

    fun init(context: Context) {
        if (prefs != null) return
        val prefs = context.getSharedPreferences("seaglass", Context.MODE_PRIVATE)
        this.prefs = prefs
        audio = context.getSystemService(AudioManager::class.java)
        uiMode = context.getSystemService(UiModeManager::class.java)
        val region = context.resources.configuration.locales[0]?.country?.takeIf { it.isNotEmpty() } ?: Locale.getDefault().country
        _switches.value = Switches(
            loudness = prefs.getBoolean(LOUDNESS, false),
            crossfeed = prefs.getBoolean(CROSSFEED, false),
            nightMode = prefs.getBoolean(NIGHT, false),
            restoreTreble = prefs.getBoolean(TREBLE, false),
            headphoneCorrection = prefs.getBoolean(CORRECTION, false),
            carMode = prefs.getBoolean(CAR_MODE, false),
            carSeat = CarSeat.of(runCatching { prefs.getInt(CAR_SEAT, -1) }.getOrDefault(-1)) ?: CarSeat.standard(region),
            roadNoise = prefs.getBoolean(ROAD_NOISE, true),
        )
        audio?.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = updateRoute()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = updateRoute()
        }, main)
        // The music volume, for Loudness dinamica: the system notes every change of a volume here.
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = updateVolume()
        })
        updateVolume()
        updateRoute()
    }

    fun set(change: (Switches) -> Switches) {
        val next = change(_switches.value)
        _switches.value = next
        prefs?.edit()
            ?.putBoolean(LOUDNESS, next.loudness)
            ?.putBoolean(CROSSFEED, next.crossfeed)
            ?.putBoolean(NIGHT, next.nightMode)
            ?.putBoolean(TREBLE, next.restoreTreble)
            ?.putBoolean(CORRECTION, next.headphoneCorrection)
            ?.putBoolean(CAR_MODE, next.carMode)
            ?.putInt(CAR_SEAT, next.carSeat.key)
            ?.putBoolean(ROAD_NOISE, next.roadNoise)
            ?.apply()
        publish()
    }

    /** Says whether the Bluetooth device in use is a car (remembered for it). */
    fun setIsCar(isCar: Boolean) {
        val device = _route.value.bluetooth ?: return
        val said = stored(CAR_DEVICES)
        said.put(device.id, isCar)
        prefs?.edit()?.putString(CAR_DEVICES, said.toString())?.apply()
        updateRoute()
    }

    /** "Modello cuffie": [AUTOMATIC], [NO_CORRECTION] or a model's id, for the headphones in use. */
    fun choose(choice: String) {
        val headphones = _route.value.headphones ?: return
        val models = stored(MODELS)
        if (choice == AUTOMATIC) models.remove(headphones.id) else models.put(headphones.id, choice)
        prefs?.edit()?.putString(MODELS, models.toString())?.apply()
        updateRoute()
    }

    private fun updateVolume() {
        val audio = audio ?: return
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        if (volume != SoundParameters.state.volume) SoundParameters.update { it.copy(volume = volume) }
    }

    private fun updateRoute() {
        val outputs = currentOutputs()
        val bluetoothDevice = outputs.firstOrNull { it.type in BLUETOOTH }
        val bluetooth = bluetoothDevice?.let { port(it) }
        val car = carIn(bluetooth)
        // A car isn't headphones: no crossfeed, no correction.
        val output = if (car != null) null else outputs.firstOrNull { it.type in HEADPHONES || it.type in BLUETOOTH }
        val headphones = output?.let { port(it) }?.takeIf { port ->
            // USB audio is headphones only when it says so (a USB DAC with speakers isn't).
            output.type != AudioDeviceInfo.TYPE_USB_HEADSET && output.type != AudioDeviceInfo.TYPE_USB_DEVICE ||
                HeadphoneProfile.match(port.name) != null || stored(MODELS).has(port.id)
        }
        val choice = headphones?.let { stored(MODELS).optString(it.id).ifEmpty { null } } ?: AUTOMATIC
        val profile = headphones?.let { port ->
            when (choice) {
                AUTOMATIC -> HeadphoneProfile.match(port.name)
                NO_CORRECTION -> null
                // A model no longer in the list (renamed in a later version): recognized by name again.
                else -> HeadphoneProfile.profile(choice) ?: HeadphoneProfile.match(port.name)
            }
        }
        val playing = outputs.firstOrNull { it.type !in BUILT_IN }?.let { device ->
            AudioOutput(
                device.productName?.toString()?.trim().orEmpty(), wired = device.type in WIRED,
                headphones = device.type in HEADPHONES || device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || device.type == AudioDeviceInfo.TYPE_BLE_HEADSET,
            )
        }
        _route.value = Route(headphones, bluetooth, car, profile, choice, playing)
        publish()
    }

    /**
     * Reads the route again. Devices coming and going are noticed by themselves; this is for a choice
     * made in the system's output switcher between devices already connected.
     */
    fun refreshRoute() {
        if (audio != null) updateRoute()
    }

    /** The outputs media plays on: asked of the system where it can say, else the connected ones by priority. */
    private fun currentOutputs(): List<AudioDeviceInfo> {
        val audio = audio ?: return emptyList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            val devices = runCatching { audio.getAudioDevicesForAttributes(attributes) }.getOrNull()
            if (!devices.isNullOrEmpty()) return devices
        }
        val connected = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return listOfNotNull(
            connected.firstOrNull { it.type in WIRED },
            connected.firstOrNull { it.type in BLUETOOTH },
            connected.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE },
        ).take(1)
    }

    /** The car the sound plays in: Android Auto, or a Bluetooth device said to be a car in Settings or recognized by its name. */
    private fun carIn(bluetooth: HeadphonePort?): CarPort? {
        if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_CAR) {
            return CarPort("android-auto", bluetooth?.name ?: "Android Auto", isAndroidAuto = true)
        }
        bluetooth ?: return null
        val said = stored(CAR_DEVICES).let { if (it.has(bluetooth.id)) it.optBoolean(bluetooth.id) else null }
        return if (said ?: CarNames.matches(bluetooth.name)) CarPort(bluetooth.id, bluetooth.name, isAndroidAuto = false) else null
    }

    private fun port(device: AudioDeviceInfo): HeadphonePort {
        val name = device.productName?.toString()?.trim().orEmpty()
        val kind = if (device.type in BLUETOOTH) "bluetooth" else if (device.type in WIRED) "wired" else "usb"
        return HeadphonePort("$kind:$name", name)
    }

    private fun publish() {
        val switches = _switches.value
        val route = _route.value
        SoundParameters.update {
            it.copy(
                loudness = switches.loudness,
                crossfeed = switches.crossfeed,
                plainHeadphones = route.headphones != null,
                nightMode = switches.nightMode,
                restoreTreble = switches.restoreTreble,
                headphoneCorrection = switches.headphoneCorrection,
                correction = route.profile,
                carMode = switches.carMode,
                inCar = route.car != null,
                carSeat = switches.carSeat,
                roadNoise = switches.roadNoise,
            )
        }
    }

    private fun stored(key: String): JSONObject =
        prefs?.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()

    private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET)
    private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER)
    private val HEADPHONES = WIRED + setOf(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE)
    private val BUILT_IN = setOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE)
}
