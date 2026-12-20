package app.kisscut.keys.backup

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import app.kisscut.keys.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Runs the automatic backup in the background (docs/IMPORT_EXPORT.md, Automatic backup). The system starts it
 * now and then while the phone charges; [AutoBackupRunner] decides whether a backup is due.
 */
class AutoBackupJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val runner = (application as App).container.autoBackup
        job = scope.launch {
            val retry = try {
                runner.run(force = false)
                false
            } catch (e: CancellationException) {
                throw e
            } catch (e: NoBackupFolderException) {
                false // only the user can fix this; the Backup page shows it
            } catch (e: Exception) {
                Log.w(TAG, "automatic backup failed", e)
                true
            }
            jobFinished(params, retry)
        }
        return true
    }

    /** The phone came off the charger: stop; the unfinished file is deleted and the next start tries again. */
    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "AutoBackup"
    }
}

/**
 * Keeps the system's job in step with the settings. Not persisted across restarts (that needs the boot
 * permission): the app calls [sync] each time its process starts, which the keyboard does too, so the job comes
 * back with the first keyboard use after a restart.
 */
object AutoBackupSchedule {
    private const val JOB_ID = 4_101

    /** How often the system may start the job; the runner skips runs before the daily or weekly time is up. */
    private const val CHECK_EVERY_MILLIS = 6L * 60 * 60 * 1000

    fun sync(context: Context, settings: AutoBackupSettings) {
        val jobs = context.getSystemService(JobScheduler::class.java) ?: return
        if (!settings.enabled || settings.folder == null) {
            jobs.cancel(JOB_ID)
            return
        }
        if (jobs.getPendingJob(JOB_ID) != null) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJobService::class.java))
            .setPeriodic(CHECK_EVERY_MILLIS)
            .setRequiresCharging(true)
            .build()
        jobs.schedule(info)
    }
}
