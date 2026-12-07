package com.elias.makhazen.crash

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.example.MainActivity
import com.example.R

/**
 * Isolated crash activity running in `:crash` process without Compose or Room.
 */
class CrashActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crash)

        val meta = intent.getStringExtra(EXTRA_META).orEmpty()
        val trace = intent.getStringExtra(EXTRA_TRACE).orEmpty()

        findViewById<TextView>(R.id.tvCrashMeta).text = meta
        findViewById<TextView>(R.id.tvCrashTrace).text = trace

        findViewById<Button>(R.id.btnSaveReport).setOnClickListener {
            saveReportToDownloads("$meta\n\n$trace")
        }

        findViewById<Button>(R.id.btnRestartApp).setOnClickListener {
            val restart = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
            startActivity(restart)
            finish()
        }
    }

    private fun saveReportToDownloads(content: String) {
        runCatching {
            val fileName = "makhazen_crash_${System.currentTimeMillis()}.txt"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("تعذر إنشاء الملف")
            contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            Toast.makeText(this, "تم حفظ التقرير في التنزيلات", Toast.LENGTH_LONG).show()
        }.onFailure {
            Toast.makeText(this, "تعذر حفظ التقرير: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        const val EXTRA_TRACE = "extra_trace"
        const val EXTRA_META = "extra_meta"
    }
}
