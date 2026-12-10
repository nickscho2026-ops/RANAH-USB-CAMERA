
package com.ranah.usbcamera

import android.os.Bundle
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RanahUsbCameraApp() }
    }
}

@Composable
fun RanahUsbCameraApp() {
    val navy = Color(0xFF081426)

    MaterialTheme(colorScheme = darkColorScheme()) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = navy
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Text(
                    "RANAH USB CAMERA",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Text(
                    "USB OTG • HDMI Capture • IP Camera",
                    color = Color.LightGray
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF14243A)
                    )
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            "MONITOR KAMERA",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(Modifier.height(12.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .background(
                                    Color(0xFF050B14),
                                    RoundedCornerShape(12.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("LIVE VIEW", color = Color(0xFF36A8FF))
                                Text(
                                    "Belum ada kamera terhubung",
                                    color = Color.LightGray,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                Text(
                    "PILIH SUMBER KAMERA",
                    color = Color.LightGray,
                    fontWeight = FontWeight.Bold
                )

                CameraButton("USB OTG / UVC")
                CameraButton("HDMI CAPTURE")
                CameraButton("IP CAMERA • RTSP / ONVIF")

                Spacer(Modifier.weight(1f))

                Text(
                    "Ranah CCTV Bukittinggi",
                    color = Color.Gray,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
fun CameraButton(label: String) {
    Button(
        onClick = { },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label)
    }
}
