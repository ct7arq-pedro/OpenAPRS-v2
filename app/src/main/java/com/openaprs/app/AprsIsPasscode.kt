package com.openaprs.app

object AprsIsPasscode {
    /** Calcula o passcode APRS-IS (0-32767) a partir do indicativo base (sem SSID). */
    fun compute(callsign: String): String? {
        val base = callsign.substringBefore('-').uppercase()
        if (base.length < 3) return null
        var hash = 0x73E2
        var i = 0
        while (i < base.length) {
            hash = hash xor (base[i].code shl 8)
            if (i + 1 < base.length) hash = hash xor base[i + 1].code
            i += 2
        }
        val code = hash and 0x7FFF
        return code.toString()
    }
}
