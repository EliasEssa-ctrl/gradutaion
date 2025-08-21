package com.example.finallast

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class AddPersonActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val imageB64 = intent.getStringExtra("image_b64") ?: ""

        val bmp = try {
            val bytes = Base64.decode(imageB64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) { null }

        setContent {
            val scope = rememberCoroutineScope()
            var name by remember { mutableStateOf("") }
            var personalId by remember { mutableStateOf("") }
            var sending by remember { mutableStateOf(false) }
            var msg by remember { mutableStateOf<String?>(null) }

            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Add Person")
                Spacer(Modifier.height(8.dp))

                bmp?.let {
                    Image(bitmap = it.asImageBitmap(), contentDescription = "captured face",
                        modifier = Modifier.fillMaxWidth().weight(1f))
                } ?: Text("لا توجد صورة صالحة")

                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))

                OutlinedTextField(
                    value = personalId,
                    onValueChange = { personalId = it },
                    label = { Text("Personal ID") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Button(onClick = { finish() }, enabled = !sending) { Text("رجوع") }
                    Button(onClick = {
                        if (sending) return@Button
                        if (name.isBlank() || personalId.isBlank() || imageB64.isBlank()) {
                            msg = "الاسم و ID والصورة مطلوبة"
                            return@Button
                        }
                        sending = true; msg = null
                        scope.launch {
                            val res = Network.enroll(name, personalId, imageB64)
                            sending = false
                            res.fold(
                                onSuccess = { r ->
                                    if (r.ok) {
                                        msg = "تم الحفظ: ${r.name} / ${r.personalId}"
                                        Toast.makeText(this@AddPersonActivity, "Saved", Toast.LENGTH_SHORT).show()
                                        finish() // نرجع للشاشة السابقة
                                    } else {
                                        msg = "خطأ: لم يتم الحفظ"
                                    }
                                },
                                onFailure = { e ->
                                    msg = "خطأ: ${e.message}"
                                }
                            )
                        }
                    }) { Text(if (sending) "جارٍ الحفظ..." else "حفظ") }
                }

                Spacer(Modifier.height(8.dp))
                msg?.let { Text(it) }
            }
        }
    }
}
