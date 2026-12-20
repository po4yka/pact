// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.Manifest.permission.BLUETOOTH_SCAN
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattConnectionSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.ParcelUuid
import androidx.annotation.RequiresPermission
import dev.po4yka.pact.core.ffi.TrialRadio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel

private const val LARGE_MTU = 517

/** The central does exactly one GATT transaction at a time. */
internal class CentralTransfer : BluetoothGattCallback() {
    private val events = Channel<Event>(8)

    private sealed interface Event {
        data object Connected : Event

        data object Discovered : Event

        data class Mtu(val size: Int) : Event

        data object Written : Event

        class Read(val value: ByteArray) : Event
    }

    @RequiresPermission(allOf = [BLUETOOTH_CONNECT, BLUETOOTH_SCAN])
    suspend fun transfer(
        manager: BluetoothManager,
        radio: TrialRadio,
        sending: Boolean,
    ): ByteArray {
        val device = discover(manager, radio)
        val settings =
            BluetoothGattConnectionSettings.Builder()
                .setTransport(BluetoothDevice.TRANSPORT_LE)
                .setAutoConnectEnabled(false)
                .setAutomaticMtuEnabled(false)
                .build()
        val gatt = checkNotNull(device.connectGatt(settings, { it.run() }, this))
        try {
            check(events.receive() == Event.Connected)
            check(gatt.requestMtu(LARGE_MTU))
            val mtu = (events.receive() as Event.Mtu).size
            check(gatt.discoverServices())
            check(events.receive() == Event.Discovered)
            val packet =
                checkNotNull(gatt.getService(radio.service)?.getCharacteristic(RADIO_PACKET))
            while (!radio.complete) {
                if (sending) write(gatt, packet, radio.read(minOf(FRAME_LIMIT, mtu - MTU_COST)))
                else {
                    write(gatt, packet, cursor(radio.offset))
                    check(gatt.readCharacteristic(packet))
                    radio.write((events.receive() as Event.Read).value)
                }
            }
            val result = radio.finish()
            write(gatt, packet, FINISH)
            return result
        } finally {
            events.close()
            gatt.close()
        }
    }

    @RequiresPermission(BLUETOOTH_SCAN)
    private suspend fun discover(manager: BluetoothManager, radio: TrialRadio): BluetoothDevice {
        val scanner = checkNotNull(manager.adapter.bluetoothLeScanner)
        val device = CompletableDeferred<BluetoothDevice>()
        val callback =
            object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    device.complete(result.device)
                }

                override fun onScanFailed(errorCode: Int) {
                    device.completeExceptionally(IllegalStateException("BLE scan failed"))
                }
            }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(radio.service)).build()
        val settings =
            ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(listOf(filter), settings, callback)
        try {
            return device.await()
        } finally {
            scanner.stopScan(callback)
        }
    }

    @RequiresPermission(BLUETOOTH_CONNECT)
    private suspend fun write(
        gatt: BluetoothGatt,
        packet: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        val status =
            gatt.writeCharacteristic(packet, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        check(status == BluetoothStatusCodes.SUCCESS)
        check(events.receive() == Event.Written)
    }

    private fun emit(success: Boolean, event: Event) {
        if (!success) events.close(IllegalStateException("GATT operation failed"))
        else if (events.trySend(event).isFailure)
            events.close(IllegalStateException("Cannot queue the GATT event"))
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        emit(
            status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED,
            Event.Connected,
        )
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        emit(status == BluetoothGatt.GATT_SUCCESS, Event.Mtu(mtu))
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        emit(status == BluetoothGatt.GATT_SUCCESS, Event.Discovered)
    }

    override fun onCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
    ) {
        emit(
            status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == RADIO_PACKET,
            Event.Read(value),
        )
    }

    override fun onCharacteristicWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        status: Int,
    ) {
        emit(
            status == BluetoothGatt.GATT_SUCCESS && characteristic.uuid == RADIO_PACKET,
            Event.Written,
        )
    }
}
