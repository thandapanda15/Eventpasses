@file:OptIn(ExperimentalMaterial3Api::class)

package com.eventpass

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

@Composable
fun ScanScreen(vm: AppVM) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var result by remember { mutableStateOf<ScanResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }

    fun redeem(payload: String?, manualId: String?) {
        if (busy) return
        busy = true
        scope.launch { result = vm.redeem(payload, manualId); busy = false }
    }

    val r = result
    if (r != null) { ResultScreen(r) { result = null }; return }

    Box(Modifier.fillMaxSize()) {
        if (granted) {
            CameraPreview(active = !busy && !manual) { code -> redeem(code, null) }
            Box(Modifier.align(Alignment.Center).size(250.dp).border(3.dp, Purple, RoundedCornerShape(24.dp)))
        } else {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Camera access is needed to scan tickets.", textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                GradButton("Allow camera", { launcher.launch(Manifest.permission.CAMERA) })
            }
        }
        Column(Modifier.align(Alignment.TopCenter).padding(16.dp)) {
            Text("Scan ticket", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(if (busy) "Checking…" else "Point the camera at the QR code", color = Color.White.copy(alpha = .8f))
        }
        OutlinedButton(onClick = { manual = true }, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) { Text("Manual lookup") }
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Purple)
    }

    if (manual) AlertDialog(
        onDismissRequest = { manual = false },
        title = { Text("Manual check-in") },
        text = { Field("Registration ID (EP-…) or Ticket ID (TK-…)", manualText, { manualText = it }) },
        confirmButton = { TextButton(enabled = manualText.isNotBlank(), onClick = { manual = false; redeem(null, manualText); manualText = "" }) { Text("Check in") } },
        dismissButton = { TextButton(onClick = { manual = false }) { Text("Cancel") } }
    )
}

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
fun CameraPreview(active: Boolean, onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val activeState = rememberUpdatedState(active)
    val onCodeState = rememberUpdatedState(onCode)
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember { BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()) }
    DisposableEffect(Unit) { onDispose { scanner.close(); executor.shutdown() } }
    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
        val pv = PreviewView(c)
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (media == null || !activeState.value) { proxy.close(); return@setAnalyzer }
                val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                scanner.process(img)
                    .addOnSuccessListener { codes -> codes.firstOrNull()?.rawValue?.let { if (activeState.value) onCodeState.value(it) } }
                    .addOnCompleteListener { proxy.close() }
            }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(c))
        pv
    })
}

@Composable
fun ResultScreen(r: ScanResult, onNext: () -> Unit) {
    val (bg, title) = when (r.status) {
        "VALID" -> Color(0xFF15803D) to "SUCCESSFULLY CHECKED IN"
        "ALREADY_USED" -> Color(0xFFB45309) to "ALREADY CHECKED IN"
        "UNPAID" -> Color(0xFFB91C1C) to "PAYMENT NOT APPROVED\nENTRY DENIED"
        "ERROR" -> Color(0xFF374151) to "COULDN'T VERIFY"
        else -> Color(0xFFB91C1C) to "INVALID TICKET"
    }
    Column(Modifier.fillMaxSize().background(bg).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(when (r.status) { "VALID" -> "✓"; "ALREADY_USED" -> "!"; else -> "✕" }, fontSize = 80.sp, fontWeight = FontWeight.Black)
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        if (r.name.isNotBlank()) Text(r.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (r.ticketId.isNotBlank()) Text("Ticket ${r.ticketId}", color = Color.White.copy(alpha = .85f))
        if (r.category.isNotBlank()) Text("${r.category} · ${r.allowed} entr${if (r.allowed == 1) "y" else "ies"} allowed", color = Color.White.copy(alpha = .85f))
        if (r.status == "VALID") {
            Text("Entry ${r.used} of ${r.allowed}", fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
            Text("Checked in: ${fmt(r.checkedInAt)}", color = Color.White.copy(alpha = .85f))
        }
        if (r.status == "ALREADY_USED") Text("Previous check-in: ${fmt(r.previous)}", modifier = Modifier.padding(top = 8.dp))
        if (r.status == "INVALID") Text("This QR code is not a valid EventPass ticket.", textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (r.status == "ERROR") Text(r.message, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(36.dp))
        Button(onClick = onNext, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black), modifier = Modifier.fillMaxWidth()) {
            Text("Scan next", modifier = Modifier.padding(6.dp))
        }
    }
}
