package com.ranah.usbcamera

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private var immersive = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            RanahUsbCameraApp(
                isFullscreen = immersive,
                onToggleFullscreen = { toggleFullscreen() }
            )
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && immersive) enableImmersiveFullscreen()
    }

    private fun toggleFullscreen() {
        immersive = !immersive
        if (immersive) enableImmersiveFullscreen()
        else window.decorView.systemUiVisibility = 0
        window.decorView.post {
            setContent {
                RanahUsbCameraApp(
                    isFullscreen = immersive,
                    onToggleFullscreen = { toggleFullscreen() }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun enableImmersiveFullscreen() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }
}

@Composable
fun RanahUsbCameraApp(isFullscreen: Boolean, onToggleFullscreen: () -> Unit) {
    val navy = Color(0xFF081426)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(modifier = Modifier.fillMaxSize(), color = navy) {
            if (isFullscreen) {
                MonitorCard(
                    modifier = Modifier.fillMaxSize(),
                    isFullscreen = true,
                    onToggleFullscreen = onToggleFullscreen
                )
            } else if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1.6f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Header()
                        MonitorCard(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            isFullscreen = false,
                            onToggleFullscreen = onToggleFullscreen
                        )
                        Footer()
                    }
                    Column(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("PILIH SUMBER KAMERA", color = Color.LightGray, fontWeight = FontWeight.Bold)
                        CameraButton("USB OTG / UVC")
                        CameraButton("HDMI CAPTURE")
                        CameraButton("IP CAMERA • RTSP / ONVIF")
                        Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Header()
                    MonitorCard(
                        modifier = Modifier.fillMaxWidth().height(270.dp),
                        isFullscreen = false,
                        onToggleFullscreen = onToggleFullscreen
                    )
                    Text("PILIH SUMBER KAMERA", color = Color.LightGray, fontWeight = FontWeight.Bold)
                    CameraButton("USB OTG / UVC")
                    CameraButton("HDMI CAPTURE")
                    CameraButton("IP CAMERA • RTSP / ONVIF")
                    Spacer(Modifier.weight(1f))
                    Footer()
                }
            }
        }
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
    modifier: Modifier = Modifier,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit
) {
    Card(
        modifier = modifier,
        shape = if (isFullscreen) RoundedCornerShape(0.dp) else RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF14243A))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(if (isFullscreen) 12.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("MONITOR KAMERA", color = Color.White, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FPS: --", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold)
                    OutlinedButton(
                        onClick = onToggleFullscreen,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text(if (isFullscreen) "KELUAR" else "⛶ FULL SCREEN", fontSize = 11.sp)
                    }
                }
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .background(Color(0xFF050B14), RoundedCornerShape(if (isFullscreen) 4.dp else 12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("LIVE VIEW", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text("Belum ada kamera terhubung", color = Color.LightGray, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun CameraButton(label: String) {
    Button(onClick = { }, modifier = Modifier.fillMaxWidth()) { Text(label) }
}

@Composable
private fun Footer() {
    Text("Ranah CCTV Bukittinggi", color = Color.Gray, fontSize = 11.sp)
}
