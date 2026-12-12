package com.ranah.usbcamera

import android.Manifest
import android.content.ContentValues
import android.provider.MediaStore
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Environment
import android.util.Rational
import android.widget.Toast
import com.herohan.uvcapp.VideoCapture
import java.io.File
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.usb.UsbDevice
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import com.serenegiant.widget.AspectRatioSurfaceView
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import com.serenegiant.usb.Size
import com.serenegiant.usb.IFrameCallback
import com.serenegiant.usb.UVCCamera
import java.util.concurrent.atomic.AtomicInteger
import com.serenegiant.utils.UVCUtils

class MainActivity : ComponentActivity() {
    private var immersive = false
    private val forceLandscapeEnabled = mutableStateOf(false)
    private val pipEnabled = mutableStateOf(true)
    private val autoPipEnabled = mutableStateOf(false)
    private val fullscreenOnLaunch = mutableStateOf(false)
    private val recordingActive = mutableStateOf(false)
    private val pipMode = mutableStateOf(false)
    private var cameraHelper: CameraHelper? = null
    private var previewSurface: AspectRatioSurfaceView? = null
    private val cameraStatus = mutableStateOf("Hubungkan HDMI Capture melalui OTG")
    private val cameraFps = mutableStateOf("--")
    private val supportedCameraSizes = mutableStateOf<List<Size>>(emptyList())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameCounter = AtomicInteger(0)
    private val fpsTicker = object : Runnable {
        override fun run() {
            cameraFps.value = frameCounter.getAndSet(0).toString()
            mainHandler.postDelayed(this, 1000L)
        }
    }

    private fun startFpsCounter() {
        stopFpsCounter()
        frameCounter.set(0)
        cameraFps.value = "0"
        cameraHelper?.setFrameCallback(
            IFrameCallback { frameCounter.incrementAndGet() },
            UVCCamera.PIXEL_FORMAT_NV21
        )
        mainHandler.postDelayed(fpsTicker, 1000L)
    }

    private fun stopFpsCounter() {
        mainHandler.removeCallbacks(fpsTicker)
        cameraHelper?.setFrameCallback(null, 0)
        frameCounter.set(0)
        cameraFps.value = "--"
    }
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cameraGranted = results[Manifest.permission.CAMERA] == true || hasPermission(Manifest.permission.CAMERA)
        val microphoneGranted = results[Manifest.permission.RECORD_AUDIO] == true || hasPermission(Manifest.permission.RECORD_AUDIO)
        cameraStatus.value = if (cameraGranted && microphoneGranted) {
            "Izin kamera dan mikrofon diberikan. Hubungkan HDMI Capture melalui OTG."
        } else {
            "Izin kamera/mikrofon belum lengkap. Aktifkan melalui Pengaturan Aplikasi."
        }
    }

    private fun hasPermission(permission: String): Boolean =
        packageManager.checkPermission(permission, packageName) == PackageManager.PERMISSION_GRANTED

    private fun requestMediaPermissionsIfNeeded() {
        val missing = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filterNot { hasPermission(it) }
            .toTypedArray()
        if (missing.isNotEmpty()) permissionLauncher.launch(missing)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UVCUtils.init(application)
        val settings = getSharedPreferences("ranah_settings", MODE_PRIVATE)
        forceLandscapeEnabled.value = settings.getBoolean("force_landscape", false)
        pipEnabled.value = settings.getBoolean("pip_enabled", true)
        autoPipEnabled.value = settings.getBoolean("pip_auto", false)
        fullscreenOnLaunch.value = settings.getBoolean("fullscreen_on_launch", false)
        if (forceLandscapeEnabled.value) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        immersive = fullscreenOnLaunch.value
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        setContent {
            RanahUsbCameraApp(
                isFullscreen = immersive,
                status = cameraStatus.value,
                fps = cameraFps.value,
                supportedSizes = supportedCameraSizes.value,
                onSelectPreviewSize = { selectPreviewSize(it) },
                onToggleFullscreen = { toggleFullscreen() },
                onConnectUsb = { connectUsbCamera() },
                onSurfaceReady = { view -> attachPreviewSurface(view) },
                forceLandscape = forceLandscapeEnabled.value,
                onForceLandscapeChange = { setForceLandscape(it) },
                pipEnabled = pipEnabled.value,
                onPipEnabledChange = { setPipEnabled(it) },
                autoPipEnabled = autoPipEnabled.value,
                onAutoPipEnabledChange = { setAutoPipEnabled(it) },
                fullscreenOnLaunch = fullscreenOnLaunch.value,
                onFullscreenOnLaunchChange = { setFullscreenOnLaunch(it) },
                isRecording = recordingActive.value,
                onToggleRecording = { toggleRecording() },
                onEnterPip = { enterPipMode() }, inPipMode = pipMode.value
            )
        }
        if (immersive) window.decorView.post { enableImmersiveFullscreen() }
        requestMediaPermissionsIfNeeded()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Keep this Activity and the USB camera session alive when the phone rotates.
        previewSurface?.requestLayout()
    }

    override fun onStart() {
        super.onStart()
        if (cameraHelper == null) {
            cameraHelper = CameraHelper().also { it.setStateCallback(cameraStateCallback) }
        }
    }

    override fun onStop() {
        val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!inPip) {
            if (cameraHelper?.isRecording == true) cameraHelper?.stopRecording()
            recordingActive.value = false
            stopFpsCounter()
            cameraHelper?.release()
            cameraHelper = null
            previewSurface = null
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (cameraHelper?.isRecording == true) cameraHelper?.stopRecording()
        cameraHelper?.release()
        cameraHelper = null
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (pipEnabled.value && autoPipEnabled.value && cameraHelper?.isCameraOpened == true) enterPipMode()
    }

    private fun setForceLandscape(enabled: Boolean) {
        forceLandscapeEnabled.value = enabled
        getSharedPreferences("ranah_settings", MODE_PRIVATE).edit()
            .putBoolean("force_landscape", enabled).apply()
        requestedOrientation = if (enabled) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    private fun setPipEnabled(enabled: Boolean) {
        pipEnabled.value = enabled
        getSharedPreferences("ranah_settings", MODE_PRIVATE).edit()
            .putBoolean("pip_enabled", enabled).apply()
        if (!enabled && autoPipEnabled.value) setAutoPipEnabled(false)
    }

    private fun setAutoPipEnabled(enabled: Boolean) {
        autoPipEnabled.value = enabled
        getSharedPreferences("ranah_settings", MODE_PRIVATE).edit()
            .putBoolean("pip_auto", enabled).apply()
    }

    private fun setFullscreenOnLaunch(enabled: Boolean) {
        fullscreenOnLaunch.value = enabled
        getSharedPreferences("ranah_settings", MODE_PRIVATE).edit()
            .putBoolean("fullscreen_on_launch", enabled).apply()
    }

    private fun enterPipMode() {
        if (cameraHelper?.isCameraOpened != true) {
            Toast.makeText(this, "Hubungkan kamera USB sebelum membuka PIP.", Toast.LENGTH_SHORT).show()
            return
        }
        if (!pipEnabled.value) {
            Toast.makeText(this, "Aktifkan PIP terlebih dahulu di Pengaturan.", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            } catch (e: Exception) {
                Toast.makeText(this, "PIP tidak dapat dibuka: ${e.message ?: "fitur tidak tersedia"}", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(this, "PIP memerlukan Android 8.0 atau lebih baru.", Toast.LENGTH_LONG).show()
        }
    }

    private fun toggleRecording() {
        val helper = cameraHelper
        if (helper == null || !helper.isCameraOpened) {
            Toast.makeText(this, "Hubungkan kamera USB terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        if (helper.isRecording) {
            helper.stopRecording()
            Toast.makeText(this, "Mengakhiri rekaman…", Toast.LENGTH_SHORT).show()
            return
        }
        val fileName = "RANAH_${System.currentTimeMillis()}.mp4"
        val savedToGallery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val outputOptions = if (savedToGallery) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/RANAH USB CAMERA"
                )
            }
            VideoCapture.OutputFileOptions.Builder(
                contentResolver,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                values
            ).build()
        } else {
            val directory = getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            if (directory == null) {
                Toast.makeText(this, "Penyimpanan video tidak tersedia.", Toast.LENGTH_LONG).show()
                return
            }
            if (!directory.exists()) directory.mkdirs()
            VideoCapture.OutputFileOptions.Builder(File(directory, fileName)).build()
        }
        helper.startRecording(outputOptions, object : VideoCapture.OnVideoCaptureCallback {
            override fun onStart() {
                runOnUiThread {
                    recordingActive.value = true
                    Toast.makeText(this@MainActivity, "Perekaman dimulai.", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onVideoSaved(outputFileResults: VideoCapture.OutputFileResults) {
                runOnUiThread {
                    recordingActive.value = false
                    Toast.makeText(this@MainActivity,
                        if (savedToGallery) "Video tersimpan di Galeri > Movies > RANAH USB CAMERA."
                        else "Video tersimpan di folder Movies aplikasi RANAH.",
                        Toast.LENGTH_LONG).show()
                }
            }

            override fun onError(videoCaptureError: Int, message: String, cause: Throwable?) {
                runOnUiThread {
                    recordingActive.value = false
                    Toast.makeText(this@MainActivity, "Gagal merekam: $message", Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    private fun selectPreviewSize(size: Size) {
        val helper = cameraHelper
        if (helper == null || !helper.isCameraOpened || helper.isRecording) {
            Toast.makeText(this, "Hentikan rekaman dan buka kamera sebelum mengubah resolusi.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            helper.stopPreview()
            helper.previewSize = size
            helper.startPreview()
            previewSurface?.setAspectRatio(size.width, size.height)
            cameraStatus.value = "Resolusi dipilih: ${size.width}×${size.height} @ ${size.fps} FPS"
        } catch (e: Exception) {
            cameraStatus.value = "Gagal mengubah resolusi: ${e.message ?: "format tidak didukung"}"
        }
    }

    private fun connectUsbCamera() {
        val helper = cameraHelper
        if (helper == null) {
            cameraStatus.value = "Menyiapkan USB camera…"
            return
        }
        val devices = helper.deviceList
        if (devices.isNullOrEmpty()) {
            cameraStatus.value = "Capture card belum terdeteksi. Periksa OTG dan daya USB."
        } else {
            cameraStatus.value = "Perangkat ditemukan. Meminta izin USB…"
            helper.selectDevice(devices[0])
        }
    }

    private fun attachPreviewSurface(view: AspectRatioSurfaceView) {
        if (previewSurface === view) return
        previewSurface = view
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                cameraHelper?.addSurface(holder.surface, false)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                cameraHelper?.removeSurface(holder.surface)
            }
        })
    }

    private val cameraStateCallback = object : ICameraHelper.StateCallback {
        override fun onAttach(device: UsbDevice) {
            runOnUiThread {
                cameraStatus.value = "HDMI Capture terdeteksi: ${device.productName ?: device.deviceName}. Meminta izin…"
            }
            cameraHelper?.selectDevice(device)
        }
        override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) {
            runOnUiThread { cameraStatus.value = "Izin USB diberikan. Membuka kamera…" }
            cameraHelper?.openCamera()
        }
        override fun onCameraOpen(device: UsbDevice) {
            cameraHelper?.startPreview()
            startFpsCounter()
            supportedCameraSizes.value = cameraHelper?.supportedSizeList?.distinctBy { "${it.width}x${it.height}:${it.type}:${it.fps}" } ?: emptyList()
            val previewSize = cameraHelper?.previewSize
            if (previewSize != null) {
                previewSurface?.setAspectRatio(previewSize.width, previewSize.height)
            }
            previewSurface?.holder?.surface?.let { cameraHelper?.addSurface(it, false) }
            runOnUiThread {
                cameraStatus.value = if (previewSize != null) {
                    "Kamera terbuka • ${previewSize.width}×${previewSize.height} • menunggu frame video"
                } else {
                    "Kamera terbuka • menyiapkan preview video"
                }
            }
        }
        override fun onCameraClose(device: UsbDevice) {
            stopFpsCounter()
            supportedCameraSizes.value = emptyList()
            runOnUiThread { cameraStatus.value = "Kamera USB ditutup" }
        }
        override fun onDeviceClose(device: UsbDevice) = Unit
        override fun onDetach(device: UsbDevice) {
            runOnUiThread {
                stopFpsCounter()
                supportedCameraSizes.value = emptyList()
                cameraStatus.value = "HDMI Capture terlepas"
            }
        }
        override fun onCancel(device: UsbDevice) {
            runOnUiThread { cameraStatus.value = "Izin USB dibatalkan" }
        }
        override fun onError(device: UsbDevice, e: com.herohan.uvcapp.CameraException) {
            stopFpsCounter()
            runOnUiThread { cameraStatus.value = "Gagal membuka USB: ${e.message ?: "periksa perangkat"}" }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && immersive) enableImmersiveFullscreen()
    }

    private fun toggleFullscreen() {
        immersive = !immersive
        // Keep the phone's current orientation; fullscreen only hides system bars.
        if (immersive) enableImmersiveFullscreen()
        else window.decorView.systemUiVisibility = 0
        setContent {
            RanahUsbCameraApp(
                isFullscreen = immersive,
                status = cameraStatus.value,
                fps = cameraFps.value,
                supportedSizes = supportedCameraSizes.value,
                onSelectPreviewSize = { selectPreviewSize(it) },
                onToggleFullscreen = { toggleFullscreen() },
                onConnectUsb = { connectUsbCamera() },
                onSurfaceReady = { view -> attachPreviewSurface(view) },
                forceLandscape = forceLandscapeEnabled.value,
                onForceLandscapeChange = { setForceLandscape(it) },
                pipEnabled = pipEnabled.value,
                onPipEnabledChange = { setPipEnabled(it) },
                autoPipEnabled = autoPipEnabled.value,
                onAutoPipEnabledChange = { setAutoPipEnabled(it) },
                fullscreenOnLaunch = fullscreenOnLaunch.value,
                onFullscreenOnLaunchChange = { setFullscreenOnLaunch(it) },
                isRecording = recordingActive.value,
                onToggleRecording = { toggleRecording() },
                onEnterPip = { enterPipMode() }, inPipMode = pipMode.value
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun enableImmersiveFullscreen() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }
}

@Composable
fun RanahUsbCameraApp(
    isFullscreen: Boolean,
    status: String,
    fps: String,
    supportedSizes: List<Size>,
    onSelectPreviewSize: (Size) -> Unit,
    onToggleFullscreen: () -> Unit,
    onConnectUsb: () -> Unit,
    onSurfaceReady: (AspectRatioSurfaceView) -> Unit,
    forceLandscape: Boolean,
    onForceLandscapeChange: (Boolean) -> Unit,
    pipEnabled: Boolean,
    onPipEnabledChange: (Boolean) -> Unit,
    autoPipEnabled: Boolean,
    onAutoPipEnabledChange: (Boolean) -> Unit,
    fullscreenOnLaunch: Boolean,
    onFullscreenOnLaunchChange: (Boolean) -> Unit,
    isRecording: Boolean,
    onToggleRecording: () -> Unit,
    onEnterPip: () -> Unit,
    inPipMode: Boolean
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var settingsExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ranah_settings", android.content.Context.MODE_PRIVATE) }
    var displayMode by remember { mutableStateOf(prefs.getString("display_mode", "Default") ?: "Default") }
    var aspectRatio by remember { mutableStateOf(prefs.getString("aspect_ratio", "Default") ?: "Default") }
    var showFps by remember { mutableStateOf(prefs.getBoolean("show_fps", true)) }
    var showAudioIndicator by remember { mutableStateOf(prefs.getBoolean("show_audio_indicator", true)) }
    var showOverlay by remember { mutableStateOf(prefs.getBoolean("show_overlay", true)) }
    var appTitle by remember { mutableStateOf(prefs.getString("app_title", "RANAH USB CAMERA") ?: "RANAH USB CAMERA") }
    val cameraIsOpen = status.contains("Kamera terbuka", ignoreCase = true) || ((fps.toIntOrNull() ?: 0) > 0)
    MaterialTheme(colorScheme = darkColorScheme()) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // Avoid arbitrary non-uniform zoom that creates clipped edges.
                    // Crop mode uses a small uniform zoom; Stretch keeps the full preview.
                    val zoom = if (displayMode == "Fit (Crop)") 1.08f else 1f
                    scaleX = zoom
                    scaleY = zoom
                },
                factory = { context ->
                    AspectRatioSurfaceView(context).also {
                        when (aspectRatio) {
                            "16:9" -> it.setAspectRatio(16, 9)
                            "4:3" -> it.setAspectRatio(4, 3)
                            "1:1" -> it.setAspectRatio(1, 1)
                            "21:9" -> it.setAspectRatio(21, 9)
                            "9:16" -> it.setAspectRatio(9, 16)
                            "3:4" -> it.setAspectRatio(3, 4)
                            "9:21" -> it.setAspectRatio(9, 21)
                            else -> it.setAspectRatio(16, 9)
                        }
                        onSurfaceReady(it)
                    }
                },
                update = { view ->
                    when (aspectRatio) {
                        "16:9" -> view.setAspectRatio(16, 9)
                        "4:3" -> view.setAspectRatio(4, 3)
                        "1:1" -> view.setAspectRatio(1, 1)
                        "21:9" -> view.setAspectRatio(21, 9)
                        "9:16" -> view.setAspectRatio(9, 16)
                        "3:4" -> view.setAspectRatio(3, 4)
                        "9:21" -> view.setAspectRatio(9, 21)
                        else -> view.setAspectRatio(16, 9)
                    }
                    onSurfaceReady(view)
                }
            )
            if (!inPipMode) {
            if (showOverlay) {
                Row(
                    modifier = Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = 16.dp, end = 10.dp, top = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(appTitle, color = Color.White.copy(alpha = 0.78f),
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }

            Box(
                modifier = Modifier.align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(end = 18.dp, top = 4.dp)
            ) {
                if (showOverlay) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(56.dp)) {
                            Text("⚙", color = Color.White.copy(alpha = 0.92f), fontSize = 34.sp)
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("Pengaturan") }, onClick = {
                                menuExpanded = false; settingsExpanded = true
                            })
                            DropdownMenuItem(text = { Text(if (isFullscreen) "Keluar layar penuh" else "Layar penuh") }, onClick = {
                                menuExpanded = false; onToggleFullscreen()
                            })
                            DropdownMenuItem(text = { Text("Jendela mengambang (PIP)") }, onClick = {
                                menuExpanded = false; onEnterPip()
                            })
                        }
                    }
                } else {
                    IconButton(onClick = { settingsExpanded = true }, modifier = Modifier.size(56.dp)) {
                        Text("⚙", color = Color.White, fontSize = 34.sp)
                    }
                }
            }
            if (!cameraIsOpen && (status.contains("belum terdeteksi") || status.contains("Hubungkan") || status.contains("menunggu"))) {
                Column(Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("▣", color = Color(0xFFB7B7B7), fontSize = 64.sp)
                    Text("Hubungkan USB Webcam / HDMI Capture", color = Color.White, fontSize = 17.sp)
                    Text(status, color = Color.LightGray, fontSize = 13.sp)
                    Button(onClick = onConnectUsb) { Text("HUBUNGKAN KAMERA USB") }
                }
            }
            if (showAudioIndicator) {
                Text("◖)) SUARA", Modifier.align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 18.dp, top = 48.dp),
                    color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            if (showFps) {
                Text("FPS: $fps", Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(end = 18.dp, bottom = 14.dp),
                    color = Color(0xFF55C5FF), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            Box(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(end = 18.dp, bottom = 22.dp)
                    .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(28.dp))
                    .clickable(enabled = cameraIsOpen || isRecording, onClick = onToggleRecording)
                    .padding(horizontal = 17.dp, vertical = 11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("●", color = if (isRecording) Color(0xFFFF5252) else Color.White.copy(alpha = 0.9f),
                        fontSize = 17.sp)
                    Text(if (isRecording) "STOP" else "REC",
                        color = Color.White.copy(alpha = if (cameraIsOpen || isRecording) 0.95f else 0.4f),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            }
        }
        if (settingsExpanded && !inPipMode) {
            SettingsPage(
                appTitle = appTitle,
                onAppTitleChange = { appTitle = it },
                aspectRatio = aspectRatio,
                onAspectRatioChange = {
                    aspectRatio = it
                    prefs.edit().putString("aspect_ratio", it).apply()
                },
                displayMode = displayMode,
                onDisplayModeChange = {
                    displayMode = it
                    prefs.edit().putString("display_mode", it).apply()
                },
                showOverlay = showOverlay,
                onShowOverlayChange = {
                    showOverlay = it
                    prefs.edit().putBoolean("show_overlay", it).apply()
                },
                showAudioIndicator = showAudioIndicator,
                onShowAudioIndicatorChange = {
                    showAudioIndicator = it
                    prefs.edit().putBoolean("show_audio_indicator", it).apply()
                },
                showFps = showFps,
                onShowFpsChange = {
                    showFps = it
                    prefs.edit().putBoolean("show_fps", it).apply()
                },
                fps = fps,
                supportedSizes = supportedSizes,
                onSelectPreviewSize = onSelectPreviewSize,
                status = status,
                forceLandscape = forceLandscape,
                onForceLandscapeChange = onForceLandscapeChange,
                pipEnabled = pipEnabled,
                onPipEnabledChange = onPipEnabledChange,
                autoPipEnabled = autoPipEnabled,
                onAutoPipEnabledChange = onAutoPipEnabledChange,
                fullscreenOnLaunch = fullscreenOnLaunch,
                onFullscreenOnLaunchChange = onFullscreenOnLaunchChange,
                onEnterPip = onEnterPip,
                onBack = {
                    prefs.edit().putString("app_title", appTitle).apply()
                    settingsExpanded = false
                }
            )
        }
    }
}

@Composable
private fun SettingsPage(
    appTitle: String,
    onAppTitleChange: (String) -> Unit,
    aspectRatio: String,
    onAspectRatioChange: (String) -> Unit,
    displayMode: String,
    onDisplayModeChange: (String) -> Unit,
    showOverlay: Boolean,
    onShowOverlayChange: (Boolean) -> Unit,
    showAudioIndicator: Boolean,
    onShowAudioIndicatorChange: (Boolean) -> Unit,
    showFps: Boolean,
    onShowFpsChange: (Boolean) -> Unit,
    fps: String,
    supportedSizes: List<Size>,
    onSelectPreviewSize: (Size) -> Unit,
    status: String,
    forceLandscape: Boolean,
    onForceLandscapeChange: (Boolean) -> Unit,
    pipEnabled: Boolean,
    onPipEnabledChange: (Boolean) -> Unit,
    autoPipEnabled: Boolean,
    onAutoPipEnabledChange: (Boolean) -> Unit,
    fullscreenOnLaunch: Boolean,
    onFullscreenOnLaunchChange: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
    onBack: () -> Unit
) {
    var aspectDialog by remember { mutableStateOf(false) }
    var titleDialog by remember { mutableStateOf(false) }
    var displayDialog by remember { mutableStateOf(false) }
    var resolutionDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = true) { onBack() }
    val ratios = listOf("Default", "16:9", "4:3", "1:1", "21:9", "9:16", "3:4", "9:21")
    val displayModes = listOf("Default", "Fit (Crop)", "Fit (Stretch)")
    val unavailable = "Belum didukung pada versi RANAH USB CAMERA saat ini."
    Column(Modifier.fillMaxSize().background(Color(0xFF303030))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF4053B5)).statusBarsPadding().height(64.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onBack,
                modifier = Modifier.size(56.dp),
                contentPadding = PaddingValues(0.dp)
            ) {
                Text("‹", color = Color.White, fontSize = 40.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("Pengaturan", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Medium)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp)
        ) {
            SettingsSectionTitle("Pengaturan Umum")
            SettingsSwitchItem("Paksa Tampilan Mendatar", forceLandscape, onForceLandscapeChange,
                "Aplikasi akan terkunci dalam posisi mendatar.")
            SettingsSwitchItem("Aktifkan Jendela Mengambang (PIP)", pipEnabled, onPipEnabledChange,
                "Memerlukan Android 8.0 atau lebih baru.")
            SettingsSwitchItem("Masuk PIP Otomatis Saat Keluar Aplikasi", autoPipEnabled,
                onAutoPipEnabledChange, "Aktifkan PIP terlebih dahulu.", enabled = pipEnabled)
            SettingsTextItem("Buka Jendela Mengambang Sekarang",
                "Tampilkan pratinjau kecil di atas aplikasi lain.", onClick = onEnterPip)
            SettingsSwitchItem("Layar Penuh Saat Aplikasi Dibuka", fullscreenOnLaunch, onFullscreenOnLaunchChange,
                "Berlaku saat aplikasi dibuka kembali.")
            SettingsSwitchItem("Tampilkan Video di Layar Kunci", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Nyalakan Layar Setelah Terhubung", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Aktifkan Deteksi Gerakan Setelah Terhubung", false, {}, "Deteksi gerakan belum tersedia.", enabled = false)
            SettingsSwitchItem("Rekam Otomatis Setelah Terhubung", false, {}, "Fitur perekaman belum tersedia.", enabled = false)
            SettingsTextItem("Jeda Perekaman (detik)", "Belum tersedia")
            SettingsSwitchItem("Mulai Siaran RTMP/SRT Setelah Terhubung", false, {}, "Server streaming belum tersedia.", enabled = false)
            SettingsSwitchItem("Jalankan Server Kamera IP Setelah Terhubung", false, {}, "IP Camera Server belum tersedia.", enabled = false)
            SettingsSwitchItem("Jalankan Server RTSP Setelah Terhubung", false, {}, "RTSP Server belum tersedia.", enabled = false)
            SettingsSwitchItem("Jalankan Layanan Saat Ponsel Menyala", false, {}, unavailable, enabled = false)
            SettingsTextItem("Jeda Saat Memulai (detik)", "Belum tersedia")
            SettingsSwitchItem("Jangan Buka Aplikasi Setelah Terhubung", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Jalankan Layanan Hanya Setelah Terhubung", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Keluar Setelah Terputus", false, {}, unavailable, enabled = false)

            SettingsSectionTitle("Pengaturan Tombol Fisik")
            SettingsTextItem("Fungsi Tombol Foto Kamera", "Disable — belum didukung")
            SettingsTextItem("Fungsi Tombol Putar Headset", "Disable — belum didukung")
            SettingsTextItem("Fungsi Tombol Sebelumnya pada Headset", "Disable — belum didukung")
            SettingsTextItem("Fungsi Tombol Berikutnya pada Headset", "Disable — belum didukung")
            SettingsTextItem("Jumlah Foto Beruntun", "1 — pengambilan gambar beruntun belum tersedia")
            SettingsSwitchItem("Getaran Saat Menekan Tombol", false, {}, "Belum didukung.", enabled = false)

            SettingsSectionTitle("Kamera USB dan Resolusi")
            SettingsTextItem("Resolusi Preview", if (supportedSizes.isEmpty()) "Hubungkan kamera USB untuk membaca resolusi yang didukung." else "${supportedSizes.size} mode tersedia • ketuk untuk memilih", onClick = { if (supportedSizes.isNotEmpty()) resolutionDialog = true })
            SettingsTextItem("Mode Kamera Aktif", status)

            SettingsSectionTitle("Pengaturan Tampilan Video")
            SettingsTextItem("Judul Aplikasi", appTitle.ifBlank { "RANAH USB CAMERA" }, onClick = { titleDialog = true })
            SettingsTextItem("Rasio Tampilan Video", if (aspectRatio == "Default") "Bawaan (disarankan)" else aspectRatio,
                onClick = { aspectDialog = true })
            SettingsTextItem("Mode Tampilan", displayMode, onClick = { displayDialog = true })
            SettingsSwitchItem("Tampilan Performa Tinggi", false, {}, "Memerlukan jalur render khusus; belum tersedia.", enabled = false)
            SettingsSwitchItem("Tampilan VR/Cardboard", false, {}, "Mode VR belum tersedia.", enabled = false)
            SettingsSwitchItem("Tampilkan Lapisan Informasi pada Video", showOverlay, onShowOverlayChange)
            SettingsSwitchItem("Tampilkan Indikator Audio", showAudioIndicator, onShowAudioIndicatorChange)
            SettingsSwitchItem("Tampilkan FPS dan Format", showFps, onShowFpsChange, "Saat ini menampilkan FPS; format video akan menyusul.")
            SettingsSwitchItem("Batas Ukuran Berkas 4 GB", false, {}, "Pemisahan berkas rekaman belum tersedia.", enabled = false)
            SettingsTextItem("Perekaman Berulang", "Perekaman berulang belum tersedia.")
            SettingsTextItem("Lokasi Simpan Rekaman", "Android 10 ke atas: Galeri > Movies > RANAH USB CAMERA.")
            SettingsTextItem("Penyimpanan SD Card/USB Eksternal", "Belum tersedia; rekaman saat ini disimpan ke penyimpanan internal/MediaStore.")

            SettingsSectionTitle("Pengaturan Audio")
            SettingsSwitchItem("Aktifkan Mikrofon", false, {}, "Input mikrofon eksternal belum diaktifkan.", enabled = false)
            SettingsSwitchItem("Gabungkan dengan Mikrofon Bawaan", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Gabungkan dengan Suara Sistem", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Prioritaskan Audio USB Eksternal", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Putar Audio di Latar Belakang", false, {}, "Audio background belum didukung.", enabled = false)

            SettingsSectionTitle("Perangkat UVC")
            SettingsSwitchItem("Tampilkan pilihan jika perangkat memiliki beberapa sub-perangkat", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Gunakan dekoder perangkat keras", false, {}, "Hardware decoder belum dikonfigurasi.", enabled = false)
            SettingsSwitchItem("Teruskan H.264 tanpa konversi", false, {}, "UVC-to-IP streaming belum tersedia.", enabled = false)
            SettingsSwitchItem("Teruskan H.265/HEVC tanpa konversi", false, {}, "UVC-to-IP streaming belum tersedia.", enabled = false)
            SettingsSwitchItem("Teruskan MJPEG tanpa konversi", false, {}, "UVC-to-IP streaming belum tersedia.", enabled = false)
            SettingsSwitchItem("Koreksi JPEG", false, {}, unavailable, enabled = false)
            SettingsTextItem("Deinterlace", "Blending — kontrol deinterlace belum tersedia")
            SettingsSwitchItem("Aktifkan masukan audio UVC", false, {}, "Audio dari perangkat UVC belum diaktifkan.", enabled = false)
            SettingsSwitchItem("Pemutaran audio", false, {}, "Audio playback belum diaktifkan.", enabled = false)
            SettingsSwitchItem("Batas volume", false, {}, unavailable, enabled = false)
            SettingsSwitchItem("Simpan pengaturan perangkat terakhir", false, {}, unavailable, enabled = false)

            SettingsSectionTitle("Perangkat EasyCap")
            SettingsTextItem("Deinterlace", "Blending — belum tersedia")
            SettingsSwitchItem("Aktifkan masukan audio", false, {}, "Input audio EasyCap belum diaktifkan.", enabled = false)
            SettingsSwitchItem("Pemutaran audio", false, {}, "Audio playback EasyCap belum diaktifkan.", enabled = false)
            SettingsTextItem("Atur ulang pengaturan perangkat", "Reset pengaturan perangkat belum tersedia.")

            SettingsSectionTitle("Perekaman, Foto, dan Server")
            SettingsTextItem("Perekaman Video", "Gunakan tombol MULAI REKAM pada layar monitor. Video disimpan di folder Movies aplikasi RANAH.")
            SettingsTextItem("Batas ukuran berkas", "Saat ini satu rekaman disimpan sebagai satu berkas MP4.")
            SettingsTextItem("Batas waktu deteksi gerakan (detik)", "Deteksi gerakan belum tersedia.")
            SettingsTextItem("Lapisan informasi video", "Teks, watermark, dan logo rekaman belum tersedia.")
            SettingsSwitchItem("Gunakan API Codec Lama", false, {}, "Mode kompatibilitas tambahan belum tersedia.", enabled = false)
            SettingsSwitchItem("Tambahkan nama perangkat pada nama berkas", false, {}, "Perekaman belum tersedia.", enabled = false)
            SettingsSwitchItem("Tambahkan lokasi EXIF", false, {}, "Snapshot dengan EXIF belum tersedia.", enabled = false)
            SettingsTextItem("Format Video", "MP4 dengan encoder H.264; dukungan audio mengikuti perangkat dan izin mikrofon.")
            SettingsSwitchItem("Atur bitrate MP4 sendiri", false, {}, "Pengaturan bitrate belum tersedia.", enabled = false)
            SettingsTextItem("Bitrate (Mbps)", "Mengikuti konfigurasi bawaan encoder UVC.")

            SettingsSectionTitle("Pengaturan Server")
            SettingsTextItem("Format RTSP", "H.264 + AAC — server belum tersedia")
            SettingsTextItem("Format SRT", "H.264 + AAC — server belum tersedia")
            SettingsTextItem("Format FLV", "H.264 + AAC — server belum tersedia")
            SettingsTextItem("Format RTMP", "H.264 + AAC — server belum tersedia")
            SettingsTextItem("HEVC/AV1 melalui RTMP", "Belum tersedia")
            SettingsTextItem("Pengaturan encoder", "H.264 & HEVC & AVI — belum tersedia")
            SettingsTextItem("Pengelola pengaturan RTMP/SRT", "Pengelolaan URL push dan stream key belum tersedia")
            SettingsSwitchItem("UPnP", false, {}, "Port forwarding otomatis belum tersedia.", enabled = false)
            SettingsTextItem("Nama host", "Belum tersedia")
            SettingsTextItem("Judul", appTitle)
            SettingsTextItem("Port HTTP", "8081 — belum digunakan")
            SettingsTextItem("Port RTSP", "8554 — belum digunakan")
            SettingsTextItem("Pengguna", "admin — autentikasi server belum tersedia")
            SettingsTextItem("Kata sandi", "Belum tersedia")
            SettingsTextItem("Pengaturan surel", "Belum tersedia")
            SettingsTextItem("Pengaturan FTP", "Belum tersedia")
            SettingsTextItem("Penghubung Kamera IP", "Streaming MJPEG dan virtual microphone belum tersedia")
            SettingsTextItem("Kebijakan Privasi", "Izin kamera digunakan untuk mengakses perangkat USB Camera.")
            Spacer(Modifier.height(12.dp))
            Text("RANAH USB CAMERA", Modifier.fillMaxWidth().padding(20.dp),
                color = Color.Gray, fontSize = 12.sp)
        }
    }

    if (resolutionDialog) {
        AlertDialog(
            onDismissRequest = { resolutionDialog = false },
            containerColor = Color(0xFF424242),
            title = { Text("Resolusi yang Didukung Kamera", color = Color.White) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    supportedSizes.forEach { size ->
                        Row(Modifier.fillMaxWidth().clickable {
                            onSelectPreviewSize(size)
                            resolutionDialog = false
                        }.padding(vertical = 12.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${size.width} × ${size.height}  •  ${size.fps} FPS", color = Color.White, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { resolutionDialog = false }) { Text("TUTUP", color = Color(0xFFFF4081)) } }
        )
    }
    if (titleDialog) {
        AlertDialog(
            onDismissRequest = { titleDialog = false },
            containerColor = Color(0xFF424242),
            title = { Text("Judul Aplikasi", color = Color.White) },
            text = {
                OutlinedTextField(value = appTitle, onValueChange = onAppTitleChange,
                    singleLine = true, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = { TextButton(onClick = { titleDialog = false }) { Text("SIMPAN", color = Color(0xFFFF4081)) } }
        )
    }
    if (aspectDialog) {
        AlertDialog(
            onDismissRequest = { aspectDialog = false },
            containerColor = Color(0xFF424242),
            title = { Text("Rasio Tampilan Video", color = Color.White) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    ratios.forEach { ratio ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable {
                            onAspectRatioChange(ratio)
                            aspectDialog = false
                        }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = aspectRatio == ratio, onClick = {
                                onAspectRatioChange(ratio)
                                aspectDialog = false
                            })
                            Spacer(Modifier.width(14.dp))
                            Text(if (ratio == "Default") "Bawaan (disarankan)" else ratio, color = Color.White, fontSize = 17.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { aspectDialog = false }) { Text("BATAL", color = Color(0xFFFF4081)) } }
        )
    }
    if (displayDialog) {
        AlertDialog(
            onDismissRequest = { displayDialog = false },
            containerColor = Color(0xFF424242),
            title = { Text("Mode Tampilan", color = Color.White) },
            text = {
                Column {
                    displayModes.forEach { mode ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable {
                            onDisplayModeChange(mode)
                            displayDialog = false
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = displayMode == mode, onClick = {
                                onDisplayModeChange(mode)
                                displayDialog = false
                            })
                            Spacer(Modifier.width(14.dp))
                            Text(mode, color = Color.White, fontSize = 17.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { displayDialog = false }) { Text("BATAL", color = Color(0xFFFF4081)) } }
        )
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(title, Modifier.fillMaxWidth().padding(start = 20.dp, top = 22.dp, bottom = 9.dp),
        color = Color(0xFFFF4081), fontSize = 14.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun SettingsTextItem(title: String, summary: String? = null, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 20.dp, vertical = 13.dp)
    ) {
        Text(title, color = Color.White, fontSize = 15.sp)
        if (!summary.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(summary, color = Color.LightGray, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (enabled) Color.White else Color.LightGray, fontSize = 15.sp)
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(summary, color = Color.LightGray.copy(alpha = if (enabled) 0.85f else 0.55f), fontSize = 12.sp)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun Header() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("RANAH USB CAMERA", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("USB OTG • HDMI Capture • IP Camera", color = Color.LightGray, fontSize = 13.sp)
    }
}

@Composable
private fun MonitorCard(
    modifier: Modifier,
    fullscreen: Boolean,
    status: String,
    fps: String,
    onToggleFullscreen: () -> Unit,
    onSurfaceReady: (AspectRatioSurfaceView) -> Unit
) {
    var showSettings by remember { mutableStateOf(false) }
    var displayMode by remember { mutableStateOf("Fill") }
    if (fullscreen) {
        // Fullscreen monitor: preview fills the whole display; controls float above it.
        Box(modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    // Display scaling is user-selectable from the Settings menu.
                    scaleX = when (displayMode) { "Stretch" -> 1.35f; "Fit" -> 1f; else -> 1.24f }
                    scaleY = when (displayMode) { "Stretch" -> 1f; "Fit" -> 1f; else -> 1.18f }
                },
                factory = { context ->
                    AspectRatioSurfaceView(context).also {
                        it.setAspectRatio(16, 9)
                        onSurfaceReady(it)
                    }
                },
                update = onSurfaceReady
            )
            Row(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("MONITOR KAMERA", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("FPS: $fps", color = Color(0xFF36A8FF), fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Box {
                        TextButton(onClick = { showSettings = true }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("⚙ SETTINGS", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        DropdownMenu(expanded = showSettings, onDismissRequest = { showSettings = false }) {
                            DropdownMenuItem(text = { Text("Tampilan: Fit") }, onClick = { displayMode = "Fit"; showSettings = false })
                            DropdownMenuItem(text = { Text("Tampilan: Fill") }, onClick = { displayMode = "Fill"; showSettings = false })
                            DropdownMenuItem(text = { Text("Tampilan: Stretch") }, onClick = { displayMode = "Stretch"; showSettings = false })
                        }
                    }
                    OutlinedButton(
                        onClick = onToggleFullscreen,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp)
                    ) {
                        Text("KELUAR", fontSize = 11.sp)
                    }
                }
            }
            Text(
                status,
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 3.dp),
                color = Color.LightGray,
                fontSize = 10.sp,
                maxLines = 1
            )
        }
    } else {
        Card(modifier, shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF14243A))) {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("MONITOR KAMERA", color = Color.White, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("FPS: $fps", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold)
                        OutlinedButton(onClick = onToggleFullscreen, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                            Text("⛶ FULL SCREEN", fontSize = 10.sp)
                        }
                    }
                }
                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black, RoundedCornerShape(10.dp)),
                    factory = { context -> AspectRatioSurfaceView(context).also { it.setAspectRatio(16, 9); onSurfaceReady(it) } },
                    update = onSurfaceReady
                )
                Text(status, color = Color.LightGray, fontSize = 11.sp, maxLines = 2)
            }
        }
    }
}

@Composable
private fun CameraButton(label: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
private fun Footer() {
    Text("Ranah CCTV Bukittinggi", color = Color.Gray, fontSize = 11.sp)
}