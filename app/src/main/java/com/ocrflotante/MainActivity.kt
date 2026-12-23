package com.ocrflotante

import android.Manifest
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF141B3C)
val Marker = Color(0xFFFFE45C)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme())
        darkColorScheme(primary = Marker, onPrimary = Ink, background = Color(0xFF0D1228), surface = Color(0xFF1A2147))
    else lightColorScheme(primary = Color(0xFF3446E0), background = Color(0xFFF4F6FF), onBackground = Ink, surface = Color.White, onSurface = Ink),
    content = content
)

class MainActivity : ComponentActivity() {
    private var allowed by mutableStateOf(false)
    private var running by mutableStateOf(false)

    private val askCapture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val data = it.data
        if (it.resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, BubbleService::class.java).putExtra("data", data))
            running = true
            moveTaskToBack(true)
        }
    }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppTheme { Home() } }
    }

    override fun onResume() {
        super.onResume()
        allowed = Settings.canDrawOverlays(this)
        running = BubbleService.running
    }

    private fun requestCapture() {
        val manager = getSystemService(MediaProjectionManager::class.java)
        askCapture.launch(
            if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent()
        )
    }

    @Composable
    private fun Home() = Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Text("Copia el texto de cualquier pantalla", fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Black)
            Text("Una burbuja flotante lee lo que ves y lo deja listo para pegar, sin internet.", fontSize = 17.sp)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Tu paquete llega mañana.")
                    Text("Código de entrega: 48213", Modifier.background(Marker).padding(horizontal = 6.dp), color = Ink, fontWeight = FontWeight.Bold)
                    Text("Muéstralo al repartidor.")
                }
            }
            val big = Modifier.fillMaxWidth().height(56.dp)
            when {
                !allowed -> {
                    Text("Primero, permite que la burbuja se muestre sobre otras apps.")
                    Button({ startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }, big) { Text("Dar permiso") }
                }
                !running -> {
                    Text("Al activar, elige compartir toda la pantalla.")
                    Button({
                        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else requestCapture()
                    }, big) { Text("Activar burbuja") }
                }
                else -> OutlinedButton({
                    stopService(Intent(this@MainActivity, BubbleService::class.java))
                    running = false
                }, big) { Text("Detener burbuja") }
            }
            Text("Toca la burbuja para escanear. Arrástrala para moverla y mantenla pulsada para cerrarla.")
        }
    }
}
