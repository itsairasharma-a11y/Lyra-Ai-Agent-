package com.lyra.ai.core.touchguard

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.MainActivity
import com.example.R
import com.lyra.ai.LyraApplication
import com.lyra.ai.core.data.db.TouchGuardLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.sqrt

data class TouchGuardStatus(
    val armed: Boolean = false,
    val graceRemainingSec: Int = 0,
    val alarmActive: Boolean = false,
    val lastTrigger: String? = null
)

/**
 * Foreground camera service implementing Touch Guard:
 * - Triggers: ACTION_SCREEN_ON, accelerometer motion, ACTION_POWER_DISCONNECTED
 * - 10-second grace period cancelled by ACTION_USER_PRESENT (owner unlock) or disarm
 * - Captures front-camera photo to app-private filesDir/touch_guard/ only (never uploaded)
 * - Speaks warning + plays alarm-stream siren until unlocked or disarmed
 */
class TouchGuardService : Service(), SensorEventListener, LifecycleOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var graceJob: Job? = null
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var lastAccelMag = SensorManager.GRAVITY_EARTH
    private var lastMotionTriggerMs = 0L

    private var mediaPlayer: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeTriggerType: String? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> startGracePeriod("SCREEN_ON")
                Intent.ACTION_POWER_DISCONNECTED -> startGracePeriod("CHARGER_UNPLUGGED")
                Intent.ACTION_USER_PRESENT -> cancelGraceOrAlarm("CANCELLED_UNLOCK")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        createNotificationChannel()
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
                ttsReady = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ARM -> armGuard()
            ACTION_DISARM -> {
                disarmGuard()
                stopSelf()
            }
            ACTION_TEST_TRIGGER -> startGracePeriod("SCREEN_ON")
        }
        return START_NOT_STICKY
    }

    private fun armGuard() {
        val hasCamera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val notification = buildNotification(
            if (hasCamera) "Touch Guard armed — phone pe nazar hai"
            else "Touch Guard armed (camera permission missing — sensor/alarm mode)"
        )
        val startedOk = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && hasCamera) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.isSuccess
        if (!startedOk) {
            stopSelf()
            return
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
        }
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        accelSensor?.let {
            sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        serviceScope.launch {
            (application as LyraApplication).container.prefsRepo.setTouchGuardArmed(true)
        }
        _status.value = TouchGuardStatus(armed = true)
    }

    private fun disarmGuard() {
        cancelGraceOrAlarm(logCancel = false)
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { sensorManager?.unregisterListener(this) }
        serviceScope.launch {
            (application as LyraApplication).container.prefsRepo.setTouchGuardArmed(false)
        }
        _status.value = TouchGuardStatus(armed = false)
    }

    private fun startGracePeriod(triggerType: String) {
        if (!_status.value.armed) return
        if (graceJob?.isActive == true || _status.value.alarmActive) return
        activeTriggerType = triggerType
        _status.update { it.copy(graceRemainingSec = GRACE_SECONDS, lastTrigger = triggerType) }
        updateNotification("Trigger: $triggerType — unlock karo (${GRACE_SECONDS}s)")

        graceJob = serviceScope.launch {
            for (sec in GRACE_SECONDS downTo 1) {
                _status.update { it.copy(graceRemainingSec = sec) }
                updateNotification("Touch Guard: ${sec}s me unlock karo warna alert bajega")
                delay(1000L)
            }
            _status.update { it.copy(graceRemainingSec = 0, alarmActive = true) }
            triggerIntruderAlert(triggerType)
        }
    }

    private fun cancelGraceOrAlarm(outcome: String = "CANCELLED_UNLOCK", logCancel: Boolean = true) {
        val hadGrace = graceJob?.isActive == true
        val hadAlarm = _status.value.alarmActive
        graceJob?.cancel()
        graceJob = null
        stopSirenAndTts()
        _status.update { it.copy(graceRemainingSec = 0, alarmActive = false) }
        if (logCancel && (hadGrace || hadAlarm) && activeTriggerType != null) {
            val trig = activeTriggerType ?: "UNKNOWN"
            activeTriggerType = null
            logEvent(trig, outcome, null)
        }
        if (_status.value.armed) {
            updateNotification("Touch Guard armed — phone pe nazar hai")
        }
    }

    private fun triggerIntruderAlert(triggerType: String) {
        updateNotification("ALERT! Unauthorized access detected ($triggerType)")
        playSiren()
        if (ttsReady) {
            tts?.speak(
                "Warning! Ye phone protected hai. Please ise turant wapas rakh do.",
                TextToSpeech.QUEUE_FLUSH,
                null,
                "touch_guard_warn"
            )
        }
        captureFrontPhoto { path ->
            logEvent(triggerType, "ALARM_TRIGGERED", path)
            serviceScope.launch {
                (application as LyraApplication).container.notificationsStore.add(
                    type = "TOUCH_GUARD",
                    title = "Touch Guard alert ($triggerType)",
                    body = if (path != null) "Private intruder photo captured on device." else "Alert sounded (camera unavailable)."
                )
            }
        }
    }

    private fun captureFrontPhoto(onDone: (String?) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            onDone(null)
            return
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                val provider = future.get()
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val selector = CameraSelector.DEFAULT_FRONT_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, capture)

                val dir = File(filesDir, "touch_guard").apply { mkdirs() }
                val file = File(dir, "tg_${System.currentTimeMillis()}.jpg")
                val opts = ImageCapture.OutputFileOptions.Builder(file).build()
                capture.takePicture(
                    opts,
                    ContextCompat.getMainExecutor(this),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                            runCatching { provider.unbindAll() }
                            onDone(file.absolutePath)
                        }

                        override fun onError(exception: ImageCaptureException) {
                            runCatching { provider.unbindAll() }
                            onDone(null)
                        }
                    }
                )
            }.onFailure { onDone(null) }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun playSiren() {
        stopSirenAndTts()
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            am.setStreamVolume(AudioManager.STREAM_ALARM, (maxVol * 0.85f).toInt().coerceAtLeast(1), 0)

            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(this@TouchGuardService, uri)
                isLooping = true
                prepare()
                start()
            }
        }
    }

    private fun stopSirenAndTts() {
        runCatching {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        }
        mediaPlayer = null
        runCatching { tts?.stop() }
    }

    private fun logEvent(triggerType: String, outcome: String, photoPath: String?) {
        serviceScope.launch(Dispatchers.IO) {
            (application as LyraApplication).container.database.lyraDao().insertTouchGuardLog(
                TouchGuardLogEntity(
                    triggerType = triggerType,
                    outcome = outcome,
                    photoPath = photoPath
                )
            )
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!_status.value.armed || event?.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val mag = sqrt((x * x + y * y + z * z).toDouble()).toFloat()
        val delta = kotlin.math.abs(mag - lastAccelMag)
        lastAccelMag = mag
        val now = System.currentTimeMillis()
        if (delta > MOTION_THRESHOLD && now - lastMotionTriggerMs > 15_000L) {
            lastMotionTriggerMs = now
            startGracePeriod("MOTION")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun buildNotification(text: String): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disarmIntent = Intent(this, TouchGuardService::class.java).apply { action = ACTION_DISARM }
        val disarmPi = PendingIntent.getService(
            this, 1, disarmIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("Touch Guard armed")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(0, "Disarm", disarmPi)
            .build()
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "LYRA Touch Guard",
                NotificationManager.IMPORTANCE_HIGH
            )
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        disarmGuard()
        runCatching { tts?.shutdown() }
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "lyra_touch_guard_channel"
        const val NOTIFICATION_ID = 3003
        const val GRACE_SECONDS = 10
        const val MOTION_THRESHOLD = 3.2f

        const val ACTION_ARM = "com.lyra.ai.touchguard.ARM"
        const val ACTION_DISARM = "com.lyra.ai.touchguard.DISARM"
        const val ACTION_TEST_TRIGGER = "com.lyra.ai.touchguard.TEST_TRIGGER"

        private val _status = MutableStateFlow(TouchGuardStatus())
        val status: StateFlow<TouchGuardStatus> = _status.asStateFlow()

        fun arm(context: Context) {
            val i = Intent(context, TouchGuardService::class.java).apply { action = ACTION_ARM }
            ContextCompat.startForegroundService(context, i)
        }

        fun disarm(context: Context) {
            val i = Intent(context, TouchGuardService::class.java).apply { action = ACTION_DISARM }
            context.startService(i)
        }
    }
}
