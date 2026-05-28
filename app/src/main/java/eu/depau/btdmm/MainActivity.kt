package eu.depau.btdmm

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import eu.depau.btdmm.protocol.DisplayIcon
import eu.depau.btdmm.protocol.DmmMeasurement
import eu.depau.btdmm.service.DmmService
import eu.depau.btdmm.ui.theme.BluetoothMultimeterTheme

class MainActivity : ComponentActivity() {

    private var dmmService: DmmService? = null
    private var isBound by mutableStateOf(false)
    private var hasPermissionsState by mutableStateOf(false)

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(className: ComponentName, service: IBinder) {
            val binder = service as DmmService.LocalBinder
            dmmService = binder.getService()
            isBound = true
            Log.d(TAG, "Service Bound successfully")
        }

        override fun onServiceDisconnected(arg0: ComponentName) {
            dmmService = null
            isBound = false
            Log.d(TAG, "Service Unbound/Disconnected")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        hasPermissionsState = checkRequiredPermissions()

        setContent {
            BluetoothMultimeterTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (!hasPermissionsState) {
                            PermissionScreen(
                                onRequestPermissions = { requestPermissionsLauncher.launch(getRequiredPermissionsArray()) }
                            )
                        } else {
                            LaunchedEffect(Unit) {
                                val intent = Intent(this@MainActivity, DmmService::class.java)
                                try {
                                    startService(intent)
                                    bindService(intent, connection, Context.BIND_AUTO_CREATE)
                                } catch (e: Exception) {
                                    Log.e(TAG, "Failed to start/bind DmmService", e)
                                }
                            }

                            MainScreen(
                                dmmService = dmmService,
                                isBound = isBound
                            )
                        }
                    }
                }
            }
        }
    }

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.all { it.value }
        hasPermissionsState = granted
        if (granted) {
            Toast.makeText(this, "Permissions granted", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Bluetooth/Notification permissions required for app functionality", Toast.LENGTH_LONG).show()
        }
    }

    private fun checkRequiredPermissions(): Boolean {
        return getRequiredPermissionsArray().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun getRequiredPermissionsArray(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
            list.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list.toTypedArray()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(connection)
            isBound = false
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}

@Composable
fun PermissionScreen(onRequestPermissions: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(80.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(24.dp))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "⚡", fontSize = 38.sp)
        }

        Spacer(modifier = Modifier.height(32.dp))

        Text(
            text = "Multimeter Dashboard",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Stream real-time telemetry from your digital multimeter directly to your phone and ActiveLook AR glasses. Permissions are required for Bluetooth scanning and background updates.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        )

        Spacer(modifier = Modifier.height(48.dp))

        Button(
            onClick = onRequestPermissions,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            )
        ) {
            Text(
                text = "Get Started",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun MainScreen(dmmService: DmmService?, isBound: Boolean) {
    if (!isBound || dmmService == null) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 3.dp,
                modifier = Modifier.size(48.dp)
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Initializing telemetry bridge...",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
            )
        }
        return
    }

    val dmmState by dmmService.dmmState.collectAsState()
    val glassesState by dmmService.glassesState.collectAsState()
    val measurement by dmmService.lastMeasurement.collectAsState()
    val statusMessage by dmmService.statusMessage.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        AppHeader()

        MultimeterLcd(measurement = measurement, dmmState = dmmState)

        // Device Connection Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ConnectionCard(
                    title = "Multimeter",
                    subtitle = "Model: BLE DMM",
                    state = dmmState,
                    onConnect = { dmmService.connectDmm() },
                    onDisconnect = { dmmService.disconnectDmm() }
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ConnectionCard(
                    title = "AR HUD",
                    subtitle = "ActiveLook Glasses",
                    state = glassesState,
                    onConnect = { dmmService.connectGlasses() },
                    onDisconnect = { dmmService.disconnectGlasses() }
                )
            }
        }

        ConsoleLog(message = statusMessage)
    }
}

@Composable
fun AppHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
    ) {
        Text(
            text = "Multimeter viewer",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultimeterLcd(measurement: DmmMeasurement?, dmmState: DmmService.ConnectionState) {
    val isConnected = dmmState == DmmService.ConnectionState.CONNECTED
    val isDmmActive = isConnected && measurement != null

    val displayValue = if (isDmmActive) {
        val raw = measurement.displayedValue
        val isNumeric = raw.any { it.isDigit() }
        if (isNumeric && !raw.startsWith("-")) " $raw" else raw
    } else {
        "  --- "
    }
    val displayUnit = if (isDmmActive) measurement!!.valueUnit ?: "" else ""

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF090D16) // OLED black display background
        ),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Badges FlowRow
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val activeIcons = if (isDmmActive) measurement!!.displayedIcons else emptyList()
                LcdIconBadge("AUTO", activeIcons.contains(DisplayIcon.Auto), Color(0xFF10B981))
                LcdIconBadge("HOLD", activeIcons.contains(DisplayIcon.Hold), Color(0xFFF59E0B))
                LcdIconBadge("AC", activeIcons.contains(DisplayIcon.AC), Color(0xFF3B82F6))
                LcdIconBadge("DC", activeIcons.contains(DisplayIcon.DC), Color(0xFF8B5CF6))
                LcdIconBadge("BUZZ", activeIcons.contains(DisplayIcon.Buzz), Color(0xFF06B6D4))
                LcdIconBadge("DIODE", activeIcons.contains(DisplayIcon.Diode), Color(0xFF14B8A6))
                LcdIconBadge("MAX", activeIcons.contains(DisplayIcon.Max), Color(0xFFEF4444))
                LcdIconBadge("MIN", activeIcons.contains(DisplayIcon.Min), Color(0xFF3B82F6))
                LcdIconBadge("BATT", activeIcons.contains(DisplayIcon.LowBattery), Color(0xFFEF4444))
            }

            // Numeric display Row
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    val digitsColor = if (isDmmActive) {
                        if (measurement!!.displayedIcons.contains(DisplayIcon.AC)) Color(0xFF00E5FF)
                        else Color(0xFFFFB300)
                    } else {
                        Color(0xFF1E293B)
                    }

                    Text(
                        text = displayValue,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 60.sp,
                            fontWeight = FontWeight.Black,
                            color = digitsColor,
                            shadow = if (isDmmActive) Shadow(
                                color = digitsColor.copy(alpha = 0.5f),
                                offset = Offset(0f, 0f),
                                blurRadius = 16f
                            ) else null
                        )
                    )

                    if (displayUnit.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = displayUnit,
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = digitsColor,
                                shadow = if (isDmmActive) Shadow(
                                    color = digitsColor.copy(alpha = 0.4f),
                                    offset = Offset(0f, 0f),
                                    blurRadius = 12f
                                ) else null
                            ),
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                }
            }

            // Separator Line
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF1E293B))
            )

            // Status bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isDmmActive) "TELEMETRY LIVE" else "BRIDGE STANDBY",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF475569),
                    letterSpacing = 1.sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val dotColor = when (dmmState) {
                        DmmService.ConnectionState.CONNECTED -> Color(0xFF10B981)
                        DmmService.ConnectionState.CONNECTING, DmmService.ConnectionState.SCANNING -> Color(0xFFF59E0B)
                        else -> Color(0xFFEF4444)
                    }
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(dotColor, RoundedCornerShape(4.dp))
                    )
                    Text(
                        text = dmmState.name,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF64748B)
                    )
                }
            }
        }
    }
}

@Composable
fun LcdIconBadge(label: String, isActive: Boolean, activeColor: Color) {
    Box(
        modifier = Modifier
            .background(
                if (isActive) activeColor.copy(alpha = 0.15f) else Color(0xFF1E293B).copy(alpha = 0.1f),
                RoundedCornerShape(6.dp)
            )
            .border(
                1.dp,
                if (isActive) activeColor.copy(alpha = 0.3f) else Color(0xFF1E293B),
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            color = if (isActive) activeColor else Color(0xFF334155),
            style = TextStyle(
                shadow = if (isActive) Shadow(
                    color = activeColor.copy(alpha = 0.3f),
                    offset = Offset(0f, 0f),
                    blurRadius = 4f
                ) else null
            )
        )
    }
}

@Composable
fun ConnectionCard(
    title: String,
    subtitle: String,
    state: DmmService.ConnectionState,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val isConnected = state == DmmService.ConnectionState.CONNECTED
    val isBusy = state == DmmService.ConnectionState.CONNECTING || state == DmmService.ConnectionState.SCANNING

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val alphaAnimation by infiniteTransition.animateFloat(
        initialValue = 0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseAlpha"
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Connection Badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.1f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                val badgeColor = when (state) {
                    DmmService.ConnectionState.CONNECTED -> Color(0xFF10B981)
                    DmmService.ConnectionState.CONNECTING, DmmService.ConnectionState.SCANNING -> Color(0xFFF59E0B)
                    else -> Color(0xFF64748B)
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(if (isBusy) alphaAnimation else 1f)
                        .background(badgeColor, RoundedCornerShape(4.dp))
                )
                Text(
                    text = state.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            // Action Button
            if (isConnected || isBusy) {
                Button(
                    onClick = onDisconnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.2f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Disconnect", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onConnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Connect", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ConsoleLog(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "SYSTEM FEED",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
            letterSpacing = 1.sp
        )
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color(0xFF05080E) // Very deep terminal black
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))
        ) {
            val scrollState = rememberScrollState()
            LaunchedEffect(message) {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .padding(14.dp)
                    .verticalScroll(scrollState)
            ) {
                Text(
                    text = message,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = Color(0xFF10B981) // Neon green terminal text
                    )
                )
            }
        }
    }
}