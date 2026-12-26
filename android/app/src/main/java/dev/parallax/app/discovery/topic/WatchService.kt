package dev.parallax.app.discovery.topic

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dev.parallax.app.discovery.ArticleText
import dev.parallax.app.discovery.PublicWeb
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Job extras and notifications never contain a topic, a URL, an account or an excerpt. */
class WatchService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running?.cancel()
        running = scope.launch {
            try {
                withTimeoutOrNull(150_000) { checkTopics() }
            } catch (_: Exception) {
                ensureActive()
            } finally {
                if (isActive) jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return false
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun checkTopics() {
        val journal = TopicJournal.shared(this)
        journal.load()
        val time = System.currentTimeMillis()
        val pending = journal.topics.value.filter { it.due(time) }.sortedBy { it.lastAttempt }
        for (topic in pending) {
            currentCoroutineContext().ensureActive()
            val now = System.currentTimeMillis()
            var reserved: FollowedTopic? = null
            journal.update { rows -> rows.map {
                if (it.id != topic.id || it.watch != topic.watch || !it.due(now)) it else
                    it.copy(lastAttempt = now, watch = it.watch?.copy(status = "Attempt started · no result recorded")).also { row -> reserved = row }
            } }
            val ticket = reserved ?: continue
            val watch = requireNotNull(ticket.watch)
            fun valid() = journal.topics.value.any {
                it.id == ticket.id && it.watch == watch && it.lastAttempt == now && !it.paused
            }
            if (!valid()) continue
            val article = supervisorScope {
                val read = async(Dispatchers.IO) {
                    try {
                        if (!valid()) return@async null
                        val (final, html) = PublicWeb.fetchMonitored(watch.url)
                        if (final != watch.url) null else ArticleText.extract(final, html)
                    } catch (_: Exception) {
                        ensureActive()
                        null
                    }
                }
                val guard = launch {
                    journal.topics.first { !valid() }
                    read.cancel()
                }
                try {
                    read.await()
                } catch (_: CancellationException) {
                    ensureActive()
                    null
                } finally {
                    guard.cancel()
                }
            }
            if (!valid()) continue
            val at = System.currentTimeMillis()
            // Commit and consider the alert together. Never extend the network operation.
            withContext(NonCancellable) {
                journal.update { rows -> rows.map {
                    if (it.id == ticket.id) it.finishWatch(ticket, article, at) else it
                } }
                val committed = journal.topics.value.singleOrNull { it.id == ticket.id }
                if (watch.alerts && committed != null && !committed.paused && !committed.muted &&
                    committed.watch?.id == watch.id && committed.items.any {
                        it.url == watch.url && it.changed == at && it.change == "Possible correction" &&
                            it.marker != ticket.items.single { previous -> previous.url == watch.url }.marker
                    }) postAlert()
            }
        }
    }

    private fun postAlert() {
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("changes", "Possible corrections", NotificationManager.IMPORTANCE_DEFAULT))
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        val notification = Notification.Builder(this, "changes")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Parallax")
            .setContentText("A monitored page may have a correction. Check Today.")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(this, ID, intent, PendingIntent.FLAG_IMMUTABLE))
            .build()
        manager.notify(ID, notification)
    }

    companion object {
        private const val ID = 8013
        fun sync(context: Context, rows: List<FollowedTopic>) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (rows.none { it.watch != null && !it.paused }) {
                jobs.cancel(ID)
                context.getSystemService(NotificationManager::class.java).cancel(ID)
            } else if (jobs.getPendingJob(ID) == null) {
                val job = JobInfo.Builder(ID, ComponentName(context, WatchService::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                    .setPeriodic(6 * 60 * 60 * 1000L).build()
                check(jobs.schedule(job) == JobScheduler.RESULT_SUCCESS)
            }
        }
    }
}
