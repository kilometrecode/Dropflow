package org.cdl.mobile

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts

object QueueNotice {
    const val OPEN = "org.cdl.mobile.OPEN_QUEUE"
    private const val CHANNEL = "shared_links"
    private const val ID = 2

    fun dismiss(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ID)

    fun post(context: Context, message: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(
            CHANNEL, "Shared links", NotificationManager.IMPORTANCE_DEFAULT
        ))
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            return
        }
        val open = Intent(context, MainActivity::class.java).setAction(OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val tap = PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.notify_drop)
            .setColor(0xff058573.toInt())
            .setContentTitle(message)
            .setContentText("Tap to review your download list")
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        manager.notify(ID, notification)
    }
}

class ShareActivity : ComponentActivity() {
    private var message = ""
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        confirm()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            message = savedInstanceState.getString("message").orEmpty()
            return
        }
        if (intent.action !in setOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) {
            finish()
            return
        }
        message = DownloadQueue.add(this, intent)
        if (message == "No HTTPS links found") {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("notification_prompt", false)) {
            prefs.edit().putBoolean("notification_prompt", true).apply()
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else confirm()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("message", message)
        super.onSaveInstanceState(outState)
    }

    private fun confirm() {
        QueueNotice.post(this, message)
        finish()
    }
}
