package com.example.finallast

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class ManagePersonsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ManagePersonsScreen() }
    }
}

@Composable
fun ManagePersonsScreen() {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var persons by remember { mutableStateOf(listOf<Network.PersonItem>()) }
    var msg by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    // دالة موحّدة للتحديث
    fun doRefresh() {
        scope.launch {
            loading = true
            msg = null
            Log.d("ManagePersons", "Refreshing persons...")
            val res = Network.listPersons(withImage = true, limit = 500, offset = 0)
            loading = false
            res.fold(
                onSuccess = {
                    persons = it
                    msg = "تم التحديث: ${it.size} شخص"
                    Log.d("ManagePersons", "Loaded ${it.size} persons")
                },
                onFailure = { e ->
                    msg = "فشل التحديث: ${e.message}"
                    Log.e("ManagePersons", "Refresh failed", e)
                }
            )
        }
    }

    // أي شخص نعدّل صورته حاليًا
    var currentEditingId by remember { mutableStateOf<String?>(null) }

    // Picker للصورة (أبسط حل شامل الإصدارات)
    val pickImageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        val pid = currentEditingId ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult

        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@rememberLauncherForActivityResult
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

        scope.launch {
            loading = true
            msg = null
            val ok = Network.updatePerson(pid, newName = null, newImageB64 = b64)
            loading = false
            ok.fold(
                onSuccess = {
                    msg = "تم تحديث صورة $pid"
                    doRefresh()
                },
                onFailure = { e ->
                    msg = "فشل تحديث الصورة: ${e.message}"
                    Log.e("ManagePersons", "Update image failed", e)
                }
            )
        }
    }

    // أول تحميل
    LaunchedEffect(Unit) { doRefresh() }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("إدارة الأشخاص", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { doRefresh() }, enabled = !loading) {
                Text(if (loading) "جارٍ التحديث..." else "تحديث")
            }
            if (loading) {
                Spacer(Modifier.width(8.dp))
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.width(8.dp))
            msg?.let { Text(it) }
        }

        Spacer(Modifier.height(8.dp))

        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(persons, key = { it.personalId }) { p ->
                PersonRow(
                    person = p,
                    onPickImage = {
                        currentEditingId = p.personalId
                        pickImageLauncher.launch("image/*")
                    },
                    onSaveName = { newName ->
                        scope.launch {
                            loading = true; msg = null
                            val ok = Network.updatePerson(p.personalId, newName = newName, newImageB64 = null)
                            loading = false
                            ok.fold(
                                onSuccess = {
                                    msg = "تم تحديث الاسم"
                                    doRefresh()
                                },
                                onFailure = { e ->
                                    msg = "فشل التحديث: ${e.message}"
                                    Log.e("ManagePersons", "Update name failed", e)
                                }
                            )
                        }
                    },
                    onDelete = {
                        scope.launch {
                            loading = true; msg = null
                            val ok = Network.deletePerson(p.personalId)
                            loading = false
                            ok.fold(
                                onSuccess = {
                                    msg = "تم الحذف"
                                    persons = persons.filterNot { it.personalId == p.personalId }
                                },
                                onFailure = { e ->
                                    msg = "فشل الحذف: ${e.message}"
                                    Log.e("ManagePersons", "Delete failed", e)
                                }
                            )
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun PersonRow(
    person: Network.PersonItem,
    onPickImage: () -> Unit,
    onSaveName: (String) -> Unit,
    onDelete: () -> Unit
) {
    var name by remember(person.personalId) { mutableStateOf(person.name) }
    val bmp = remember(person.imageB64) {
        person.imageB64?.let {
            try {
                val bytes = Base64.decode(it, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } catch (_: Exception) { null }
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(64.dp)) {
                if (bmp != null) {
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize())
                } else {
                    Text("No\nImage")
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("ID: ${person.personalId}", fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onPickImage) { Text("تغيير الصورة") }
                    Button(onClick = { onSaveName(name) }) { Text("حفظ الاسم") }
                    Button(
                        onClick = onDelete,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("حذف") }
                }
            }
        }
    }
}
