
package com.ubm.app

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.ViewGroup

class MainActivity : Activity() {

    private lateinit var audioManager: AudioManager
    private lateinit var status: TextView
    private var recorder: AudioRecord? = null
    private var isTesting = false

    private val permissionRequest = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val title = TextView(this).apply {
            text = "Universal Bluetooth Mic"
            textSize = 24f
        }

        status = TextView(this).apply {
            text = "اضغط فحص الأجهزة للبدء"
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }

        val permissionButton = Button(this).apply {
            text = "السماح بالميكروفون"
            setOnClickListener {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    permissionRequest
                )
            }
        }

        val scanButton = Button(this).apply {
            text = "فحص أجهزة إدخال الصوت"
            setOnClickListener {
                scanInputs()
            }
        }

        val testButton = Button(this).apply {
            text = "اختبار ميكروفون البلوتوث"
            setOnClickListener {
                startBluetoothTest()
            }
        }

        val stopButton = Button(this).apply {
            text = "إيقاف الاختبار"
            setOnClickListener {
                stopTest()
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(permissionButton)
        layout.addView(scanButton)
        layout.addView(testButton)
        layout.addView(stopButton)

        val scroll = ScrollView(this)
        scroll.addView(layout)
        setContentView(scroll)
    }

    private fun hasPermission(): Boolean {
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun scanInputs() {
        if (!hasPermission()) {
            status.text = "اسمح باستخدام الميكروفون أولاً"
            return
        }

        val devices = audioManager.getDevices(
            AudioManager.GET_DEVICES_INPUTS
        )

        val result = StringBuilder("أجهزة إدخال الصوت:\n\n")

        if (devices.isEmpty()) {
            result.append("لم يتم العثور على أجهزة إدخال")
        }

        devices.forEach { device ->
            result.append("الاسم: ${device.productName}\n")
            result.append("النوع: ${device.type}\n\n")
        }

        status.text = result.toString()
    }

    private fun startBluetoothTest() {
        if (!hasPermission()) {
            status.text = "اسمح باستخدام الميكروفون أولاً"
            return
        }

        if (isTesting) return

        try {
            val devices = audioManager.getDevices(
                AudioManager.GET_DEVICES_INPUTS
            )

            val bluetoothMic = devices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }

            if (bluetoothMic == null) {
                status.text = "لم يتم العثور على ميكروفون Bluetooth SCO"
                return
            }

            val sampleRate = 16000
            val bufferSize = AudioRecord.getMinBufferSize(
                sampleRate,
                android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT
            )

            if (bufferSize <= 0) {
                status.text = "تعذر تحديد حجم مخزن الصوت"
                return
            }

            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                bufferSize * 2
            )

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                status.text = "تعذر تشغيل مسجل الصوت"
                return
            }

            val preferred = audioRecord.setPreferredDevice(bluetoothMic)

            if (!preferred) {
                audioRecord.release()
                status.text = "تعذر اختيار ميكروفون البلوتوث"
                return
            }

            audioRecord.startRecording()

            recorder = audioRecord
            isTesting = true

            status.text =
                "بدأ اختبار ميكروفون البلوتوث\n" +
                "تحدث الآن، ثم اضغط إيقاف الاختبار.\n" +
                "اختيار الجهاز المفضل لا يضمن أن النظام استخدمه فعلياً."

            Thread {
                val buffer = ShortArray(bufferSize)
                while (isTesting) {
                    val count = audioRecord.read(
                        buffer,
                        0,
                        buffer.size
                    )

                    if (count > 0) {
                        var peak = 0
                        for (i in 0 until count) {
                            val value = kotlin.math.abs(
                                buffer[i].toInt()
                            )
                            if (value > peak) peak = value
                        }

                        runOnUiThread {
                            if (isTesting) {
                                status.text =
                                    "اختبار ميكروفون البلوتوث\n" +
                                    "مستوى الصوت: $peak"
                            }
                        }
                    }
                }
            }.start()

        } catch (e: SecurityException) {
            status.text = "لا توجد صلاحية كافية للبلوتوث أو الميكروفون"
        } catch (e: Exception) {
            status.text = "حدث خطأ: ${e.message}"
        }
    }

    private fun stopTest() {
        isTesting = false

        try {
            recorder?.stop()
            recorder?.release()
        } catch (_: Exception) {
        }

        recorder = null
        status.text = "تم إيقاف الاختبار"
    }

    override fun onDestroy() {
        stopTest()
        super.onDestroy()
    }
}
