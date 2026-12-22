package com.openaprs.app

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openaprs.app.data.AppDatabase
import com.openaprs.app.data.MessageEntity
import com.openaprs.app.data.StationEntity
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val db = AppDatabase.getInstance(app)
    private val stationDao = db.stationDao()
    private val messageDao = db.messageDao()

    val stations: StateFlow<List<StationEntity>> = stationDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val messages: StateFlow<List<MessageEntity>> = messageDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _rawLogs = MutableStateFlow<List<String>>(emptyList())
    val rawLogs: StateFlow<List<String>> = _rawLogs.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Desligado")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _callsign = MutableStateFlow("CT1ABC-7")
    val callsign: StateFlow<String> = _callsign.asStateFlow()

    private val _digiPath = MutableStateFlow("WIDE1-1,WIDE2-1")
    val digiPath: StateFlow<String> = _digiPath.asStateFlow()

    private val _lastLocation = MutableStateFlow<Location?>(null)
    val lastLocation: StateFlow<Location?> = _lastLocation.asStateFlow()

    var onSendKiss: ((ByteArray) -> Boolean)? = null

    init {
        viewModelScope.launch {
            stationDao.purgeOlderThan(System.currentTimeMillis() - 24 * 3600 * 1000L)
        }
    }

    fun setConnectionStatus(status: String, connected: Boolean) {
        _connectionStatus.value = status
        _isConnected.value = connected
    }

    fun setCallsign(value: String) { _callsign.value = value.uppercase() }
    fun setDigiPath(value: String) { _digiPath.value = value.uppercase() }
    fun setLastLocation(loc: Location) { _lastLocation.value = loc }
    fun clearLogs() { _rawLogs.value = emptyList() }

    private fun log(line: String) {
        _rawLogs.value = (listOf(line) + _rawLogs.value).take(500)
    }

    fun onPacketReceived(rawKiss: ByteArray) {
        log("RX: " + rawKiss.joinToString(" ") { "%02X".format(it) })

        when (val pkt = AprsParser.parseKissFrame(rawKiss)) {
            is AprsPacket.Position -> {
                viewModelScope.launch {
                    stationDao.upsert(
                        StationEntity(pkt.callsign, pkt.latitude, pkt.longitude, pkt.comment)
                    )
                }
                log("POS: ${pkt.callsign} -> %.5f, %.5f".format(pkt.latitude, pkt.longitude))
            }

            is AprsPacket.Message -> {
                viewModelScope.launch {
                    messageDao.insert(
                        MessageEntity(
                            sender = pkt.sender,
                            recipient = pkt.recipient,
                            text = pkt.text,
                            msgId = pkt.msgId,
                            isOutgoing = false
                        )
                    )
                }
                log("MSG: ${pkt.sender} -> ${pkt.recipient}: ${pkt.text}")

                pkt.msgId?.takeIf { _isConnected.value }?.let { id ->
                    sendAck(recipient = pkt.sender, msgId = id)
                }
            }

            is AprsPacket.MessageAck -> {
                log("ACK: ${pkt.from} confirmou msg ${pkt.ackId}")
                viewModelScope.launch { messageDao.markAcked(pkt.ackId) }
            }

            is AprsPacket.Unknown -> log("?? ${pkt.source}: ${pkt.payload.take(60)}")
            null -> Unit
        }
    }

    private fun sendAck(recipient: String, msgId: String) {
        val padded = recipient.uppercase().padEnd(9, ' ').take(9)
        val payload = ":$padded:ack$msgId"
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value,
            path = pathList(),
            aprsPayload = payload
        )
        if (onSendKiss?.invoke(frame) == true) log("TX ACK: $payload")
    }

    fun sendMessage(dest: String, text: String): Boolean {
        val padded = dest.uppercase().padEnd(9, ' ').take(9)
        val msgId = (10..99).random().toString()
        val payload = ":$padded:$text{$msgId"
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value, path = pathList(), aprsPayload = payload
        )
        val sent = onSendKiss?.invoke(frame) == true
        if (sent) {
            viewModelScope.launch {
                messageDao.insert(
                    MessageEntity(
                        sender = _callsign.value,
                        recipient = dest.uppercase(),
                        text = text,
                        msgId = msgId,
                        isOutgoing = true
                    )
                )
            }
            log("TX MSG: $payload")
        }
        return sent
    }

    fun sendBeacon(): Boolean {
        val loc = _lastLocation.value ?: return false
        val payload = GpsManager.formatAprsPosition(loc, "[OpenAPRS]")
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value, path = pathList(), aprsPayload = payload
        )
        val sent = onSendKiss?.invoke(frame) == true
        if (sent) log("TX BEACON: ${_callsign.value}>$payload")
        return sent
    }

    private fun pathList() = _digiPath.value.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
}
