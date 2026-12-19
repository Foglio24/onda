package com.onda.seaglass.audio

import com.onda.seaglass.core.L10n
import org.json.JSONArray
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The curves saved under a name, as the iPhone's: read leniently, never lost, renamed and deleted as asked. */
class UserEqualizerPresetTest {
    @Test
    fun storedPresetsAreReadLeniently() {
        val stored = JSONArray(
            """[{"id":"A","name":" Bassi ","gains":[3,2,1,0,0,0]},{"id":"A","name":"again"},{"name":"no id"},
               {"id":"B","name":"Wild","gains":[99,"x",-99]},"junk",{"id":"C","name":"   "}]""",
        )
        val presets = UserEqualizerPreset.decode(stored)
        assertEquals(listOf("A", "B"), presets.map { it.id })
        assertEquals("Bassi", presets[0].name)
        assertContentEquals(floatArrayOf(12f, 0f, -12f, 0f, 0f, 0f), presets[1].gains)
        assertTrue(UserEqualizerPreset.decode("not json").isEmpty())
        assertTrue(UserEqualizerPreset.decode(null).isEmpty())
        // What is written reads back the same.
        val again = UserEqualizerPreset.decode(UserEqualizerPreset.encode(presets).toString())
        assertEquals(presets.map { it.id to it.name }, again.map { it.id to it.name })
        assertContentEquals(presets[0].gains, again[0].gains)
    }

    @Test
    fun savingRenamingAndDeletingACurve() {
        L10n.load("it")
        Equalizer.load()
        Equalizer.select(EqualizerPreset.ROCK)
        val name = UserEqualizerPreset.suggestedName(Equalizer.state.value.userPresets)
        Equalizer.saveCurve(name)
        val saved = Equalizer.state.value.userPreset!!
        assertContentEquals(EqualizerPreset.ROCK.gains, saved.gains)
        assertEquals(name, Equalizer.state.value.title)
        // Dragging a point changes the saved curve, not "Personalizzato".
        Equalizer.setGain(0, 1f)
        assertEquals(1f, Equalizer.state.value.userPreset!!.gains[0])
        assertEquals(EqualizerPreset.ROCK, Equalizer.state.value.preset)
        Equalizer.renameUserPreset(saved.id, "  Il mio rock  ")
        assertEquals("Il mio rock", Equalizer.state.value.title)
        // Kept between launches.
        Equalizer.load()
        assertEquals(saved.id, Equalizer.state.value.userPresetId)
        // Deleted while playing, the same curve goes on as "Personalizzato".
        val gains = Equalizer.state.value.gains.copyOf()
        Equalizer.deleteUserPreset(saved.id)
        assertNull(Equalizer.state.value.userPreset)
        assertEquals(EqualizerPreset.CUSTOM, Equalizer.state.value.preset)
        assertContentEquals(gains, Equalizer.state.value.gains)
        Equalizer.select(EqualizerPreset.FLAT)
        Equalizer.setOn(false)
    }
}
