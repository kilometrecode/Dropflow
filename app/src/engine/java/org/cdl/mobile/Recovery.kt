package org.cdl.mobile

import android.app.*
import android.content.*
import android.net.*
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Policy(val automatic: Boolean = true, val wifi: Boolean = false, val maximum: Int = 5)

data class Batch(
    val links: List<String>, val limits: List<String>, val boot: Int,
    val id: String = UUID.randomUUID().toString(), val attempts: Int = 0,
    val retryAt: Long = 0, val paused: String = "", val exporting: Boolean = false,
    val cancelling: Boolean = false, val completed: Int = 0, val started: Long = System.currentTimeMillis()
) {
    fun encode() = JSONObject().put("links", JSONArray(links)).put("limits", JSONArray(limits))
        .put("boot", boot).put("id", id).put("attempts", attempts).put("retry", retryAt)
        .put("paused", paused).put("export", exporting).put("cancel", cancelling)
        .put("completed", completed).put("started", started).toString()

    companion object {
        fun decode(raw: String): Batch {
            val data = JSONObject(raw)
            fun list(key: String) = data.getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }
            return Batch(list("links"), list("limits"), data.getInt("boot"), data.getString("id"),
                data.getInt("attempts"), data.getLong("retry"), data.getString("paused"),
                data.getBoolean("export"), data.getBoolean("cancel"), data.getInt("completed"),
                data.getLong("started"))
        }
    }
}

/** Queue and active job share one atomic preferences commit. Only one service owns the engine. */
object Recovery {
    private fun prefs(c: Context) = c.getSharedPreferences("queue", Context.MODE_PRIVATE)
    fun boot(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private val revision = mutableStateOf(0)
    val version get() = revision.value
    private fun changed() { revision.value++ }
    fun read(c: Context) = prefs(c).getString("batch", null)?.let(Batch::decode)
    fun policy(c: Context) = with(prefs(c)) {
        Policy(getBoolean("auto", true), getBoolean("wifi", false), getInt("maximum", 5))
    }
    fun configure(c: Context, policy: Policy) {
        prefs(c).edit().putBoolean("auto", policy.automatic).putBoolean("wifi", policy.wifi)
            .putInt("maximum", policy.maximum).apply()
    }
    fun save(editor: SharedPreferences.Editor, batch: Batch?) {
        check(editor.putString("batch", batch?.encode()).commit()) { "Cannot save download state" }
        changed()
    }

    @Synchronized fun update(c: Context, transform: (Batch) -> Batch?): Batch? {
        val before = read(c) ?: return null
        val after = transform(before)
        if (before != after) save(prefs(c).edit(), after)
        return after
    }

    fun network(c: Context, wifi: Boolean): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) &&
            (!wifi || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
    }

    fun interrupted(c: Context, job: Batch): String {
        if (job.paused.isNotEmpty()) return job.paused
        if (job.boot != boot(c)) return "Phone restarted"
        if (!policy(c).automatic) return "Automatic recovery is off"
        if (job.attempts >= policy(c).maximum) return "Recovery limit reached"
        if (Build.VERSION.SDK_INT >= 30) {
            val exit = c.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(c.packageName, 0, 1).firstOrNull()
            if (exit != null && exit.timestamp >= job.started &&
                exit.reason == ApplicationExitInfo.REASON_USER_REQUESTED) return "App stopped"
        }
        return ""
    }

    fun notice(c: Context, message: String, ongoing: Boolean = false): Notification {
        val manager = c.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("batch", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val intent = Intent(c, MainActivity::class.java).setAction(QueueNotice.OPEN)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return Notification.Builder(c, "batch").setSmallIcon(R.drawable.notify_drop)
            .setContentTitle("gooner-dl").setContentText(message).setOngoing(ongoing).setAutoCancel(!ongoing)
            .setContentIntent(PendingIntent.getActivity(c, 1, intent, PendingIntent.FLAG_IMMUTABLE)).build()
    }

    fun remind(c: Context, message: String) {
        val manager = c.getSystemService(NotificationManager::class.java)
        if (manager.areNotificationsEnabled()) manager.notify(3, notice(c, message))
    }
}

class RecoveryReminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Recovery.read(context)?.paused == "")
            Recovery.remind(context, "Download interrupted. Tap to review and resume.")
    }
}
