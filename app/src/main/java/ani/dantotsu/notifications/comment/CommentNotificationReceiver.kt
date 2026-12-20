package ani.dantotsu.notifications.comment

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ani.dantotsu.util.Logger
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class CommentNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Logger.log("CommentNotificationReceiver: onReceive")
        WorkManager.getInstance(context).enqueueUniqueWork(
            CommentNotificationWorker.WORK_NAME + ".alarm",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<CommentNotificationWorker>().build()
        )
    }
}