package com.openaprs.app

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openaprs.app.data.*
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

    private val _manualPasscode = MutableStateFlow("")
    val manualPasscode: StateFlow<String> = _manualPasscode.asStateFlow()

    private val _lastLocation = MutableStateFlow<Location?>(null)
    val lastLocation: StateFlow<Location?> = _lastLocation.asStateFlow()

    // --- Transporte ---
    private val _internetEnabled = MutableStateFlow(false)
    val internetEnabled: StateFlow<Boolean> = _internetEnabled.asStateFlow()

    private val _internetStatus = MutableStateFlow("APRS-IS desligado")
    val internetStatus: StateFlow<String> = _internetStatus.asStateFlow()

    private var radioSend: ((ByteArray) -> Boolean)? = null
    private var internetClient: AprsIsClient? = null

    private val router = TransportRouter(
        isRadioConnected = { _isConnected.value },
        sendRadio = { frame -> radioSend?.invoke(frame) == true },
        isInternetConnected = { internetClient?.isConnected == true },
        sendInternet = { frame ->
            val line = KissAx25Encoder.toAprsIsLine(frame) ?: return@TransportRouter false
            internetClient?.send(line) == true
        }
    )

    init {
        viewModelScope.launch {
            stationDao.purgeOlderThan(System.currentTimeMillis() - 24 * 3600 * 1000L)
        }
    }

    fun setRadioSender(sender: (ByteArray) -> Boolean) { radioSend = sender }

    fun setConnectionStatus(status: String, connected: Boolean) {
        _connectionStatus.value = status
        _isConnected.value = connected
    }

    fun setCallsign(value: String) { _callsign.value = value.uppercase() }
    fun setDigiPath(value: String) { _digiPath.value = value.uppercase() }
    fun setManualPasscode(value: String) { _manualPasscode.value = value.trim() }
    fun setLastLocation(loc: Location) { _lastLocation.value = loc }
    fun clearLogs() { _rawLogs.value = emptyList() }

    private fun log(line: String) {
        _rawLogs.value = (listOf(line) + _rawLogs.value).take(500)
    }

    // --- Internet: só ativa por ação do utilizador ---

    fun enableInternet() {
        if (_internetEnabled.value) return
        val pass = _manualPasscode.value.ifBlank {
            AprsIsPasscode.compute(_callsign.value.substringBefore('-')) ?: ""
        }.ifBlank { null }
        if (pass == null) {
            _internetStatus.value = "Indicativo inválido para APRS-IS"
            return
        }
        val client = AprsIsClient(
            callsign = _callsign.value,
            passcode = pass,
            onPacketReceived = { frame -> onPacketReceived(frame, fromInternet = true) },
            onStatusChanged = { msg, ok ->
                _internetStatus.value = msg
                if (!ok && _internetEnabled.value && msg.contains("desligado", ignoreCase = true)) {
                    _internetEnabled.value = false
                }
            }
        )
        internetClient = client
        _internetEnabled.value = true
        router.setInternetEnabled(true)
        client.connect()
        log("APRS-IS: pedido de ligação (manual)")
    }

    fun disableInternet() {
        _internetEnabled.value = false
        router.setInternetEnabled(false)
        internetClient?.disconnect()
        internetClient = null
        _internetStatus.value = "APRS-IS desligado"
        log("APRS-IS: desligado pelo utilizador")
    }

    // --- RX ---

    fun onPacketReceived(rawKiss: ByteArray, fromInternet: Boolean = false) {
        log((if (fromInternet) "RX-IS: " else "RX: ") +
                rawKiss.joinToString(" ") { "%02X".format(it) })

        when (val pkt = AprsParser.parseKissFrame(rawKiss)) {
            is AprsPacket.Position -> {
                viewModelScope.launch {
                    stationDao.upsert(
                        StationEntity(
                            callsign = pkt.callsign,
                            latitude = pkt.latitude,
                            longitude = pkt.longitude,
                            comment = pkt.comment,
                            viaInternet = fromInternet
                        )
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
                            isOutgoing = false,
                            deliveryState = DeliveryState.ACKED
                        )
                    )
                }
                log("MSG: ${pkt.sender} -> ${pkt.recipient}: ${pkt.text}")

                pkt.msgId?.let { id -> sendAck(recipient = pkt.sender, msgId = id) }
            }

            is AprsPacket.MessageAck -> {
                log("ACK: ${pkt.from} confirmou msg ${pkt.ackId}")
                viewModelScope.launch {
                    messageDao.updateState(pkt.ackId, DeliveryState.ACKED, System.currentTimeMillis())
                }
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
        val result = router.send(frame)
        log("TX ACK via ${result.via ?: "nenhum"}: $payload" +
                (result.reason?.let { " ($it)" } ?: ""))
    }

    fun sendMessage(dest: String, text: String): Boolean {
        val padded = dest.uppercase().padEnd(9, ' ').take(9)
        val msgId = (10..99).random().toString()
        val payload = ":$padded:$text{$msgId}"
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value, path = pathList(), aprsPayload = payload
        )
        val result = router.send(frame)
        if (result.sent) {
            viewModelScope.launch {
                messageDao.insert(
                    MessageEntity(
                        sender = _callsign.value,
                        recipient = dest.uppercase(),
                        text = text,
                        msgId = msgId,
                        isOutgoing = true,
                        deliveryState = DeliveryState.SENT
                    )
                )
            }
            log("TX MSG via ${result.via}: $payload")
            startAckTimeout(msgId)
            return true
        } else {
            log("ERRO TX MSG (${result.reason}): $payload")
            return false
        }
    }

    fun sendBeacon(): Boolean {
        val loc = _lastLocation.value ?: return false
        val payload = GpsManager.formatAprsPosition(loc, "[OpenAPRS]")
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value, path = pathList(), aprsPayload = payload
        )
        val result = router.send(frame)
        if (result.sent) log("TX BEACON via ${result.via}: ${_callsign.value}>$payload")
        else log("ERRO TX BEACON (${result.reason})")
        return result.sent
    }

    private fun pathList() = _digiPath.value.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    // --- Retry e timeout de ACK ---

    private fun startAckTimeout(msgId: String) {
        viewModelScope.launch {
            kotlinx.coroutines.delay(30_000L)
            val list = messages.value
            val msg = list.firstOrNull { it.msgId == msgId && it.isOutgoing }
            if (msg != null && msg.deliveryState == DeliveryState.SENT) {
                log("Sem ACK para $msgId — reenviando")
                val padded = msg.recipient.uppercase().padEnd(9, ' ').take(9)
                val payload = ":$padded:${msg.text}{$msgId}"
                val frame = KissAx25Encoder.buildKissPacket(
                    source = _callsign.value, path = pathList(), aprsPayload = payload
                )
                val result = router.send(frame)
                if (result.sent) {
                    messageDao.incrementRetries(msgId)
                    log("Retry TX via ${result.via}: $payload")
                    startAckTimeout(msgId)
                }
            }
        }
    }
}
