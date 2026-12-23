package com.openaprs.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun StatusHeader(
    radioStatus: String,
    radioConnected: Boolean,
    internetEnabled: Boolean,
    gpsOk: Boolean,
    onToggleRadio: () -> Unit,
    onToggleInternet: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceDark)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        if (radioConnected) AccentCyan else Color.Gray,
                        shape = MaterialTheme.shapes.small
                    )
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "Radio: $radioStatus",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 1
            )
            IconButton(
                onClick = onToggleRadio,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    Icons.Default.PowerSettingsNew,
                    contentDescription = "Ligar/Desligar rádio",
                    tint = if (radioConnected) AccentCyan else Color.LightGray,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Internet: ",
                style = MaterialTheme.typography.bodySmall,
                color = Color.LightGray
            )
            Text(
                text = if (internetEnabled) "On" else "Off",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Bold,
                color = if (internetEnabled) AccentCyan else Color.Gray,
                modifier = Modifier.clickableNoIndication { onToggleInternet() }
            )
            Spacer(Modifier.width(16.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        if (gpsOk) Color(0xFF4CAF50) else Color(0xFFFF9800),
                        shape = MaterialTheme.shapes.small
                    )
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (gpsOk) "GPS: OK" else "GPS: s/sinal",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    this.then(
        Modifier.background(Color.Transparent)
            .padding(horizontal = 2.dp)
    )
