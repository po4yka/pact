// SPDX-License-Identifier: MPL-2.0

package dev.po4yka.pact.feature.request

import android.Manifest.permission.BLUETOOTH_ADVERTISE
import android.Manifest.permission.BLUETOOTH_CONNECT
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.ParcelUuid
import androidx.annotation.RequiresPermission
import dev.po4yka.pact.core.ffi.TrialRadio
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel

private const val DEFAULT_MTU = 23

/** One connection per invitation. A second peer cannot continue a partial packet. */
internal class PeripheralTransfer(private val serviceId: UUID, private val hide: () -> Unit) :
    BluetoothGattServerCallback() {
    private val ready = CompletableDeferred<Unit>()
    private val requests = Channel<Request>(8)
    private var connected: BluetoothDevice? = null
    @Volatile private var mtu = DEFAULT_MTU

    private class Request(val device: BluetoothDevice, val id: Int, val value: ByteArray?)

    @RequiresPermission(allOf = [BLUETOOTH_CONNECT, BLUETOOTH_ADVERTISE])
    suspend fun transfer(
        context: Context,
        manager: BluetoothManager,
        radio: TrialRadio,
        sending: Boolean,
    ): ByteArray {
        val advertiser = checkNotNull(manager.adapter.bluetoothLeAdvertiser)
        val server = checkNotNull(manager.openGattServer(context, this))
        val callback =
            object : AdvertiseCallback() {
                override fun onStartFailure(errorCode: Int) {
                    requests.close(IllegalStateException("BLE advertising failed"))
                }
            }
        var advertising = false
        try {
            check(server.addService(service()))
            ready.await()
            val settings = AdvertiseSettings.Builder().setConnectable(true).build()
            val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(serviceId)).build()
            advertiser.startAdvertising(settings, data, callback)
            advertising = true
            return exchange(server, radio, sending) {
                if (advertising) {
                    hide()
                    advertiser.stopAdvertising(callback)
                    advertising = false
                }
            }
        } finally {
            requests.close()
            try {
                if (advertising) advertiser.stopAdvertising(callback)
            } finally {
                server.close()
            }
        }
    }

    @RequiresPermission(BLUETOOTH_CONNECT)
    private suspend fun exchange(
        server: BluetoothGattServer,
        radio: TrialRadio,
        sending: Boolean,
        onTransfer: () -> Unit,
    ): ByteArray {
        var canRead = false
        while (true) {
            val request = requests.receive()
            val value = request.value
            if (value != null && value.contentEquals(FINISH)) {
                val result = radio.finish()
                server.reply(request)
                return result
            }
            when {
                !sending -> {
                    radio.write(checkNotNull(value))
                    onTransfer()
                    server.reply(request)
                }
                value != null -> {
                    check(!canRead && !radio.complete && value.contentEquals(cursor(radio.offset)))
                    canRead = true
                    onTransfer()
                    server.reply(request)
                }
                else -> {
                    check(canRead)
                    canRead = false
                    server.reply(request, radio.read(minOf(FRAME_LIMIT, mtu - MTU_COST)))
                }
            }
        }
    }

    @RequiresPermission(BLUETOOTH_CONNECT)
    private fun BluetoothGattServer.reply(request: Request, bytes: ByteArray? = null) {
        check(sendResponse(request.device, request.id, BluetoothGatt.GATT_SUCCESS, 0, bytes))
    }

    private fun service(): BluetoothGattService {
        val service = BluetoothGattService(serviceId, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val packet =
            BluetoothGattCharacteristic(
                RADIO_PACKET,
                BluetoothGattCharacteristic.PROPERTY_READ or
                    BluetoothGattCharacteristic.PROPERTY_WRITE,
                BluetoothGattCharacteristic.PERMISSION_READ or
                    BluetoothGattCharacteristic.PERMISSION_WRITE,
            )
        check(service.addCharacteristic(packet))
        return service
    }

    override fun onServiceAdded(status: Int, service: BluetoothGattService) {
        if (status == BluetoothGatt.GATT_SUCCESS && service.uuid == serviceId) ready.complete(Unit)
        else ready.completeExceptionally(IllegalStateException("GATT service registration failed"))
    }

    @Synchronized
    override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
        if (
            connected == null &&
                status == BluetoothGatt.GATT_SUCCESS &&
                newState == BluetoothProfile.STATE_CONNECTED
        )
            connected = device
        else if (connected == device && newState != BluetoothProfile.STATE_CONNECTED)
            requests.close(IllegalStateException("BLE peer disconnected"))
    }

    @Synchronized
    override fun onMtuChanged(device: BluetoothDevice, mtu: Int) {
        if (connected == device) this.mtu = mtu
    }

    override fun onCharacteristicReadRequest(
        device: BluetoothDevice,
        requestId: Int,
        offset: Int,
        characteristic: BluetoothGattCharacteristic,
    ) {
        enqueue(Request(device, requestId, null), characteristic, offset == 0)
    }

    override fun onCharacteristicWriteRequest(
        device: BluetoothDevice,
        requestId: Int,
        characteristic: BluetoothGattCharacteristic,
        preparedWrite: Boolean,
        responseNeeded: Boolean,
        offset: Int,
        value: ByteArray,
    ) {
        enqueue(
            Request(device, requestId, value.copyOf()),
            characteristic,
            offset == 0 && !preparedWrite && responseNeeded,
        )
    }

    @Synchronized
    private fun enqueue(
        request: Request,
        characteristic: BluetoothGattCharacteristic,
        valid: Boolean,
    ) {
        if (request.device != connected) return
        when {
            !valid -> requests.close(IllegalStateException("Invalid GATT request"))
            characteristic.uuid != RADIO_PACKET ->
                requests.close(IllegalStateException("Unexpected GATT characteristic"))
            requests.trySend(request).isFailure ->
                requests.close(IllegalStateException("Cannot queue the GATT request"))
        }
    }
}
