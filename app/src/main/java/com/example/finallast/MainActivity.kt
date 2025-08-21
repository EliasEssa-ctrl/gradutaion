package com.example.finallast

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import androidx.compose.ui.viewinterop.AndroidView
import com.example.finallast.ImageUtils
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var permissionGranted = false
    private val askCamPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> permissionGranted = granted }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) permissionGranted = true else askCamPermission.launch(Manifest.permission.CAMERA)

        setContent { FaceDetectScreen(permissionGranted) }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun FaceDetectScreen(permissionGranted: Boolean) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var viewSize by remember { mutableStateOf(IntSize(0, 0)) }

    data class FaceUi(val viewRect: RectF, val srcRect: Rect, val trackingId: Int?)
    val facesUi = remember { mutableStateListOf<FaceUi>() }

    // طلب التقاط + بيانات الالتقاط الناتجة
    var pendingCaptureId by remember { mutableStateOf<Int?>(null) }
    var capturedB64 by remember { mutableStateOf<String?>(null) }
    var capturedTrackId by remember { mutableStateOf<Int?>(null) }
    var capturedDetBox by remember { mutableStateOf<Rect?>(null) }
    var navigateRequested by remember { mutableStateOf(false) }

    val detector = remember {
        val opts = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .enableTracking()
            .build()
        FaceDetection.getClient(opts)
    }

    val cameraExecutor = remember { java.util.concurrent.Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
            scaleX = -1f
        }
    }

    LaunchedEffect(permissionGranted) {
        if (!permissionGranted) return@LaunchedEffect

        val cameraProvider = ProcessCameraProvider.getInstance(context).get()

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }

        val imageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build().apply {
                setAnalyzer(cameraExecutor) { proxy ->
                    val mediaImage = proxy.image ?: run { proxy.close(); return@setAnalyzer }
                    val rotation = proxy.imageInfo.rotationDegrees
                    val image = InputImage.fromMediaImage(mediaImage, rotation)

                    detector.process(image)
                        .addOnSuccessListener { faces ->
                            facesUi.clear()
                            faces.forEach { f ->
                                facesUi.add(
                                    FaceUi(
                                        viewRect = mapRectToView(
                                            f.boundingBox, proxy.width, proxy.height,
                                            viewSize.width, viewSize.height, rotation
                                        ),
                                        srcRect = f.boundingBox,
                                        trackingId = f.trackingId
                                    )
                                )
                            }

                            // لو فيه طلب التقاط من الضغط على box
                            pendingCaptureId?.let { wantedId ->
                                val target = faces.firstOrNull { it.trackingId == wantedId }
                                    ?: faces.firstOrNull()
                                target?.let { tgt ->
                                    val src = ImageUtils.imageProxyToBitmap(proxy)
                                    val rotated = ImageUtils.rotateBitmap(src, rotation)
                                    val crop = ImageUtils.cropWithPadding(rotated, tgt.boundingBox, 0.10f)
                                    val b64 = ImageUtils.bitmapToBase64Jpeg(crop)

                                    // حدّث حالات Compose على الخيط الرئيسي
                                    previewView.post {
                                        capturedB64 = b64
                                        capturedTrackId = tgt.trackingId
                                        capturedDetBox = tgt.boundingBox
                                        navigateRequested = true
                                    }
                                }
                                // اغلاق الطلب
                                pendingCaptureId = null
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
            }

        val selector = CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
            .build()

        try {
            cameraProvider.unbindAll()
            cameraProvider.bindToLifecycle(lifecycleOwner, selector, preview, imageAnalysis)
        } catch (_: Exception) { }
    }

    // واجهة العرض
    Box(modifier = Modifier.fillMaxSize()) {

        // Preview
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewSize = it }
        )

        // رسم الصناديق (مع المرآة)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = -1f }
        ) {
            facesUi.forEach { f ->
                drawRect(
                    color = Color.Green,
                    topLeft = Offset(f.viewRect.left, f.viewRect.top),
                    size = Size(f.viewRect.width(), f.viewRect.height()),
                    style = Stroke(width = 4f)
                )
            }
        }

        // طبقة تلتقط النقر على الصناديق (مع المرآة)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = -1f }
                .pointerInput(facesUi) {
                    detectTapGestures { pos ->
                        // اختَر أول صندوق يحتوي النقرة
                        facesUi.firstOrNull { it.viewRect.contains(pos.x, pos.y) }?.let { target ->
                            pendingCaptureId = target.trackingId ?: Int.MIN_VALUE
                        }
                    }
                }
        )

        // عندما تُجهّز البيانات، افتح FacePersonActivity
        LaunchedEffect(navigateRequested, capturedB64) {
            if (navigateRequested && !capturedB64.isNullOrBlank()) {
                val intent = android.content.Intent(context, FacePersonActivity::class.java).apply {
                    putExtra("image_b64", capturedB64)
                    putExtra("camera_id", "device-1")
                    putExtra("track_id", capturedTrackId ?: Int.MIN_VALUE)
                    putExtra("ts", System.currentTimeMillis())
                    capturedDetBox?.let { r ->
                        putExtra("det_left", r.left)
                        putExtra("det_top", r.top)
                        putExtra("det_right", r.right)
                        putExtra("det_bottom", r.bottom)
                    }
                }
                context.startActivity(intent)
                // نظف الحالات
                navigateRequested = false
                // نترك capturedB64 كما هي لو حابب تعرض آخر لقطة لاحقاً
            }
        }
    }
}





/** تحويل صندوق ML Kit إلى إحداثيات شاشة العرض */
private fun mapRectToView(
    rect: Rect,
    imgW: Int,
    imgH: Int,
    viewW: Int,
    viewH: Int,
    rotation: Int
): RectF {
    val isPortrait = rotation == 90 || rotation == 270
    val widthRatio  = if (isPortrait) viewW.toFloat() / imgH else viewW.toFloat() / imgW
    val heightRatio = if (isPortrait) viewH.toFloat() / imgW else viewH.toFloat() / imgH
    return RectF(
        rect.left * widthRatio,
        rect.top * heightRatio,
        rect.right * widthRatio,
        rect.bottom * heightRatio
    )
}
