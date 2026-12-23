package com.ocrflotante

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.min

class ResultActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val shot = BubbleService.shot
        if (shot == null) { finish(); return }
        setContent { AppTheme { ResultScreen(shot, { copy(it) }, { finish() }) } }
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("OCR", text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Copiado", Toast.LENGTH_SHORT).show()
        finish()
    }
}

@Composable
private fun ResultScreen(shot: Bitmap, onCopy: (String) -> Unit, onClose: () -> Unit) {
    var lines by remember { mutableStateOf<List<Pair<String, Rect>>?>(null) }
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    var showText by remember { mutableStateOf(false) }
    val image = remember { shot.asImageBitmap() }

    LaunchedEffect(shot) {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(InputImage.fromBitmap(shot, 0))
            .addOnSuccessListener { result ->
                lines = result.textBlocks.sortedBy { it.boundingBox?.top ?: 0 }
                    .flatMap { block -> block.lines }
                    .mapNotNull { line -> line.boundingBox?.let { line.text to it } }
            }
            .addOnFailureListener { lines = emptyList() }
    }

    val found = lines.orEmpty()
    val text = found.filterIndexed { i, _ -> picked.isEmpty() || i in picked }.joinToString("\n") { it.first }

    fun hit(point: Offset, width: Int, height: Int): Int? {
        val s = min(width.toFloat() / shot.width, height.toFloat() / shot.height)
        val x = ((point.x - (width - shot.width * s) / 2) / s).toInt()
        val y = ((point.y - (height - shot.height * s) / 2) / s).toInt()
        val index = found.indexOfFirst { (_, r) -> x >= r.left - 12 && x <= r.right + 12 && y >= r.top - 8 && y <= r.bottom + 8 }
        return if (index >= 0) index else null
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0D1228))) {
        Canvas(
            Modifier.weight(1f).fillMaxWidth().statusBarsPadding().padding(8.dp)
                .pointerInput(found) {
                    detectTapGestures { p ->
                        hit(p, size.width, size.height)?.let { picked = if (it in picked) picked - it else picked + it }
                    }
                }
                .pointerInput(found) {
                    detectDragGestures { change, _ ->
                        hit(change.position, size.width, size.height)?.let { picked = picked + it }
                    }
                }
        ) {
            val s = min(size.width / shot.width, size.height / shot.height)
            val left = (size.width - shot.width * s) / 2
            val top = (size.height - shot.height * s) / 2
            drawImage(image, dstOffset = IntOffset(left.toInt(), top.toInt()),
                dstSize = IntSize((shot.width * s).toInt(), (shot.height * s).toInt()))
            found.forEachIndexed { i, (_, r) ->
                drawRoundRect(Marker.copy(alpha = if (i in picked) 0.55f else 0.22f),
                    Offset(left + r.left * s, top + r.top * s), Size(r.width() * s, r.height() * s), CornerRadius(8f))
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
            Column(Modifier.navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        lines == null -> "Leyendo la pantalla…"
                        found.isEmpty() -> "No se encontró texto. Cierra y escanea de nuevo."
                        picked.isEmpty() -> "Toca o desliza el dedo sobre el texto"
                        else -> "Líneas marcadas: ${picked.size}"
                    }, fontWeight = FontWeight.SemiBold
                )
                if (lines == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (showText) SelectionContainer {
                    Text(text, Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()))
                }
                Button({ onCopy(text) }, Modifier.fillMaxWidth().height(52.dp), enabled = found.isNotEmpty()) {
                    Text(if (picked.isEmpty()) "Copiar todo" else "Copiar selección")
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ showText = !showText }) { Text(if (showText) "Ocultar texto" else "Ver texto") }
                    if (picked.isNotEmpty()) TextButton({ picked = emptySet() }) { Text("Desmarcar") }
                    TextButton(onClose) { Text("Cerrar") }
                }
            }
        }
    }
}
