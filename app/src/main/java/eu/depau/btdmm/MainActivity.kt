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
                    containerColor = Color(0xFF0F172A)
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
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .background(Color(0xFF334155).copy(alpha = 0.3f), RoundedCornerShape(24.dp))
                .border(1.dp, Color(0xFF475569), RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "⚡",
                fontSize = 48.sp
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = "Bluetooth DMM Viewer",
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "This application requires Bluetooth scanning, connecting, and notification permissions to stream readings from your digital multimeter and optional ActiveLook AR glasses.",
            fontSize = 15.sp,
            color = Color(0xFF94A3B8),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Spacer(modifier = Modifier.height(32.dp))

        Button(
            onClick = onRequestPermissions,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF3B82F6),
                contentColor = Color.White
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(text = "Grant Permissions", fontSize = 16.sp, fontWeight = FontWeight.Bold)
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
            CircularProgressIndicator(color = Color(0xFF3B82F6))
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = "Initializing Background Service...", color = Color(0xFF94A3B8), fontSize = 14.sp)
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
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // App header
        AppHeader()

        Spacer(modifier = Modifier.height(16.dp))

        // Main Multimeter LCD Display Panel
        MultimeterLcd(measurement = measurement, dmmState = dmmState)

        Spacer(modifier = Modifier.height(24.dp))

        // Device Connection Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ConnectionCard(
                    title = "Digital Multimeter",
                    subtitle = "Model: Auto DMM",
                    state = dmmState,
                    onConnect = { dmmService.connectDmm() },
                    onDisconnect = { dmmService.disconnectDmm() }
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                ConnectionCard(
                    title = "ActiveLook Glasses",
                    subtitle = "AR HUD Display",
                    state = glassesState,
                    onConnect = { dmmService.connectGlasses() },
                    onDisconnect = { dmmService.disconnectGlasses() }
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Console Log Output
        ConsoleLog(message = statusMessage)
    }
}

@Composable
fun AppHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(Color(0xFF10B981), RoundedCornerShape(4.dp))
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "BT DMM DASHBOARD",
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF64748B),
            letterSpacing = 2.sp
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultimeterLcd(measurement: DmmMeasurement?, dmmState: DmmService.ConnectionState) {
    val isConnected = dmmState == DmmService.ConnectionState.CONNECTED
    val isDmmActive = isConnected && measurement != null

    val displayValue = if (isDmmActive) measurement!!.displayedValue else "---"
    val displayUnit = if (isDmmActive) measurement!!.valueUnit ?: "" else ""

    // LCD background panel
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .border(
                BorderStroke(1.dp, Color(0xFF334155).copy(alpha = 0.5f)),
                RoundedCornerShape(24.dp)
            ),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF090D16)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Row of active LCD icons/badges
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // AUTO badge
                LcdIconBadge(
                    label = "AUTO",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Auto),
                    activeColor = Color(0xFF10B981) // Green
                )
                // HOLD badge
                LcdIconBadge(
                    label = "HOLD",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Hold),
                    activeColor = Color(0xFFF59E0B) // Amber/Orange
                )
                // AC badge
                LcdIconBadge(
                    label = "AC",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.AC),
                    activeColor = Color(0xFF3B82F6) // Blue
                )
                // DC badge
                LcdIconBadge(
                    label = "DC",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.DC),
                    activeColor = Color(0xFF8B5CF6) // Violet
                )
                // BUZZ badge
                LcdIconBadge(
                    label = "BUZZ",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Buzz),
                    activeColor = Color(0xFF06B6D4) // Cyan
                )
                // DIODE badge
                LcdIconBadge(
                    label = "DIODE",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Diode),
                    activeColor = Color(0xFF14B8A6) // Teal
                )
                // MAX badge
                LcdIconBadge(
                    label = "MAX",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Max),
                    activeColor = Color(0xFFEF4444) // Red
                )
                // MIN badge
                LcdIconBadge(
                    label = "MIN",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.Min),
                    activeColor = Color(0xFF3B82F6) // Blue
                )
                // BATT badge
                LcdIconBadge(
                    label = "BATT",
                    isActive = isDmmActive && measurement!!.displayedIcons.contains(DisplayIcon.LowBattery),
                    activeColor = Color(0xFFEF4444) // Red
                )
            }

            // Big measurement numerical display
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.Center
                ) {
                    val digitsColor = if (isDmmActive) {
                        if (measurement.displayedIcons.contains(DisplayIcon.AC)) Color(0xFF00E5FF) // Cyber Cyan for AC
                        else Color(0xFFFFB300) // Amber Yellow for DC / Ohms
                    } else {
                        Color(0xFF334155) // Dim Gray
                    }

                    Text(
                        text = displayValue,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 54.sp,
                            fontWeight = FontWeight.Bold,
                            color = digitsColor,
                            shadow = if (isDmmActive) Shadow(
                                color = digitsColor.copy(alpha = 0.6f),
                                offset = Offset(0f, 0f),
                                blurRadius = 14f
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
                                fontWeight = FontWeight.SemiBold,
                                color = digitsColor,
                                shadow = if (isDmmActive) Shadow(
                                    color = digitsColor.copy(alpha = 0.5f),
                                    offset = Offset(0f, 0f),
                                    blurRadius = 10f
                               ) else null
                            ),
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                }
            }

            // DMM Connection Footer inside LCD
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isDmmActive) "AUTO RANGE ACTIVE" else "DMM STANDBY",
                    fontSize = 10.sp,
                    color = Color(0xFF475569),
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (dmmState) {
                        DmmService.ConnectionState.CONNECTED -> Color(0xFF10B981)
                        DmmService.ConnectionState.CONNECTING, DmmService.ConnectionState.SCANNING -> Color(0xFFF59E0B)
                        else -> Color(0xFFEF4444)
                    }
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(dotColor, RoundedCornerShape(3.dp))
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = dmmState.name,
                        fontSize = 10.sp,
                        color = Color(0xFF94A3B8),
                        fontWeight = FontWeight.SemiBold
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
                if (isActive) activeColor.copy(alpha = 0.15f) else Color(0xFF1E293B).copy(alpha = 0.2f),
                RoundedCornerShape(4.dp)
            )
            .border(
                1.dp,
                if (isActive) activeColor.copy(alpha = 0.4f) else Color(0xFF334155).copy(alpha = 0.2f),
                RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = if (isActive) activeColor else Color(0xFF334155),
            style = TextStyle(
                shadow = if (isActive) Shadow(
                    color = activeColor.copy(alpha = 0.4f),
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
        modifier = Modifier
            .fillMaxWidth()
            .border(
                BorderStroke(1.dp, Color(0xFF334155).copy(alpha = 0.3f)),
                RoundedCornerShape(16.dp)
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF1E293B).copy(alpha = 0.4f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(text = title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = subtitle, fontSize = 11.sp, color = Color(0xFF64748B))

            Spacer(modifier = Modifier.height(16.dp))

            // State indicator badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .background(Color(0xFF0F172A).copy(alpha = 0.5f), RoundedCornerShape(8.dp))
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
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = state.name,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Action button
            if (isConnected || isBusy) {
                Button(
                    onClick = onDisconnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444).copy(alpha = 0.15f),
                        contentColor = Color(0xFFF87171)
                    ),
                    border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Disconnect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = onConnect,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF3B82F6),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = "Connect", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun ConsoleLog(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "SYSTEM FEED",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF64748B),
            letterSpacing = 1.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .border(
                    BorderStroke(1.dp, Color(0xFF1E293B)),
                    RoundedCornerShape(12.dp)
                ),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(
                containerColor = Color(0xFF070B13)
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "> $message",
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = Color(0xFF34D399) // Cyber green terminal
                    )
                )
            }
        }
    }
}