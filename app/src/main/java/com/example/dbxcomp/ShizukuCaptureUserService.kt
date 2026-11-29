package com.example.dbxcomp

import android.media.AudioFormat
import android.media.AudioRecord
import android.os.RemoteException
import android.util.Log
import kotlin.math.max

/**
 * Proses helper Shizuku. Berjalan sebagai UID shell (2000), bukan UID aplikasi.
 * Ini eksperimen akses REMOTE_SUBMIX; keberhasilan tetap ditentukan izin firmware.
 */
class ShizukuCaptureUserService : IShizukuCapture.Stub() {
    @Volatile private var recorder: AudioRecord? = null
    @Volatile private var status = "Belum dimulai"

    @Synchronized
    override fun startCapture(sampleRate: Int): Int {
        stopCapture()
        return try {
            val min = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (min <= 0) {
                status = "getMinBufferSize gagal: $min"
                return min
            }
            val r = AudioRecord(
                8, // AudioSource.REMOTE_SUBMIX (hidden)
                sampleRate,
                AudioFormat.CHANNEL_IN_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
                max(min, sampleRate / 10 * 4)
            )
            if (r.state != AudioRecord.STATE_INITIALIZED) {
                r.release()
                status = "REMOTE_SUBMIX tidak diizinkan / tidak tersedia (state bukan INITIALIZED)"
                return -2
            }
            r.startRecording()
            if (r.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                r.release()
                status = "startRecording tidak masuk status RECORDING"
                return -3
            }
            recorder = r
            status = "REMOTE_SUBMIX aktif; UID Shizuku=${android.os.Process.myUid()}"
            0
        } catch (t: Throwable) {
            status = "Gagal membuka REMOTE_SUBMIX: ${t.javaClass.simpleName}: ${t.message}"
            Log.e("DbxCompShizuku", status, t)
            -1
        }
    }

    override fun readPcm(maxBytes: Int): ByteArray {
        val r = recorder ?: throw RemoteException("Perekam belum aktif: $status")
        val out = ByteArray(maxBytes.coerceIn(4, 8192))
        val n = try {
            r.read(out, 0, out.size, AudioRecord.READ_BLOCKING)
        } catch (t: Throwable) {
            status = "Gagal membaca PCM: ${t.message}"
            throw RemoteException(status)
        }
        if (n < 0) {
            status = "AudioRecord.read mengembalikan $n"
            throw RemoteException(status)
        }
        return if (n == out.size) out else out.copyOf(n)
    }

    override fun getStatus(): String = status

    @Synchronized
    override fun stopCapture() {
        val r = recorder
        recorder = null
        try { r?.stop() } catch (_: Throwable) { }
        try { r?.release() } catch (_: Throwable) { }
        status = "Dihentikan"
    }

    @Suppress("unused")
    fun destroy() {
        stopCapture()
        android.os.Process.killProcess(android.os.Process.myPid())
    }
}
