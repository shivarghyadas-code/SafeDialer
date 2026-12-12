package com.safedialer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the call to  Internal storage > Recordings > Safe Dialer  (Android 12+)
 * or  Music > Safe Dialer  (Android 10/11).
 *
 * Android limits call recording for apps that are not built into the phone.
 * We try the best audio source first and fall back step by step.
 */
class RecordingService : Service() {

    companion object {
        private const val CH = "recording"
        private const val ID = 2002
        private var instance: RecordingService? = null

        val isRecording: Boolean get() = instance?.recorder != null
        var lastMessage: String = ""
            private set

        fun start(ctx: Context, label: String) {
            ctx.startForegroundService(
                Intent(ctx, RecordingService::class.java).putExtra("label", label)
            )
        }

        fun stopRecording() { instance?.finish() }

        fun folderName(): String =
            if (Build.VERSION.SDK_INT >= 31) "Recordings/Safe Dialer" else "Music/Safe Dialer"
    }

    private var recorder: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        finish()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (recorder == null) begin(intent?.getStringExtra("label") ?: "call")
        if (recorder == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        CallManager.changed()
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "Call recording", NotificationManager.IMPORTANCE_LOW)
        )
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_call)
            .setContentTitle("Recording call…")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(ID, n)
        }
    }

    private fun begin(label: String) {
        val safe = label.filter { it.isLetterOrDigit() || it == '+' }.ifEmpty { "call" }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "Call_${safe}_$stamp.m4a")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, folderName())
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val u = try { contentResolver.insert(collection, values) } catch (e: Exception) { null }
        if (u == null) { lastMessage = "Could not create the recording file."; return }
        val fd = try { contentResolver.openFileDescriptor(u, "rw") } catch (e: Exception) { null }
        if (fd == null) { contentResolver.delete(u, null, null); lastMessage = "Could not open the recording file."; return }

        // Best → most compatible. VOICE_CALL records both sides but is usually reserved
        // for built-in apps; MIC works everywhere (put the call on speaker for both voices).
        val sources = listOf(
            MediaRecorder.AudioSource.VOICE_CALL to "both sides",
            MediaRecorder.AudioSource.VOICE_COMMUNICATION to "microphone",
            MediaRecorder.AudioSource.MIC to "microphone"
        )
        for ((src, what) in sources) {
            val r = tryStart(src, fd)
            if (r != null) {
                recorder = r; pfd = fd; uri = u
                lastMessage = if (src == MediaRecorder.AudioSource.VOICE_CALL)
                    "Recording ($what)."
                else
                    "Recording through the microphone. Turn on Speaker so the other person is recorded too."
                return
            }
        }
        fd.close()
        contentResolver.delete(u, null, null)
        lastMessage = "This phone does not allow recording calls from this app."
    }

    private fun tryStart(source: Int, fd: ParcelFileDescriptor): MediaRecorder? {
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this)
        else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(source)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(fd.fileDescriptor)
            r.prepare()
            r.start()
            r
        } catch (e: Exception) {
            try { r.reset(); r.release() } catch (_: Exception) {}
            null
        }
    }

    private fun finish() {
        val r = recorder ?: return
        recorder = null
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        try { r.release() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        uri?.let { u ->
            if (ok) {
                val v = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
                contentResolver.update(u, v, null, null)
                lastMessage = "Saved to ${folderName()}"
            } else {
                contentResolver.delete(u, null, null)
                lastMessage = "Recording was too short and was not saved."
            }
        }
        uri = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        CallManager.changed()
    }
}
