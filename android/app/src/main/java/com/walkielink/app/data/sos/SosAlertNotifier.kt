package com.walkielink.app.data.sos

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.walkielink.app.MainActivity
import com.walkielink.app.R
import com.walkielink.app.data.model.SosAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SosAlertNotifier(private val appContext: Context) {

    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val cameraManager: CameraManager? =
        appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val flashScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeRingtone: Ringtone? = null
    @Volatile
    private var flashBlinkJob: Job? = null
    @Volatile
    private var activeTorchCameraId: String? = null
    @Volatile
    var soundEnabled: Boolean = true
    @Volatile
    var vibrationEnabled: Boolean = true

    init {
        createSosNotificationChannel()
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun triggerIncomingSosAlert(alert: SosAlert) {
        stopEmergencyFeedback()
        if (vibrationEnabled) triggerEmergencyVibration()
        if (soundEnabled) playEmergencyChime()
        triggerEmergencyFlashBlink()
        postSosNotification(alert)
    }

    fun stopEmergencyFeedback() {
        flashBlinkJob?.cancel()
        flashBlinkJob = null
        turnOffTorchSafely()

        try {
            activeRingtone?.let { ringtone ->
                if (ringtone.isPlaying) {
                    ringtone.stop()
                }
            }
        } catch (_: Exception) {
        }
        activeRingtone = null

        try {
            getVibrator()?.cancel()
        } catch (_: Exception) {
        }
    }

    fun cancelNotification(alertId: String) {
        try {
            notificationManager.cancel(alertId.hashCode())
        } catch (_: Exception) {
        }
    }

    private fun createSosNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val channel = NotificationChannel(
                CHANNEL_ID,
                "Emergency SOS Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Critical industrial SOS emergency notifications"
                enableVibration(true)
                vibrationPattern = VIBRATION_PATTERN
                setSound(soundUri, audioAttrs)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun postSosNotification(alert: SosAlert) {
        if (!hasNotificationPermission()) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted on API 33+; skipping system notification.")
            return
        }

        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SOS_ALERT_ID, alert.alertId)
        }

        val pendingIntent = PendingIntent.getActivity(
            appContext,
            alert.alertId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val zoneText = alert.zone.ifBlank { alert.location.statusLabel }
        val bodyText = buildString {
            append("${alert.category.label} from ${alert.senderName}")
            if (zoneText.isNotBlank()) append(" · $zoneText")
            if (alert.description.isNotBlank()) append(" — ${alert.description}")
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("SOS EMERGENCY: ${alert.category.label}")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            notificationManager.notify(alert.alertId.hashCode(), notification)
        } catch (ex: SecurityException) {
            Log.w(TAG, "Notification rejected by OS: ${ex.message}")
        }
    }

    private fun triggerEmergencyVibration() {
        try {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, -1))
        } catch (ex: Exception) {
            Log.w(TAG, "Vibration warning: ${ex.message}")
        }
    }

    private fun playEmergencyChime() {
        try {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val ringtone = RingtoneManager.getRingtone(appContext, alarmUri) ?: return
            ringtone.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            activeRingtone = ringtone
            ringtone.play()
        } catch (ex: Exception) {
            Log.w(TAG, "Alarm chime warning: ${ex.message}")
        }
    }

    private fun triggerEmergencyFlashBlink() {
        val mgr = cameraManager ?: return
        val camId = findTorchCameraId(mgr) ?: return
        activeTorchCameraId = camId
        flashBlinkJob?.cancel()
        flashBlinkJob = flashScope.launch {
            try {
                // Blink emergency strobe up to ~10 seconds unless acknowledged/silenced earlier
                repeat(24) {
                    if (!isActive) return@launch
                    setTorchSafely(mgr, camId, true)
                    delay(200L)
                    if (!isActive) return@launch
                    setTorchSafely(mgr, camId, false)
                    delay(180L)
                }
            } finally {
                setTorchSafely(mgr, camId, false)
            }
        }
    }

    private fun findTorchCameraId(mgr: CameraManager): String? {
        return try {
            mgr.cameraIdList.firstOrNull { id ->
                val chars = mgr.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                hasFlash && facing == CameraCharacteristics.LENS_FACING_BACK
            } ?: mgr.cameraIdList.firstOrNull { id ->
                mgr.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (ex: Exception) {
            Log.w(TAG, "Flash lookup skipped: ${ex.message}")
            null
        }
    }

    private fun setTorchSafely(mgr: CameraManager, camId: String, enabled: Boolean) {
        try {
            mgr.setTorchMode(camId, enabled)
        } catch (ex: Exception) {
            Log.w(TAG, "Torch toggle skipped: ${ex.message}")
        }
    }

    private fun turnOffTorchSafely() {
        val mgr = cameraManager ?: return
        val camId = activeTorchCameraId ?: findTorchCameraId(mgr) ?: return
        setTorchSafely(mgr, camId, false)
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    companion object {
        private const val TAG = "WALKIE_SOS"
        const val CHANNEL_ID = "walkie_sos_alerts"
        const val EXTRA_SOS_ALERT_ID = "extra_sos_alert_id"
        private val VIBRATION_PATTERN = longArrayOf(0L, 400L, 200L, 400L, 200L, 600L)
    }
}
