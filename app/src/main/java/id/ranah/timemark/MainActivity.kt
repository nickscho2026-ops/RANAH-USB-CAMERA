package id.ranah.timemark

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.*
import android.location.Geocoder
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.location.LocationServices
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RanahTimemarkApp() }
    }
}

private val Navy = Color(0xFF10243A)
private val Blue = Color(0xFF1677D2)
private val Pale = Color(0xFFF3F6FA)

@Composable
private fun RanahTimemarkApp() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var project by remember { mutableStateOf("") }
    var customer by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var locationText by remember { mutableStateOf("Lokasi belum diambil") }
    var latitude by remember { mutableStateOf<Double?>(null) }
    var longitude by remember { mutableStateOf<Double?>(null) }
    var status by remember { mutableStateOf("Siap dokumentasi") }
    var tab by remember { mutableStateOf(0) }
    var photos by remember { mutableStateOf(listOf<File>()) }
    var cameraGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var locationGranted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) }
    var captureMode by remember { mutableStateOf("SEBELUM") }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        cameraGranted = result[Manifest.permission.CAMERA] == true || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        locationGranted = result[Manifest.permission.ACCESS_FINE_LOCATION] == true || result[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }
    val fused = remember { LocationServices.getFusedLocationProviderClient(context) }

    fun refreshPhotos() {
        val root = File(context.getExternalFilesDir(null), "RanahTimemark")
        photos = root.listFiles()?.filter { it.isFile && it.extension.lowercase() in listOf("jpg", "jpeg") }?.sortedByDescending { it.lastModified() } ?: emptyList()
    }
    LaunchedEffect(Unit) {
        refreshPhotos()
        if (!cameraGranted || !locationGranted) permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    fun getLocation() {
        if (!locationGranted) {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        try {
            fused.lastLocation.addOnSuccessListener { loc ->
                if (loc != null) {
                    latitude = loc.latitude; longitude = loc.longitude
                    val coords = String.format(Locale.US, "%.6f, %.6f", loc.latitude, loc.longitude)
                    val address = try {
                        @Suppress("DEPRECATION")
                        Geocoder(context, Locale("id", "ID")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.getAddressLine(0)
                    } catch (_: Exception) { null }
                    locationText = address ?: "Koordinat: $coords"
                    status = "Lokasi berhasil diperbarui"
                } else status = "Lokasi belum tersedia. Aktifkan GPS lalu coba lagi."
            }.addOnFailureListener { status = "Gagal mengambil lokasi" }
        } catch (_: SecurityException) { status = "Izin lokasi belum diberikan" }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Blue, background = Pale, surface = Color.White)) {
        Scaffold(containerColor = Pale, topBar = {
            Column(Modifier.fillMaxWidth().background(Navy).padding(horizontal = 20.dp, vertical = 18.dp)) {
                Text("RANAH", color = Color.White, fontSize = 13.sp, letterSpacing = 3.sp)
                Text("TIMEMARK CAMERA", color = Color.White, fontSize = 23.sp)
                Text("Dokumentasi proyek Ranah CCTV", color = Color(0xFFB8D5F2), fontSize = 12.sp)
            }
        }, bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("📷") }, label = { Text("Kamera") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1; refreshPhotos() }, icon = { Text("🖼") }, label = { Text("Galeri") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("📄") }, label = { Text("Laporan") })
            }
        }) { padding ->
            when (tab) {
                0 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("INFORMASI DOKUMENTASI", color = Navy, fontSize = 13.sp)
                                OutlinedTextField(project, { project = it }, label = { Text("Nama proyek") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(customer, { customer = it }, label = { Text("Nama pelanggan") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                OutlinedTextField(note, { note = it }, label = { Text("Catatan pekerjaan (opsional)") }, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected = captureMode == "SEBELUM", onClick = { captureMode = "SEBELUM" }, label = { Text("Foto sebelum") })
                                    FilterChip(selected = captureMode == "SESUDAH", onClick = { captureMode = "SESUDAH" }, label = { Text("Foto sesudah") })
                                }
                                OutlinedButton(onClick = { getLocation() }, modifier = Modifier.fillMaxWidth()) { Text("◎  Ambil lokasi GPS") }
                                Text(locationText, fontSize = 11.sp, color = Color.DarkGray)
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.Black)) {
                            Column {
                                if (cameraGranted) {
                                    CameraPanel(lifecycleOwner, onReady = { imageCapture ->
                                        // Capture is performed by the button below through the latest CameraX use case.
                                        CameraCaptureHolder.capture = imageCapture
                                    })
                                } else {
                                    Box(Modifier.fillMaxWidth().height(280.dp), contentAlignment = Alignment.Center) {
                                        Text("Izin kamera diperlukan", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Button(onClick = {
                            if (!cameraGranted) {
                                permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA)); return@Button
                            }
                            val imageCapture = CameraCaptureHolder.capture
                            if (imageCapture == null) { status = "Kamera sedang disiapkan"; return@Button }
                            if (project.isBlank()) { status = "Isi nama proyek terlebih dahulu"; return@Button }
                            val dir = File(context.getExternalFilesDir(null), "RanahTimemark").apply { mkdirs() }
                            val safeProject = project.replace(Regex("[^A-Za-z0-9_-]"), "_")
                            val output = File(dir, "${safeProject}_${captureMode}_${System.currentTimeMillis()}.jpg")
                            imageCapture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    try {
                                        val buffer = image.planes[0].buffer
                                        val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
                                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                        val rotated = if (image.imageInfo.rotationDegrees != 0) {
                                            val matrix = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                                            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
                                        } else bitmap
                                        val stamped = rotated.copy(Bitmap.Config.ARGB_8888, true)
                                        val canvas = Canvas(stamped)
                                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = (stamped.width * 0.027f).coerceAtLeast(24f); setShadowLayer(3f, 1f, 1f, android.graphics.Color.BLACK) }
                                        val lines = listOf("RANAH CCTV  •  $captureMode", SimpleDateFormat("dd MMM yyyy  HH:mm:ss", Locale("id", "ID")).format(Date()), "Proyek: $project", "Pelanggan: ${customer.ifBlank { "-" }}", locationText, if (note.isNotBlank()) "Catatan: $note" else "")
                                        val lineHeight = paint.textSize * 1.45f
                                        val boxHeight = lineHeight * lines.count { it.isNotBlank() } + 34f
                                        val bg = Paint().apply { color = android.graphics.Color.argb(165, 8, 25, 43) }
                                        canvas.drawRect(0f, stamped.height - boxHeight, stamped.width.toFloat(), stamped.height.toFloat(), bg)
                                        var y = stamped.height - boxHeight + lineHeight
                                        lines.filter { it.isNotBlank() }.forEach { canvas.drawText(it.take(100), 22f, y, paint); y += lineHeight }
                                        FileOutputStream(output).use { stamped.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                                        status = "Foto tersimpan: ${output.name}"
                                        refreshPhotos()
                                        if (rotated !== bitmap) rotated.recycle()
                                        bitmap.recycle()
                                    } catch (e: Exception) { status = "Gagal menyimpan foto: ${e.message}" }
                                    finally { image.close() }
                                }
                                override fun onError(exception: ImageCaptureException) { status = "Kamera gagal: ${exception.message}" }
                            })
                        }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) { Text("●  AMBIL FOTO  •  $captureMode") }
                        Text(status, color = Navy, fontSize = 12.sp)
                    }
                }
                1 -> LazyColumn(Modifier.fillMaxSize().padding(padding).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { Text("GALERI DOKUMENTASI", color = Navy, fontSize = 18.sp) }
                    item { Text("${photos.size} foto tersimpan di perangkat", color = Color.Gray, fontSize = 12.sp) }
                    items(photos) { file ->
                        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                Text(file.name, color = Navy, fontSize = 13.sp)
                                Text(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("id", "ID")).format(Date(file.lastModified())), color = Color.Gray, fontSize = 11.sp)
                            }
                        }
                    }
                    if (photos.isEmpty()) item { Text("Belum ada foto. Ambil foto dari menu Kamera.", color = Color.Gray) }
                }
                else -> Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("LAPORAN PROYEK", color = Navy, fontSize = 20.sp)
                    Text("Buat laporan PDF dari foto dokumentasi yang tersimpan.", color = Color.Gray)
                    Button(onClick = {
                        try {
                            val dir = File(context.getExternalFilesDir(null), "RanahTimemark").apply { mkdirs() }
                            val pdf = android.graphics.pdf.PdfDocument()
                            val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create())
                            val p = Paint().apply { color = android.graphics.Color.rgb(16,36,58); textSize = 22f; isAntiAlias = true }
                            page.canvas.drawText("RANAH CCTV - LAPORAN DOKUMENTASI", 36f, 55f, p)
                            p.textSize = 13f
                            page.canvas.drawText("Proyek: ${project.ifBlank { "-" }}", 36f, 95f, p)
                            page.canvas.drawText("Pelanggan: ${customer.ifBlank { "-" }}", 36f, 120f, p)
                            page.canvas.drawText("Tanggal: " + SimpleDateFormat("dd MMMM yyyy HH:mm", Locale("id","ID")).format(Date()), 36f, 145f, p)
                            page.canvas.drawText("Jumlah foto tersimpan: ${photos.size}", 36f, 170f, p)
                            page.canvas.drawText("Dibuat dengan RANAH TIMEMARK CAMERA", 36f, 790f, p)
                            pdf.finishPage(page)
                            val out = File(dir, "Laporan_Ranah_${System.currentTimeMillis()}.pdf")
                            FileOutputStream(out).use { pdf.writeTo(it) }; pdf.close()
                            status = "PDF tersimpan: ${out.name}"
                        } catch (e: Exception) { status = "Gagal membuat PDF: ${e.message}" }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Buat PDF laporan") }
                    Text(status, color = Navy, fontSize = 12.sp)
                    Text("Catatan: versi awal membuat ringkasan PDF. Penyusunan foto per halaman akan ditambahkan pada tahap berikutnya.", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
    }
}

private object CameraCaptureHolder { var capture: ImageCapture? = null }

@Composable
private fun CameraPanel(owner: androidx.lifecycle.LifecycleOwner, onReady: (ImageCapture) -> Unit) {
    val context = LocalContext.current
    AndroidView(factory = { ctx ->
        val previewView = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        val executor: ExecutorService = Executors.newSingleThreadExecutor()
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                onReady(capture)
            } catch (_: Exception) { }
            finally { executor.shutdown() }
        }, ContextCompat.getMainExecutor(ctx))
        previewView
    }, modifier = Modifier.fillMaxWidth().height(300.dp))
}
