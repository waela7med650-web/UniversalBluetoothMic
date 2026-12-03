
package com.ubm.app

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var audioManager: AudioManager
    private lateinit var status: TextView

    private var recorder: AudioRecord? = null
    private var isTesting = false
    private var worker: Thread? = null

    private val handler = Handler(Looper.getMainLooper())
    private val permissionRequest = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager =
            getSystemService(Context.AUDIO_SERVICE) as AudioManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val title = TextView(this).apply {
            text = "Universal Bluetooth Mic"
            textSize = 24f
        }

        status = TextView(this).apply {
            text = "وصّل سماعة البلوتوث ثم ابدأ الفحص"
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }

        fun addButton(label: String, action: () -> Unit) {
            layout.addView(Button(this).apply {
                text = label
                setOnClickListener { action() }
            })
        }

        layout.addView(title)
        layout.addView(status)

        addButton("السماح بالصلاحيات") {
            requestNeededPermissions()
        }

        addButton("فحص أجهزة إدخال الصوت") {
            scanInputs()
        }

        addButton("اختبار ميكروفون البلوتوث") {
            startBluetoothTest()
        }

        addButton("إيقاف الاختبار") {
            stopTest()
        }

        setContentView(ScrollView(this).apply {
            addView(layout)
        })
    }

    private fun requestNeededPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO
        )

        if (Build.VERSION.SDK_INT >= 31) {
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        val missing = permissions.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), permissionRequest)
        } else {
            status.text = "الصلاحيات متاحة"
        }
    }

    private fun hasPermissions(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return false

        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED) return false

        return true
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode, permissions, grantResults
        )

        if (requestCode == permissionRequest) {
            status.text = if (hasPermissions()) {
                "تم منح الصلاحيات"
            } else {
                "يجب السماح بالميكروفون والبلوتوث"
            }
        }
    }

    private fun scanInputs() {
        if (!hasPermissions()) {
            status.text = "اضغط السماح بالصلاحيات أولاً"
            return
        }

        try {
            val devices = audioManager.getDevices(
                AudioManager.GET_DEVICES_INPUTS
            )

            val result = StringBuilder("أجهزة إدخال الصوت:\n\n")

            devices.forEach {
                result.append("الاسم: ${it.productName}\n")
                result.append("النوع: ${it.type}\n\n")
            }

            status.text = result.toString()
        } catch (e: Exception) {
            status.text = "خطأ: ${e.message}"
        }
    }

    private fun startBluetoothTest() {
        if (!hasPermissions()) {
            status.text = "اسمح بالصلاحيات أولاً"
            requestNeededPermissions()
            return
        }

        if (isTesting) return

        try {
            stopTest()

            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

            if (Build.VERSION.SDK_INT >= 31) {
                val communicationDevice =
                    audioManager.availableCommunicationDevices
                        .firstOrNull {
                            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        }

                if (communicationDevice == null) {
                    audioManager.mode = AudioManager.MODE_NORMAL
                    status.text =
                        "لم يظهر جهاز Bluetooth SCO ضمن أجهزة الاتصال"
                    return
                }

                val selected =
                    audioManager.setCommunicationDevice(communicationDevice)

                if (!selected) {
                    audioManager.mode = AudioManager.MODE_NORMAL
                    status.text = "تعذر تفعيل مسار البلوتوث"
                    return
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()

                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
            }

            status.text = "جارٍ تفعيل مسار ميكروفون البلوتوث..."

            handler.postDelayed({
                createRecorder()
            }, 1500)

        } catch (e: Exception) {
            stopTest()
            status.text = "خطأ في تفعيل البلوتوث: ${e.message}"
        }
    }

    private fun createRecorder() {
        if (!hasPermissions()) {
            stopTest()
            status.text = "الصلاحيات غير متاحة"
            return
        }

        try {
            val bluetoothMic = audioManager.getDevices(
                AudioManager.GET_DEVICES_INPUTS
            ).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }

            if (bluetoothMic == null) {
                stopTest()
                status.text = "لم يتم العثور على مدخل ميكروفون SCO"
                return
            }

            val sampleRate = 16000

            val bufferSize = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            if (bufferSize <= 0) {
                stopTest()
                status.text = "تعذر تحديد حجم مخزن الصوت"
                return
            }

            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize * 2
            )

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                stopTest()
                status.text = "تعذر إنشاء مسجل الصوت"
                return
            }

            if (!audioRecord.setPreferredDevice(bluetoothMic)) {
                audioRecord.release()
                stopTest()
                status.text = "تعذر اختيار ميكروفون السماعة"
                return
            }

            audioRecord.startRecording()

            if (audioRecord.recordingState !=
                AudioRecord.RECORDSTATE_RECORDING) {
                audioRecord.release()
                stopTest()
                status.text = "لم يبدأ التسجيل"
                return
            }

            recorder = audioRecord
            isTesting = true

            status.text =
                "بدأ الاختبار\nتحدث بالقرب من ميكروفون السماعة"

            worker = Thread {
                val buffer = ShortArray(bufferSize)

                while (isTesting) {
                    val count = audioRecord.read(
                        buffer, 0, buffer.size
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
                                    "مستوى الصوت: $peak\n" +
                                    "تحدث الآن بالقرب من السماعة"
                            }
                        }
                    }
                }
            }.apply {
                start()
            }

        } catch (e: Exception) {
            stopTest()
            status.text = "خطأ أثناء التسجيل: ${e.message}"
        }
    }

    private fun stopTest() {
        isTesting = false

        try {
            recorder?.stop()
        } catch (_: Exception) {
        }

        try {
            recorder?.release()
        } catch (_: Exception) {
        }

        recorder = null
        worker = null

        try {
            if (Build.VERSION.SDK_INT >= 31) {
                audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.stopBluetoothSco()

                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
            }

            audioManager.mode = AudioManager.MODE_NORMAL
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopTest()
        super.onDestroy()
    }
}
