package com.bsplan.app.update

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.bsplan.app.R
import com.bsplan.app.notifications.NotificationChannelManager
import com.bsplan.app.notifications.NotificationPermissionHelper

/**
 * The install session's result (see [AppUpdateInstaller]). Android asking for the user's
 * confirmation arrives here as STATUS_PENDING_USER_ACTION with the screen to show.
 * On Android 12+, if BSPlan was backgrounded during download and Background Activity Launch (BAL)
 * blocks startActivity(), we defer the intent for [AppUpdateGate.onResume] and post a tap-to-install
 * notification instead of failing the update.
 */
class AppUpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i(TAG, "Install status $status ${detail.orEmpty()}")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    AppUpdateGate.fail("The update couldn't be installed.")
                    return
                }
                val launchIntent = Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(launchIntent)
                } catch (e: Exception) {
                    Log.w(TAG, "Direct install confirmation blocked (${e.javaClass.simpleName}); deferring to resume & notification")
                    AppUpdateGate.deferInstallConfirmation(launchIntent)
                    postInstallReadyNotification(context, launchIntent)
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel(NOTIFICATION_ID_UPDATE_READY)
                }
            }
            else -> AppUpdateGate.fail(messageFor(status))
        }
    }

    private fun postInstallReadyNotification(context: Context, confirmIntent: Intent) {
        if (!NotificationPermissionHelper.hasNotificationPermission(context)) return
        runCatching {
            val pending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID_UPDATE_READY,
                confirmIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(
                context,
                NotificationChannelManager.CHANNEL_ID_EVENT_REMINDERS
            )
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("BSPlan update ready")
                .setContentText("Tap to finish installing the update.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID_UPDATE_READY, notification)
        }.onFailure { e ->
            Log.w(TAG, "Failed to post update notification: ${e.message}")
        }
    }

    private fun messageFor(status: Int): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "The update was cancelled."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage to install the update. Free some space, then try again."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installing updates is blocked on this tablet."
        PackageInstaller.STATUS_FAILURE_CONFLICT,
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
        PackageInstaller.STATUS_FAILURE_INVALID -> "This update can't be installed over your current version."
        else -> "The update couldn't be installed."
    }

    private companion object {
        const val TAG = "AppUpdateResult"
        const val NOTIFICATION_ID_UPDATE_READY = 39001
    }
}
