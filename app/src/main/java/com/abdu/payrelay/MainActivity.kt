
package com.abdu.payrelay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private val client = OkHttpClient()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("payrelay_prefs", Context.MODE_PRIVATE)
        val deviceId = prefs.getString("device_id", null) ?: (
            Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID)
                ?: UUID.randomUUID().toString()
        ).also { prefs.edit().putString("device_id", it).apply() }

        val token = prefs.getString("device_token", null) ?: UUID.randomUUID().toString()
            .also { prefs.edit().putString("device_token", it).apply() }

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }

        val title = TextView(this).apply {
            text = "PayRelay"
            textSize = 24f
        }

        val serverInput = EditText(this).apply {
            hint = "Server URL"
            setText(prefs.getString("server_url", "http://196.190.127.190:8001"))
        }

        val chatIdInput = EditText(this).apply {
            hint = "Telegram Chat ID"
            setText(prefs.getString("chat_id", ""))
        }

        val statusText = TextView(this).apply {
            text = "Device ID: $deviceId\nStatus: Ready"
            setPadding(0, 24, 0, 24)
        }

        val activateBtn = Button(this).apply {
            text = "Save & Activate 30-Day Trial"
        }

        val permBtn = Button(this).apply {
            text = "Grant SMS Permission"
        }

        layout.addView(title)
        layout.addView(serverInput)
        layout.addView(chatIdInput)
        layout.addView(activateBtn)
        layout.addView(permBtn)
        layout.addView(statusText)
        setContentView(layout)

        permBtn.setOnClickListener {
            requestSmsPermissions()
        }

        activateBtn.setOnClickListener {
            val baseUrl = serverInput.text.toString().trim().trimEnd('/')
            val chatId = chatIdInput.text.toString().trim()
            if (baseUrl.isEmpty() || chatId.isEmpty()) {
                statusText.text = "Please enter both Server URL and Telegram Chat ID."
                return@setOnClickListener
            }

            prefs.edit()
                .putString("server_url", baseUrl)
                .putString("chat_id", chatId)
                .apply()

            statusText.text = "Connecting to server..."

            val json = JSONObject().apply {
                put("device_id", deviceId)
                put("token", token)
                put("telegram_chat_id", chatId)
            }

            val req = Request.Builder()
                .url("$baseUrl/api/register")
                .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    runOnUiThread {
                        statusText.text = "Connection error: ${e.message}"
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = response.body?.string() ?: ""
                    response.close()
                    runOnUiThread {
                        statusText.text = "Server response:\n$body"
                    }
                }
            })
        }

        requestSmsPermissions()
    }

    private fun requestSmsPermissions() {
        val needed = arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        }
    }
}
