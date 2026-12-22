package com.openaprs.app

object KissAx25Encoder {
    private const val FEND: Byte = 0xC0.toByte()
    private const val FESC: Byte = 0xDB.toByte()
    private const val TFEND: Byte = 0xDC.toByte()
    private const val TFESC: Byte = 0xDD.toByte()
    private const val CMD_DATA: Byte = 0x00.toByte()

    private fun encodeCallsign(callsignWithSsid: String, isLast: Boolean): ByteArray {
        val parts = callsignWithSsid.split("-")
        val call = parts[0].uppercase().padEnd(6, ' ').take(6)
        val ssid = if (parts.size > 1) parts[1].toIntOrNull() ?: 0 else 0

        val out = ByteArray(7)
        for (i in 0 until 6) out[i] = (call[i].code shl 1).toByte()
        var ssidByte = 0x60 or ((ssid and 0x0F) shl 1)
        if (isLast) ssidByte = ssidByte or 0x01
        out[6] = ssidByte.toByte()
        return out
    }

    fun buildKissPacket(
        source: String,
        destination: String = "APZ001",
        path: List<String> = listOf("WIDE1-1", "WIDE2-1"),
        aprsPayload: String
    ): ByteArray {
        val ax25 = mutableListOf<Byte>()
        ax25.addAll(encodeCallsign(destination, isLast = false).toList())
        ax25.addAll(encodeCallsign(source, isLast = path.isEmpty()).toList())
        path.forEachIndexed { idx, digi ->
            ax25.addAll(encodeCallsign(digi, isLast = idx == path.size - 1).toList())
        }
        ax25.add(0x03)
        ax25.add(0xF0.toByte())
        ax25.addAll(aprsPayload.toByteArray(Charsets.US_ASCII).toList())

        val kiss = mutableListOf<Byte>()
        kiss.add(FEND)
        kiss.add(CMD_DATA)
        for (b in ax25) {
            when (b) {
                FEND -> { kiss.add(FESC); kiss.add(TFEND) }
                FESC -> { kiss.add(FESC); kiss.add(TFESC) }
                else -> kiss.add(b)
            }
        }
        kiss.add(FEND)
        return kiss.toByteArray()
    }

    /** Converte uma trama KISS/AX.25 de volta para linha APRS-IS "CALL>DEST,PATH:payload". */
    fun toAprsIsLine(kissFrame: ByteArray): String? {
        val ax25 = mutableListOf<Byte>()
        var i = 1
        while (i < kissFrame.size) {
            val b = kissFrame[i]
            when {
                b == FESC && i + 1 < kissFrame.size -> {
                    when (kissFrame[i + 1]) {
                        TFEND -> ax25.add(FEND)
                        TFESC -> ax25.add(FESC)
                        else -> ax25.add(kissFrame[i + 1])
                    }
                    i += 2
                }
                b == FEND -> break
                else -> { ax25.add(b); i++ }
            }
        }
        if (ax25.size < 16) return null

        val calls = mutableListOf<String>()
        var idx = 0
        while (idx + 7 <= ax25.size) {
            val block = ax25.subList(idx, idx + 7).toByteArray()
            calls.add(decodeCallsign(block))
            val last = (block[6].toInt() and 0x01) == 1
            idx += 7
            if (last) break
        }
        if (calls.size < 2) return null
        val dest = calls[0]
        val src = calls[1]
        val path = calls.drop(2)

        val payloadStart = idx + 2
        if (payloadStart >= ax25.size) return null
        val payload = String(ax25.subList(payloadStart, ax25.size).toByteArray(), Charsets.US_ASCII)

        val pathPart = if (path.isEmpty()) "" else "," + path.joinToString(",")
        return "$src>$dest$pathPart:$payload"
    }

    private fun decodeCallsign(bytes: ByteArray): String {
        val sb = StringBuilder()
        for (i in 0 until 6) {
            val c = (bytes[i].toInt() and 0xFF) shr 1
            if (c != 32) sb.append(c.toChar())
        }
        val ssid = (bytes[6].toInt() shr 1) and 0x0F
        return if (ssid > 0) "$sb-$ssid" else sb.toString()
    }
}
