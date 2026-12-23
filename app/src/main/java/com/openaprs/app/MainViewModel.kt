package com.openaprs.app

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openaprs.app.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class BeaconFormat { PLAIN, COMPRESSED, MICE }
enum class BeaconAuto { OFF, MIN5, MIN15 }
enum class LongMessageMode { OFF, AUTOMATIC, ALWAYS }

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val settings = SettingsStore(app)

    private val db = AppDatabase.getInstance(app)
    private val stationDao = db.stationDao()
    private val messageDao = db.messageDao()

    val stations: StateFlow<List<StationEntity>> = stationDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val messages: StateFlow<List<MessageEntity>> = messageDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _rawLogs = MutableStateFlow<List<String>>(emptyList())
    val rawLogs: StateFlow<List<String>> = _rawLogs.asStateFlow()

    private val _lastActivity = MutableStateFlow("")
    val lastActivity: StateFlow<String> = _lastActivity.asStateFlow()

    private val _connectionStatus = MutableStateFlow("Desligado")
    val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _callsign = MutableStateFlow(settings.callsign)
    val callsign: StateFlow<String> = _callsign.asStateFlow()

    private val _digiPath = MutableStateFlow(settings.digiPath)
    val digiPath: StateFlow<String> = _digiPath.asStateFlow()

    private val _manualPasscode = MutableStateFlow(settings.manualPasscode)
    val manualPasscode: StateFlow<String> = _manualPasscode.asStateFlow()

    private val _lastLocation = MutableStateFlow<Location?>(null)
    val lastLocation: StateFlow<Location?> = _lastLocation.asStateFlow()

    private val _useManualPosition = MutableStateFlow(settings.useManualPosition)
    val useManualPosition: StateFlow<Boolean> = _useManualPosition.asStateFlow()

    private val _manualLat = MutableStateFlow(settings.manualLat)
    val manualLat: StateFlow<Double> = _manualLat.asStateFlow()

    private val _manualLon = MutableStateFlow(settings.manualLon)
    val manualLon: StateFlow<Double> = _manualLon.asStateFlow()

    private val _beaconFormat = MutableStateFlow(settings.beaconFormat)
    val beaconFormat: StateFlow<BeaconFormat> = _beaconFormat.asStateFlow()

    private val _beaconComment = MutableStateFlow(settings.beaconComment)
    val beaconComment: StateFlow<String> = _beaconComment.asStateFlow()

    private val _beaconIcon = MutableStateFlow(settings.beaconIcon)
    val beaconIcon: StateFlow<String> = _beaconIcon.asStateFlow()

    private val _beaconAuto = MutableStateFlow(settings.beaconAuto)
    val beaconAuto: StateFlow<BeaconAuto> = _beaconAuto.asStateFlow()

    private val _lastBeaconHeardBy = MutableStateFlow<List<String>>(emptyList())
    val lastBeaconHeardBy: StateFlow<List<String>> = _lastBeaconHeardBy.asStateFlow()

    private val _retryWaitSec = MutableStateFlow(settings.retryWaitSec)
    val retryWaitSec: StateFlow<Int> = _retryWaitSec.asStateFlow()

    private val _retryCopies = MutableStateFlow(settings.retryCopies)
    val retryCopies: StateFlow<Int> = _retryCopies.asStateFlow()

    private val _longMessages = MutableStateFlow(settings.longMessages)
    val longMessages: StateFlow<LongMessageMode> = _longMessages.asStateFlow()

    private val _keepScreenOn = MutableStateFlow(settings.keepScreenOn)
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    private val _forceBeaconNoTransport = MutableStateFlow(settings.forceBeaconNoTransport)
    val forceBeaconNoTransport: StateFlow<Boolean> = _forceBeaconNoTransport.asStateFlow()

    private var autoBeaconJob: Job? = null
    private var lastPositionRequestBeaconAt = 0L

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
        if (_beaconAuto.value != BeaconAuto.OFF) restartAutoBeacon()
    }

    fun setRadioSender(sender: (ByteArray) -> Boolean) { radioSend = sender }

    fun setConnectionStatus(status: String, connected: Boolean) {
        _connectionStatus.value = status
        _isConnected.value = connected
    }

    fun setCallsign(value: String) {
        _callsign.value = value.uppercase()
        settings.callsign = _callsign.value
    }

    fun setDigiPath(value: String) {
        _digiPath.value = value.uppercase()
        settings.digiPath = _digiPath.value
    }

    fun setManualPasscode(value: String) {
        _manualPasscode.value = value.trim()
        settings.manualPasscode = _manualPasscode.value
    }

    fun setLastLocation(loc: Location) { _lastLocation.value = loc }
    fun clearLogs() { _rawLogs.value = emptyList(); _lastActivity.value = "" }

    fun setUseManualPosition(value: Boolean) {
        _useManualPosition.value = value
        settings.useManualPosition = value
    }

    fun setManualPosition(lat: Double, lon: Double) {
        _manualLat.value = lat
        _manualLon.value = lon
        settings.manualLat = lat
        settings.manualLon = lon
        _useManualPosition.value = true
        settings.useManualPosition = true
    }

    fun setBeaconFormat(value: BeaconFormat) {
        _beaconFormat.value = value
        settings.beaconFormat = value
    }

    fun setBeaconComment(value: String) {
        _beaconComment.value = value
        settings.beaconComment = value
    }

    fun setBeaconIcon(value: String) {
        _beaconIcon.value = value
        settings.beaconIcon = value
    }

    fun setBeaconAuto(value: BeaconAuto) {
        _beaconAuto.value = value
        settings.beaconAuto = value
        restartAutoBeacon()
    }

    fun setRetryWaitSec(value: Int) {
        _retryWaitSec.value = value
        settings.retryWaitSec = value
    }

    fun setRetryCopies(value: Int) {
        _retryCopies.value = value
        settings.retryCopies = value
    }

    fun setLongMessages(value: LongMessageMode) {
        _longMessages.value = value
        settings.longMessages = value
    }

    fun setKeepScreenOn(value: Boolean) {
        _keepScreenOn.value = value
        settings.keepScreenOn = value
    }

    fun setForceBeaconNoTransport(value: Boolean) {
        _forceBeaconNoTransport.value = value
        settings.forceBeaconNoTransport = value
    }

    private fun restartAutoBeacon() {
        autoBeaconJob?.cancel()
        autoBeaconJob = null
        val intervalMs = when (_beaconAuto.value) {
            BeaconAuto.OFF -> return
            BeaconAuto.MIN5 -> 5 * 60 * 1000L
            BeaconAuto.MIN15 -> 15 * 60 * 1000L
        }
        autoBeaconJob = viewModelScope.launch {
            while (isActive) {
                delay(intervalMs)
                if (hasPosition() && (_isConnected.value || _internetEnabled.value)) {
                    sendBeacon()
                }
            }
        }
    }

    private fun hasPosition(): Boolean =
        if (_useManualPosition.value) true else _lastLocation.value != null

    private fun log(line: String) {
        _rawLogs.value = (listOf(line) + _rawLogs.value).take(500)
        _lastActivity.value = line
    }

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

    fun onPacketReceived(rawKiss: ByteArray, fromInternet: Boolean = false) {
        log((if (fromInternet) "RX-IS: " else "RX: ") +
                rawKiss.joinToString(" ") { "%02X".format(it) })

        when (val pkt = AprsParser.parseKissFrame(rawKiss)) {
            is AprsPacket.Position -> {
                val myBase = _callsign.value.substringBefore('-').uppercase()
                val srcBase = pkt.callsign.substringBefore('-').uppercase()

                if (srcBase == myBase) {
                    _lastBeaconHeardBy.value = pkt.path
                    log("WHO HEARD ME: ${pkt.path.joinToString(",")}")
                }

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

                val myBase = _callsign.value.substringBefore('-').uppercase()
                val destBase = pkt.recipient.substringBefore('-').uppercase()
                if (destBase == myBase && pkt.text.trim().equals("?APRSP", ignoreCase = true)) {
                    val now = System.currentTimeMillis()
                    if (now - lastPositionRequestBeaconAt > 60_000L) {
                        lastPositionRequestBeaconAt = now
                        log("Position request de ${pkt.sender} -> beacon")
                        sendBeacon()
                    }
                }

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
        val mode = _longMessages.value
        val shouldSplit = when (mode) {
            LongMessageMode.OFF -> false
            LongMessageMode.AUTOMATIC -> text.length > 67
            LongMessageMode.ALWAYS -> text.length > 67
        }

        if (!shouldSplit) {
            val msgId = (10..99).random().toString()
            val payload = ":$padded:$text{$msgId}"
            return sendMessageFrame(dest, text, msgId, payload)
        }

        val parts = text.chunked(67)
        var anySent = false
        parts.forEachIndexed { idx, part ->
            val partId = "%02d".format(idx + 1)
            val payload = ":$padded:$part{$partId}"
            if (sendMessageFrame(dest, part, partId, payload)) anySent = true
        }
        return anySent
    }

    private fun sendMessageFrame(dest: String, text: String, msgId: String, payload: String): Boolean {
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
        val pos = resolvePosition()
        if (pos == null) {
            log("ERRO TX BEACON: sem posição (liga GPS ou define posição manual)")
            return false
        }
        val payload = buildBeaconPayload(pos.first, pos.second)
        val frame = KissAx25Encoder.buildKissPacket(
            source = _callsign.value, path = pathList(), aprsPayload = payload
        )
        val result = router.send(frame)

        // Mostra sempre a nossa própria estação no mapa, mesmo sem transporte
        viewModelScope.launch {
            stationDao.upsert(
                StationEntity(
                    callsign = _callsign.value,
                    latitude = pos.first,
                    longitude = pos.second,
                    comment = buildBeaconComment(),
                    viaInternet = result.via == Transport.INTERNET
                )
            )
        }

        if (result.sent) {
            log("TX BEACON via ${result.via}: ${_callsign.value}>$payload")
            return true
        }
        if (_forceBeaconNoTransport.value) {
            log("BEACON FORÇADO (sem transporte): ${_callsign.value}>$payload")
            return false
        }
        log("ERRO TX BEACON (${result.reason}): ${_callsign.value}>$payload")
        return false
    }

    private fun resolvePosition(): Pair<Double, Double>? {
        return if (_useManualPosition.value) {
            Pair(_manualLat.value, _manualLon.value)
        } else {
            _lastLocation.value?.let { Pair(it.latitude, it.longitude) }
        }
    }

    private fun buildBeaconComment(): String {
        return buildString {
            if (_beaconComment.value.isNotBlank()) append(_beaconComment.value)
        }
    }

    private fun buildBeaconPayload(lat: Double, lon: Double): String {
        val comment = buildString {
            if (_beaconComment.value.isNotBlank()) append(_beaconComment.value)
        }
        val symbol = _beaconIcon.value.firstOrNull() ?: '>'
        return when (_beaconFormat.value) {
            BeaconFormat.PLAIN -> formatPlain(lat, lon, symbol, comment)
            BeaconFormat.COMPRESSED -> encodeCompressed(lat, lon, symbol, comment)
            BeaconFormat.MICE -> encodeMicE(lat, lon, comment)
        }
    }

    private fun formatPlain(lat: Double, lon: Double, symbol: Char, comment: String): String {
        val latDir = if (lat >= 0) "N" else "S"
        val lonDir = if (lon >= 0) "E" else "W"
        val absLat = kotlin.math.abs(lat)
        val absLon = kotlin.math.abs(lon)
        val latDeg = absLat.toInt()
        val latMin = (absLat - latDeg) * 60.0
        val lonDeg = absLon.toInt()
        val lonMin = (absLon - lonDeg) * 60.0
        return "!%02d%05.2f%s/%03d%05.2f%s$symbol$comment".format(
            latDeg, latMin, latDir, lonDeg, lonMin, lonDir
        )
    }

    private fun encodeCompressed(lat: Double, lon: Double, symbol: Char, comment: String): String {
        val latV = ((90.0 - lat) * 380_926.0).toLong().coerceIn(0, 7_529_536)
        val lonV = ((lon + 180.0) * 190_463.0).toLong().coerceIn(0, 7_529_536)
        val latStr = encodeBase91(latV, 4)
        val lonStr = encodeBase91(lonV, 4)
        return "!/$latStr$lonStr $symbol$comment"
    }

    private fun encodeBase91(value: Long, len: Int): String {
        val chars = CharArray(len)
        var v = value
        for (i in len - 1 downTo 0) {
            chars[i] = (33 + (v % 91)).toInt().toChar()
            v /= 91
        }
        return String(chars)
    }

    private fun encodeMicE(lat: Double, lon: Double, comment: String): String {
        val latDeg = lat.toInt()
        val lonDeg = lon.toInt()
        val latMin = ((lat - latDeg) * 60.0).toInt()
        val lonMin = ((lon - lonDeg) * 60.0).toInt()
        val latL = latDeg % 10
        val lonH = lonDeg / 10
        val lonL = lonDeg % 10
        fun d(digit: Int): Char = ('0' + digit)
        val bytes = CharArray(9)
        bytes[0] = d(latL)
        bytes[1] = d(lonH)
        bytes[2] = d(lonL)
        bytes[3] = d(latMin / 10)
        bytes[4] = d(latMin % 10)
        bytes[5] = d(lonMin / 10)
        bytes[6] = d(lonMin % 10)
        bytes[7] = '>'
        bytes[8] = ' '
        return "`" + String(bytes) + comment
    }

    private fun pathList() = _digiPath.value.split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    private fun startAckTimeout(msgId: String) {
        viewModelScope.launch {
            delay(_retryWaitSec.value * 1000L)
            val list = messages.value
            val msg = list.firstOrNull { it.msgId == msgId && it.isOutgoing }
            if (msg != null && msg.deliveryState == DeliveryState.SENT &&
                msg.retries < _retryCopies.value
            ) {
                log("Sem ACK para $msgId — reenviando (${msg.retries + 1}/${_retryCopies.value})")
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
