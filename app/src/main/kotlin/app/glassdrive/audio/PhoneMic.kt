package app.glassdrive.audio

import android.media.AudioDeviceInfo
import android.media.MediaRecorder
import android.os.IBinder
import app.glassdrive.util.L
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/**
 * Voice search (assistant) takes the phone's own microphone while GlassDrive runs, not the car's
 * Bluetooth one (Paul 17.12.: "der soll für GlassDrive das Handy-Mikro nehmen"). Set through the
 * audio service with Shizuku's shell rights (MODIFY_AUDIO_ROUTING); cleared again at the end.
 * Calls are not touched: they stay on the car (Bluetooth).
 */
object PhoneMic {
    private const val PRESET = MediaRecorder.AudioSource.VOICE_RECOGNITION

    private fun audio(): Any {
        HiddenApiBypass.addHiddenApiExemptions("")
        val stub = Class.forName("android.media.IAudioService\$Stub")
        return stub.getMethod("asInterface", IBinder::class.java)
            .invoke(null, ShizukuBinderWrapper(SystemServiceHelper.getSystemService("audio")))!!
    }

    fun on() = runCatching {
        // AudioDeviceAttributes is a system API: built by reflection (role 1 = input)
        val mic = Class.forName("android.media.AudioDeviceAttributes").getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java)
            .newInstance(1, AudioDeviceInfo.TYPE_BUILTIN_MIC, "")
        val a = audio()
        a.javaClass.getMethod("setPreferredDevicesForCapturePreset", Int::class.javaPrimitiveType, List::class.java)
            .invoke(a, PRESET, listOf(mic))
        L.i("audio", "voice search: phone microphone")
    }.onFailure { L.w("audio", "phone mic: ${it.javaClass.simpleName} ${it.cause?.javaClass?.simpleName ?: ""}") }

    fun off() = runCatching {
        val a = audio()
        a.javaClass.getMethod("clearPreferredDevicesForCapturePreset", Int::class.javaPrimitiveType).invoke(a, PRESET)
    }
}
