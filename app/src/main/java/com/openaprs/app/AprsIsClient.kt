package com.openaprs.app

import android.util.Log
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.Socket

/**
 * Cliente APRS-IS minimalista.
 * NÃO se liga sozinho — só quando connect() é chamado pelo utilizador.
 */
class AprsIsClient(
    private val callsign: String,
    private val passcode: String,
    private val onPacketReceived: (ByteArray) -> Unit,
    private val onStatusChanged: (String, Boolean) -> Unit
) {
    private var socket: Socket? = null
    private var writer: BufferedWriter? = null
    private var readerJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile var isConnected: Boolean = false
        private set

    fun connect(host: String = "rotate.aprs2.net", port: Int = 14580) {
        if (isConnected) return
        scope.launch {
            try {
                onStatusChanged("A ligar ao APRS-IS...", false)
                val s = Socket(host, port)
                socket = s
                writer = BufferedWriter(OutputStreamWriter(s.getOutputStream()))
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))

                writer?.apply {
                    write("user $callsign pass $passcode vers OpenAPRS 0.1\r\n")
                    write("filter r/41.5/-8.8/500\r\n")
                    flush()
                }

                isConnected = true
                onStatusChanged("APRS-IS ligado", true)

                readerJob = launch {
                    try {
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            if (line.startsWith("#")) continue
                            handleLine(line)
                        }
                    } catch (e: Exception) {
                        Log.e("AprsIsClient", "reader error", e)
                    } finally {
                        isConnected = false
                        onStatusChanged("APRS-IS desligado", false)
                    }
                }
            } catch (e: Exception) {
                Log.e("AprsIsClient", "connect failed", e)
                isConnected = false
                onStatusChanged("APRS-IS: ${e.message}", false)
                disconnectInternal()
            }
        }
    }

    private fun handleLine(line: String) {
        val colon = line.indexOf(':')
        if (colon <= 0) return
        val header = line.substring(0, colon)
        val payload = line.substring(colon + 1)

        val gt = header.indexOf('>')
        if (gt <= 0) return
        val src = header.substring(0, gt)
        val rest = header.substring(gt + 1)
        val parts = rest.split(",")
        val dest = parts.firstOrNull() ?: return
        val path = if (parts.size > 1) parts.drop(1) else emptyList()

        val frame = KissAx25Encoder.buildKissPacket(
            source = src,
            destination = dest,
            path = path,
            aprsPayload = payload
        )
        onPacketReceived(frame)
    }

    fun send(rawLine: String): Boolean {
        if (!isConnected) return false
        return try {
            writer?.apply {
                write(rawLine + "\r\n")
                flush()
            }
            true
        } catch (e: Exception) {
            Log.e("AprsIsClient", "send failed", e)
            false
        }
    }

    fun disconnect() {
        disconnectInternal()
    }

    private fun disconnectInternal() {
        readerJob?.cancel()
        readerJob = null
        try { writer?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        writer = null
        socket = null
        isConnected = false
        onStatusChanged("APRS-IS desligado", false)
    }
}
