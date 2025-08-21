package com.example.finallast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.TimeUnit

object Network {
    // عدّل BASE حسب ربطك (USB ADB reverse أو Wi-Fi):
    // لو على جهاز حقيقي باستخدام ADB reverse:
//    private const val BASE = "http://192.168.1.23:8000"
//    private const val BASE = "http://192.168.100.23:8000"
    private const val BASE = "http://127.0.0.1:8000" // أو "http://127.0.0.1:8000" مع ADB reverse
    private const val URL_RECOGNIZE = "$BASE/recognize"
    private const val URL_ENROLL = "$BASE/enroll"
    private const val URL_HEALTH = "$BASE/health"
    private const val URL_PERSONS = "$BASE/persons"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    data class RecognizeResult(
        val name: String,
        val personId: String?,
        val confidence: Double?,
        val latencyMs: Int?
    )

    data class PersonItem(
        val personalId: String,
        val name: String,
        val imageB64: String? // قد تكون null
    )

    suspend fun health(): Result<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(URL_HEALTH).get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) Result.failure(Exception("HTTP ${res.code}"))
                else Result.success(res.body?.string().orEmpty())
            }
        } catch (e: Exception) { Result.failure(e) }
    }

    suspend fun recognize(
        imageB64: String,
        cameraId: String?,
        trackId: Int?,
        ts: Long?,
        detBox: IntArray?
    ): Result<RecognizeResult> = withContext(Dispatchers.IO) {
        try {
            val bodyJson = JSONObject().apply {
                put("image_b64", imageB64)
                cameraId?.let { put("camera_id", it) }
                trackId?.let { put("track_id", it.toString()) }
                ts?.let { put("ts", it) }
                detBox?.let { arr ->
                    val jArr = JSONArray()
                    jArr.put(arr[0]); jArr.put(arr[1]); jArr.put(arr[2]); jArr.put(arr[3])
                    put("det_box", jArr)
                }
            }
            val body = bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(URL_RECOGNIZE).post(body).build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use Result.failure(Exception("HTTP ${res.code}"))
                val txt = res.body?.string().orEmpty()
                val o = JSONObject(txt)
                Result.success(
                    RecognizeResult(
                        name = o.optString("name", "unknown"),
                        personId = if (o.isNull("personal_id")) null else o.opt("personal_id").toString(),
                        confidence = if (o.has("confidence")) o.optDouble("confidence") else null,
                        latencyMs = if (o.has("latency_ms")) o.optInt("latency_ms") else null
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    data class EnrollResult(val ok: Boolean, val personalId: String?, val name: String?)

    suspend fun enroll(
        personalName: String,
        personalId: String,
        imageB64: String
    ): Result<EnrollResult> = withContext(Dispatchers.IO) {
        try {
            val obj = JSONObject().apply {
                put("personal_name", personalName)
                put("personal_id", personalId)
                put("image_b64", imageB64)
            }
            val body = obj.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val req = Request.Builder().url(URL_ENROLL).post(body).build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use Result.failure(Exception("HTTP ${res.code}"))
                val txt = res.body?.string().orEmpty()
                val o = JSONObject(txt)
                val ok = o.optBoolean("ok", false)
                val pid = if (o.has("personal_id")) o.optString("personal_id") else null
                val nm = if (o.has("name")) o.optString("name") else null
                Result.success(EnrollResult(ok, pid, nm))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ------ إدارة الأشخاص ------

    suspend fun listPersons(withImage: Boolean = true, limit: Int = 200, offset: Int = 0): Result<List<PersonItem>> =
        withContext(Dispatchers.IO) {
            try {
                val url = "$URL_PERSONS?with_image=${if (withImage) 1 else 0}&limit=$limit&offset=$offset"
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use Result.failure(Exception("HTTP ${res.code}"))
                    val txt = res.body?.string().orEmpty()
                    val o = JSONObject(txt)
                    val arr = o.optJSONArray("items") ?: JSONArray()
                    val out = ArrayList<PersonItem>(arr.length())
                    for (i in 0 until arr.length()) {
                        val it = arr.getJSONObject(i)
                        out.add(
                            PersonItem(
                                personalId = it.optString("personal_id"),
                                name = it.optString("name"),
                                imageB64 = if (it.has("image_b64")) it.optString("image_b64") else null
                            )
                        )
                    }
                    Result.success(out)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun deletePerson(personalId: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder()
                    .url("$URL_PERSONS/$personalId")
                    .delete()
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use Result.failure(Exception("HTTP ${res.code}"))
                    Result.success(true)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun updatePerson(personalId: String, newName: String?, newImageB64: String?): Result<Boolean> =
        withContext(Dispatchers.IO) {
            try {
                val obj = JSONObject()
                if (!newName.isNullOrBlank()) obj.put("personal_name", newName)
                if (!newImageB64.isNullOrBlank()) obj.put("image_b64", newImageB64)
                if (obj.length() == 0) return@withContext Result.success(true) // لا يوجد شيء لتحديثه

                val body = obj.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
                val req = Request.Builder()
                    .url("$URL_PERSONS/$personalId")
                    .put(body)
                    .build()
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use Result.failure(Exception("HTTP ${res.code}"))
                    Result.success(true)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
