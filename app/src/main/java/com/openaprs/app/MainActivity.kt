package com.openaprs.app

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.openaprs.app.data.DeliveryState
import com.openaprs.app.data.MessageEntity
import com.openaprs.app.data.StationEntity
import kotlin.math.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            OpenAprsTheme {
                OpenAprsApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("MissingPermission")
@Composable
fun OpenAprsApp(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current

    val status by viewModel.connectionStatus.collectAsStateWithLifecycle()
    val connected by viewModel.isConnected.collectAsStateWithLifecycle()
    val callsign by viewModel.callsign.collectAsStateWithLifecycle()
    val digiPath by viewModel.digiPath.collectAsStateWithLifecycle()
    val manualPasscode by viewModel.manualPasscode.collectAsStateWithLifecycle()
    val stations by viewModel.stations.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val rawLogs by viewModel.rawLogs.collectAsStateWithLifecycle()
    val lastActivity by viewModel.lastActivity.collectAsStateWithLifecycle()
    val lastLocation by viewModel.lastLocation.collectAsStateWithLifecycle()

    val useManualPosition by viewModel.useManualPosition.collectAsStateWithLifecycle()
    val manualLat by viewModel.manualLat.collectAsStateWithLifecycle()
    val manualLon by viewModel.manualLon.collectAsStateWithLifecycle()

    val beaconFormat by viewModel.beaconFormat.collectAsStateWithLifecycle()
    val beaconComment by viewModel.beaconComment.collectAsStateWithLifecycle()
    val beaconIcon by viewModel.beaconIcon.collectAsStateWithLifecycle()
    val beaconAuto by viewModel.beaconAuto.collectAsStateWithLifecycle()
    val lastBeaconHeardBy by viewModel.lastBeaconHeardBy.collectAsStateWithLifecycle()

    val retryWaitSec by viewModel.retryWaitSec.collectAsStateWithLifecycle()
    val retryCopies by viewModel.retryCopies.collectAsStateWithLifecycle()
    val longMessages by viewModel.longMessages.collectAsStateWithLifecycle()
    val keepScreenOn by viewModel.keepScreenOn.collectAsStateWithLifecycle()
    val forceBeaconNoTransport by viewModel.forceBeaconNoTransport.collectAsStateWithLifecycle()

    val internetEnabled by viewModel.internetEnabled.collectAsStateWithLifecycle()
    val internetStatus by viewModel.internetStatus.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showBleDialog by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    var showWhoHeardDialog by remember { mutableStateOf(false) }
    var showManualPosDialog by remember { mutableStateOf(false) }
    val scannedDevices = remember { mutableStateListOf<BluetoothDevice>() }

    val activity = context as? ComponentActivity
    DisposableEffect(keepScreenOn) {
        if (keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val bleManager = remember {
        BleTncManager(
            context = context.applicationContext,
            onStatusChanged = { s ->
                viewModel.setConnectionStatus(s, s.contains("Pronto", ignoreCase = true))
            },
            onPacketReceived = { rawKiss -> viewModel.onPacketReceived(rawKiss, fromInternet = false) }
        )
    }

    DisposableEffect(Unit) {
        viewModel.setRadioSender { bleManager.sendKissData(it) }
        onDispose { viewModel.setRadioSender { false } }
    }

    val gpsManager = remember { GpsManager(context) }
    var gpsPermissionGranted by remember { mutableStateOf(false) }

    LaunchedEffect(gpsPermissionGranted) {
        if (gpsPermissionGranted) {
            gpsManager.locationFlow.collect { loc ->
                viewModel.setLastLocation(loc)
            }
        }
    }

    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        gpsPermissionGranted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    LaunchedEffect(Unit) {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
            gpsPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            gpsPermissionGranted = true
        }
    }

    LaunchedEffect(connected) {
        if (connected) AprsBleService.start(context)
        else AprsBleService.stop(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.all { it }) showBleDialog = true
        else viewModel.setConnectionStatus("Permissões negadas", false)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StatusHeader(
            radioStatus = if (connected) "Ligado" else status,
            radioConnected = connected,
            internetEnabled = internetEnabled,
            gpsOk = lastLocation != null || useManualPosition,
            onToggleRadio = {
                if (connected) {
                    bleManager.disconnect()
                    viewModel.setConnectionStatus("Desligado", false)
                } else {
                    val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        arrayOf(
                            Manifest.permission.BLUETOOTH_SCAN,
                            Manifest.permission.BLUETOOTH_CONNECT,
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    } else {
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.POST_NOTIFICATIONS
                        )
                    }
                    permissionLauncher.launch(req)
                }
            },
            onToggleInternet = {
                if (internetEnabled) viewModel.disableInternet()
                else viewModel.enableInternet()
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = callsign + if (useManualPosition) " (manual)" else "",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = AccentCyan,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showManualPosDialog = true }) {
                    Icon(Icons.Default.Place, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Posição")
                }
                TextButton(onClick = { showLogDialog = true }) {
                    Icon(Icons.Default.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Log")
                }
                FilledIconButton(
                    enabled = lastLocation != null || useManualPosition,
                    onClick = { viewModel.sendBeacon() },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "Enviar Beacon")
                }
            }
            if (lastActivity.isNotBlank()) {
                Text(
                    text = lastActivity,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (selectedTab) {
                0 -> AprsMapScreen(stations = stations)
                1 -> MessagesTab(
                    messages = messages,
                    isConnected = connected || internetEnabled,
                    onSendMessage = { dest, txt -> viewModel.sendMessage(dest, txt) }
                )
                2 -> StationsTab(
                    stations = stations,
                    myLocation = lastLocation,
                    onShowWhoHeard = { showWhoHeardDialog = true }
                )
                3 -> SettingsTab(
                    callsign = callsign,
                    onCallsignChange = viewModel::setCallsign,
                    path = digiPath,
                    onPathChange = viewModel::setDigiPath,
                    manualPasscode = manualPasscode,
                    onManualPasscodeChange = viewModel::setManualPasscode,
                    internetEnabled = internetEnabled,
                    internetStatus = internetStatus,
                    onToggleInternet = { enabled ->
                        if (enabled) viewModel.enableInternet() else viewModel.disableInternet()
                    },
                    beaconFormat = beaconFormat,
                    onBeaconFormatChange = viewModel::setBeaconFormat,
                    beaconComment = beaconComment,
                    onBeaconCommentChange = viewModel::setBeaconComment,
                    beaconIcon = beaconIcon,
                    onBeaconIconChange = viewModel::setBeaconIcon,
                    beaconAuto = beaconAuto,
                    onBeaconAutoChange = viewModel::setBeaconAuto,
                    retryWaitSec = retryWaitSec,
                    onRetryWaitSecChange = viewModel::setRetryWaitSec,
                    retryCopies = retryCopies,
                    onRetryCopiesChange = viewModel::setRetryCopies,
                    longMessages = longMessages,
                    onLongMessagesChange = viewModel::setLongMessages,
                    keepScreenOn = keepScreenOn,
                    onKeepScreenOnChange = viewModel::setKeepScreenOn,
                    forceBeaconNoTransport = forceBeaconNoTransport,
                    onForceBeaconNoTransportChange = viewModel::setForceBeaconNoTransport
                )
            }
        }

        NavigationBar(containerColor = SurfaceDark) {
            NavigationBarItem(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                icon = { Icon(Icons.Default.Map, contentDescription = null) },
                label = { Text("Mapa") }
            )
            NavigationBarItem(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                icon = { Icon(Icons.AutoMirrored.Filled.Message, contentDescription = null) },
                label = { Text("Mensagens") }
            )
            NavigationBarItem(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                icon = { Icon(Icons.Default.CellTower, contentDescription = null) },
                label = { Text("Estações") }
            )
            NavigationBarItem(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                label = { Text("Config") }
            )
        }
    }

    if (showBleDialog) {
        BleScannerDialog(
            context = context,
            devices = scannedDevices,
            onDeviceSelected = { dev ->
                showBleDialog = false
                bleManager.connect(dev)
            },
            onDismiss = { showBleDialog = false }
        )
    }

    if (showLogDialog) {
        RawLogsDialog(
            logs = rawLogs,
            onClear = viewModel::clearLogs,
            onDismiss = { showLogDialog = false }
        )
    }

    if (showWhoHeardDialog) {
        AlertDialog(
            onDismissRequest = { showWhoHeardDialog = false },
            title = { Text("Quem me ouviu") },
            text = {
                if (lastBeaconHeardBy.isEmpty()) {
                    Text("Sem digipeaters registados ainda. Envia um beacon e espera por repetição.")
                } else {
                    Column {
                        Text("Último beacon repetido por:", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        lastBeaconHeardBy.forEach { call ->
                            Text("• $call", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showWhoHeardDialog = false }) { Text("Fechar") }
            }
        )
    }

    if (showManualPosDialog) {
        ManualPositionDialog(
            useManual = useManualPosition,
            currentLat = if (useManualPosition) manualLat else (lastLocation?.latitude ?: 0.0),
            currentLon = if (useManualPosition) manualLon else (lastLocation?.longitude ?: 0.0),
            onSetManual = { lat, lon ->
                viewModel.setManualPosition(lat, lon)
                showManualPosDialog = false
            },
            onUseGps = {
                viewModel.setUseManualPosition(false)
                showManualPosDialog = false
            },
            onDismiss = { showManualPosDialog = false }
        )
    }
}

@Composable
fun ManualPositionDialog(
    useManual: Boolean,
    currentLat: Double,
    currentLon: Double,
    onSetManual: (Double, Double) -> Unit,
    onUseGps: () -> Unit,
    onDismiss: () -> Unit
) {
    var latText by remember { mutableStateOf("%.5f".format(currentLat)) }
    var lonText by remember { mutableStateOf("%.5f".format(currentLon)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Posição do Beacon") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (useManual) "Modo manual ativo." else "A usar GPS do telemóvel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it },
                    label = { Text("Latitude (ex: 41.53330)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = lonText,
                    onValueChange = { lonText = it },
                    label = { Text("Longitude (ex: -8.78500)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(onClick = onUseGps) {
                    Text("Voltar a usar GPS do telemóvel")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lat = latText.replace(',', '.').toDoubleOrNull()
                val lon = lonText.replace(',', '.').toDoubleOrNull()
                if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    onSetManual(lat, lon)
                }
            }) { Text("Usar esta posição") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return r * c
}

@Composable
fun StationsTab(
    stations: List<StationEntity>,
    myLocation: android.location.Location?,
    onShowWhoHeard: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Estações (${stations.size})",
                style = MaterialTheme.typography.titleMedium,
                color = AccentCyan
            )
            TextButton(onClick = onShowWhoHeard) {
                Icon(Icons.Default.Hearing, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Quem me ouviu")
            }
        }

        if (stations.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Sem estações ouvidas ainda.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Column
        }

        val sorted = if (myLocation != null) {
            stations.sortedBy { st ->
                distanceKm(myLocation.latitude, myLocation.longitude, st.latitude, st.longitude)
            }
        } else stations

        LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
            items(sorted) { st ->
                val distText = if (myLocation != null) {
                    val d = distanceKm(myLocation.latitude, myLocation.longitude, st.latitude, st.longitude)
                    if (d < 1.0) "%.0f m".format(d * 1000) else "%.1f km".format(d)
                } else null

                ListItem(
                    headlineContent = { Text(st.callsign, fontWeight = FontWeight.Bold) },
                    supportingContent = {
                        Column {
                            if (st.comment.isNotBlank()) {
                                Text(st.comment, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                buildString {
                                    append("%.4f, %.4f".format(st.latitude, st.longitude))
                                    append(if (st.viaInternet) " • Internet" else " • Rádio")
                                    if (distText != null) append(" • $distText")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
fun MessagesTab(
    messages: List<MessageEntity>,
    isConnected: Boolean,
    onSendMessage: (String, String) -> Boolean
) {
    var recipient by remember { mutableStateOf("") }
    var messageText by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            items(messages) { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (msg.isOutgoing) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = if (msg.isOutgoing) "Para: ${msg.recipient}"
                            else "De: ${msg.sender}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(text = msg.text, style = MaterialTheme.typography.bodyMedium)
                        if (msg.isOutgoing) {
                            val (label, color) = when (msg.deliveryState) {
                                DeliveryState.PENDING -> "A enviar" to MaterialTheme.colorScheme.onSurfaceVariant
                                DeliveryState.SENT -> "Enviado (sem ACK)" to MaterialTheme.colorScheme.tertiary
                                DeliveryState.ACKED -> "Entregue" to MaterialTheme.colorScheme.primary
                                DeliveryState.FAILED -> "Falhou" to MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = label + if (msg.retries > 0) " (tentativa ${msg.retries + 1})" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = color
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = recipient,
            onValueChange = { recipient = it },
            label = { Text("Destino (ex: CT1XYZ-7)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = messageText,
                onValueChange = { messageText = it },
                label = { Text("Mensagem") },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            FilledIconButton(
                enabled = isConnected && recipient.isNotBlank() && messageText.isNotBlank(),
                onClick = {
                    onSendMessage(recipient, messageText)
                    messageText = ""
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar")
            }
        }
    }
}

@Composable
fun SettingsTab(
    callsign: String,
    onCallsignChange: (String) -> Unit,
    path: String,
    onPathChange: (String) -> Unit,
    manualPasscode: String,
    onManualPasscodeChange: (String) -> Unit,
    internetEnabled: Boolean,
    internetStatus: String,
    onToggleInternet: (Boolean) -> Unit,
    beaconFormat: BeaconFormat,
    onBeaconFormatChange: (BeaconFormat) -> Unit,
    beaconComment: String,
    onBeaconCommentChange: (String) -> Unit,
    beaconIcon: String,
    onBeaconIconChange: (String) -> Unit,
    beaconAuto: BeaconAuto,
    onBeaconAutoChange: (BeaconAuto) -> Unit,
    retryWaitSec: Int,
    onRetryWaitSecChange: (Int) -> Unit,
    retryCopies: Int,
    onRetryCopiesChange: (Int) -> Unit,
    longMessages: LongMessageMode,
    onLongMessagesChange: (LongMessageMode) -> Unit,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    forceBeaconNoTransport: Boolean,
    onForceBeaconNoTransportChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Configuração", style = MaterialTheme.typography.titleLarge, color = AccentCyan)

        OutlinedTextField(
            value = callsign,
            onValueChange = onCallsignChange,
            label = { Text("Indicativo + SSID (ex: CT1ABC-7)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = path,
            onValueChange = onPathChange,
            label = { Text("Path (ex: WIDE1-1,WIDE2-1)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = keepScreenOn, onCheckedChange = onKeepScreenOnChange)
            Spacer(Modifier.width(8.dp))
            Text("Manter ecrã ligado", style = MaterialTheme.typography.bodyMedium)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = forceBeaconNoTransport, onCheckedChange = onForceBeaconNoTransportChange)
            Spacer(Modifier.width(8.dp))
            Text("Forçar Beacon sem rádio/internet (só log)", style = MaterialTheme.typography.bodyMedium)
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Text("Beacon", style = MaterialTheme.typography.titleMedium, color = AccentCyan)

        Text("Formato", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                BeaconFormat.PLAIN to "Plain",
                BeaconFormat.COMPRESSED to "Compressed",
                BeaconFormat.MICE to "Mic-E"
            ).forEach { (fmt, label) ->
                FilterChip(
                    selected = beaconFormat == fmt,
                    onClick = { onBeaconFormatChange(fmt) },
                    label = { Text(label) }
                )
            }
        }

        Text("Ícone", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "/>" to "Carro",
                ">-" to "Casa",
                "/[" to "Pessoa",
                "/b" to "Bicicleta"
            ).forEach { (ico, label) ->
                FilterChip(
                    selected = beaconIcon == ico,
                    onClick = { onBeaconIconChange(ico) },
                    label = { Text(label) }
                )
            }
        }

        OutlinedTextField(
            value = beaconComment,
            onValueChange = onBeaconCommentChange,
            label = { Text("Comentário (ex: OpenAPRS)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Envio automático", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                BeaconAuto.OFF to "Off",
                BeaconAuto.MIN5 to "5 min",
                BeaconAuto.MIN15 to "15 min"
            ).forEach { (auto, label) ->
                FilterChip(
                    selected = beaconAuto == auto,
                    onClick = { onBeaconAutoChange(auto) },
                    label = { Text(label) }
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Text("Mensagens", style = MaterialTheme.typography.titleMedium, color = AccentCyan)

        Text("Espera entre tentativas", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(10, 30, 60).forEach { sec ->
                FilterChip(
                    selected = retryWaitSec == sec,
                    onClick = { onRetryWaitSecChange(sec) },
                    label = { Text("${sec}s") }
                )
            }
        }

        Text("Número de cópias", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3, 6, 10).forEach { n ->
                FilterChip(
                    selected = retryCopies == n,
                    onClick = { onRetryCopiesChange(n) },
                    label = { Text("$n") }
                )
            }
        }

        Text("Mensagens longas (>67 car.)", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                LongMessageMode.OFF to "Off",
                LongMessageMode.AUTOMATIC to "Automático",
                LongMessageMode.ALWAYS to "Sempre"
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = longMessages == mode,
                    onClick = { onLongMessagesChange(mode) },
                    label = { Text(label) }
                )
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Text("Internet (APRS-IS)", style = MaterialTheme.typography.titleMedium)
        Text(
            "O rádio tem sempre prioridade. Liga a internet apenas manualmente.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = manualPasscode,
            onValueChange = onManualPasscodeChange,
            label = { Text("Passcode APRS-IS (opcional)") },
            supportingText = { Text("Deixa vazio para calcular automaticamente pelo indicativo.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = internetEnabled, onCheckedChange = onToggleInternet)
            Spacer(Modifier.width(8.dp))
            Text(internetStatus, style = MaterialTheme.typography.bodySmall)
        }

        Text(
            "No UV-5R Mini: ativa MENU > BLUETOOTH > BT SERIAL antes de ligar.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun RawLogsDialog(logs: List<String>, onClear: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Monitor KISS / AX.25") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 400.dp)) {
                items(logs) { log ->
                    Text(
                        text = log,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Fechar") }
        },
        dismissButton = {
            TextButton(onClick = onClear) { Text("Limpar") }
        }
    )
}

@SuppressLint("MissingPermission")
@Composable
fun BleScannerDialog(
    context: Context,
    devices: MutableList<BluetoothDevice>,
    onDeviceSelected: (BluetoothDevice) -> Unit,
    onDismiss: () -> Unit
) {
    val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    val scanner = adapter?.bluetoothLeScanner

    DisposableEffect(Unit) {
        devices.clear()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device
                if (!dev.name.isNullOrBlank() && devices.none { it.address == dev.address }) {
                    devices.add(dev)
                }
            }
        }
        scanner?.startScan(cb)
        onDispose { scanner?.stopScan(cb) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Selecionar Rádio BLE") },
        text = {
            if (devices.isEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("A procurar dispositivos BLE...")
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                    items(devices) { dev ->
                        ListItem(
                            headlineContent = { Text(dev.name ?: "Desconhecido") },
                            supportingContent = { Text(dev.address) },
                            modifier = Modifier.clickable { onDeviceSelected(dev) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}
