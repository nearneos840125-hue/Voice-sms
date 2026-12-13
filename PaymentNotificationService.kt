package com.example.voicealert

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import java.util.Locale
import java.util.regex.Pattern

class PaymentNotificationService : NotificationListenerService(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private var isTtsReady = false

    companion object {
        const val CHANNEL_ID = "VoiceAlertServiceChannel"
        const val FOREGROUND_ID = 1001
        var instance: PaymentNotificationService? = null
    }

    // รายชื่อ Package Name ของแอปธนาคารชั้นนำและ E-Wallet ในไทย
    private val bankPackages = setOf(
        "com.kasikorn.retail.mbanking.wap", // K PLUS
        "com.scb.phone",                    // SCB EASY
        "ktbcs.netbank",                    // Krungthai NEXT
        "com.bbl.mobilebanking",            // Bangkok Bank
        "com.krungsri.kma",                 // KMA (กรุงศรี)
        "com.ttb.touch",                    // ttb touch
        "com.gsb.mymo",                     // MyMo ออมสิน
        "th.co.truemoney.wallet",           // TrueMoney Wallet
        "com.baac.baacmobile",              // BAAC Mobile (ธ.ก.ส.)
        "com.ghb.ghball",                   // GHB ALL GEN (ธอส.)
        "com.uob.mightymobile.th",          // UOB TMRW
        "com.cimb.octo.th",                 // CIMB THAI
        "com.lhbank.lhbmobile",             // LHB You
        "com.kiatnakin.kkp",                // KKP Mobile
        "com.tisco.mywealth"                // TISCO My Wealth
    )

    // รายชื่อ Package Name ของ LINE และแอป SMS
    private val chatAndSmsPackages = setOf(
        "jp.naver.line.android",             // LINE
        "com.linecorp.linelite",             // LINE Lite
        "com.google.android.apps.messaging", // Google Messages (SMS)
        "com.samsung.android.messaging",     // Samsung Messages (SMS)
        "com.android.mms"                    // Default Android SMS
    )

    override fun onCreate() {
        super.onCreate()
        instance = this
        tts = TextToSpeech(this, this)
        startForegroundNotification()
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ระบบแจ้งเตือนเงินเข้าด้วยเสียง",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ระบบอ่านแจ้งเตือนทำงานอยู่")
            .setContentText("พร้อมอ่านยอดเงินโอนเข้า และข้อความ LINE / SMS")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()

        startForeground(FOREGROUND_ID, notification)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts.setLanguage(Locale("th", "TH"))
            isTtsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName) return

        val extras = sbn.notification.extras
        val title = extras.getString(Notification.EXTRA_TITLE) ?: ""
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ""

        if (text.isEmpty()) return

        val prefs = getSharedPreferences("AppConfig", Context.MODE_PRIVATE)
        val bankAlertEnabled = prefs.getBoolean("read_bank", true)
        val readLineEnabled = prefs.getBoolean("read_line", true)
        val readSmsEnabled = prefs.getBoolean("read_sms", true)

        // 1. แอปธนาคารโดยตรง หรือ LINE BK
        if (bankPackages.contains(packageName) ||
            (packageName == "jp.naver.line.android" && (title.contains("LINE BK", ignoreCase = true) || text.contains("LINE BK", ignoreCase = true)))
        ) {
            if (bankAlertEnabled) {
                processBankNotification(text)
            }
            return
        }

        // 2. ข้อความจาก LINE
        if (packageName == "jp.naver.line.android" || packageName == "com.linecorp.linelite") {
            if (readLineEnabled) {
                // กรองแจ้งเตือนระบบที่ไม่ใช่ข้อความแชท
                if (text.contains("กำลังโทร") || text.contains("สายที่ไม่ได้รับ")) {
                    speakOut("สายเรียกเข้าจากไลน์ $title")
                } else {
                    speakOut("ไลน์จาก $title บอกว่า $text")
                }
            }
            return
        }

        // 3. ข้อความ SMS
        if (chatAndSmsPackages.contains(packageName)) {
            if (isBankSms(title, text)) {
                if (bankAlertEnabled) {
                    processBankNotification(text)
                }
            } else if (readSmsEnabled) {
                speakOut("ข้อความจาก $title บอกว่า $text")
            }
        }
    }

    private fun processBankNotification(message: String) {
        // กรองออกหากเป็นการโอนเงินออก / จ่ายบิล / ถอนเงิน
        val outgoingKeywords = listOf("โอนออก", "โอนเงินสำเร็จ", "ชำระเงิน", "จ่ายบิล", "ถอนเงิน", "หักบัญชี", "ใช้จ่าย")
        if (outgoingKeywords.any { message.contains(it) }) {
            return
        }

        val incomingKeywords = listOf("เงินเข้า", "รับโอน", "โอนเข้า", "ได้รับเงิน", "ยอดเงินเข้า", "รับเงิน")
        val isIncoming = incomingKeywords.any { message.contains(it) }

        if (isIncoming) {
            val amount = extractAmount(message)
            if (amount != null) {
                speakOut("เงินเข้าแล้ว $amount บาท")
            } else {
                speakOut("มีเงินโอนเข้าบัญชี")
            }
        }
    }

    private fun extractAmount(text: String): String? {
        val pattern = Pattern.compile("([0-9,]+\.[0-9]{2})")
        val matcher = pattern.matcher(text)
        if (matcher.find()) {
            val rawAmount = matcher.group(1)?.replace(",", "") ?: return null
            return if (rawAmount.endsWith(".00")) {
                rawAmount.substringBefore(".00")
            } else {
                rawAmount
            }
        }
        return null
    }

    private fun isBankSms(sender: String, text: String): Boolean {
        val bankSenders = listOf("KBANK", "SCB", "KTB", "BBL", "BAY", "TTB", "GSB", "BAAC", "GHB", "UOB", "CIMB", "KKP", "TISCO", "TRUEMONEY")
        return bankSenders.any { sender.uppercase().contains(it) }
    }

    fun speakOut(speechText: String) {
        if (!isTtsReady) return

        val prefs = getSharedPreferences("AppConfig", Context.MODE_PRIVATE)
        val volumePercent = prefs.getInt("tts_volume", 85)

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val targetVolume = (maxVolume * (volumePercent / 100.0)).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)

        val params = Bundle()
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        tts.speak(speechText, TextToSpeech.QUEUE_ADD, params, "TTS_ID_${System.currentTimeMillis()}")
    }

    override fun onDestroy() {
        instance = null
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }
}
