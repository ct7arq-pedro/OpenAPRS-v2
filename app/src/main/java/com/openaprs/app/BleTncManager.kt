package com.openaprs.app

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import java.util.UUID

@SuppressLint("MissingPermission")
class BleTncManager(
    private val context: Context,
    private val onPacketReceived: (ByteArray) -> Unit,
    private val onStatusChanged: (String) -> Unit
) {
    private var bluetoothGatt: BluetoothGatt? = null
    private var txCharacteristic: BluetoothGattCharacteristic? = null
    private val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    private val rxBuffer = mutableListOf<Byte>()

    fun connect(device: BluetoothDevice) {
        onStatusChanged("A ligar ao UV-5R Mini...")
        bluetoothGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        txCharacteristic = null
    }

    fun sendKissData(kissBytes: ByteArray): Boolean {
        val gatt = bluetoothGatt ?: return false
        val char = txCharacteristic ?: return false
        val chunkSize = 20
        for (i in kissBytes.indices step chunkSize) {
            val chunk = kissBytes.copyOfRange(i, minOf(i + chunkSize, kissBytes.size))
            char.value = chunk
            char.writeType = if ((char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
            if (!gatt.writeCharacteristic(char)) return false
            Thread.sleep(15)
        }
        return true
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onStatusChanged("Ligado! A procurar serviços UART/KISS...")
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                onStatusChanged("Desligado do rádio.")
                txCharacteristic = null
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            for (service in gatt.services) {
                val uuidStr = service.uuid.toString().lowercase()
                if (uuidStr.startsWith("00001800") || uuidStr.startsWith("00001801")) continue
                for (char in service.characteristics) {
                    val props = char.properties
                    if (txCharacteristic == null &&
                        ((props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                         (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)) {
                        txCharacteristic = char
                    }
                    if ((props and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                        gatt.setCharacteristicNotification(char, true)
                        val descriptor = char.getDescriptor(CCCD_UUID)
                        if (descriptor != null) {
                            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            gatt.writeDescriptor(descriptor)
                        }
                    }
                }
            }
            if (txCharacteristic != null) {
                onStatusChanged("Pronto a transmitir e receber APRS!")
            } else {
                onStatusChanged("Erro: Canal série BLE não encontrado.")
            }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val data = characteristic.value ?: return
            for (b in data) {
                if (b == 0xC0.toByte()) {
                    if (rxBuffer.isNotEmpty()) {
                        onPacketReceived(rxBuffer.toByteArray())
                        rxBuffer.clear()
                    }
                } else {
                    rxBuffer.add(b)
                }
            }
        }
    }
}
