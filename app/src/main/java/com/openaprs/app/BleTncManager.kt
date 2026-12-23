package com.openaprs.app

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue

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

    private val writeQueue = ConcurrentLinkedQueue<ByteArray>()
    @Volatile private var writing = false

    fun connect(device: BluetoothDevice) {
        onStatusChanged("A ligar ao UV-5R Mini...")
        bluetoothGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        writeQueue.clear()
        writing = false
        bluetoothGatt?.disconnect()
        bluetoothGatt?.close()
        bluetoothGatt = null
        txCharacteristic = null
    }

    /**
     * Enfileira os dados KISS para envio. Retorna imediatamente.
     * O envio real é feito em chunks de 20 bytes, serializado pelo callback onCharacteristicWrite.
     */
    fun sendKissData(kissBytes: ByteArray): Boolean {
        if (bluetoothGatt == null || txCharacteristic == null) return false
        val chunkSize = 20
        for (i in kissBytes.indices step chunkSize) {
            writeQueue.offer(kissBytes.copyOfRange(i, minOf(i + chunkSize, kissBytes.size)))
        }
        processWriteQueue()
        return true
    }

    private fun processWriteQueue() {
        if (writing) return
        val chunk = writeQueue.poll() ?: return
        val gatt = bluetoothGatt ?: return
        val char = txCharacteristic ?: return
        writing = true
        char.value = chunk
        char.writeType = if ((char.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        val accepted = gatt.writeCharacteristic(char)
        if (!accepted) {
            writing = false
            onStatusChanged("ERRO BLE: writeCharacteristic rejeitado")
            // tenta o próximo (não bloqueia a fila)
            processWriteQueue()
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                onStatusChanged("Ligado! A procurar serviços UART/KISS...")
                gatt.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                onStatusChanged("Desligado do rádio.")
                txCharacteristic = null
                writeQueue.clear()
                writing = false
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onStatusChanged("Erro a descobrir serviços (status=$status)")
                return
            }
            for (service in gatt.services) {
                val uuidStr = service.uuid.toString().lowercase()
                if (uuidStr.startsWith("00001800") || uuidStr.startsWith("00001801")) continue
                for (char in service.characteristics) {
                    val props = char.properties
                    val canWrite = (props and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                            (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
                    if (txCharacteristic == null && canWrite) {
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

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            writing = false
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onStatusChanged("ERRO BLE write: status=$status")
            }
            processWriteQueue()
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
