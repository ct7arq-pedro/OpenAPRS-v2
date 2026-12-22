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
}
