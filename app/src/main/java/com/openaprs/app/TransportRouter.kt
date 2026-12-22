package com.openaprs.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Transport { RADIO, INTERNET }

data class TxResult(
    val sent: Boolean,
    val via: Transport?,
    val reason: String? = null
)

/**
 * Decide por onde enviar. Regra: rádio primeiro; internet só se o utilizador
 * tiver ativado explicitamente e o rádio não estiver disponível.
 */
class TransportRouter(
    private val isRadioConnected: () -> Boolean,
    private val sendRadio: (ByteArray) -> Boolean,
    private val isInternetConnected: () -> Boolean,
    private val sendInternet: (ByteArray) -> Boolean
) {
    private val _internetEnabled = MutableStateFlow(false)
    val internetEnabled: StateFlow<Boolean> = _internetEnabled.asStateFlow()

    fun setInternetEnabled(enabled: Boolean) {
        _internetEnabled.value = enabled
    }

    fun send(kissFrame: ByteArray): TxResult {
        // 1. Rádio tem prioridade absoluta
        if (isRadioConnected()) {
            return if (sendRadio(kissFrame)) {
                TxResult(true, Transport.RADIO)
            } else {
                // Rádio ligado mas falhou o write → tenta internet só se ativada
                if (_internetEnabled.value && isInternetConnected()) {
                    if (sendInternet(kissFrame)) {
                        TxResult(true, Transport.INTERNET, "rádio falhou, enviado por internet")
                    } else {
                        TxResult(false, null, "rádio e internet falharam")
                    }
                } else {
                    TxResult(false, null, "rádio falhou")
                }
            }
        }

        // 2. Sem rádio → internet só se explicitamente ativada
        if (_internetEnabled.value && isInternetConnected()) {
            return if (sendInternet(kissFrame)) {
                TxResult(true, Transport.INTERNET)
            } else {
                TxResult(false, null, "internet falhou")
            }
        }

        return TxResult(false, null, "sem transporte disponível")
    }
}
