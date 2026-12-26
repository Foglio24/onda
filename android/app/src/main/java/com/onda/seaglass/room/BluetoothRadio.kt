package com.onda.seaglass.room

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat

/**
 * The rooms nearby over this phone's Bluetooth (see [RoomBeacon]). It says and hears codes and connects to nothing.
 * Told the same again, it does what it couldn't before (the permission was given meanwhile).
 */
@SuppressLint("MissingPermission") // (Asked about each time, in `problem`; taken back midway it's an exception, caught.)
class BluetoothRadio(private val context: Context) : NearbyRadio {
    override var heard: (String) -> Unit = {}
    override var changed: () -> Unit = {}

    private val adapter: BluetoothAdapter? get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** What it was told. */
    private var code: String? = null
    private var listens = false
    /** What it's doing. */
    private var saying: Saying? = null
    private var scan: Scan? = null
    /** This Bluetooth hears, but can't be heard. */
    private var mute = false
    private var receiver: BroadcastReceiver? = null

    override val problem: NearbyProblem? get() {
        val adapter = adapter
        return when {
            adapter == null || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> NearbyProblem.MISSING
            !permissions(listens || code == null).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED } -> NearbyProblem.NOT_ALLOWED
            !adapter.isEnabled -> NearbyProblem.OFF
            listens && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && !locationOn -> NearbyProblem.LOCATION_OFF
            code != null && mute -> NearbyProblem.MISSING
            else -> null
        }
    }

    private val locationOn get() = context.getSystemService(LocationManager::class.java)?.isLocationEnabled == true

    override fun announce(code: String?) {
        this.code = code
        apply()
    }

    override fun listen(on: Boolean) {
        listens = on
        apply()
    }

    private fun apply() {
        follow(code != null || listens)
        val able = problem.let { it == null || it == NearbyProblem.LOCATION_OFF }
        if (saying?.code != code || !able) {
            saying?.let { old -> runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(old) } }
            saying = null
        }
        code?.takeIf { able && saying == null }?.let { code ->
            val advertiser = adapter?.bluetoothLeAdvertiser
            mute = advertiser == null
            val new = Saying(code)
            if (advertiser != null && runCatching { advertiser.startAdvertising(settings, advertisement(code), new) }.isSuccess) saying = new
        }
        if (listens && able) {
            if (scan == null) {
                val new = Scan()
                if (runCatching { adapter?.bluetoothLeScanner?.startScan(filters, scanning, new) }.getOrNull() != null) scan = new
            }
        } else {
            scan?.let { old -> runCatching { adapter?.bluetoothLeScanner?.stopScan(old) } }
            scan = null
        }
    }

    /** Bluetooth (or, before Android 12, the position) turned off or on, while it matters. */
    private fun follow(on: Boolean) {
        if (on == (receiver != null)) return
        if (on) {
            receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // What was going on ended with it.
                    if (adapter?.isEnabled != true) {
                        saying = null
                        scan = null
                    }
                    apply()
                    changed()
                }
            }.also {
                val news = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(LocationManager.MODE_CHANGED_ACTION) }
                // Exported, or the ones sent by Android's Bluetooth wouldn't arrive (it isn't the "system"); only the
                // system may send these two, and nothing they carry is read.
                ContextCompat.registerReceiver(context, it, news, ContextCompat.RECEIVER_EXPORTED)
            }
        } else {
            context.unregisterReceiver(receiver)
            receiver = null
        }
    }

    private inner class Saying(val code: String) : AdvertiseCallback() {
        override fun onStartFailure(errorCode: Int) {
            if (saying !== this) return
            saying = null
            mute = errorCode == ADVERTISE_FAILED_FEATURE_UNSUPPORTED
            changed()
        }
    }

    private inner class Scan : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (scan !== this) return
            val record = result.scanRecord ?: return
            val code = record.serviceUuids?.firstNotNullOfOrNull { RoomBeacon.code(it.uuid) }
                ?: record.getManufacturerSpecificData(RoomBeacon.COMPANY)?.let(RoomBeacon::code)
            code?.let(heard)
        }

        override fun onScanFailed(errorCode: Int) {
            if (scan === this) scan = null
        }
    }

    companion object {
        /** What Android asks for: to look for rooms ([looking]) or only to be found. */
        fun permissions(looking: Boolean = true): List<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE)
            // Before, whoever hears Bluetooth must be allowed to know the position; Seaglass doesn't read it.
            looking -> listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            else -> emptyList()
        }

        /** (Not connectable: there's nothing to connect to, and the phone's name stays its own.) */
        internal val settings: AdvertiseSettings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED).setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM)
            .setConnectable(false).setTimeout(0).build()

        internal fun advertisement(code: String): AdvertiseData =
            AdvertiseData.Builder().setIncludeDeviceName(false).setIncludeTxPowerLevel(false).addServiceUuid(ParcelUuid(RoomBeacon.uuid(code))).build()

        private val filters = listOf(
            ScanFilter.Builder().setServiceUuid(ParcelUuid(RoomBeacon.service), ParcelUuid(RoomBeacon.mask)).build(),
            ScanFilter.Builder().setManufacturerData(RoomBeacon.COMPANY, RoomBeacon.mark).build(),
        )
        private val scanning = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
    }
}
