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
import android.os.SystemClock
import android.view.SurfaceHolder
import com.serenegiant.widget.AspectRatioSurfaceView
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    @Volatile private var lastFrameAt = 0L
    private var lastPreviewRecoveryAt = 0L
    private var previewRecoveryRunning = false
    private val previewWatchdog = object : Runnable {
        override fun run() {
            val helper = cameraHelper
            val surface = previewSurface?.holder?.surface
            val now = SystemClock.elapsedRealtime()
            if (helper?.isCameraOpened == true && !helper.isRecording && surface?.isValid == true) {
                val stalled = lastFrameAt > 0L && now - lastFrameAt > 3500L
                val startupExpired = lastFrameAt == 0L && now - lastPreviewRecoveryAt > 6000L
                if ((stalled || startupExpired) && !previewRecoveryRunning && now - lastPreviewRecoveryAt > 5000L) {
                    previewRecoveryRunning = true
                    lastPreviewRecoveryAt = now
                    try {
                        helper.stopPreview()
                        helper.startPreview()
                        helper.addSurface(surface, false)
                        lastFrameAt = 0L
                        runOnUiThread { cameraStatus.value = "Memulihkan preview kamera…" }
                    } catch (e: Exception) {
                        runOnUiThread { cameraStatus.value = "Preview terhenti. Mencoba menyambungkan kembali…" }
                    } finally {
                        previewRecoveryRunning = false
                    }
                }
            }
            mainHandler.postDelayed(this, 1500L)
        }
    }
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
            IFrameCallback { frameCounter.incrementAndGet(); lastFrameAt = SystemClock.elapsedRealtime() },
            UVCCamera.PIXEL_FORMAT_NV21
        )
        mainHandler.postDelayed(fpsTicker, 1000L)
    }

    private fun stopFpsCounter() {
        mainHandler.removeCallbacks(fpsTicker)
        cameraHelper?.setFrameCallback(null, 0)
        mainHandler.removeCallbacks(previewWatchdog)
        lastFrameAt = 0L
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
                        Toast.LENGTH_LONG).show()                }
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
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (holder.surface.isValid && cameraHelper?.isCameraOpened == true) {
                    cameraHelper?.addSurface(holder.surface, false)
                }
            }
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
            lastFrameAt = 0L
            lastPreviewRecoveryAt = SystemClock.elapsedRealtime()
            startFpsCounter()
            mainHandler.removeCallbacks(previewWatchdog)
            mainHandler.postDelayed(previewWatchdog, 2500L)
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
            mainHandler.removeCallbacks(previewWatchdog)
            lastFrameAt = 0L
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
    isFullscreen: Boolean, status: String, fps: String, supportedSizes: List<Size>,
    onSelectPreviewSize: (Size) -> Unit, onToggleFullscreen: () -> Unit,
    onConnectUsb: () -> Unit, onSurfaceReady: (AspectRatioSurfaceView) -> Unit,
    forceLandscape: Boolean, onForceLandscapeChange: (Boolean) -> Unit,
    pipEnabled: Boolean, onPipEnabledChange: (Boolean) -> Unit,
    autoPipEnabled: Boolean, onAutoPipEnabledChange: (Boolean) -> Unit,
    fullscreenOnLaunch: Boolean, onFullscreenOnLaunchChange: (Boolean) -> Unit,
    isRecording: Boolean, onToggleRecording: () -> Unit, onEnterPip: () -> Unit,
    inPipMode: Boolean
) {
    var settingsExpanded by remember { mutableStateOf(false) }
    var helpExpanded by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(1f) }
    var rotated by remember { mutableStateOf(false) }
    var flashOn by remember { mutableStateOf(false) }
    var captureMode by remember { mutableStateOf(true) }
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
        Box(Modifier.fillMaxSize().background(Color(0xFF17191D))) {
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val crop = if (displayMode == "Fit (Crop)") 1.08f else 1f
                    scaleX = crop * zoom
                    scaleY = crop * zoom
                    rotationZ = if (rotated) 90f else 0f
                },
                factory = { ctx ->
                    AspectRatioSurfaceView(ctx).also { view ->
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
                        Modifier.align(Alignment.TopStart).fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.statusBars)
                            .padding(start = 18.dp, end = 18.dp, top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(48.dp).background(Color(0xFF080B10), RoundedCornerShape(9.dp))
                                .border(1.dp, Color(0xFF26384A), RoundedCornerShape(9.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("▣", color = Color(0xFF57B9F5), fontSize = 25.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(appTitle, color = Color(0xFFF3F4F6), fontSize = 18.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("Monitor kamera USB • Ranah CCTV", color = Color(0xFF9AA5B1), fontSize = 12.sp)
                        }
                        Text("◉", color = Color(0xFF4BBDF5), fontSize = 27.sp,
                            modifier = Modifier.clickable { settingsExpanded = true }.padding(horizontal = 9.dp))
                        Text("⚙", color = Color(0xFF9DA8B4), fontSize = 29.sp,
                            modifier = Modifier.clickable { settingsExpanded = true }.padding(start = 8.dp))
                    }
                }

                Row(
                    Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = 20.dp, top = 112.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(8.dp).background(if (cameraIsOpen) Color(0xFF53D49B) else Color(0xFF778391), RoundedCornerShape(50)))
                    Spacer(Modifier.width(9.dp))
                    Text(if (cameraIsOpen) "Terhubung" else "Menunggu koneksi",
                        color = Color(0xFFE3E7EB), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    if (showFps && cameraIsOpen) {
                        Spacer(Modifier.width(12.dp))
                        Text("$fps FPS", color = Color(0xFF55C5FF), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Box(
                    Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars)
                        .padding(top = 90.dp, end = 18.dp).size(58.dp)
                        .background(Color(0xFF202831), RoundedCornerShape(50))
                        .border(1.dp, Color(0xFF344454), RoundedCornerShape(50))
                        .clickable { onToggleFullscreen() },
                    contentAlignment = Alignment.Center
                ) { Text(if (isFullscreen) "⊡" else "⛶", color = Color.White, fontSize = 27.sp) }

                if (!cameraIsOpen) {
                    Column(
                        Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 38.dp)
                            .offset(y = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("Tidak ada perangkat terdeteksi. Sudah terhubung? Pindai ulang atau buka bantuan koneksi.",
                            color = Color(0xFFE0E3E7), fontSize = 14.sp, lineHeight = 21.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onConnectUsb, modifier = Modifier.weight(1f).height(56.dp),
                                shape = RoundedCornerShape(32.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF244E68))
                            ) {
                                Text("⟳  Cari perangkat", color = Color.White, fontSize = 13.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { helpExpanded = true }, modifier = Modifier.weight(1f).height(56.dp),
                                shape = RoundedCornerShape(32.dp), contentPadding = PaddingValues(horizontal = 8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF46515E))
                            ) {
                                Text("ⓘ  Bantuan koneksi", color = Color(0xFFDDE2E8), fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                }

                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(92.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            Modifier.width(58.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(48.dp).background(Color(0xFF1B2027), RoundedCornerShape(50))
                                    .border(1.dp, Color(0xFF303B47), RoundedCornerShape(50))
                                    .clickable { flashOn = !flashOn },
                                contentAlignment = Alignment.Center
                            ) { Text(if (flashOn) "●" else "◐", color = if (flashOn) Color(0xFFFFD18A) else Color(0xFF8C939C), fontSize = 23.sp) }
                            Box(
                                Modifier.size(48.dp).background(Color(0xFF1B2027), RoundedCornerShape(50))
                                    .border(1.dp, Color(0xFF303B47), RoundedCornerShape(50))
                                    .clickable { rotated = !rotated },
                                contentAlignment = Alignment.Center
                            ) { Text("⟳", color = Color(0xFFB5BEC8), fontSize = 26.sp) }
                        }

                        Row(
                            Modifier.weight(1f).padding(horizontal = 8.dp)
                                .background(Color(0xFF202329), RoundedCornerShape(40.dp)).padding(5.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf(1f, 2f, 4f, 20f).forEach { factor ->
                                Box(
                                    Modifier.weight(1f).height(48.dp)
                                        .background(if (zoom == factor) Color(0xFF263746) else Color.Transparent, RoundedCornerShape(28.dp))
                                        .clickable { zoom = factor },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(if (factor == 1f) "1.0×" else factor.toInt().toString(),
                                        color = if (zoom == factor) Color(0xFFC59B45) else Color(0xFF9EA3AA),
                                        fontSize = 12.sp, fontWeight = if (zoom == factor) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }

                        Box(
                            Modifier.width(58.dp).size(52.dp).background(Color(0xFF1B2027), RoundedCornerShape(50))
                                .border(1.dp, Color(0xFF303B47), RoundedCornerShape(50))
                                .clickable { onEnterPip() },
                            contentAlignment = Alignment.Center
                        ) { Text("▣", color = Color(0xFFB5BEC8), fontSize = 23.sp) }
                    }

                    Row(
                        Modifier.fillMaxWidth().height(64.dp)
                            .background(Color(0xFF202329), RoundedCornerShape(40.dp)).padding(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .background(if (captureMode) Color(0xFF263746) else Color.Transparent, RoundedCornerShape(34.dp))
                                .clickable { captureMode = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Tangkapan layar", color = if (captureMode) Color(0xFF58B9EE) else Color(0xFF888D94),
                                fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .background(if (!captureMode) Color(0xFF263746) else Color.Transparent, RoundedCornerShape(34.dp))
                                .clickable { captureMode = false; if (!isRecording) onToggleRecording() },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (isRecording) "■  Hentikan video" else "Rekam video",
                                color = if (!captureMode) Color(0xFFE0E4E8) else Color(0xFF888D94),
                                fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().height(82.dp).padding(horizontal = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Text("▧", color = Color(0xFFE1E5E9), fontSize = 30.sp)
                        }
                        Box(
                            Modifier.size(76.dp).background(Color(0xFF8D9298), RoundedCornerShape(50))
                                .border(2.dp, Color(0xFF333941), RoundedCornerShape(50))
                                .padding(7.dp).background(Color(0xFFB7BBC0), RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(Modifier.size(58.dp).background(Color(0xFFB7BBC0), RoundedCornerShape(50)))
                        }
                        Box(
                            Modifier.size(48.dp).clickable { settingsExpanded = true },
                            contentAlignment = Alignment.Center
                        ) { Text("☷", color = Color(0xFFE1E5E9), fontSize = 30.sp) }
                    }
                }
            }
        }

        if (helpExpanded) {
            AlertDialog(
                onDismissRequest = { helpExpanded = false },
                title = { Text("Bantuan koneksi") },
                text = { Text("Pastikan adaptor OTG mendukung data. Sambungkan kamera USB atau HDMI Capture, pastikan daya cukup, lalu tekan Cari perangkat dan izinkan akses USB.") },
                confirmButton = { TextButton(onClick = { helpExpanded = false }) { Text("Mengerti") } }
            )
        }
        if (settingsExpanded && !inPipMode) {
            SettingsPage(
                appTitle = appTitle, onAppTitleChange = { appTitle = it },
                aspectRatio = aspectRatio, onAspectRatioChange = { aspectRatio = it; prefs.edit().putString("aspect_ratio", it).apply() },
                displayMode = displayMode, onDisplayModeChange = { displayMode = it; prefs.edit().putString("display_mode", it).apply() },
                showOverlay = showOverlay, onShowOverlayChange = { showOverlay = it; prefs.edit().putBoolean("show_overlay", it).apply() },
                showAudioIndicator = showAudioIndicator, onShowAudioIndicatorChange = { showAudioIndicator = it; prefs.edit().putBoolean("show_audio_indicator", it).apply() },
                showFps = showFps, onShowFpsChange = { showFps = it; prefs.edit().putBoolean("show_fps", it).apply() },
                fps = fps, supportedSizes = supportedSizes, onSelectPreviewSize = onSelectPreviewSize,
                status = status, forceLandscape = forceLandscape, onForceLandscapeChange = onForceLandscapeChange,
                pipEnabled = pipEnabled, onPipEnabledChange = onPipEnabledChange,
                autoPipEnabled = autoPipEnabled, onAutoPipEnabledChange = onAutoPipEnabledChange,
                fullscreenOnLaunch = fullscreenOnLaunch, onFullscreenOnLaunchChange = onFullscreenOnLaunchChange,
                onEnterPip = onEnterPip,
                onBack = { prefs.edit().putString("app_title", appTitle).apply(); settingsExpanded = false }
            )
        }
    }
}

@Composable
private fun SettingsPage(
    appTitle: String, onAppTitleChange: (String) -> Unit,
    aspectRatio: String, onAspectRatioChange: (String) -> Unit,
    displayMode: String, onDisplayModeChange: (String) -> Unit,
    showOverlay: Boolean, onShowOverlayChange: (Boolean) -> Unit,
    showAudioIndicator: Boolean, onShowAudioIndicatorChange: (Boolean) -> Unit,
    showFps: Boolean, onShowFpsChange: (Boolean) -> Unit,
    fps: String, supportedSizes: List<Size>, onSelectPreviewSize: (Size) -> Unit,
    status: String, forceLandscape: Boolean, onForceLandscapeChange: (Boolean) -> Unit,
    pipEnabled: Boolean, onPipEnabledChange: (Boolean) -> Unit,
    autoPipEnabled: Boolean, onAutoPipEnabledChange: (Boolean) -> Unit,
    fullscreenOnLaunch: Boolean, onFullscreenOnLaunchChange: (Boolean) -> Unit,
    onEnterPip: () -> Unit, onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ranah_settings", android.content.Context.MODE_PRIVATE) }
    var blackGold by remember { mutableStateOf(prefs.getBoolean("theme_black_gold", false)) }
    var aspectDialog by remember { mutableStateOf(false) }
    var titleDialog by remember { mutableStateOf(false) }
    var displayDialog by remember { mutableStateOf(false) }
    var resolutionDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = true) { onBack() }
    val page = if (blackGold) Color(0xFF090B10) else Color(0xFF0B1119)
    val panel = if (blackGold) Color(0xFF17191E) else Color(0xFF17212D)
    val panelAlt = if (blackGold) Color(0xFF101216) else Color(0xFF101923)
    val accent = if (blackGold) Color(0xFFE8BE78) else Color(0xFF55B9F2)
    val muted = Color(0xFF9BA8B6)
    val ratios = listOf("Default", "16:9", "4:3", "1:1", "21:9", "9:16", "3:4", "9:21")
    val displayModes = listOf("Default", "Fit (Crop)", "Fit (Stretch)")

    Column(Modifier.fillMaxSize().background(page)) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().height(66.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.size(48.dp), contentPadding = PaddingValues(0.dp)) { Text("‹", color = accent, fontSize = 40.sp) }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Pengaturan", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("RANAH USB CAMERA  •  PUSAT KONTROL", color = muted, fontSize = 10.sp, letterSpacing = 1.sp)
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp)) {
            Card(Modifier.fillMaxWidth().padding(top = 10.dp), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = panel),
                border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.35f))) {
                Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(58.dp).background(panelAlt, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        Text("◉", color = accent, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("RANAH USB CAMERA", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("Monitor • Foto • Video • Pemantauan", color = muted, fontSize = 12.sp)
                    }
                    Text("›", color = accent, fontSize = 28.sp)
                }
            }

            SettingsSectionTitle("PRATINJAU", accent)
            SettingsGroup(panel) {
                SettingsSwitchItem("Biarkan layar tetap menyala", fullscreenOnLaunch, onFullscreenOnLaunchChange, "Menjaga layar monitor tetap aktif saat aplikasi dibuka.")
                SettingsSwitchItem("Tampilkan parameter pratinjau", showOverlay, onShowOverlayChange, "Menampilkan informasi kamera di atas gambar.")
                SettingsSwitchItem("Tampilkan FPS", showFps, onShowFpsChange, "Menampilkan jumlah frame per detik.")
            }

            SettingsSectionTitle("TAMPILAN DAN BAHASA", accent)
            SettingsGroup(panel) {
                Text("Tema tampilan", color = Color.White, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 10.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(panelAlt, RoundedCornerShape(16.dp)).padding(4.dp)) {
                    SettingsThemeChoice("●  Tengah Malam", !blackGold, accent, Modifier.weight(1f)) {
                        blackGold = false; prefs.edit().putBoolean("theme_black_gold", false).apply()
                    }
                    SettingsThemeChoice("●  Hitam & Emas", blackGold, Color(0xFFE8BE78), Modifier.weight(1f)) {
                        blackGold = true; prefs.edit().putBoolean("theme_black_gold", true).apply()
                    }
                }
                SettingsTextItem("Bahasa aplikasi", "Bahasa Indonesia • mengikuti pilihan aplikasi")
                SettingsSwitchItem("Paksa tampilan mendatar", forceLandscape, onForceLandscapeChange, "Mengunci aplikasi ke orientasi landscape.")
            }

            SettingsSectionTitle("KAMERA DAN KONEKSI", accent)
            SettingsGroup(panel) {
                SettingsTextItem("Status kamera", status)
                SettingsTextItem("Resolusi dan FPS yang didukung",
                    if (supportedSizes.isEmpty()) "Hubungkan kamera USB untuk membaca mode yang tersedia."
                    else "${supportedSizes.size} mode terdeteksi. Ketuk untuk memilih.",
                    onClick = { if (supportedSizes.isNotEmpty()) resolutionDialog = true })
                SettingsTextItem("FPS pratinjau saat ini", if (fps == "--") "Belum ada frame kamera" else "${fps} FPS")
                SettingsSwitchItem("Indikator audio", showAudioIndicator, onShowAudioIndicatorChange, "Menampilkan indikator audio jika tersedia.")
                SettingsTextItem("Bantuan koneksi", "Periksa kabel OTG, daya capture card, dan izin USB.")
            }

            SettingsSectionTitle("TAMPILAN VIDEO", accent)
            SettingsGroup(panel) {
                SettingsTextItem("Nama aplikasi", appTitle.ifBlank { "RANAH USB CAMERA" }, onClick = { titleDialog = true })
                SettingsTextItem("Rasio tampilan", if (aspectRatio == "Default") "Bawaan (16:9)" else aspectRatio, onClick = { aspectDialog = true })
                SettingsTextItem("Mode tampilan", displayMode, onClick = { displayDialog = true })
                SettingsTextItem("Mode fullscreen", "Gunakan tombol layar penuh pada monitor untuk memperluas pratinjau.")
            }

            SettingsSectionTitle("REKAM VIDEO DAN JENDELA", accent)
            SettingsGroup(panel) {
                SettingsSwitchItem("Aktifkan Picture in Picture", pipEnabled, onPipEnabledChange, "Menampilkan monitor kecil di atas aplikasi lain.")
                SettingsSwitchItem("Masuk PIP otomatis saat keluar", autoPipEnabled, onAutoPipEnabledChange, "Aktifkan PIP terlebih dahulu.", enabled = pipEnabled)
                SettingsTextItem("Buka jendela mengambang sekarang", "Memerlukan kamera USB yang sudah terhubung.", onClick = onEnterPip)
                SettingsTextItem("Format rekaman", "MP4")
                SettingsTextItem("Lokasi penyimpanan", "Movies/RANAH USB CAMERA")
            }

            SettingsSectionTitle("BANTUAN DAN TENTANG", accent)
            SettingsGroup(panel) {
                SettingsTextItem("Panduan pengguna", "USB OTG • HDMI Capture • IP Camera")
                SettingsTextItem("Kirim masukan", "Bantu kami menyempurnakan RANAH USB CAMERA.")
                SettingsTextItem("Tentang RANAH USB CAMERA", "Dikembangkan oleh Ranah CCTV Bukittinggi.")
            }
            Text("RANAH USB CAMERA  •  RANAH CCTV BUKITTINGGI", Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 12.dp),
                color = muted, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, letterSpacing = 1.sp)
        }
    }

    if (resolutionDialog) AlertDialog(onDismissRequest = { resolutionDialog = false }, containerColor = panel,
        title = { Text("Resolusi yang didukung kamera", color = Color.White) },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            supportedSizes.forEach { size ->
                Row(Modifier.fillMaxWidth().clickable { onSelectPreviewSize(size); resolutionDialog = false }.padding(vertical = 12.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${size.width} × ${size.height}  •  ${size.fps} FPS", color = Color.White, fontSize = 15.sp)
                }
            }
        } },
        confirmButton = { TextButton(onClick = { resolutionDialog = false }) { Text("TUTUP", color = accent) } }
    )
    if (titleDialog) AlertDialog(onDismissRequest = { titleDialog = false }, containerColor = panel,
        title = { Text("Nama aplikasi", color = Color.White) },
        text = { OutlinedTextField(value = appTitle, onValueChange = onAppTitleChange, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { titleDialog = false }) { Text("SIMPAN", color = accent) } }
    )
    if (aspectDialog) AlertDialog(onDismissRequest = { aspectDialog = false }, containerColor = panel,
        title = { Text("Rasio tampilan video", color = Color.White) },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            ratios.forEach { ratio ->
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onAspectRatioChange(ratio); aspectDialog = false }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = aspectRatio == ratio, onClick = { onAspectRatioChange(ratio); aspectDialog = false })
                    Spacer(Modifier.width(12.dp))
                    Text(if (ratio == "Default") "Bawaan (disarankan)" else ratio, color = Color.White)
                }
            }
        } },
        confirmButton = { TextButton(onClick = { aspectDialog = false }) { Text("BATAL", color = accent) } }
    )
    if (displayDialog) AlertDialog(onDismissRequest = { displayDialog = false }, containerColor = panel,
        title = { Text("Mode tampilan", color = Color.White) },
        text = { Column { displayModes.forEach { mode ->
            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onDisplayModeChange(mode); displayDialog = false }, verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = displayMode == mode, onClick = { onDisplayModeChange(mode); displayDialog = false })
                Spacer(Modifier.width(12.dp))
                Text(mode, color = Color.White)
            }
        } } },
        confirmButton = { TextButton(onClick = { displayDialog = false }) { Text("BATAL", color = accent) } }
    )
}

@Composable
private fun SettingsGroup(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = color),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF344454))) {
        Column(content = content)
    }
}

@Composable
private fun SettingsThemeChoice(label: String, selected: Boolean, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.padding(2.dp).background(if (selected) accent.copy(alpha = 0.22f) else Color.Transparent, RoundedCornerShape(13.dp))
        .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (selected) Color.White else Color(0xFF9BA8B6), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingsSectionTitle(title: String, accent: Color = Color(0xFF55B9F2)) {
    Text(title, Modifier.fillMaxWidth().padding(start = 6.dp, top = 22.dp, bottom = 10.dp),
        color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}

@Composable
private fun SettingsTextItem(title: String, summary: String? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 17.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color(0xFFF2F5F8), fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(summary, color = Color(0xFF9BA8B6), fontSize = 11.sp)
            }
        }
        if (onClick != null) Text("›", color = Color(0xFF9BA8B6), fontSize = 25.sp)
    }
}

@Composable
private fun SettingsSwitchItem(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit,
    summary: String? = null, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 17.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = if (enabled) Color(0xFFF2F5F8) else Color.LightGray, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(summary, color = Color(0xFF9BA8B6), fontSize = 11.sp)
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