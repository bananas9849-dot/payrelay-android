package com.abdu.payrelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

class SmsRelayReceiver : BroadcastReceiver() {

    private val client = OkHttpClient()

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val sender = messages.firstOrNull()?.originatingAddress ?: ""
        val body = messages.joinToString("") { it.messageBody ?: "" }

        val parsed = parseEthiopianBankSms(sender, body) ?: return

        val prefs = context.getSharedPreferences("payrelay_prefs", Context.MODE_PRIVATE)
        val baseUrl = prefs.getString("server_url", "")?.trimEnd('/') ?: return
        val deviceToken = prefs.getString("device_token", "") ?: return
        val deviceId = prefs.getString("device_id", "unknown") ?: "unknown"
        if (baseUrl.isEmpty() || deviceToken.isEmpty()) return

        val json = JSONObject().apply {
            put("bank", parsed.bank)
            put("tx_id", parsed.txId)
            put("amount", parsed.amount)
            put("raw_text", body)
            put("device_id", deviceId)
        }

        val request = Request.Builder()
            .url("$baseUrl/api/relay")
            .addHeader("Authorization", "Bearer $deviceToken")
            .post(json.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {}
            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
    }

    data class ParsedTx(val bank: String, val txId: String, val amount: Double)

    private fun parseEthiopianBankSms(sender: String, body: String): ParsedTx? {
        val upperSender = sender.uppercase()
        val upperBody = body.uppercase()

        if ("RECEIVED" !in upperBody && "CREDITED" !in upperBody) return null

        val bank = when {
            "CBE" in upperSender || "COMMERCIAL BANK" in upperBody || "MBRECIEPT.CBE.COM.ET" in upperBody -> "CBE"
            "TELEBIRR" in upperSender || "127" in upperSender || "TELEBIRR" in upperBody -> "TELEBIRR"
            else -> return null
        }

        val txId = if (bank == "CBE") {
            val ftMatch = Regex("""\b(FT[A-Z0-9]{8,})\b""").find(upperBody)?.groupValues?.get(1)
            val linkMatch = Regex("""mbreci?ept\.cbe\.com\.et/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
                .find(body)?.groupValues?.get(1)
            ftMatch ?: linkMatch ?: return null
        } else {
            Regex("""\b(DL[A-Z0-9]{8,})\b""").find(upperBody)?.groupValues?.get(1) ?: return null
        }

        val amountRegex = Regex("""(?:ETB|BIRR)\s*([\d,]+(?:\.\d{1,2})?)""", RegexOption.IGNORE_CASE)
        val amountStr = amountRegex.find(body)?.groupValues?.get(1)?.replace(",", "") ?: "0"
        val amount = amountStr.toDoubleOrNull() ?: 0.0

        return ParsedTx(bank, txId, amount)
    }
}
