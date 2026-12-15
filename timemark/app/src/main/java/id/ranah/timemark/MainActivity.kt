package id.ranah.timemark

import android.content.ContentValues
import android.graphics.*
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var project: EditText
    private lateinit var customer: EditText
    private var capture: ImageCapture? = null
    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startCamera() else Toast.makeText(this,"Izin kamera diperlukan",Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(16,12,16,16); setBackgroundColor(Color.rgb(11,35,64)) }
        root.addView(TextView(this).apply { text="RANAH TIMEMARK"; textSize=24f; gravity=Gravity.CENTER; setTextColor(Color.WHITE) })
        root.addView(TextView(this).apply { text="BY RANAH CCTV BUKITTINGGI"; textSize=11f; gravity=Gravity.CENTER; setTextColor(Color.LTGRAY) })
        project = EditText(this).apply { hint="Nama proyek"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        customer = EditText(this).apply { hint="Nama pelanggan"; setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY) }
        root.addView(project); root.addView(customer)
        previewView = PreviewView(this)
        root.addView(previewView,LinearLayout.LayoutParams(-1,0,1f))
        root.addView(Button(this).apply { text="● AMBIL FOTO"; setOnClickListener { takePhoto() } })
        setContentView(root)
        askCamera.launch(android.Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider=future.get()
            val preview=Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            capture=ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            try { provider.unbindAll(); provider.bindToLifecycle(this,CameraSelector.DEFAULT_BACK_CAMERA,preview,capture) }
            catch(e:Exception) { Toast.makeText(this,"Kamera gagal dibuka: ${e.message}",Toast.LENGTH_LONG).show() }
        },ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val cap=capture ?: return
        cap.takePicture(ContextCompat.getMainExecutor(this),object:ImageCapture.OnImageCapturedCallback(){
            override fun onCaptureSuccess(image:ImageProxy) {
                try {
                    val plane=image.planes[0].buffer
                    val bytes=ByteArray(plane.remaining()); plane.get(bytes)
                    val bmp=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                    val matrix=Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                    val rotated=Bitmap.createBitmap(bmp,0,0,bmp.width,bmp.height,matrix,true)
                    val stamped=stamp(rotated)
                    val filename="RANAH_${System.currentTimeMillis()}.jpg"
                    val values=ContentValues().apply { put(MediaStore.Images.Media.DISPLAY_NAME,filename); put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg"); put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/RanahTimemark") }
                    contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values)?.let { uri ->
                        contentResolver.openOutputStream(uri)?.use { stamped.compress(Bitmap.CompressFormat.JPEG,94,it) }
                    }
                    Toast.makeText(this@MainActivity,"Foto tersimpan: Pictures/RanahTimemark",Toast.LENGTH_LONG).show()
                } catch(e:Exception) { Toast.makeText(this@MainActivity,"Gagal menyimpan foto",Toast.LENGTH_SHORT).show() }
                finally { image.close() }
            }
            override fun onError(exception:ImageCaptureException) { Toast.makeText(this@MainActivity,exception.message,Toast.LENGTH_SHORT).show() }
        })
    }

    private fun stamp(source:Bitmap):Bitmap {
        val result=source.copy(Bitmap.Config.ARGB_8888,true)
        val canvas=Canvas(result); val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        val h=(result.height*.15f)
        paint.color=Color.argb(190,8,27,49)
        canvas.drawRect(0f,result.height-h,result.width.toFloat(),result.height.toFloat(),paint)
        paint.color=Color.WHITE; paint.typeface=Typeface.create("sans-serif-medium",Typeface.BOLD); paint.textSize=result.width*.038f
        val date=SimpleDateFormat("dd MMMM yyyy • HH:mm:ss",Locale("id","ID")).format(Date())
        val x=result.width*.035f; val y=result.height-h*.62f
        canvas.drawText(date,x,y,paint)
        paint.textSize*=.78f
        canvas.drawText("${project.text.ifBlank { "Dokumentasi CCTV" }} | ${customer.text.ifBlank { "Ranah CCTV Bukittinggi" }}",x,y+h*.30f,paint)
        return result
    }
}
