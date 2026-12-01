
package com.worklyindia.aivoice
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.ObjectDetector
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions as MlObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Visible, user-started camera vision. Frames are processed in memory only. */
class JarvisAiVisionActivity : ComponentActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var statusView: TextView
    private lateinit var cameraStateView: TextView
    private lateinit var startStopButton: Button
    private lateinit var switchCameraButton: Button
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val analyzing = AtomicBoolean(false)
    private var cameraProvider: ProcessCameraProvider? = null
    private var objectDetector: ObjectDetector? = null
    private var faceDetector: FaceDetector? = null
    private var textRecognizer: TextRecognizer? = null
    private var active = false
    private var frontCamera = true
    private var lastAnalysisAt = 0L
    private var lastVisionSummary = "No vision result yet."
    private lateinit var askJarvisButton: Button

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startCamera() else {
            active = false
            updateControls()
            statusView.text = "Camera permission denied. Allow Camera in Android Settings to use AI Vision."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        updateControls()
        statusView.text = "Camera is OFF. Tap Start Camera when you are ready."
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
            setBackgroundColor(0xFF080F1D.toInt())
        }
        root.addView(TextView(this).apply {
            text = "JARVIS · AI VISION"; textSize = 21f; gravity = Gravity.CENTER
            setTextColor(0xFFEAF3FF.toInt()); typeface = android.graphics.Typeface.DEFAULT_BOLD
        }, LinearLayout.LayoutParams(-1, dp(48)))
        cameraStateView = TextView(this).apply {
            text = "● CAMERA OFF"; textSize = 14f; gravity = Gravity.CENTER
            setTextColor(0xFF9DB1CC.toInt()); setPadding(0, dp(4), 0, dp(10))
        }
        root.addView(cameraStateView)
        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            setBackgroundColor(0xFF101B2B.toInt())
            contentDescription = "Live camera preview shown only while AI Vision is active"
        }
        root.addView(previewView, LinearLayout.LayoutParams(-1, 0, 1f))
        statusView = TextView(this).apply {
            text = "Camera is off."; textSize = 15f; gravity = Gravity.CENTER
            setTextColor(0xFFEAF3FF.toInt()); setPadding(dp(8), dp(14), dp(8), dp(14)); minHeight = dp(68)
        }
        root.addView(statusView)
        val cameraButtons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        startStopButton = Button(this).apply {
            isAllCaps = false; setOnClickListener { if (active) stopCamera() else requestCameraAndStart() }
        }
        switchCameraButton = Button(this).apply {
            text = "Use Back Camera"; isAllCaps = false
            setOnClickListener { frontCamera = !frontCamera; if (active) bindCamera(); updateControls() }
        }
        cameraButtons.addView(startStopButton, LinearLayout.LayoutParams(0, dp(54), 1f))
        cameraButtons.addView(switchCameraButton, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(cameraButtons)
        askJarvisButton = Button(this).apply {
            text = "Ask JARVIS about this"
            isAllCaps = false
            isEnabled = false
            setOnClickListener {
                if (lastVisionSummary.isNotBlank()) {
                    val intent = android.content.Intent(this@JarvisAiVisionActivity, JarvisCallActivity::class.java)
                    intent.putExtra(JarvisCallActivity.EXTRA_VISION_CONTEXT, lastVisionSummary)
                    startActivity(intent)
                }
            }
        }
        root.addView(askJarvisButton, LinearLayout.LayoutParams(-1, dp(48)))
        root.addView(TextView(this).apply {
            text = "On-device analysis only · No photos or video saved · No image upload. Ask JARVIS sends only the text summary."
            textSize = 11f; gravity = Gravity.CENTER; setTextColor(0xFF9DB1CC.toInt())
            setPadding(dp(4), dp(10), dp(4), dp(8))
        })
        root.addView(Button(this).apply {
            text = "Close AI Vision"; isAllCaps = false; setOnClickListener { stopCamera(); finish() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        setContentView(root)
    }

    private fun requestCameraAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun startCamera() {
        if (isFinishing || isDestroyed) return
        active = true; updateControls()
        cameraStateView.text = "● CAMERA ACTIVE · ${if (frontCamera) "FRONT" else "BACK"}"
        statusView.text = "Starting camera and local AI recognition…"
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!active || isFinishing || isDestroyed) return@addListener
            try { cameraProvider = future.get(); bindCamera() }
            catch (error: Exception) {
                active = false; updateControls()
                statusView.text = "Could not start camera: ${error.message ?: "Unknown camera error"}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera() {
        val provider = cameraProvider ?: return
        if (!active) return
        try {
            provider.unbindAll()
            val selector = if (frontCamera) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            if (!provider.hasCamera(selector)) { statusView.text = "This device does not have the selected camera."; return }
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(cameraExecutor) { image -> analyzeFrame(image) }
            provider.bindToLifecycle(this, selector, preview, analysis)
            cameraStateView.text = "● CAMERA ACTIVE · ${if (frontCamera) "FRONT" else "BACK"}"
            statusView.text = if (frontCamera) "Looking for a face… Face and eye cues are processed on this phone."
                else "Looking at your surroundings… Object recognition runs on this phone."
            updateControls()
        } catch (error: Exception) {
            active = false; provider.unbindAll(); updateControls()
            statusView.text = "Camera binding failed: ${error.message ?: "Unknown camera error"}"
        }
    }


    private fun analyzeFrame(proxy: ImageProxy) {
        if (!active || SystemClock.elapsedRealtime() - lastAnalysisAt < ANALYSIS_INTERVAL_MS ||
            !analyzing.compareAndSet(false, true)) {
            proxy.close()
            return
        }
        lastAnalysisAt = SystemClock.elapsedRealtime()
        val mediaImage = proxy.image
        if (mediaImage == null) {
            analyzing.set(false)
            proxy.close()
            return
        }
        val input = InputImage.fromMediaImage(mediaImage, proxy.imageInfo.rotationDegrees)
        val useFront = frontCamera
        if (useFront) {
            getFaceDetector().process(input)
                .addOnSuccessListener(cameraExecutor) { faces ->
                    if (!active) return@addOnSuccessListener
                    val face = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    val summary = if (face == null) {
                        "No face detected. Keep your face in the camera view."
                    } else {
                        val eyes = when {
                            face.leftEyeOpenProbability == null || face.rightEyeOpenProbability == null -> "eye state unavailable"
                            face.leftEyeOpenProbability!! > 0.65f && face.rightEyeOpenProbability!! > 0.65f -> "eyes appear open"
                            face.leftEyeOpenProbability!! < 0.35f && face.rightEyeOpenProbability!! < 0.35f -> "eyes appear closed"
                            else -> "blinking / looking"
                        }
                        val smile = face.smilingProbability?.let { if (it > 0.7f) " · smiling" else "" } ?: ""
                        "Face detected · $eyes$smile · ${faces.size} face(s)"
                    }
                    runOnUiThread {
                        if (active && !isFinishing) {
                            lastVisionSummary = summary
                            statusView.text = summary
                            askJarvisButton.isEnabled = true
                        }
                    }
                }
                .addOnFailureListener(cameraExecutor) { error ->
                    runOnUiThread { if (active && !isFinishing) statusView.text =
                        "Face analysis error: ${error.message ?: "Please try again"}" }
                }
                .addOnCompleteListener(cameraExecutor) { analyzing.set(false); proxy.close() }
        } else {
            // Run object detection and on-device OCR on the same user-started frame.
            // No camera frame or extracted text is uploaded or persisted automatically.
            val objectTask = getObjectDetector().process(input)
            val textTask = getTextRecognizer().process(input)
            Tasks.whenAllComplete(objectTask, textTask).addOnCompleteListener(cameraExecutor) {
                try {
                    if (!active) return@addOnCompleteListener
                    val objects = if (objectTask.isSuccessful) objectTask.result.orEmpty() else emptyList()
                    val labels = objects.flatMap { it.labels }.map { it.text }.distinct().take(5)
                    val recognizedText = if (textTask.isSuccessful) {
                        textTask.result?.text.orEmpty()
                            .replace(Regex("\\s+"), " ")
                            .trim()
                            .take(500)
                    } else ""
                    val details = buildList {
                        if (labels.isNotEmpty()) add("Objects: ${labels.joinToString(", ")}")
                        if (recognizedText.isNotBlank()) add("Readable text: $recognizedText")
                    }
                    val summary = details.joinToString(" · ").ifBlank {
                        if (objects.isEmpty()) "No clear objects or readable text detected. Try pointing at a well-lit subject."
                        else "${objects.size} object(s) detected; labels and readable text were unavailable."
                    }.take(900)
                    runOnUiThread {
                        if (active && !isFinishing) {
                            lastVisionSummary = summary
                            statusView.text = summary
                            askJarvisButton.isEnabled = true
                        }
                    }
                } finally {
                    analyzing.set(false)
                    proxy.close()
                }
            }
        }
    }

    private fun getFaceDetector(): FaceDetector {
        if (faceDetector == null) {
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .enableTracking().build()
            faceDetector = FaceDetection.getClient(options)
        }
        return faceDetector!!
    }

    private fun getTextRecognizer(): TextRecognizer {
        if (textRecognizer == null) {
            textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        return textRecognizer!!
    }

    private fun getObjectDetector(): ObjectDetector {
        if (objectDetector == null) {
            val options = MlObjectDetectorOptions.Builder()
                .setDetectorMode(MlObjectDetectorOptions.STREAM_MODE)
                .enableClassification().enableMultipleObjects().build()
            objectDetector = ObjectDetection.getClient(options)
        }
        return objectDetector!!
    }

    private fun stopCamera() {
        active = false; cameraProvider?.unbindAll()
        cameraStateView.text = "● CAMERA OFF"
        statusView.text = "Camera stopped. No frames are being analyzed."
        updateControls()
    }

    private fun updateControls() {
        if (!::startStopButton.isInitialized) return
        startStopButton.text = if (active) "Stop Camera" else "Start Camera"
        switchCameraButton.text = if (frontCamera) "Use Back Camera" else "Use Front Camera"
    }

    override fun onPause() { if (active) stopCamera(); super.onPause() }

    override fun onDestroy() {
        active = false; cameraProvider?.unbindAll()
        runCatching { faceDetector?.close() }; runCatching { objectDetector?.close() }
        runCatching { textRecognizer?.close() }
        cameraExecutor.shutdown(); super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    companion object { private const val ANALYSIS_INTERVAL_MS = 250L }
}
