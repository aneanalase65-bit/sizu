package com.example.dbxcomp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Sumber C eksperimental: memakai proses Shizuku (UID shell/2000), bukan su/root. */
class RootCaptureService : Service() {
    companion object {
        private const val CHANNEL_ID = "dbxcomp_shizuku"
        private const val NOTIF_ID = 3
        private const val USER_SERVICE_VERSION = 1
    }

    private val main = Handler(Looper.getMainLooper())
    private val signalExec = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    @Volatile private var remote: IShizukuCapture? = null
    private var bound = false
    private var playbackCb: AudioManager.AudioPlaybackCallback? = null
    private var reader: Thread? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = IShizukuCapture.Stub.asInterface(service)
            val r = remote
            if (r == null) {
                fail("Shizuku tersambung tetapi antarmuka helper tidak tersedia")
                return
            }
            Thread {
                try {
                    val rate = requestedRate
                    val result = r.startCapture(rate)
                    if (result != 0) {
                        fail("Sumber C Shizuku gagal: ${r.status}")
                        return@Thread
                    }
                    Log.i("DbxComp", r.status)
                    running.set(true)
                    startEars()
                    readLoop(r, rate)
                } catch (t: Throwable) {
                    fail("Sumber C Shizuku gagal: ${t.message}")
                }
            }.also { it.name = "DbxShizukuAudio"; it.start(); reader = it }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            if (running.get()) fail("Koneksi layanan Shizuku terputus")
        }
    }

    private var requestedRate = 48000

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        startForegroundCompat()
        requestedRate = intent.getIntExtra(CaptureService.EXTRA_RATE, 48000)
        if (!Shizuku.pingBinder()) {
            fail("Shizuku belum berjalan. Jalankan Shizuku melalui Wireless debugging, lalu coba lagi.")
            return START_NOT_STICKY
        }
        if (Shizuku.isPreV11() || Shizuku.checkSelfPermission() != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            fail("Izin DbxComp belum diberikan di aplikasi Shizuku. Berikan izin, lalu coba lagi.")
            return START_NOT_STICKY
        }
        try {
            val args = Shizuku.UserServiceArgs(
                ComponentName(this, ShizukuCaptureUserService::class.java)
            ).daemon(false).processNameSuffix("dbx_capture").version(USER_SERVICE_VERSION)
            Shizuku.bindUserService(args, connection)
            bound = true
        } catch (t: Throwable) {
            fail("Tidak dapat memulai UserService Shizuku: ${t.message}")
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Suara internal (Shizuku)", NotificationManager.IMPORTANCE_LOW)
        )
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = b.setContentTitle("DbxComp")
            .setContentText("Menguji sumber C melalui Shizuku")
            .setSmallIcon(R.drawable.ic_stat_dbxcomp).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)
    }

    private fun startEars() {
        if (Build.VERSION.SDK_INT < 26 || playbackCb != null) return
        val am = getSystemService(AudioManager::class.java) ?: return
        val cb = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) { signal('E') }
        }
        try { am.registerAudioPlaybackCallback(cb, main); playbackCb = cb }
        catch (t: Throwable) { Log.w("DbxComp", "AudioPlaybackCallback tidak tersedia", t) }
    }

    private fun signal(c: Char) {
        signalExec.execute {
            try { remote?.getStatus() } catch (_: Throwable) { }
            // Callback hanya dipakai sebagai pemicu diagnostik pada tahap awal.
        }
    }

    private fun readLoop(r: IShizukuCapture, rate: Int) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        while (running.get()) {
            val bytes = r.readPcm(rate / 100 * 4)
            if (bytes.isEmpty()) continue
            val usable = bytes.size - (bytes.size % 2)
            val floats = FloatArray(usable / 2)
            var j = 0
            var i = 0
            while (i < usable) {
                val sample = (bytes[i + 1].toInt() shl 8) or (bytes[i].toInt() and 0xff)
                floats[j++] = sample.toShort().toInt() / 32768f
                i += 2
            }
            if (floats.isNotEmpty()) AudioEngine.nativePushCapture(2, floats, floats.size)
        }
    }

    private fun fail(message: String) {
        Log.e("DbxComp", message)
        main.post {
            CaptureService.listener?.invoke(message)
            stopSelf()
        }
    }

    override fun onDestroy() {
        running.set(false)
        try { playbackCb?.let { getSystemService(AudioManager::class.java)?.unregisterAudioPlaybackCallback(it) } } catch (_: Throwable) { }
        playbackCb = null
        try { remote?.stopCapture() } catch (_: Throwable) { }
        remote = null
        if (bound) {
            try {
                val args = Shizuku.UserServiceArgs(ComponentName(this, ShizukuCaptureUserService::class.java))
                    .daemon(false).processNameSuffix("dbx_capture").version(USER_SERVICE_VERSION)
                Shizuku.unbindUserService(args, connection, true)
            } catch (_: Throwable) { }
            bound = false
        }
        signalExec.shutdownNow()
        try { reader?.join(300) } catch (_: InterruptedException) { }
        super.onDestroy()
    }
}
