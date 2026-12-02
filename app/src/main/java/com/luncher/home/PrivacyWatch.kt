package com.luncher.home

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper

/**
 * Real "in use" signals for the island's privacy dots, from public Android APIs (no special
 * permission): the microphone from AudioManager's recording callback, the camera from
 * CameraManager's availability callback (a camera another app has open reports "unavailable").
 * Android has no public signal for screen recording or location use, so those aren't shown.
 */
class PrivacyWatch(ctx: Context, private val onChange: (mic: Boolean, cam: Boolean) -> Unit) {
    private val am = ctx.getSystemService(AudioManager::class.java)
    private val cm = ctx.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val camsInUse = HashSet<String>()
    private var mic = false
    private var started = false

    private val recCb = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            mic = !configs.isNullOrEmpty(); post()
        }
    }
    private val camCb = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) { camsInUse += cameraId; post() }
        override fun onCameraAvailable(cameraId: String) { camsInUse -= cameraId; post() }
    }

    private fun post() = main.post { onChange(mic, camsInUse.isNotEmpty()) }

    fun start() {
        if (started) return
        started = true
        runCatching {
            am?.registerAudioRecordingCallback(recCb, main)
            mic = am?.activeRecordingConfigurations?.isNotEmpty() == true
        }
        runCatching { cm?.registerAvailabilityCallback(camCb, main) }
        post()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { am?.unregisterAudioRecordingCallback(recCb) }
        runCatching { cm?.unregisterAvailabilityCallback(camCb) }
        camsInUse.clear(); mic = false
        main.post { onChange(false, false) }
    }
}
