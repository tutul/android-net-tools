package today.tutul.nettools

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import today.tutul.nettools.net.ssh.TerminalSession
import today.tutul.nettools.net.ssh.TerminalSessions

/**
 * Keeps the app's process in the foreground while a terminal session is open, so
 * switching apps doesn't kill the SSH connection. It holds no state of its own and
 * stops itself once the session closes.
 */
class SshSessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android requires startForeground() on every start, even one that only disconnects.
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        if (intent?.action == ACTION_DISCONNECT) TerminalSessions.current.value?.close()
        if (watcher == null) {
            watcher = scope.launch {
                TerminalSessions.current.collectLatest { session ->
                    if (session == null) {
                        stopSelf()
                        return@collectLatest
                    }
                    session.state.collect { if (it is TerminalSession.State.Closed) stopSelf() }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): android.app.Notification {
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("SSH sessions")
                .build()
        )
        val server = TerminalSessions.current.value?.server
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_SSH, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val disconnect = PendingIntent.getService(
            this, 1,
            Intent(this, SshSessionService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_terminal)
            .setContentTitle(server?.let { "SSH: ${it.user}@${it.host}" } ?: "SSH session")
            .setContentText("Session open · tap to return")
            .setContentIntent(open)
            .addAction(0, "Disconnect", disconnect)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "ssh_session"
        const val NOTIFICATION_ID = 1
        const val ACTION_DISCONNECT = "today.tutul.nettools.action.DISCONNECT"
    }
}
