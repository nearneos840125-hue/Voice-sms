package com.example.voicealert

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var testTts: TextToSpeech
    private var isTestTtsReady = false
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        testTts = TextToSpeech(this, this)
        val prefs = getSharedPreferences("AppConfig", Context.MODE_PRIVATE)

        tvStatus = findViewById(R.id.tv_status)
        val tvVolumeLabel = findViewById<TextView>(R.id.tv_volume_label)
        val seekBarVolume = findViewById<SeekBar>(R.id.seekbar_volume)
        val switchBank = findViewById<SwitchCompat>(R.id.switch_bank)
        val switchLine = findViewById<SwitchCompat>(R.id.switch_line)
        val switchSms = findViewById<SwitchCompat>(R.id.switch_sms)

        // Request POST_NOTIFICATIONS on Android 13+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
            }
        }

        // โหลดค่าเริ่มต้น
        val savedVolume = prefs.getInt("tts_volume", 85)
        seekBarVolume.progress = savedVolume
        tvVolumeLabel.text = "ระดับความดังเสียงพูด: $savedVolume%"

        switchBank.isChecked = prefs.getBoolean("read_bank", true)
        switchLine.isChecked = prefs.getBoolean("read_line", true)
        switchSms.isChecked = prefs.getBoolean("read_sms", true)

        // ปุ่มเปิดสิทธิ์ Notification Listener
        findViewById<Button>(R.id.btn_permission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        // ปุ่มตั้งค่า TTS เครื่อง (เผื่อผู้ใช้ยังไม่ได้โหลดเสียงภาษาไทย)
        findViewById<Button>(R.id.btn_tts_settings).setOnClickListener {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (e: Exception) {
                Toast.makeText(this, "กรุณาเข้าไปที่ การตั้งค่า > การจัดการทั่วไป > การอ่านออกเสียงข้อความ", Toast.LENGTH_LONG).show()
            }
        }

        // ปุ่มทดสอบเสียง
        findViewById<Button>(R.id.btn_test_voice).setOnClickListener {
            val vol = prefs.getInt("tts_volume", 85)
            speakTest("ทดสอบระบบ เงินเข้าแล้ว 500 บาท", vol)
        }

        // แถบปรับระดับเสียง
        seekBarVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvVolumeLabel.text = "ระดับความดังเสียงพูด: $progress%"
                prefs.edit().putInt("tts_volume", progress).apply()
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // สวิตช์เปิด-ปิดแต่ละหมวด
        switchBank.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("read_bank", isChecked).apply()
        }
        switchLine.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("read_line", isChecked).apply()
        }
        switchSms.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean("read_sms", isChecked).apply()
        }
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    private fun updatePermissionStatus() {
        if (isNotificationServiceEnabled()) {
            tvStatus.text = "สถานะ: พร้อมทำงาน (ได้รับสิทธิ์อ่านการแจ้งเตือนแล้ว)"
            tvStatus.setTextColor(0xFF1B5E20.toInt())
        } else {
            tvStatus.text = "สถานะ: ยังไม่ได้เปิดสิทธิ์ (กรุณากดปุ่มเปิดสิทธิ์ด้านล่าง)"
            tvStatus.setTextColor(0xFFB71C1C.toInt())
        }
    }

    private fun isNotificationServiceEnabled(): Boolean {
        val pkgName = packageName
        val flat = Settings.Secure.getString(contentResolver, "enabled_notification_listeners")
        if (!TextUtils.isEmpty(flat)) {
            val names = flat.split(":").toTypedArray()
            for (name in names) {
                val cn = ComponentName.unflattenFromString(name)
                if (cn != null && TextUtils.equals(pkgName, cn.packageName)) {
                    return true
                }
            }
        }
        return false
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = testTts.setLanguage(Locale("th", "TH"))
            isTestTtsReady = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun speakTest(text: String, volumePercent: Int) {
        if (!isTestTtsReady) {
            Toast.makeText(this, "เครื่องยังไม่มีข้อมูลเสียงภาษาไทย กรุณากดปุ่มตั้งค่าเสียงพูด", Toast.LENGTH_SHORT).show()
            return
        }
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val targetVolume = (maxVolume * (volumePercent / 100.0)).toInt()
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVolume, 0)

        val params = Bundle()
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        testTts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "TEST_ID")
    }

    override fun onDestroy() {
        if (::testTts.isInitialized) {
            testTts.stop()
            testTts.shutdown()
        }
        super.onDestroy()
    }
}
