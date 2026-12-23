package com.openaprs.app

sealed class AprsPacket {
    data class Position(
        val callsign: String,
        val latitude: Double,
        val longitude: Double,
        val comment: String,
        val path: List<String> = emptyList()
    ) : AprsPacket()

    data class Message(
        val sender: String,
        val recipient: String,
        val text: String,
        val msgId: String?,
        val path: List<String> = emptyList()
    ) : AprsPacket()

    data class MessageAck(
        val from: String,
        val to: String,
        val ackId: String,
        val path: List<String> = emptyList()
    ) : AprsPacket()

    data class Unknown(
        val source: String,
        val payload: String,
        val path: List<String> = emptyList()
    ) : AprsPacket()
}

object AprsParser {

    fun parseKissFrame(rawKiss: ByteArray): AprsPacket? {
        val ax25 = unescapeKiss(rawKiss)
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

        val srcCall = calls[1]
        val path = if (calls.size > 2) calls.drop(2) else emptyList()

        val payloadStart = idx + 2
        if (payloadStart >= ax25.size) return null

        val payload = String(
            ax25.subList(payloadStart, ax25.size).toByteArray(),
            Charsets.US_ASCII
        )
        if (payload.isEmpty()) return null

        return when {
            payload.startsWith(":") -> parseMessage(srcCall, payload, path)
            payload[0] in "!=" -> parsePosition(srcCall, payload, path)
            payload[0] in "@/'" -> parsePosition(srcCall, payload, path)
            else -> AprsPacket.Unknown(srcCall, payload, path)
        }
    }

    private fun parseMessage(sender: String, payload: String, path: List<String>): AprsPacket {
        if (payload.length < 11) return AprsPacket.Unknown(sender, payload, path)
        val addressee = payload.substring(1, 10).trim()
        if (payload[10] != ':') return AprsPacket.Unknown(sender, payload, path)
        val body = payload.substring(11)

        if (body.startsWith("ack", ignoreCase = true) && body.length > 3) {
            val ackId = body.substring(3).trim()
            if (ackId.isNotEmpty() && ackId.all { it.isLetterOrDigit() }) {
                return AprsPacket.MessageAck(sender, addressee, ackId, path)
            }
        }

        val brace = body.lastIndexOf('{')
        return if (brace >= 0) {
            AprsPacket.Message(
                sender = sender,
                recipient = addressee,
                text = body.substring(0, brace),
                msgId = body.substring(brace + 1).trim().takeIf { it.isNotEmpty() },
                path = path
            )
        } else {
            AprsPacket.Message(sender, addressee, body, null, path)
        }
    }

    private fun parsePosition(callsign: String, payload: String, path: List<String>): AprsPacket? {
        val uncompressedRegex = Regex(
            """[!=/@'](\d{2})(\d{2}\.\d{2})([NS]).(\d{3})(\d{2}\.\d{2})([EW]).(.*)"""
        )
        uncompressedRegex.find(payload)?.let { m ->
            val (latDeg, latMin, latDir, lonDeg, lonMin, lonDir, comment) = m.destructured
            var lat = latDeg.toDouble() + latMin.toDouble() / 60.0
            if (latDir == "S") lat = -lat
            var lon = lonDeg.toDouble() + lonMin.toDouble() / 60.0
            if (lonDir == "W") lon = -lon
            return AprsPacket.Position(callsign, lat, lon, comment.trim(), path)
        }

        if (payload.length >= 14 && payload[0] == '!' && payload[1] in "/\\") {
            val latB91 = payload.substring(2, 6)
            val lonB91 = payload.substring(6, 10)
            if (isBase91(latB91) && isBase91(lonB91)) {
                val lat = 90.0 - decodeBase91(latB91) / 380_926.0
                val lon = -180.0 + decodeBase91(lonB91) / 190_463.0
                val comment = if (payload.length > 14) payload.substring(14).trim() else ""
                return AprsPacket.Position(callsign, lat, lon, comment, path)
            }
        }
        return null
    }

    private fun isBase91(s: String): Boolean = s.all { it.code in 33..123 }

    private fun decodeBase91(s: String): Long {
        var v = 0L
        for (c in s) v = v * 91 + (c.code - 33)
        return v
    }

    private fun unescapeKiss(rawKiss: ByteArray): List<Byte> {
        val out = mutableListOf<Byte>()
        var i = 1
        while (i < rawKiss.size) {
            when {
                rawKiss[i] == 0xDB.toByte() && i + 1 < rawKiss.size -> {
                    when (rawKiss[i + 1]) {
                        0xDC.toByte() -> out.add(0xC0.toByte())
                        0xDD.toByte() -> out.add(0xDB.toByte())
                        else -> out.add(rawKiss[i + 1])
                    }
                    i += 2
                }
                rawKiss[i] == 0xC0.toByte() -> break
                else -> { out.add(rawKiss[i]); i++ }
            }
        }
        return out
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
