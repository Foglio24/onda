package com.onda.seaglass.room

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.content.Intent
import android.location.LocationManager
import android.os.ParcelUuid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

/** The phone's Bluetooth for "Dispositivi vicini", on Android's own classes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BluetoothRadioCheck {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val adapter: BluetoothAdapter = app.getSystemService(BluetoothManager::class.java).adapter
    private val heard = ArrayList<String>()
    private var changes = 0
    private val radio = BluetoothRadio(app).apply {
        heard = { this@BluetoothRadioCheck.heard += it }
        changed = { changes++ }
    }

    @Before
    fun start() {
        shadowOf(app.packageManager).setSystemFeature("android.hardware.bluetooth_le", true)
        power(true)
    }

    private fun allow() = shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)

    private fun power(on: Boolean) {
        shadowOf(adapter).setState(if (on) BluetoothAdapter.STATE_ON else BluetoothAdapter.STATE_OFF)
        app.sendBroadcast(Intent(BluetoothAdapter.ACTION_STATE_CHANGED))
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private val said get() = shadowOf(adapter.bluetoothLeAdvertiser).advertisementRequestCount
    private val scans get() = shadowOf(adapter.bluetoothLeScanner).activeScans

    @Test
    fun nothingHappensWithoutThePermission() {
        radio.announce("ABC234")
        radio.listen(true)
        assertEquals(NearbyProblem.NOT_ALLOWED, radio.problem)
        assertEquals(0, said)
        assertTrue(scans.isEmpty())
        // Granted meanwhile: the next time it's told the same, it does it.
        allow()
        radio.announce("ABC234")
        radio.listen(true)
        assertEquals(null, radio.problem)
        assertEquals(1, said)
        assertEquals(1, scans.size)
    }

    @Test
    fun looksOnlyForRooms() {
        allow()
        radio.listen(true)
        radio.listen(true)
        val filters = scans.single().scanFilters()!!
        assertEquals(RoomBeacon.service, filters[0].serviceUuid!!.uuid)
        assertEquals(RoomBeacon.mask, filters[0].serviceUuidMask!!.uuid)
        assertEquals(RoomBeacon.COMPANY, filters[1].manufacturerId)
        assertTrue(filters[1].manufacturerData!!.contentEquals(RoomBeacon.mark))
        radio.listen(false)
        assertTrue(scans.isEmpty())
    }

    @Test
    fun hearsBothForms() {
        allow()
        radio.listen(true)
        val uuid = RoomBeacon.uuid("ABC234")
        val service = ByteBuffer.allocate(16).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(uuid.leastSignificantBits).putLong(uuid.mostSignificantBits).array()
        val windows = RoomBeacon.data("ZX9K2M")
        for (record in listOf(
            byteArrayOf(2, 1, 6, 17, 7) + service,
            byteArrayOf((windows.size + 3).toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()) + windows,
            byteArrayOf(3, 3, 0x0A, 0x18),
            byteArrayOf(),
        )) {
            for (callback in shadowOf(adapter.bluetoothLeScanner).scanCallbacks) callback.onScanResult(1, ScanResult(adapter.getRemoteDevice("00:11:22:33:44:55"), parsed(record), -60, 0))
        }
        assertEquals(listOf("ABC234", "ZX9K2M"), heard)
    }

    private fun parsed(bytes: ByteArray): ScanRecord? =
        ScanRecord::class.java.getDeclaredMethod("parseFromBytes", ByteArray::class.java).invoke(null, bytes) as ScanRecord?

    @Test
    fun saysOneRoomAtATimeWithoutTheDevicesName() {
        allow()
        radio.announce("ABC234")
        radio.announce("ABC234")
        assertEquals(1, said)
        radio.announce("ZX9K2M")
        assertEquals("the old one is no longer said", 1, said)
        radio.announce(null)
        assertEquals(0, said)
        val data = BluetoothRadio.advertisement("ABC234")
        assertEquals(listOf(ParcelUuid(RoomBeacon.uuid("ABC234"))), data.serviceUuids)
        assertFalse(data.includeDeviceName)
        assertFalse(BluetoothRadio.settings.isConnectable)
        assertEquals("until it's told to stop", 0, BluetoothRadio.settings.timeout)
    }

    @Test
    fun followsBluetoothBeingTurnedOffAndOn() {
        allow()
        radio.announce("ABC234")
        radio.listen(true)
        changes = 0
        power(false)
        assertEquals(NearbyProblem.OFF, radio.problem)
        assertTrue(changes > 0)
        power(true)
        assertEquals(null, radio.problem)
        // (Android forgets by itself what was going on when Bluetooth went off; Robolectric still counts it.)
        assertEquals("looks again by itself", 2, scans.size)
        assertEquals("is said again by itself", 2, said)
    }

    @Test
    fun nothingIsLeftBehind() {
        allow()
        val before = shadowOf(app).registeredReceivers.size
        radio.announce("ABC234")
        radio.listen(true)
        assertEquals(before + 1, shadowOf(app).registeredReceivers.size)
        radio.announce(null)
        radio.listen(false)
        assertEquals(before, shadowOf(app).registeredReceivers.size)
    }

    @Test
    fun aDeviceWithoutBluetoothSaysSo() {
        shadowOf(app.packageManager).setSystemFeature("android.hardware.bluetooth_le", false)
        allow()
        radio.listen(true)
        assertEquals(NearbyProblem.MISSING, radio.problem)
    }

    /** Android 10 and 11 give what Bluetooth hears only to who may know the position, and with the position on. */
    @Test
    @Config(sdk = [30])
    fun androidElevenAsksForThePosition() {
        val location = shadowOf(app.getSystemService(LocationManager::class.java))
        location.setLocationEnabled(true)
        radio.listen(true)
        assertEquals(NearbyProblem.NOT_ALLOWED, radio.problem)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        radio.listen(true)
        assertEquals(null, radio.problem)
        assertEquals(1, scans.size)
        location.setLocationEnabled(false)
        app.sendBroadcast(Intent(LocationManager.MODE_CHANGED_ACTION))
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(NearbyProblem.LOCATION_OFF, radio.problem)
        // Whoever only wants to be found needs neither.
        radio.listen(false)
        radio.announce("ABC234")
        assertEquals(null, radio.problem)
        assertEquals(1, said)
    }
}
