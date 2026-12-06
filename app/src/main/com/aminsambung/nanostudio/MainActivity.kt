package com.aminsambung.nanostudio

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var etApiKey: EditText
    private lateinit var btnSaveKey: Button
    private lateinit var spinnerMode: Spinner
    private lateinit var ivRef1: ImageView
    private lateinit var ivRef2: ImageView
    private lateinit var btnPick1: Button
    private lateinit var btnPick2: Button
    private lateinit var btnReset1: Button
    private lateinit var btnReset2: Button
    private lateinit var etPrompt: EditText
    private lateinit var btnGenerate: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvStatus: TextView
    private lateinit var ivResult: ImageView
    private lateinit var btnSaveResult: Button

    private var bitmapRef1: Bitmap? = null
    private var bitmapRef2: Bitmap? = null
    private var resultBitmap: Bitmap? = null
    private var activePickSlot = 1

    private val client = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    // Launcher pilih gambar
    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            lifecycleScope.launch(Dispatchers.IO) {
                val bmp = decodeAndResizeBitmap(it, 800)
                withContext(Dispatchers.Main) {
                    if (bmp != null) {
                        if (activePickSlot == 1) {
                            bitmapRef1 = bmp
                            ivRef1.setImageBitmap(bmp)
                            Toast.makeText(this@MainActivity, "Gambar 1 dimuat", Toast.LENGTH_SHORT).show()
                        } else {
                            bitmapRef2 = bmp
                            ivRef2.setImageBitmap(bmp)
                            Toast.makeText(this@MainActivity, "Gambar 2 dimuat", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Gagal memuat gambar", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // Launcher minta izin simpan (API < 29)
    private val requestStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            resultBitmap?.let { saveBitmapToGallery(it) }
        } else {
            Toast.makeText(this, "Izin diperlukan untuk menyimpan gambar", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etApiKey = findViewById(R.id.etApiKey)
        btnSaveKey = findViewById(R.id.btnSaveKey)
        spinnerMode = findViewById(R.id.spinnerMode)
        ivRef1 = findViewById(R.id.ivRef1)
        ivRef2 = findViewById(R.id.ivRef2)
        btnPick1 = findViewById(R.id.btnPick1)
        btnPick2 = findViewById(R.id.btnPick2)
        btnReset1 = findViewById(R.id.btnReset1)
        btnReset2 = findViewById(R.id.btnReset2)
        etPrompt = findViewById(R.id.etPrompt)
        btnGenerate = findViewById(R.id.btnGenerate)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)
        ivResult = findViewById(R.id.ivResult)
        btnSaveResult = findViewById(R.id.btnSaveResult)

        val prefs = getSharedPreferences("NanoStudioPrefs", Context.MODE_PRIVATE)
        etApiKey.setText(prefs.getString("api_key", ""))

        btnSaveKey.setOnClickListener {
            val key = etApiKey.text.toString().trim()
            prefs.edit().putString("api_key", key).apply()
            Toast.makeText(this, "API Key tersimpan", Toast.LENGTH_SHORT).show()
        }

        val modes = arrayOf(
            "1. Buat Gambar Baru (Text-to-Image)",
            "2. Pindah Wajah (Face Swap)",
            "3. Pindah Pakaian (Virtual Try-On)",
            "4. Custom Aset / Properti"
        )
        val adapter = ArrayAdapter(this, R.layout.spinner_item, modes)
        adapter.setDropDownViewResource(R.layout.spinner_item)
        spinnerMode.adapter = adapter

        btnPick1.setOnClickListener {
            activePickSlot = 1
            pickImageLauncher.launch("image/*")
        }

        btnPick2.setOnClickListener {
            activePickSlot = 2
            pickImageLauncher.launch("image/*")
        }

        btnReset1.setOnClickListener {
            bitmapRef1 = null
            ivRef1.setImageResource(android.R.drawable.ic_menu_gallery)
            Toast.makeText(this, "Gambar 1 dikosongkan", Toast.LENGTH_SHORT).show()
        }

        btnReset2.setOnClickListener {
            bitmapRef2 = null
            ivRef2.setImageResource(android.R.drawable.ic_menu_gallery)
            Toast.makeText(this, "Gambar 2 dikosongkan", Toast.LENGTH_SHORT).show()
        }

        btnGenerate.setOnClickListener {
            val apiKey = etApiKey.text.toString().trim()
            if (apiKey.isEmpty()) {
                Toast.makeText(this, "Masukkan API Key terlebih dahulu!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            generateImageWithNanoBanana(apiKey)
        }

        btnSaveResult.setOnClickListener {
            val bmp = resultBitmap ?: return@setOnClickListener
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            ) {
                saveBitmapToGallery(bmp)
            } else {
                requestStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
    }

    private fun buildModeInstruction(modeIndex: Int, userPrompt: String): String {
        return when (modeIndex) {
            0 -> "Generate a high-quality, photorealistic image based on this description: $userPrompt"
            1 -> "Perform a seamless face swap. Take the exact facial identity, features, and structure from Image 2 and naturally blend it onto the person's head/body in Image 1. Keep Image 1's pose, hair lighting, outfit, and background consistent. Additional instructions: $userPrompt"
            2 -> "Perform a virtual outfit transfer. Keep the person's face, body pose, and background from Image 1 completely intact, and dress them in the exact clothing/outfit shown in Image 2 with natural fabric folds and lighting. Additional instructions: $userPrompt"
            3 -> "Edit Image 1 by integrating the object, asset, or property from Image 2 (or described below) naturally into the scene with matching shadows, perspective, and lighting. Keep the main subject consistent. Additional instructions: $userPrompt"
            else -> userPrompt
        }
    }

    private fun generateImageWithNanoBanana(apiKey: String) {
        val modeIndex = spinnerMode.selectedItemPosition
        val userPrompt = etPrompt.text.toString().trim()

        if (modeIndex > 0 && bitmapRef1 == null) {
            Toast.makeText(this, "Unggah Gambar 1 (Subjek Utama) untuk mode edit ini.", Toast.LENGTH_SHORT).show()
            return
        }

        progressBar.visibility = View.VISIBLE
        btnGenerate.isEnabled = false
        btnSaveResult.visibility = View.GONE
        tvStatus.text = "Status: Memproses dengan Nano Banana (gemini-2.5-flash-image)..."

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent?key=$apiKey"

                val partsArray = JSONArray()
                val finalPrompt = buildModeInstruction(modeIndex, userPrompt)
                partsArray.put(JSONObject().put("text", finalPrompt))

                bitmapRef1?.let { bmp1 ->
                    partsArray.put(
                        JSONObject().put(
                            "inlineData", JSONObject()
                                .put("mimeType", "image/jpeg")
                                .put("data", bitmapToBase64(bmp1))
                        )
                    )
                }

                bitmapRef2?.let { bmp2 ->
                    partsArray.put(
                        JSONObject().put(
                            "inlineData", JSONObject()
                                .put("mimeType", "image/jpeg")
                                .put("data", bitmapToBase64(bmp2))
                        )
                    )
                }

                val contentsObj = JSONObject().put("parts", partsArray)
                val generationConfig = JSONObject()
                    .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))

                val requestBodyJson = JSONObject()
                    .put("contents", JSONArray().put(contentsObj))
                    .put("generationConfig", generationConfig)

                val request = Request.Builder()
                    .url(url)
                    .post(requestBodyJson.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val response = client.newCall(request).execute()
                val responseBody = response.body?.string() ?: ""

                if (!response.isSuccessful) {
                    throw Exception("HTTP ${response.code}: ${responseBody.take(300)}")
                }

                val jsonResponse = JSONObject(responseBody)
                val candidates = jsonResponse.optJSONArray("candidates")
                    ?: throw Exception("Respons tidak berisi 'candidates'. Cek API key / model.")

                if (candidates.length() == 0) {
                    throw Exception("Candidates kosong. Mungkin prompt diblokir safety filter.")
                }

                val content = candidates.getJSONObject(0).optJSONObject("content")
                    ?: throw Exception("Tidak ada 'content' di respons.")

                val parts = content.optJSONArray("parts")
                    ?: throw Exception("Tidak ada 'parts' di respons.")

                var extractedBitmap: Bitmap? = null
                var textMessage: String? = null

                for (i in 0 until parts.length()) {
                    val part = parts.getJSONObject(i)
                    if (part.has("inlineData")) {
                        val base64Image = part.getJSONObject("inlineData").getString("data")
                        val imageBytes = Base64.decode(base64Image, Base64.DEFAULT)
                        extractedBitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                        break
                    } else if (part.has("text")) {
                        textMessage = part.getString("text")
                    }
                }

                withContext(Dispatchers.Main) {
                    progressBar.visibility = View.GONE
                    btnGenerate.isEnabled = true
                    if (extractedBitmap != null) {
                        resultBitmap = extractedBitmap
                        ivResult.setImageBitmap(extractedBitmap)
                        btnSaveResult.visibility = View.VISIBLE
                        tvStatus.text = "Status: Berhasil dibuat!"
                    } else if (!textMessage.isNullOrBlank()) {
                        tvStatus.text = "Status: Model membalas teks (bukan gambar): ${textMessage.take(150)}"
                    } else {
                        tvStatus.text = "Status: Model tidak mengembalikan gambar. Cek prompt Anda."
                    }
                }

            } catch (e: OutOfMemoryError) {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = View.GONE
                    btnGenerate.isEnabled = true
                    tvStatus.text = "Error: Memori tidak cukup. Coba gambar yang lebih kecil."
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    progressBar.visibility = View.GONE
                    btnGenerate.isEnabled = true
                    tvStatus.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun decodeAndResizeBitmap(uri: Uri, maxDimension: Int): Bitmap? {
        return try {
            // 1. Baca dimensi dulu tanpa decode penuh (hindari OOM)
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOptions)
            } ?: return null

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) return null

            // 2. Hitung inSampleSize
            var sampleSize = 1
            while (boundsOptions.outWidth / sampleSize > maxDimension * 2 ||
                boundsOptions.outHeight / sampleSize > maxDimension * 2
            ) {
                sampleSize *= 2
            }

            // 3. Decode dengan sampleSize
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            } ?: return null

            // 4. Resize final ke maxDimension
            val ratio = minOf(
                maxDimension.toFloat() / bitmap.width,
                maxDimension.toFloat() / bitmap.height
            )
            if (ratio >= 1f) bitmap
            else Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt(),
                (bitmap.height * ratio).toInt(),
                true
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun bitmapToBase64(bitmap: Bitmap): String {
        val outputStream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 70, outputStream)

        // Validasi ukuran, kompres ulang jika > 1.5 MB
        if (outputStream.size() > 1_500_000) {
            outputStream.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 50, outputStream)
        }

        return Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val filename = "NanoStudio_${System.currentTimeMillis()}.jpg"

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android 10+ : pakai RELATIVE_PATH (tanpa izin)
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(
                            MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/NanoStudioAI"
                        )
                    }
                    val uri = contentResolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
                    )
                    uri?.let {
                        contentResolver.openOutputStream(it)?.use { out ->
                            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                        }
                    }
                } else {
                    // Android 8-9 : simpan manual
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "NanoStudioAI"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    val file = File(dir, filename)
                    FileOutputStream(file).use { out ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
                    }
                    // Daftarkan ke MediaStore agar muncul di galeri
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DATA, file.absolutePath)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    }
                    contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                }

                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Gambar disimpan ke Galeri/NanoStudioAI",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@MainActivity,
                        "Gagal simpan: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}
