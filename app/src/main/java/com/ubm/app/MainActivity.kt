
package com.ubm.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        audioManager =
            getSystemService(Context.AUDIO_SERVICE) as AudioManager

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        layout.addView(TextView(this).apply {
            text = "Universal Bluetooth Mic - Diagnostics"
            textSize = 22f
        })

        status = TextView(this).apply {
            text = "وصّل السماعة ثم اضغط فحص الأجهزة"
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }

        layout.addView(status)

        addButton(layout, "السماح بالصلاحيات") {
            requestPermissions(
                buildList {
                    add(Manifest.permission.RECORD_AUDIO)
                    if (Build.VERSION.SDK_INT >= 31) {
                        add(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                }.toTypedArray(),
                100
            )
        }

        addButton(layout, "فحص الأجهزة") {
            scanDevices()
        }

        addButton(layout, "بدء الاختبار التشخيصي") {
            startTest()
        }

        addButton(layout, "إيقاف الاختبار") {
            stopTest()
        }

        setContentView(ScrollView(this).apply {
            addView(layout)
        })
    }

    private fun addButton(
        layout: LinearLayout,
        label: String,
        action: () -> Unit
    ) {
        layout.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        })
    }

    private fun hasPermissions(): Boolean {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) return false

        if (Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED) return false

        return true
    }

    private fun scanDevices() {
        if (!hasPermissions()) {
            status.text = "اسمح بالصلاحيات أولاً"
            return
        }

        try {
            val result = StringBuilder("أجهزة الإدخال:\n\n")

            audioManager.getDevices(
                AudioManager.GET_DEVICES_INPUTS
            ).forEach {
                result.append(
                    "${it.productName} | النوع: ${it.type}\n"
                )
            }

            result.append("\nأجهزة الإخراج:\n\n")

            audioManager.getDevices(
                AudioManager.GET_DEVICES_OUTPUTS
            ).forEach {
                result.append(
                    "${it.productName} | النوع: ${it.type}\n"
                )
            }

            status.text = result.toString()

        } catch (e: Exception) {
            status.text = "خطأ: ${e.message}"
        }
    }

    private fun startTest() {
        if (!hasPermissions()) {
            status.text = "اسمح بالصلاحيات أولاً"
            return
        }

        if (isTesting) return

        stopTest()

        try {
            audioManager.mode =
                AudioManager.MODE_IN_COMMUNICATION

            if (Build.VERSION.SDK_INT >= 31) {
                val device =
                    audioManager.availableCommunicationDevices
                        .firstOrNull {
                            it.type ==
                                AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        }

                if (device != null) {
                    val selected =
                        audioManager.setCommunicationDevice(device)

                    if (!selected) {
                        status.text =
                            "تعذر اختيار جهاز اتصال البلوتوث"
                        stopTest()
                        return
                    }
                } else {
                    status.text =
                        "تحذير: لا يوجد جهاز SCO في أجهزة الاتصال. سنكمل الفحص."
                }
            } else {
                @Suppress("DEPRECATION")
                audioManager.startBluetoothSco()

                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
            }

            val input = audioManager.getDevices(
                AudioManager.GET_DEVICES_INPUTS
            ).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            }

            if (input == null) {
                status.text =
                    "لم يظهر مدخل Bluetooth SCO"
                stopTest()
                return
            }

            val rate = 16000

            val size = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            if (size <= 0) {
                status.text = "خطأ في حجم مخزن التسجيل: $size"
                stopTest()
                return
            }

            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                size * 2
            )

            if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                status.text = "فشل تهيئة AudioRecord"
                stopTest()
                return
            }

            val preferred = audioRecord.setPreferredDevice(input)

            audioRecord.startRecording()

            recorder = audioRecord
            isTesting = true

            val buffer = ShortArray(size)

            worker = Thread {
                while (isTesting) {
                    val count = audioRecord.read(
                        buffer, 0, buffer.size
                    )

                    if (!isTesting) break

                    if (count < 0) {
                        runOnUiThread {
                            status.text =
                                "خطأ قراءة الصوت: $count"
                        }
                        break
                    }

                    var peak = 0

                    for (i in 0 until count) {
                        val value = kotlin.math.abs(
                            buffer[i].toInt()
                        )
                        if (value > peak) peak = value
                    }

                    val routed = audioRecord.routedDevice

                    val inputName = routed?.let {
                        "${it.productName} | النوع ${it.type}"
                    } ?: "غير محدد"

                    val output = if (Build.VERSION.SDK_INT >= 31) {
                        audioManager.communicationDevice?.let {
                            "${it.productName} | النوع ${it.type}"
                        } ?: "غير محدد"
                    } else {
                        @Suppress("DEPRECATION")
                        if (audioManager.isBluetoothScoOn) {
                            "Bluetooth SCO مفعّل"
                        } else {
                            "Bluetooth SCO غير مفعّل"
                        }
                    }

                    val report =
                        "الاختبار التشخيصي\n\n" +
                        "مستوى الصوت: $peak\n\n" +
                        "مدخل التسجيل الفعلي:\n$inputName\n\n" +
                        "مخرج الاتصال:\n$output\n\n" +
                        "اختيار المدخل المفضل: $preferred\n" +
                        "حالة التسجيل: ${audioRecord.recordingState}\n" +
                        "حالة SCO: ${audioManager.isBluetoothScoOn}"

                    runOnUiThread {
                        if (isTesting) status.text = report
                    }
                }
            }

            worker?.start()

        } catch (e: Exception) {
            stopTest()
            status.text = "خطأ: ${e.javaClass.simpleName}\n${e.message}"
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
        stopTest()
        super.onDestroy()
    }
}
