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
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1.6f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Header(isFullscreen, onToggleFullscreen)
                        MonitorCard(modifier = Modifier.weight(1f).fillMaxWidth())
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
                        Text("FPS: --", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Header(isFullscreen, onToggleFullscreen)
                    MonitorCard(modifier = Modifier.fillMaxWidth().height(230.dp))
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
private fun Header(isFullscreen: Boolean, onToggleFullscreen: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("RANAH USB CAMERA", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
            OutlinedButton(onClick = onToggleFullscreen) {
                Text(if (isFullscreen) "KELUAR FULL SCREEN" else "FULL SCREEN")
            }
        }
        Text("USB OTG • HDMI Capture • IP Camera", color = Color.LightGray, fontSize = 13.sp)
    }
}

@Composable
private fun MonitorCard(modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color(0xFF14243A))) {
        Column(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("MONITOR KAMERA", color = Color.White, fontWeight = FontWeight.Bold)
                Text("FPS: --", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold)
            }
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth()
                    .background(Color(0xFF050B14), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("LIVE VIEW", color = Color(0xFF36A8FF), fontWeight = FontWeight.Bold)
                    Text("Belum ada kamera terhubung", color = Color.LightGray, fontSize = 12.sp)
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
