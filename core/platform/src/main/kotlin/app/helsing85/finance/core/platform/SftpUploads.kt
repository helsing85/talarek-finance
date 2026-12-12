package app.helsing85.finance.core.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.helsing85.finance.core.backup.BACKUP_EXTENSION
import app.helsing85.finance.core.backup.BackupReason
import app.helsing85.finance.core.sftp.SftpClient
import app.helsing85.finance.core.sftp.SftpFailure
import app.helsing85.finance.core.sftp.SftpResult
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

sealed interface SendNow {
    data class Queued(val name: String) : SendNow

    /** No file of that kind yet. */
    data object Nothing : SendNow

    data object NotSetUp : SendNow
}

/**
 * Sends new backups and exports to the SFTP server, in the background, when the user chose that kind. Exports live in
 * the user's folder, which background work may not be able to read, so a copy of the newest export of each kind is
 * kept in private storage; it is also what "Send last export" sends again.
 */
class SftpUploads(private val context: Context, private val settings: SftpSettings, private val files: TalarekFiles) {
    /** After a manual or automatic backup was written. */
    suspend fun backedUp(kind: UploadKind, file: File) {
        val preferences = settings.preferences.first()
        if (kind in preferences.send && preferences.isComplete) enqueue(kind, file)
    }

    /** After an export was written as [name]. Nothing is kept while no server is set up. */
    suspend fun exported(kind: UploadKind, name: String, bytes: ByteArray) {
        val preferences = settings.preferences.first()
        if (preferences.host.isBlank()) return
        val copy = withContext(Dispatchers.IO) {
            val folder = lastFolder(kind)
            folder.listFiles()?.forEach { it.delete() }
            folder.mkdirs()
            File(folder, name).also { it.writeBytes(bytes) }
        }
        if (kind in preferences.send && preferences.isComplete) enqueue(kind, copy)
    }

    /** Sends the newest backup, export or report export again. */
    suspend fun sendLast(kind: UploadKind): SendNow {
        if (!settings.preferences.first().isComplete) return SendNow.NotSetUp
        val file = withContext(Dispatchers.IO) { last(kind) } ?: return SendNow.Nothing
        enqueue(kind, file)
        return SendNow.Queued(file.name)
    }

    private fun last(kind: UploadKind): File? = when (kind) {
        UploadKind.MANUAL_BACKUP, UploadKind.AUTOMATIC_BACKUP -> {
            val sent = listOf(BackupReason.MANUAL, BackupReason.AUTOMATIC).map { " ${it.label}" }
            files.backups.listFiles { file -> file.isFile && file.extension == BACKUP_EXTENSION }.orEmpty()
                .filter { file -> sent.any { file.nameWithoutExtension.contains(it) } }
                // By name, which starts with the time: a backup Android restored has a 1970 file time.
                .maxByOrNull { it.name }
        }
        else -> lastFolder(kind).listFiles()?.filter { it.isFile }?.maxByOrNull { it.lastModified() }
    }

    private fun lastFolder(kind: UploadKind) = File(context.filesDir, "Sftp/${if (kind == UploadKind.REPORT_EXPORT) "Reports" else "Exports"}")

    private fun enqueue(kind: UploadKind, file: File) {
        val request = OneTimeWorkRequestBuilder<SftpUploadWorker>()
            .setInputData(workDataOf(PATH to file.path, KIND to kind.name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        // The same file asked for twice is sent once.
        WorkManager.getInstance(context).enqueueUniqueWork("sftp:${file.path}", ExistingWorkPolicy.REPLACE, request)
    }

    companion object {
        internal const val PATH = "path"
        internal const val KIND = "kind"

        /** Set on the intent of a failed upload's notification, which opens the SFTP settings. */
        const val OPEN_SFTP = "app.helsing85.finance.OPEN_SFTP"

        private const val CHANNEL_DONE = "sftp_done"
        private const val CHANNEL_FAILED = "sftp_failed"

        fun createChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, context.getString(R.string.sftp_channel_done), NotificationManager.IMPORTANCE_LOW),
            )
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_FAILED, context.getString(R.string.sftp_channel_failed), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }

        internal fun notify(context: Context, file: String, problem: String?) {
            if (!Reminders.canNotify(context)) return
            createChannels(context)
            val builder = Notification.Builder(context, if (problem == null) CHANNEL_DONE else CHANNEL_FAILED)
                .setSmallIcon(R.drawable.ic_stat_talarek)
                .setAutoCancel(true)
            if (problem == null) {
                builder.setContentTitle(context.getString(R.string.sftp_sent)).setContentText(file)
            } else {
                val open = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
                    .putExtra(OPEN_SFTP, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                builder.setContentTitle(context.getString(R.string.sftp_not_sent, file))
                    .setContentText(problem)
                    .setStyle(Notification.BigTextStyle().bigText(problem))
                    .setContentIntent(PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            // One notification per file, so that a later one does not hide an earlier failure.
            context.getSystemService(NotificationManager::class.java).notify("sftp:$file", 0, builder.build())
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface SftpEntryPoint {
    fun sftpSettings(): SftpSettings
}

/** Uploads one file. A server that cannot be reached is tried again later; a refusal is reported at once. */
class SftpUploadWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val file = File(inputData.getString(SftpUploads.PATH) ?: return Result.failure())
        if (!file.isFile) return Result.failure()
        val settings = EntryPointAccessors.fromApplication(applicationContext, SftpEntryPoint::class.java).sftpSettings()
        val preferences = settings.preferences.first()
        val login = settings.login()
        if (!preferences.isComplete || login == null) {
            SftpUploads.notify(applicationContext, file.name, applicationContext.getString(R.string.sftp_problem_setup))
            return Result.failure()
        }
        val result = withContext(Dispatchers.IO) {
            SftpClient().upload(preferences.server, login, preferences.trusted, file.name) { file.inputStream() }
        }
        val problem = when (result) {
            SftpResult.Done -> null
            is SftpResult.UnknownServer, is SftpResult.ChangedServer -> applicationContext.getString(R.string.sftp_problem_server_key)
            is SftpResult.Failed -> when (result.reason) {
                SftpFailure.CONNECT -> if (runAttemptCount < 3) return Result.retry() else applicationContext.getString(R.string.sftp_problem_connect)
                SftpFailure.LOGIN -> applicationContext.getString(R.string.sftp_problem_login)
                SftpFailure.FOLDER -> applicationContext.getString(R.string.sftp_problem_folder)
                SftpFailure.WRITE -> applicationContext.getString(R.string.sftp_problem_write)
            }
        }
        SftpUploads.notify(applicationContext, file.name, problem)
        return if (problem == null) Result.success() else Result.failure()
    }
}
