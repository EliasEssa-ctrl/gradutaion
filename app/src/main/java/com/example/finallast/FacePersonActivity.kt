package com.example.finallast

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// TTS
import android.speech.tts.TextToSpeech
import android.media.AudioAttributes
import java.util.Locale

class FacePersonActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    // --- TextToSpeech ---
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // جهّز TTS مرة واحدة
        tts = TextToSpeech(this, this)

        // البيانات القادمة من MainActivity
        val imageB64 = intent.getStringExtra("image_b64") ?: ""
        val bmp = try {
            val bytes = Base64.decode(imageB64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) { null }

        val cameraId = intent.getStringExtra("camera_id") ?: "device-1"
        val trackId = intent.getIntExtra("track_id", Int.MIN_VALUE).let { if (it == Int.MIN_VALUE) null else it }
        val ts = intent.getLongExtra("ts", System.currentTimeMillis())

        val detLeft = intent.getIntExtra("det_left", 0)
        val detTop = intent.getIntExtra("det_top", 0)
        val detRight = intent.getIntExtra("det_right", 0)
        val detBottom = intent.getIntExtra("det_bottom", 0)
        val detBox = intArrayOf(detLeft, detTop, detRight, detBottom)

        setContent {
            val scope = rememberCoroutineScope()

            var sending by remember { mutableStateOf(false) }
            var sendMsg by remember { mutableStateOf<String?>(null) }
            var recognizedName by remember { mutableStateOf<String?>(null) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("FacePerson", modifier = Modifier.padding(8.dp))
                Spacer(Modifier.height(8.dp))

                bmp?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = "captured face",
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    )
                } ?: Text("لا توجد صورة صالحة")

                Spacer(Modifier.height(12.dp))

                // نتيجة التعرف (إن وُجدت)
                recognizedName?.let { nm ->
                    val txt = if (nm == "unknown") "لم يتم التعرف على الشخص" else "الاسم: $nm"
                    Text(
                        text = txt,
                        modifier = Modifier
                            .background(Color(0x22000000))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }

                // أزرار التحكم
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Button(onClick = { finish() }, enabled = !sending) { Text("رجوع") }

                    Button(
                        onClick = {
                            if (imageB64.isBlank() || sending) return@Button
                            sending = true
                            sendMsg = null
                            recognizedName = null
                            scope.launch {
                                val res = Network.recognize(
                                    imageB64 = imageB64,
                                    cameraId = cameraId,
                                    trackId = trackId,
                                    ts = ts,
                                    detBox = detBox
                                )
                                sending = false
                                res.fold(
                                    onSuccess = {
                                        recognizedName = it.name
                                        sendMsg = "OK (${it.latencyMs ?: 0} ms)"

                                        // --- انطق الاسم مباشرة إذا مش unknown ---
                                        val name = it.name.orEmpty()
                                        if (name.isNotBlank() && name.lowercase() != "unknown") {
                                            speak("مرحباً يا $name")
                                            // لو بدك إنجليزي:
                                            // speak("Hello, $name")
                                        } else {
                                            // لو حاب تنطق عند الفشل:
                                            // speak("لم يتم التعرف على الشخص")
                                        }
                                    },
                                    onFailure = { e ->
                                        sendMsg = "خطأ: ${e.message}"
                                        // speak("حدث خطأ في الشبكة") // اختياري
                                    }
                                )
                            }
                        },
                        enabled = !sending
                    ) { Text(if (sending) "جارٍ الإرسال..." else "تأكيد") }
                }

                // زر إضافة شخص يظهر فقط إذا Unknown
                if (recognizedName == "unknown" && imageB64.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            val i = Intent(this@FacePersonActivity, AddPersonActivity::class.java)
                            i.putExtra("image_b64", imageB64)
                            startActivity(i)
                        }
                    ) { Text("إضافة شخص") }
                }

                // (اختياري) زر لاختبار الصوت بسرعة
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    startActivity(Intent(this@FacePersonActivity, ManagePersonsActivity::class.java))
                }) { Text("إدارة الأشخاص") }

                // رسالة السيرفر
                sendMsg?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(text = msg)
                }
            }
        }
    }

    // --- TextToSpeech callbacks/setup ---
    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            // جرّب العربية (الأردن)، ولو غير مدعومة ارجع للإنجليزي
            val ar = tts?.setLanguage(Locale("ar", "JO"))
            if (ar == TextToSpeech.LANG_MISSING_DATA || ar == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts?.setLanguage(Locale("ar")) // عربي عام
                // ولو برضه غير مدعوم:
                // tts?.setLanguage(Locale.US)
            }

            // خصائص الصوت ككلام
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            ttsReady = true
        }
    }

    private fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        // Android 5.0+
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "recognize_tts")
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
