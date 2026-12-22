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
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothConnected
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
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
    val stations by viewModel.stations.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val rawLogs by viewModel.rawLogs.collectAsStateWithLifecycle()
    val lastLocation by viewModel.lastLocation.collectAsStateWithLifecycle()

    val internetEnabled by viewModel.internetEnabled.collectAsStateWithLifecycle()
    val internetStatus by viewModel.internetStatus.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showBleDialog by remember { mutableStateOf(false) }
    val scannedDevices = remember { mutableStateListOf<BluetoothDevice>() }

    val bleManager = remember {
        BleTncManager(
            context = context.applicationContext,
            onStatusChanged = { s ->
                viewModel.setConnectionStatus(s, s.contains("Pronto", ignoreCase = true))
            },
            onPacketReceived = { rawKiss -> viewModel.onPacketReceived(rawKiss, fromInternet = false) }
        )
    }

    // Liga o sender do rádio ao ViewModel
    DisposableEffect(Unit) {
        viewModel.setRadioSender { bleManager.sendKissData(it) }
        onDispose { viewModel.setRadioSender { false } }
    }

    // --- GPS contínuo com correção de permissão ---
    val gpsManager = remember { GpsManager(context) }
    var gpsPermissionGranted by remember { mutableStateOf(false) }

    LaunchedEffect(gpsPermissionGranted) {
        if (gpsPermissionGranted) {
            gpsManager.locationFlow.collect { viewModel.setLastLocation(it) }
        }
    }

    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        gpsPermissionGranted = perms.values.any { it }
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

    // --- Foreground Service ---
    LaunchedEffect(connected) {
        if (connected) AprsBleService.start(context)
        else AprsBleService.stop(context)
    }

    // --- Permissões Bluetooth / Notificações ---
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        if (perms.values.all { it }) showBleDialog = true
        else viewModel.setConnectionStatus("Permissões negadas", false)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("OpenAPRS", fontWeight = FontWeight.Bold)
                        Text(status, style = MaterialTheme.typography.labelSmall)
                    }
                },
                actions = {
                    IconButton(
                        enabled = (connected || internetEnabled) && lastLocation != null,
                        onClick = { viewModel.sendBeacon() }
                    ) {
                        Icon(Icons.Default.MyLocation, contentDescription = "Beacon")
                    }

                    IconButton(onClick = {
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
                    }) {
                        Icon(
                            imageVector = if (connected) Icons.Default.BluetoothConnected
                            else Icons.Default.Bluetooth,
                            tint = if (connected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            contentDescription = "Bluetooth"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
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
                    icon = { Icon(Icons.Default.Terminal, contentDescription = null) },
                    label = { Text("Pacotes") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Config") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (selectedTab) {
                0 -> AprsMapScreen(stations = stations)
                1 -> MessagesTab(
                    messages = messages,
                    isConnected = connected || internetEnabled,
                    onSendMessage = { dest, txt -> viewModel.sendMessage(dest, txt) }
                )
                2 -> RawLogsTab(logs = rawLogs, onClear = viewModel::clearLogs)
                3 -> SettingsTab(
                    callsign = callsign,
                    onCallsignChange = viewModel::setCallsign,
                    path = digiPath,
                    onPathChange = viewModel::setDigiPath,
                    internetEnabled = internetEnabled,
                    internetStatus = internetStatus,
                    onToggleInternet = { enabled ->
                        if (enabled) viewModel.enableInternet()
                        else viewModel.disableInternet()
                    }
                )
            }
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
            label = { Text("Indicativo Destino (ex: CT1XYZ-7)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = messageText,
                onValueChange = { if (it.length <= 67) messageText = it },
                label = { Text("Mensagem APRS (max. 67 car.)") },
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
fun RawLogsTab(logs: List<String>, onClear: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Monitor KISS / AX.25", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onClear) { Text("Limpar") }
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            items(logs) { log ->
                Text(
                    text = log,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 3.dp)
                )
                HorizontalDivider()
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
    internetEnabled: Boolean,
    internetStatus: String,
    onToggleInternet: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Configuracao da Estacao", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = callsign,
            onValueChange = onCallsignChange,
            label = { Text("O teu Indicativo + SSID (ex: CT1ABC-7)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = path,
            onValueChange = onPathChange,
            label = { Text("Caminho Digipeater (Path)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

        Text("APRS-IS (Internet)", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "Rádio tem sempre prioridade. Ativa isto só se quiseres enviar/receber via internet quando o rádio não está disponível.",
            style = MaterialTheme.typography.bodySmall
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = internetEnabled,
                onCheckedChange = onToggleInternet
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(internetStatus, style = MaterialTheme.typography.bodySmall)
        }

        Text(
            text = "Dica: no UV-5R Mini, ativa MENU > BLUETOOTH > BT SERIAL antes de ligar.",
            style = MaterialTheme.typography.bodySmall
        )
    }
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
        title = { Text("Selecionar Radio BLE") },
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
